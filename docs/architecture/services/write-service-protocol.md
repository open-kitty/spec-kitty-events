---
title: Write-service protocol
description: 'How Core reaches its write service: loopback HTTP, a bearer token, the handshake, the write path, retries decided from the ledger, refusal codes and the launcher contract.'
doc_status: active
updated: 2026-12-28T00:00:00Z
type: Architecture
kind: Explanation
---

# Write-service protocol

> **Storage and addressing.** This page describes the service as
> [ADR-0010](../../adr/0010-events-services-keep-ledgers-in-their-own-storage.md) (#418) and
> [ADR-0012](../../adr/0012-events-13-wire-semantics-record-order-and-factual-projections.md) set it: the write
> service keeps each Mission's ledgers in its own storage, `<storage>/<mission_id>/status.events.jsonl` and
> `mission.events.jsonl` (`--storage-dir`, by default `<root>/kitty-events`), a request names its Mission in the
> path only, and the service mints every row's `event_id` and stores each row as one JCS line. It runs no git and commits nothing (#404). The process contract is
> [`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md).

> **Where this code lives.** The contract described here lives in this repository, under
> [`contracts/mission-write`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/mission-write),
> imported from core at `512567eee71e31bb39f580c4f7acf8b865e9d1b2` with its history
> ([ADR-0002](../../adr/0002-events-domain-owns-its-services.md)). Citations of contract files
> point here; citations of what stays in core (its ADRs, the CLI client) point at core at
> `4eecb124`.
>
> **The write service records; it does not adjudicate.** By the Operator's ruling "Ledger checks only"
> (25 December 2026, [#380](https://github.com/open-kitty/spec-kitty-events/issues/380)) it runs no lane state
> machine, guard, claim rule or dependency gate. Charter defines which moves are allowed, and Core executes those
> definitions and evaluates the guards they declare (spec C-008). This page describes its contract,
> [`contracts/mission-write`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/mission-write)
> (at the release version, full lockstep), and the record that first decided the transport, core
> [ADR 2026-10-27-1](https://github.com/open-kitty/spec-kitty/blob/4eecb12414dac53432f4af21ba958d199d5ce808/docs/adr/4.x/2026-10-27-1-the-write-service-protocol-is-loopback-http-with-a-bearer-token.md)
> (retired from Core; see "Why HTTP and not a local socket" below). Core calls the service through the generated
> `mission-write` client.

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

`GET /handshake` and `GET /health` need the bearer token but no protocol header (D-4). They, and `POST /shutdown`,
are the `service-launch` contract's, which both services serve
([`paths/handshake.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/paths/handshake.yaml),
[`paths/health.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/paths/health.yaml)).

The handshake
([`schemas/Handshake.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/schemas/Handshake.yaml))
returns `protocolVersions`, `serviceVersion`, `instanceId` and `repositoryId`. The client:

