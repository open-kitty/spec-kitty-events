---
title: Write-service protocol
description: 'How the CLI reaches its write service: loopback HTTP, a bearer token, the handshake, durability-acked writes, refusal codes and the launcher contract.'
doc_status: active
updated: 2026-12-26T00:00:00Z
type: Architecture
kind: Explanation
---

# Write-service protocol

> **Storage and addressing.** This page describes the service as
> [ADR-0010](../../adr/0010-events-services-keep-ledgers-in-their-own-storage.md) (#418) sets it: the write
> service keeps each Mission's ledger in its own storage, `<storage>/<mission_id>/status.events.jsonl`
> (`--storage-dir`, by default `<root>/kitty-events`), a request names its Mission in the path only, and the
> service mints every row's `event_id`. It runs no git and commits nothing (#404). The process contract is
> [`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md).

> **Where this code lives.** The contract described here lives in this repository, under
> [`contracts/mission-write`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/mission-write),
> imported from core at `512567eee71e31bb39f580c4f7acf8b865e9d1b2` with its history
> ([ADR-0002](../../adr/0002-events-domain-owns-its-services.md)). Citations of contract files
> point here; citations of what stays in core (its ADRs, the CLI client) point at core at
> `4eecb124`.
>
> **The write service is built and runnable, and its write core serves `checkout_append`.**
> [`service/command-cli`](https://github.com/open-kitty/spec-kitty-events/tree/main/service/command-cli)
> implements the process contract, the protocol surface and the write core (#160, #161): the
> durable status appender, the ledger checks and the typed write edge. It records and does not
> adjudicate: by the Operator's ruling "Ledger checks only" (25 December 2026,
> [#380](https://github.com/open-kitty/spec-kitty-events/issues/380)) it runs no lane state
> machine, guard, claim rule or dependency gate; Core decides legality. A write that passes every
> check is appended and synced, or replayed, and answered `201`.
> This page describes its contract,
> [`contracts/mission-write`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/mission-write)
> (`1.0.2-SNAPSHOT`, #6675, #380, #404, #418), and the record that first decided it, core
> [ADR 2026-10-27-1](https://github.com/open-kitty/spec-kitty/blob/4eecb12414dac53432f4af21ba958d199d5ce808/docs/adr/4.x/2026-10-27-1-the-write-service-protocol-is-loopback-http-with-a-bearer-token.md)
> (retired from Core; see "Why HTTP and not a local socket" below). The client shapes are in core's `src/specify_cli/status/write_service_protocol.py`, and core's
> binding (#6195) lands when a `service-v*` release carries this write core (D-8).

## Transport

- **Loopback HTTP** (D-1). The service binds `127.0.0.1` only, on a port the OS picks, never
  `localhost`, `0.0.0.0` or IPv6. The contract is served under `/api/v1`.
- **The read service's guard applies:** `Host` must be `127.0.0.1:<port>` or
  `localhost:<port>` (the raw header, compared exactly), a request with a `Forwarded` or
  `X-Forwarded-Host` header is refused, an `Origin` must be `http://` plus one of the two
  accepted host forms, and `Sec-Fetch-Site: cross-site` is refused, all with
  `403 REQUEST_REFUSED`.

**Why HTTP and not a local socket.** Core ADR 2026-10-27-1 (retired from Core in Operation Alexandria,
#424; linked above at a pinned commit) chose loopback HTTP over its predecessor's default of a Unix
socket, or a named pipe on Windows. HTTP is one transport on every platform. It reuses the read
service's HTTP stack, guard and contract tooling, and OpenAPI can describe it. The cost: any local
process can connect to the port, so the bearer token and the guard carry the trust. That record's D-3
(the service validates transitions and verifies a write location) is superseded by #380 and
[ADR-0010](../../adr/0010-events-services-keep-ledgers-in-their-own-storage.md).

## The endpoint file and the token

The service publishes `endpoint.json` in its state directory (D-2), which Core's launcher names
`<git common dir>/spec-kitty-write-service`. Every worktree of a clone resolves the same git common
dir and names the same root (the main working tree), so all reach one service.

- **Fields:** `schema_version` (1), `host` (`127.0.0.1`), `port`, `token`, `instance_id` (a
  ULID minted at each start), `pid` (diagnostics only), `protocol_versions` (informative),
  `started_at`.
- **Token:** 32 random bytes, URL-safe base64 without padding, new at every start, sent as
  `Authorization: Bearer <token>` on every request (the contract's `writeToken` scheme). It
  is never logged or echoed.
- **Permissions:** on POSIX the directory is `0700` and the file `0600`. The client refuses a
  file with any group or other bit, a link, a non-regular file, another owner or a
  non-loopback host (`WRITE_SERVICE_ENDPOINT_EXPOSED`, `..._NOT_LOOPBACK`, `..._MALFORMED`,
  `..._MISSING`). On Windows the service sets an owner-only ACL.

## Handshake and version negotiation

`GET /handshake` and `GET /health` need the bearer token but no protocol header (D-4;
[`paths/handshake.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/paths/handshake.yaml),
[`paths/health.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/paths/health.yaml)).

The handshake
([`schemas/Handshake.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/Handshake.yaml))
returns `protocolVersions`, `serviceVersion`, `instanceId` and `repositoryId`. The client:

1. requires `instanceId` to equal the endpoint file's `instance_id`;
2. requires `repositoryId` to equal its own digest: the lowercase hex SHA-256 of the root's
   real path in forward-slash form (#404);
3. sends the highest major both sides speak in the `Spec-Kitty-Write-Protocol` header on
   every other request. A missing, non-integer or unsupported value is
   `400 PROTOCOL_VERSION_UNSUPPORTED`.

The service speaks major 2 since #436 (FR-052, the Events 13 wire) and refuses major 1; a CLI that still
sends major 1 (`SUPPORTED_PROTOCOL_VERSIONS = (1,)` in `write_service_protocol.py`) is refused until it moves
to 2. A major changes only with a breaking contract change.

## What a write does

Four operations append to the Mission's ledger, `<storage>/<missionId>/status.events.jsonl`: one unit
(`TransitionUnit`), a batch of 1 to 64 units (`TransitionBatch`), one standalone annotation
(`AnnotationRequest`) and one operational fact. A unit's first row is the transition and later rows are
its annotations; a unit has exactly the members `wpId`, `rows` and `context` (`operation` and
`implementationEvidencePresent` were removed in `1.0.2-SNAPSHOT`, #380). `context` is `{actor}`. Every
row carries the path's `mission_id` and no `event_id` or `idempotency_key`: the service mints the ids and
stores the key. A batch is one write: one append and one sync.

`application.write.WriteService` runs the checks in this order. The first failure answers, and nothing
before the append is written:

1. **Edge and shape** — the Host/Origin guard, the bearer token, a canonical request target,
   the protocol header, the 1 MiB cap, draining, the `Idempotency-Key` header's form (1 to 128 of
   `A-Z a-z 0-9 . _ : -`), then the body's schema, its cross-field and row rules (every row names the
   path's `mission_id`; none carries `event_id` or `idempotency_key`), and the row codec's check. See
   [Refusals](#refusals).
2. **A first write** — when the storage holds no ledger for the Mission, the write is judged against the
   empty record before anything is created, so a refused first write leaves no folder, ledger or lock.
3. **The turn, then the ledger lock** — one fair in-process turn, then the ledger's own lock
   (`<ledger>.lock`), both inside one 10 s deadline. The Mission folder is created if absent, and checked without following a link before its lock file is opened and
   again under the lock.
4. **The log** — a ledger holding a row of another Mission is `404 MISSION_NOT_FOUND`; a log with a
   transition row without a `definition` is `409 EVENTS_12_LOG`; a complete line the fold cannot read
   (not JSON, no object, a row the status reader refuses) is `409 LEDGER_UNPARSEABLE`, corrected by hand
   ([#431](https://github.com/open-kitty/spec-kitty-events/issues/431)); a torn tail (an unterminated
   last line, not yet written) is `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`.
5. **Key and ids** — with an `Idempotency-Key` the ledger already holds: a replay when the request's rows,
   given those rows' ids and the key, encode to exactly those rows' bytes, else
   `422 IDEMPOTENCY_KEY_REUSED`. Otherwise each new row gets a minted id, greater than every id of the
   ledger, and the key when one was sent.
6. **The ledger checks**, over the new units in order: the transition row's `at` (an RFC 3339
   instant written with `T` and `+00:00`, at most five minutes ahead of the service clock, else
   `400 REQUEST_MALFORMED`); then the log folded with the unit appended; then record continuity:
   the `from_lane` names the state the record holds (`null` for none held) and the row comes after
   the work package's last row in `(at, event_id)` order, else `409 TRANSITION_REJECTED` with
   `stale_from_lane`. No force or actor exemption; `force` and `reason` are recorded as written, and a
   forced row with a null or blank `reason` is recorded (Core's write policy owns that rule).
7. **Read-back** — before anything is appended, the encoded bytes of every new row must decode, with
   the log reader's codec, to exactly one row, and the log plus those rows must fold with the fold
   the next write uses. A row that fails either, or nests JSON beyond 256, carries an integer beyond
   4300 digits or an actor object the fold cannot decode, is `400 REQUEST_MALFORMED`; a batch
   names the unit. Nothing is written.
8. **One append and one sync**, then `201`. The append is the last step.

### Durability and idempotency

All new rows — one unit or a whole batch — go out in one `O_APPEND` write of complete JSON
lines, then `fsync`; when the log is created, the storage directory is synced before the write (so the
Mission folder's entry is durable, also when an earlier write created the folder and failed before its
sync), and the log's parent directory after it. A failed or short write is rolled back (the log
is truncated to its size before the write and forced) and answers `500`; one lock hold permits one
append. Writes are LF-only, and a CR before the LF is tolerated on read. A log whose last byte is not
LF is a torn tail. Every write refuses it, and no write repairs it. The explicit repair operation
repairs it under the same lock ([#222](https://github.com/open-kitty/spec-kitty-events/issues/222)); see
the [status-log repair](#status-log-repair) below. A log holding a raw U+0085, U+2028, U+2029, VT, FF,
FS, GS or RS is unreadable, `409 LEDGER_UNPARSEABLE` (R24).

A retry is recognised by its `Idempotency-Key` alone, from the ledger: the rows that carry the key are
that earlier write. A request with the key and byte-identical rows (`at` included) is a replay: `201`
with the first acknowledgement's ids, `replayed: true` and `appendedLines: 0`, writing nothing. Before it
answers, a replay forces the ledger file and syncs its folder and the storage directory, since the write
that first appended the rows may have ended before its own sync; a fully replayed batch still answers
`fsyncs: 0` (it counts appends). Any other request with the key is
`422 IDEMPOTENCY_KEY_REUSED`; when the ledger holds exactly the first rows of the request under the key
(a keyed batch cut short, or the key reused for a longer request), the refusal's detail says so. A request without a key is always
new, so clients send a key to make a retry safe.

### Status-log repair

`POST /missions/{missionId}/status-log-repairs` (`repairStatusLog`, #222) is the only operation
that changes a torn status log. It is explicit and operator-invoked, and it is never part of a
write. It finds the Mission's ledger by its id as a write does (a Mission with no ledger is
`404 MISSION_NOT_FOUND`, and nothing is created), takes the same in-process turn and ledger lock under
the same budget, and answers one action:

- `none`: the log is empty or ends in LF. Nothing is touched.
- `completed`: the tail is exactly one status row, with an `event_id` no earlier row has, that folds after the log's prefix. One LF is
  appended.
- `quarantined`: any other tail. The fragment goes to `status.events.jsonl.torn` beside the log,
  and the log is cut back to its last LF. The quarantine copy is written and synced before the
  truncate, which is the only step that removes bytes from the log.

`readableAfterRepair` reports whether the log now decodes and folds as the next write would. The
request and the answer are in [`StatusLogRepairRequest`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/StatusLogRepairRequest.yaml)
and [`StatusLogRepairAck`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/StatusLogRepairAck.yaml).

### The acknowledgement

A unit answers a [`DurabilityAck`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/DurabilityAck.yaml):
`eventIds` (the ids the service minted, or the first write's on a replay), `appendedLines`, `fsynced`
(always `true`) and `replayed`. A batch answers a
[`BatchDurabilityAck`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/BatchDurabilityAck.yaml):
`fsyncs` (`1`, or `0` when every unit replayed) and one `DurabilityAck` per unit in request order.
See [event-log lock and append](./event-log-lock-and-append.md) for the lock path and the
session that writes the bytes.

## Refusals

Every refusal is a `Problem` with a `code` from
[`schemas/WriteRefusalCode.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/WriteRefusalCode.yaml)
(D-6). The service records, and does not adjudicate: for every row it checks representation, and
for every transition row the record's continuity, and legality is the CLI's
([#380](https://github.com/open-kitty/spec-kitty-events/issues/380), Operator rulings "Recorder
only", 24 December 2026, and "Ledger checks only", 25 December 2026; wayfinder ADR-0008 §3). Core
ADR 2026-10-22-1's default that the service is authoritative for legality (its open question 1) no
longer holds on the events side.

- **13 codes.** Four are the CLI's codes verbatim (`TRANSITION_REJECTED`, `MISSION_NOT_FOUND`,
  `STATUS_LOCK_HELD` and `STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`). Nine are protocol-only: `REQUEST_MALFORMED`,
  `PROTOCOL_VERSION_UNSUPPORTED`, `WRITE_TOKEN_INVALID`, `REQUEST_REFUSED`, `REQUEST_TOO_LARGE`,
  `SERVICE_BUSY`, `SERVICE_DRAINING`, `EVENTS_12_LOG` and `IDEMPOTENCY_KEY_REUSED`. The five codes that
  presupposed a coordination worktree were removed in `1.0.1-SNAPSHOT`; `WP_ALREADY_CLAIMED` and
  `DEPENDENCIES_NOT_SATISFIED`, which named lifecycle rules, and the ten coordination, placement and commit
  codes of ADR-0007's surface in `1.0.2-SNAPSHOT` (#380, #404); `WRITE_LOCATION_UNVERIFIED`,
  `EVENT_ID_CONFLICT` and `BOOKKEEPING_DOUBLE_EVENT_ID` with #418.

| Code | Status | When |
|---|---|---|
| `REQUEST_REFUSED` | 403 | the Host/Origin guard |
| `WRITE_TOKEN_INVALID` | 401 | the bearer token (`WWW-Authenticate: Bearer`) |
| `PROTOCOL_VERSION_UNSUPPORTED` | 400 | the protocol header |
| `REQUEST_TOO_LARGE` | 413 | a body over 1 MiB |
| `REQUEST_MALFORMED` | 400 | the shape, a row rule, a non-finite number, a mixed session pair, or a row the read-back cannot read |
| `SERVICE_DRAINING` | 503 | after `/shutdown` or the idle timeout, and for a write or repair still waiting for the turn or the lock |
| `TRANSITION_REJECTED` | 409 | the row does not continue the record (`stale_from_lane`) |
| `EVENTS_12_LOG` | 409 | the Mission's log holds a transition row without a `definition` (an Events 12 log) |
| `LEDGER_UNPARSEABLE` | 409 | the ledger written holds a complete line it cannot be read with; fixed by hand, never by a re-read or retry |
| `MISSION_NOT_FOUND` | 404 | the ledger holds a row of another Mission, or a repair finds no ledger |
| `STATUS_LOCK_HELD` | 409 | the ledger lock was not free within the 10 s budget |
| `IDEMPOTENCY_KEY_REUSED` | 422 | the key names an earlier write with other rows (or only its first rows) |
| `SERVICE_BUSY` | 503 | the in-process turn was not free; `Retry-After: 1` |
| `STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED` | 500 | a torn tail or a rolled-back write |

Of the protocol-only outcomes (C-003), `STATUS_LOCK_HELD` follows the bounded wait,
`SERVICE_BUSY` a busy turn, `IDEMPOTENCY_KEY_REUSED` a contradictory retry, and
`STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`
the torn-tail refusal. A stale `from_lane` is `TRANSITION_REJECTED` with
`urn:spec-kitty:write-refusal:stale_from_lane`, an events-side reason with no core equivalent and the
only reason left on these routes. `EVENTS_12_LOG` and `LEDGER_UNPARSEABLE` are protocol-only. A client
routes a `409` on its `code`, never its status: `TRANSITION_REJECTED` means re-read the record and
decide again, `LEDGER_UNPARSEABLE` means the ledger needs a fix by hand (the repair reports
`readableAfterRepair: false`).

- **Order of checks:** the Host and Origin guard (403), the bearer token (401), a canonical
  request target (400), the protocol header (400), the size cap (413), draining (503), the body's
  shape and row rules (400), then the domain in the [order above](#what-a-write-does)
  (404, 409, 422, 500).
- **Parity** with the CLI is held in core, not here: core's
  [`tests/contract/fixtures/mission_write_refusal_parity.yaml`](https://github.com/open-kitty/spec-kitty/blob/4eecb12414dac53432f4af21ba958d199d5ce808/tests/contract/fixtures/mission_write_refusal_parity.yaml),
  which core's `tests/contract/test_mission_write_contract.py` checks against each cited CLI
  source file. Neither the fixture nor its test was imported with the contracts; porting the
  contract-tool tests is
  [#151](https://github.com/open-kitty/spec-kitty-events/issues/151). The events side's 12.x
  status-transition parity corpus, which pinned Core's 12.x lane machine over 12.x logs, is removed
  (#380): the service judges no legality and reads no Events 12 log.

### Deliberate divergences on the wire

Each is a recorded ruling, and each is visible to a client:

- **Location.** No request names a location: the Mission is its id, and the service places its ledger
  in the storage directory (#418). The service runs no git (#404).
- **Log.** A torn tail is refused by every write and repaired only by the explicit repair
  operation (C-006; [#222](https://github.com/open-kitty/spec-kitty-events/issues/222)). A
  raw U+0085/U+2028/U+2029/VT/FF/FS/GS/RS makes the log unreadable, `409 LEDGER_UNPARSEABLE` (R24,
  [core #7439](https://github.com/open-kitty/spec-kitty/issues/7439)).
- **Request.** A non-finite number is `REQUEST_MALFORMED` ([core #7441](https://github.com/open-kitty/spec-kitty/issues/7441)),
  and so is a mixed naive/aware session pair ([core #7440](https://github.com/open-kitty/spec-kitty/issues/7440)).
- **Continuity.** Every transition row is held to record continuity without a force or actor
  exemption: a writer names the state it moves from (#380).
- **Events 12.** A transition row without a `definition` is `REQUEST_MALFORMED`, and a Mission whose
  log holds one is `EVENTS_12_LOG` for every write and repair: Events 13 does not
  support 12.x (Operator ruling of 25 December 2026; `service-v0.1.0-rc.5`, the last release that served
  Events 12, serves such a log).

## Operations

From
[`openapi.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/openapi.yaml),
all under `/api/v1` and all requiring the bearer token:

| operationId | Method and path | Protocol header |
|---|---|---|
| `handshake` | `GET /handshake` | no |
| `getHealth` | `GET /health` | no |
| `recordWorkPackageTransition` | `POST /missions/{missionId}/work-package-transitions` | yes |
| `recordWorkPackageTransitionBatch` | `POST /missions/{missionId}/work-package-transitions/batch` | yes |
| `recordInnerStateAnnotation` | `POST /missions/{missionId}/inner-state-annotations` | yes |
| `recordOperationalFact` | `POST /missions/{missionId}/operational-facts` | yes |
| `repairStatusLog` | `POST /missions/{missionId}/status-log-repairs` | yes |
| `shutdown` | `POST /shutdown` | yes |

## One write, end to end

```mermaid
sequenceDiagram
  participant CLI
  participant File as endpoint.json
  participant WS as Write service
  CLI->>File: lstat, then read (port, token, instance_id)
  CLI->>WS: GET /handshake (Bearer)
  WS-->>CLI: protocolVersions, instanceId, repositoryId
  Note over CLI: refuse unless instanceId and repositoryId match
  CLI->>WS: POST .../work-package-transitions (Bearer, Spec-Kitty-Write-Protocol)
  alt accepted
    WS-->>CLI: 201 DurabilityAck (after fsync)
  else refused
    WS-->>CLI: 4xx/5xx Problem with a WriteRefusalCode
  end
```

## Process lifecycle (launcher contract)

**Agreed 2026-10-29; recorded in the contract at cutover; `/shutdown` and `draining` settled
when `command-cli` was built (#156).** The operator accepted this contract between core's launcher (#6676)
and the write service on 2026-10-29. It is now recorded in the contract as
[`contracts/service-launch/LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md), which
is the normative text; the summary below follows it. Parts of it already stood in core
ADR 2026-10-27-1 (D-2, open question 6) and the OpenAPI document.

- **Start.** The launcher runs
  `<binary> serve --root <absolute directory> --state-dir <absolute path> [--storage-dir <absolute path>] [--idle-timeout <seconds>]`
  (#404, #418). Core names the repository's main working tree as the root and
  `<git common dir>/spec-kitty-write-service` as the state directory, so every checkout reaches one
  service; the storage directory defaults to `<root>/kitty-events`. Without `--idle-timeout`, the
  service's default of 1800 s applies. A state directory bound to another root or storage directory
  exits 3 (`STATE_DIR_ROOT_MISMATCH`).
- **Single instance.** The service takes `<state-dir>/service.lock` and publishes `endpoint.json` by
  writing a temporary file and renaming it into place (D-2). If the lock is held, it exits 0 without
  publishing. Its log file is `<state-dir>/service.log`. The service writes to stdout and stderr, and
  the launcher appends both to that file.
- **Ready** means all three:
  1. `endpoint.json` is present;
  2. `GET /handshake` (bearer) returns a `repositoryId` equal to the SHA-256 of the real path
     of the root, and `protocolVersions` that intersect the CLI's;
  3. `GET /health` returns `status: ready`
     ([`schemas/HealthStatus.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/HealthStatus.yaml):
     `ready` or `draining`).
- **Stop.** `POST /api/v1/shutdown` (bearer and `Spec-Kitty-Write-Protocol`) drains and exits.
  - It answers `202` at once.
  - Health then reads `draining`, and a write or repair is refused `503 SERVICE_DRAINING`. A write
    or repair still waiting for the turn or the Mission lock stops waiting and writes nothing; one
    already holding the lock finishes.
  - The service finishes the writes it holds (at most 5 s), removes its endpoint file while it
    still names its own instance, and exits 0
    ([`paths/shutdown.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/paths/shutdown.yaml)).
  - After its idle timeout without a request, the service drains and exits the same way.
  - If the process is still running after 10 s and its pid still matches the endpoint's
    instance, the launcher falls back to `SIGTERM` (`TerminateProcess` on Windows). On
    `SIGTERM` the service still removes its own endpoint file.
- **Paths.** Every operation is under the contract's `/api/v1` prefix, which core's launcher calls
  (open-kitty/spec-kitty#6910, fixed on core `main` at `3dc4ca94f7`).