1. requires `instanceId` to equal the endpoint file's `instance_id`;
2. requires `repositoryId` to equal its own digest: the lowercase hex SHA-256 of the root's
   real path in forward-slash form (#404);
3. sends the highest major both sides speak in the `Spec-Kitty-Write-Protocol` header on
   every other request. A missing, non-integer or unsupported value is
   `400 PROTOCOL_VERSION_UNSUPPORTED`.

The service speaks major 2 since #436 (FR-052, the Events 13 wire) and refuses major 1: a client of the
Events 12 wire must not write to an Events 13 ledger. A major changes only with a breaking contract change.

## What a write does

Five operations append rows. Four write the Mission's work-package ledger,
`<storage>/<missionId>/status.events.jsonl`: one unit (`TransitionUnitRequest`, a transition and an optional
annotation that records a claim), a batch of 1 to 64 units, one standalone `AnnotationRow` and one
`OperationalFactRow`. The fifth, `POST /missions/{missionId}/mission-rows`, writes the Mission's own ledger,
`<storage>/<missionId>/mission.events.jsonl`, with 1 to 64 `MissionRow`s. Every row names the path's Mission in
`mission_id` and carries no `event_id`: the service mints it. A request carries `Spec-Kitty-Write-Protocol: 2`, a
`Sent-At` time and optionally an `Idempotency-Key` and an `Activation-Id` (the Charter activation that identifies the
writer's project, #461); a write is one append and one sync.

`application.write.WriteService` runs the checks in this order. The first failure answers, and nothing before the
append is written:

1. **Edge and shape** — the Host/Origin guard, the bearer token, a canonical request target, the protocol header,
   the 1 MiB cap, draining, the `Sent-At`, `Idempotency-Key` and `Activation-Id` headers' forms, then the body: I-JSON (no duplicate
   member, non-finite number or unpaired surrogate) validated against the contract's schemas (`WriteSchemas`), and every
   row names the path's Mission. A unit's annotation is written with its transition's `mission_id`, `wp_id`, `at`
   and `actor`. See [Refusals](#refusals).
2. **The other ledger** — a row of another Mission in the Mission's other ledger makes the Mission unknown
   (`404 MISSION_NOT_FOUND`), as the read service answers for it.
3. **A first write** — when the storage holds no ledger for the Mission, the write is judged against the empty
   record first, so a refused first write leaves no folder, ledger or lock.
4. **The turn, then the ledger lock** — one fair in-process turn, then the ledger's own lock (`<ledger>.lock`), both
   inside one 10 s deadline.
5. **The ledger, by the one fold** (`LedgerFold`, F0) — a row of another Mission is `404 MISSION_NOT_FOUND`; a
   complete line that is no stored row of the ledger is `409 LEDGER_UNPARSEABLE`, corrected by hand; a torn tail
   (an unterminated last line, not yet written) is `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`.
6. **The key and the ids** — with an `Idempotency-Key` the ledger holds, the rows stored under it are compared, as
   JCS, with the rows the request makes (`event_id`, `idempotency_key`, `sent_at` and `activation_id` take no part): equal, nothing is
   appended; a strict prefix, only the missing rows are appended; otherwise `422 IDEMPOTENCY_KEY_REUSED`. Each new
   row gets a ULID minted above every id of the ledger, the key when one was sent, the request's `Sent-At` as
   `sent_at` and, when it sent one, its `Activation-Id` as `activation_id`.
7. **Continuity**, over the new rows in order, on the ledger folded in `event_id` order: a transition's `from_lane`
   names the state the record holds for its work package (`null` for none held), else
   `409 TRANSITION_REJECTED` with reason `stale_from_lane`; a Mission move (`NextStepIssued`,
   `MissionRunCompleted`) names the Mission's position as its `from_step`, else `stale_from_step`; an
   `expectedPreviousEventId` that is not the Mission ledger's greatest `event_id` is `stale_previous_event`. No force
   or actor is exempt; `force` and `reason` are recorded as written. `at` is never compared with a clock or with
   another row's `at`.
8. **One append and one sync** of the new lines, each the JCS form of `{event_id, idempotency_key?, sent_at, activation_id?, row}`,
   then `201` with `{eventIds}`. The append is the last step. A retry that appends nothing still syncs the ledger
   before it answers, since the write that first appended the rows may have ended before its own sync.

An unexpected exception anywhere is `500 SERVICE_FAULT`, a defect of the service, never a refusal of the request.

### Durability

All new rows go out in one `O_APPEND` write of complete lines, then `fsync`; when the ledger is created, its parent directory is
synced too. A failed or short write is rolled back (the ledger is
truncated to its size before the write and forced) and answers `500`. Writes are LF-only. A ledger whose last byte is
not LF is a torn tail: every write refuses it, and only the explicit repair operation changes it
([#222](https://github.com/open-kitty/spec-kitty-events/issues/222)).

### Status-log repair

`POST /missions/{missionId}/status-log-repairs` (`repairStatusLog`) is explicit and operator-invoked, never part of a
write, and takes no `Sent-At`. It finds the ledger as a write does (a Mission with no ledger is
`404 MISSION_NOT_FOUND`, and nothing is created), takes the same turn and lock under the same budget, and answers one
action: `none` (the ledger is empty or ends in LF) or `quarantined` (the fragment after the last LF goes to
`<ledger>.torn`, written and synced before the ledger is cut back to its last LF). The work-package ledger's torn
tail is always quarantined, never completed: a row is appended only by a write, which a keyed retry repeats exactly
once. With `"ledger": "mission"` the repair acts on the Mission's own ledger, where a tail that is exactly one
Mission row of the Mission is still `completed`. `readableAfterRepair` reports whether the ledger now reads by the
one fold; a complete line that is no row is never repaired, and is corrected by hand.

### The acknowledgement

A write answers [`DurabilityAck`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/DurabilityAck.yaml),
`{eventIds}`: the ids of the request's rows in row order, minted now or by the first attempt. A batch answers
[`BatchDurabilityAck`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/BatchDurabilityAck.yaml),
`{units}`, one `DurabilityAck` per unit in request order. The answer to a first write, to a retry that completes it
and to a retry that finds it complete are byte-identical: nothing tells them apart, by design (FR-037). A retry
**without** a key is a new write and appends again.

## Refusals

Every refusal is a `WriteRefusal` problem document with a `code` from
[`WriteRefusalCode`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/WriteRefusalCode.yaml)
and, for a stale write, a `reason` from `WriteRefusalReason`. Both enums are open (`x-enum-open`): a client routes a
code or reason it does not know to generic handling. The service records, and does not adjudicate: it checks the
form of every row and the continuity of the record; which moves are allowed is Charter's to define and Core's to
execute (spec C-008)
([#380](https://github.com/open-kitty/spec-kitty-events/issues/380), Operator rulings "Recorder only" and "Ledger
checks only"; wayfinder ADR-0008 §3).

| Code | Status | When |
|---|---|---|
| `REQUEST_REFUSED` | 403 | the Host/Origin guard |
| `WRITE_TOKEN_INVALID` | 401 | the bearer token (`WWW-Authenticate: Bearer`) |
| `PROTOCOL_VERSION_UNSUPPORTED` | 400 | the protocol header (only major `2` is spoken) |
| `REQUEST_TOO_LARGE` | 413 | a body over 1 MiB |
| `REQUEST_MALFORMED` | 400 | a body or header not of the contract's form: not I-JSON, an undeclared member, a row with an `event_id`, a missing `Sent-At` |
| `SERVICE_DRAINING` | 503 | after `/shutdown` or the idle timeout, and for a write or repair still waiting for the turn or the lock |
| `TRANSITION_REJECTED` | 409 | the row does not continue the record (`reason`: `stale_from_lane`, `stale_from_step`, `stale_previous_event`) |
| `LEDGER_UNPARSEABLE` | 409 | the ledger holds a complete line that is no stored row; fixed by hand, never by a re-read or retry |
| `MISSION_NOT_FOUND` | 404 | a ledger of the Mission holds a row of another Mission, or a repair finds no ledger |
| `STATUS_LOCK_HELD` | 409 | the ledger lock was not free within the 10 s budget |
| `IDEMPOTENCY_KEY_REUSED` | 422 | the key names an earlier write whose rows are neither this request's nor their first rows |
| `SERVICE_BUSY` | 503 | the in-process turn was not free; `Retry-After: 1` |
| `STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED` | 500 | a torn tail, or a write or sync that was rolled back |
| `SERVICE_FAULT` | 500 | a defect of the service; nothing was acknowledged |

A client routes a `409` on its `code`, never its status: `TRANSITION_REJECTED` means re-read the record and decide
again (never retry the same row); `LEDGER_UNPARSEABLE` means the ledger needs a fix by hand. `EVENTS_12_LOG` is gone:
a line written for Events 12 is no stored row, so such a ledger is `LEDGER_UNPARSEABLE`.

## Operations

From
[`openapi.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/openapi.yaml),
all under `/api/v1` and all requiring the bearer token; every write but the repair also takes `Sent-At`:

| operationId | Method and path | Protocol header |
|---|---|---|
| `handshake` (`service-launch`) | `GET /handshake` | no |
| `getHealth` (`service-launch`) | `GET /health` | no |
| `recordWorkPackageTransition` | `POST /missions/{missionId}/work-package-transitions` | yes |
| `recordWorkPackageTransitionBatch` | `POST /missions/{missionId}/work-package-transitions/batch` | yes |
| `recordInnerStateAnnotation` | `POST /missions/{missionId}/inner-state-annotations` | yes |
| `recordOperationalFact` | `POST /missions/{missionId}/operational-facts` | yes |
| `recordMissionRows` | `POST /missions/{missionId}/mission-rows` | yes |
| `repairStatusLog` | `POST /missions/{missionId}/status-log-repairs` | yes |
| `shutdown` (`service-launch`) | `POST /shutdown` | yes |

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
    WS-->>CLI: 201 DurabilityAck {eventIds} (after fsync)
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
     ([`schemas/HealthStatus.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/schemas/HealthStatus.yaml):
     `ready` or `draining`).
- **Stop.** `POST /api/v1/shutdown` (bearer and `Spec-Kitty-Write-Protocol`) drains and exits.
  - It answers `202` at once.
  - Health then reads `draining`, and a write or repair is refused `503 SERVICE_DRAINING`. A write
    or repair still waiting for the turn or the Mission lock stops waiting and writes nothing; one
    already holding the lock finishes.
  - The service finishes the writes it holds (at most 5 s), removes its endpoint file while it
    still names its own instance, and exits 0
    ([`paths/shutdown.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/paths/shutdown.yaml)).
  - After its idle timeout without a request, the service drains and exits the same way.
  - If the process is still running after 10 s and its pid still matches the endpoint's
    instance, the launcher falls back to `SIGTERM` (`TerminateProcess` on Windows). On
    `SIGTERM` the service still removes its own endpoint file.
- **Paths.** Every operation is under the contract's `/api/v1` prefix, which core's launcher calls
  (open-kitty/spec-kitty#6910, fixed on core `main` at `3dc4ca94f7`).
