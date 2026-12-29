# command-cli: the write service

`command-cli` is the events domain's write service, the canonical event writer of core
ADR 2026-10-22-1 (D-1). One resident process serves one repository root and keeps the status
ledgers in its own storage directory ([ADR-0010](../../docs/adr/0010-events-services-keep-ledgers-in-their-own-storage.md),
[#418](https://github.com/open-kitty/spec-kitty-events/issues/418)). Core's launcher starts
it, checks that it is ready, talks to it over loopback HTTP and stops it. It ships as a GraalVM
native binary for linux-x64, linux-arm64 and windows-x64 and as a jar for Java 25 (the way a
Mac runs it, [ADR 0009](../../docs/adr/0009-macos-runs-the-service-jars.md)), on the one
`v*` release line ([ADR 0003](../../docs/adr/0003-gradle-build-and-service-release-line.md), amendment of 2026-12-27).

**What it does.** It validates each request against the `mission-write` contract (I-JSON, closed forms,
networknt JSON Schema 2020-12), mints every row's `event_id`, checks that the record continues (a transition's
`from_lane`, a Mission move's `from_step`) on the ledger folded in `event_id` order by the one fold both services
share (`LedgerFold`, `domain-model`), and appends each row as one JCS line `{event_id, idempotency_key?, sent_at,
activation_id?, row}` with one `O_APPEND` write and `fsync`, under the ledger's own lock (`<ledger>.lock`), with rollback and a
torn-tail refusal ([ADR-0012](../../docs/adr/0012-events-13-wire-semantics-record-order-and-factual-projections.md);
#380, Operator ruling "Ledger checks only", 25 December 2026).

**Ledgers addressed by `mission_id` (#418).** The service is started on a root (`--root`) and keeps
each Mission's status log at `<storage>/<mission_id>/status.events.jsonl`, in the storage directory
it was started with (`--storage-dir`, required). A request names its Mission in
the path and nothing else: no location travels, so there is nothing to verify, and the request
context is the actor only. Every row must carry the path's `mission_id`. The first write of a Mission
creates its ledger. The service mints every row's `event_id` and answers it; a client that may retry a write
sends an `Idempotency-Key`, which the service stores in the rows it appends, so the ledger alone recognises the
retry. A write without one, retried, appends again. It runs no
git, reads no `meta.json` and scans no `kitty-specs/`; the user's ordinary commits carry the storage
folder, which holds a `.gitignore` for the lock and quarantine files, and neither Core nor the service
commits it (`LAUNCHER.md`). A storage directory that is a symbolic link exits 1. The handshake, the health check, the request guard, the bearer token, the protocol
version and the size cap, shutdown, idle exit and signal exit are unchanged.

The service is a ledger: it records, and does not adjudicate (wayfinder ADR-0008 §3). Which state
may follow which, who may move a work package, and its dependencies and evidence are Core's to
decide; the service runs no lane state machine, guard, claim rule or dependency gate, and reads no
task file: a well-formed `wpId` is the work package's identity (Operator ruling, 25 December 2026),
and the Mission's ledger is the one its storage keeps for the path's `mission_id` (#418). Its continuity check
reads the same fold as every read route (`LedgerFold`), so the two services cannot disagree about a line.

Retiring a rule from Events does not move it to Core. The rules Events no longer applies (an approval lift,
clearing a verdict on a forced exit from review, approval bounds and evidence windows, claim sidecars and special
transition rules) are not commissioned in Core either: a guarantee behind one is kept only if it is necessary, and
then through definition-driven execution in Charter and Core (spec C-008 of #436).

## How to run

```bash
java -jar build/libs/command-cli.jar serve --root <absolute directory> --state-dir <absolute path> --storage-dir <absolute path> [--idle-timeout <seconds>]
```

The native binary takes the same arguments. That is the whole command line
([`contracts/service-launch/LAUNCHER.md`](../../contracts/service-launch/LAUNCHER.md)):

- `--root` is required. It must be absolute and an existing directory: the repository the service
  serves. Core's launcher passes the repository's main working tree (the first `worktree` of
  `git worktree list --porcelain`), so every worktree of the repository reaches the same service and
  the same storage.
- `--state-dir` is required. It must be absolute; its parent must exist. It is the service's own
  directory (lock, endpoint, log, `binding.json`), one service per state directory. Core's launcher
  names `<git common dir>/spec-kitty-write-service`, where it already reads the endpoint. It may not
  lie inside the storage directory.
- `--storage-dir` is required, absolute. It is where the ledgers are kept; the service has no default (#465,
  Operator ruling of 29 December 2026: a default in the working tree let a branch switch take the ledgers away).
  The recommended arrangement is `<ledger worktree>/kitty-events` in a dedicated ledger worktree
  ([`LAUNCHER.md`](../../contracts/service-launch/LAUNCHER.md#the-storage-folder-in-git)). It is created on the
  first start that holds the service lock.
- `--idle-timeout` is a positive number of seconds. The default is 1800.
- Anything else exits 2 and publishes nothing.

Startup runs in this order. Steps 1 and 2, the exit codes, the endpoint file and the lifecycle below are the shared launcher's
([`../launcher/`](../launcher/), `:service-launcher`, #434), which the read service runs too; the write service's own part is
that it creates the storage directory under the lock:

1. **State directory.** The service prepares the `--state-dir` directory with owner-only
   access (0700, or an owner-only ACL on Windows) when it creates it.
   - If the directory is a symbolic link, not a directory, inside the storage directory, or an
     existing directory other users can reach, the process exits 1. The service never changes the
     access of a directory it did not create.
   - If the directory records (`binding.json`) another root or storage than this start's, or the read
     service (#434), the process exits 3 and prints `STATE_DIR_ROOT_MISMATCH`: one state directory serves
     one service, one root and one storage.
2. **Single-instance lock.** It takes `service.lock` in that directory for its whole life.
   - If another instance holds the lock, it exits 0 without binding or publishing anything.
   - Holding it, the service creates the storage directory if needed and records itself
     (`command-cli`) and the real paths of its root and storage in `binding.json`.
3. **Identity.** It mints an instance id (ULID) and a token (32 random bytes, base64url).
4. **Server.** It binds `127.0.0.1` on a port the OS picks. BindGuard refuses any other address.
5. **Endpoint file.** It publishes `endpoint.json`: it writes a temporary file, forces it to
   disk and renames it into place, owner-only. The fields are `schema_version` 1, `host`, `port`,
   `token`, `instance_id`, `pid`, `protocol_versions` `[2]` and `started_at`. Since #434 it also carries `contract` (`mission-write` and the contract's
   `info.version`, which the build records in `META-INF/build-info.properties`) and `storage_dir`
   (the real path of the storage directory), as the read service's endpoint file does, so one reader
   parses both.

The service logs to stdout and stderr, which the launcher appends to `service.log`. No log line
carries the token, a request path or a header the caller sent. An unexpected failure on the write or
repair path writes one `WARNING` record that names the operation, the refusal code and the exception
classes only (`application.diagnostics.FailureRecord`): never a message, a host path or row content.

## The HTTP surface

Every path is under `/api/v1`, the contract's server prefix
([`contracts/mission-write/openapi.yaml`](../../contracts/mission-write/openapi.yaml)).

| Operation | Answer |
|---|---|
| `GET /api/v1/handshake` | `protocolVersions` `[2]`, `serviceVersion`, `instanceId`, `repositoryId` (sha256 of the forward-slash real path of the root, #404) |
| `GET /api/v1/health` | `status` `ready` or `draining`, `instanceId` |
| `POST /api/v1/shutdown` | `202`, then drain and exit 0 |
| `POST /api/v1/missions/{missionId}/work-package-transitions` | `201` `DurabilityAck` after one synced append of a transition and its optional annotation, or a refusal |
| `POST /api/v1/missions/{missionId}/work-package-transitions/batch` | `201` `BatchDurabilityAck` after one synced append (1 to 64 units; a bad unit is named as `#/units/<i>`), or a refusal |
| `POST /api/v1/missions/{missionId}/inner-state-annotations` | `201` `DurabilityAck` after one synced append, or a refusal |
| `POST /api/v1/missions/{missionId}/operational-facts` | `201` `DurabilityAck` after one synced append of one operational fact, checked for its form only (#380), or a refusal |
| `POST /api/v1/missions/{missionId}/mission-rows` | `201` `DurabilityAck` after one synced append of 1 to 64 Mission-level rows to the Mission's own ledger (#402; a bad row is named as `#/rows/<i>`), or a refusal |
| `POST /api/v1/missions/{missionId}/status-log-repairs` | `200` `StatusLogRepairAck` (`action` `none`, `completed` or `quarantined`), or a refusal; explicit and operator-invoked, never part of a write (#222); `ledger: mission` repairs the Mission's own ledger (#402) |

The handshake, the health and the shutdown are the `service-launch` contract's, which the read service serves too;
the write routes are `mission-write`'s. Every write route but the repair requires `Sent-At`
and takes an optional `Activation-Id`.

The service reads and writes Events 13 ledgers only (Operator ruling of 25 December 2026: "Require definition,
we will not support 12.x versions anymore"): a line written for Events 12, or a flat line of an earlier 13.0.0
snapshot, is no stored row, so a ledger holding one is `409 LEDGER_UNPARSEABLE` to every write. A ledger written
for Events 12 is read with a 12.x release; `service-v0.1.0-rc.5` was the last release of this service that served
one.

A request meets the checks in the contract's order. The first one that fails answers:

| Order | Check | Refusal |
|---|---|---|
| 1 | Host/Origin guard, copied from the read service (`Host` is `127.0.0.1:<port>` or `localhost:<port>`; no forwarded headers; a foreign `Origin` or `Sec-Fetch-Site: cross-site` is refused) | `403 REQUEST_REFUSED` |
| 2 | Bearer token, on every path | `401 WRITE_TOKEN_INVALID` with `WWW-Authenticate: Bearer` |
| 3 | A canonical request target: no path parameter (`;`), no percent-encoding, no empty or dot segment, so the checks below decide on the path the dispatcher routes on | `400 REQUEST_MALFORMED` |
| 4 | `Spec-Kitty-Write-Protocol: 2` (major 2 since #436), on the shutdown and the writes | `400 PROTOCOL_VERSION_UNSUPPORTED` |
| 5 | Body cap of 1 MiB, on every request body | `413 REQUEST_TOO_LARGE` |
| 6 | Draining | `503 SERVICE_DRAINING` (no `Retry-After`) |
| 7 | Body shape | `400 REQUEST_MALFORMED` |

Every refusal is the contract's `WriteRefusal`, as `application/problem+json`. It never echoes
the token, a host path, a header or row content. A `TRANSITION_REJECTED` refusal also carries its `reason`
(`stale_from_lane`, `stale_from_step`, `stale_previous_event`).

## The write path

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
   and `actor`. See [the refusal codes](#the-refusal-codes).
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
   appended; a strict prefix, only the missing rows are appended; otherwise `422 IDEMPOTENCY_KEY_REUSED`, as also
   when two lines stored under the key share an `event_id` and differ. A key names one logical write: the prefix rule
   cannot tell a retry of a write cut short from a different, longer request sent under the same key, so reusing a
   key for a longer request is the client's error, and the service completes it as a retry. Each new
   row gets a ULID minted above every id of the ledger, the key when one was sent, the request's `Sent-At` as
   `sent_at` and, when it sent one, its `Activation-Id` as `activation_id`. Every line the write would append is then read back by the codec and the ledger's own line rule (F0);
   one that does not read back refuses the whole write, `400 REQUEST_MALFORMED`, before anything is judged or
   appended (a stored row carries the row one level deeper than a standalone annotation or fact body, so a body
   nested to the reader's limit of 500 levels is refused here).
7. **Continuity**, over the new rows in order, on the ledger folded in `event_id` order: a transition's `from_lane`
   names the state the record holds for its work package (`null` for none held), else
   `409 TRANSITION_REJECTED` with reason `stale_from_lane`; a Mission move (`NextStepIssued`,
   `MissionRunCompleted`) names the Mission's position as its `from_step`, else `stale_from_step`; an
   `expectedPreviousEventId` that is not the Mission ledger's greatest `event_id` is `stale_previous_event`. No force
   or actor is exempt; `force` and `reason` are recorded as written. `at` is never compared with a clock or with
   another row's `at`. Two lines that share an `event_id` and differ fold to neither, and the state is the one the
   work package's other rows fold to: a write to that work package is still accepted, judged against that state, and
   the read service keeps serving the `duplicate_event_id_disagrees` anomaly (the Operator's ruling Q-30, "Accept and
   report"; Core or an operator decides which line stands).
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

### The refusal codes

Every refusal is a `WriteRefusal` problem document with a `code` from
[`WriteRefusalCode`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/WriteRefusalCode.yaml)
and, for a stale write, a `reason` from `WriteRefusalReason`. Both enums are open (`x-enum-open`): a client routes a
code or reason it does not know to generic handling. The service records, and does not adjudicate: it checks the
form of every row and the continuity of the record. Core evaluates the guards the definitions declare;
authorisation is Charter's (C-008;
[#380](https://github.com/open-kitty/spec-kitty-events/issues/380), Operator rulings "Recorder only" and "Ledger
checks only"; wayfinder ADR-0008 §3).

| Code | Status | When |
|---|---|---|
| `REQUEST_REFUSED` | 403 | the Host/Origin guard |
| `WRITE_TOKEN_INVALID` | 401 | the bearer token (`WWW-Authenticate: Bearer`) |
| `PROTOCOL_VERSION_UNSUPPORTED` | 400 | the protocol header (only major `2` is spoken) |
| `REQUEST_TOO_LARGE` | 413 | a body over 1 MiB |
| `REQUEST_MALFORMED` | 400 | a body or header not of the contract's form: not I-JSON, an undeclared member, a row with an `event_id`, a missing `Sent-At`; or a row whose stored line its ledger's reader would not read |
| `SERVICE_DRAINING` | 503 | after `/shutdown` or the idle timeout, and for a write or repair still waiting for the turn or the lock |
| `TRANSITION_REJECTED` | 409 | the row does not continue the record (`reason`: `stale_from_lane`, `stale_from_step`, `stale_previous_event`) |
| `LEDGER_UNPARSEABLE` | 409 | the ledger holds a complete line that is no stored row; fixed by hand, never by a re-read or retry |
| `MISSION_NOT_FOUND` | 404 | a ledger of the Mission holds a row of another Mission, or a repair finds no ledger |
| `STATUS_LOCK_HELD` | 409 | the ledger lock was not free within the 10 s budget |
| `IDEMPOTENCY_KEY_REUSED` | 422 | the key names an earlier write whose rows are neither this request's nor their first rows, or two of whose stored lines share an `event_id` and differ |
| `SERVICE_BUSY` | 503 | the in-process turn was not free; `Retry-After: 1` |
| `STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED` | 500 | a torn tail, or a write or sync that was rolled back |
| `SERVICE_FAULT` | 500 | a defect of the service; nothing was acknowledged |

A client routes a `409` on its `code`, never its status: `TRANSITION_REJECTED` means re-read the record and decide
again (never retry the same row); `LEDGER_UNPARSEABLE` means the ledger needs a fix by hand. `EVENTS_12_LOG` is gone:
a line written for Events 12 is no stored row, so such a ledger is `LEDGER_UNPARSEABLE`.

### The 10 s budget

The in-process turn and the ledger lock share one deadline, `now + 10 s` (`ServiceWiring`
constructs `WriteService` with `Duration.ofSeconds(10)`). Waiting out the turn answers `503
SERVICE_BUSY` with `Retry-After: 1`; waiting out the ledger lock answers `409 STATUS_LOCK_HELD`. The repair operation shares this
budget, the turn and the lock. The service never waits unbounded.

## Notes for a client

Core writes through the generated `mission-write` client
([Python client of the services](../../docs/guides/python-client.md)). These rules keep a client on the supported
path:

- **Write rows only through the service** (Operator ruling "services only"). A client knows no ledger path; the
  service takes the ledger's own lock, which a direct append to a ledger file does not take.
- **Decide legality before you write.** The service records any move that continues the record; which move is
  legal, the guards, the claim rules and dependency gating are Core's, under the definitions Charter provides.
- **Name the Mission in the path, and in every row's `mission_id`.** Send `context` as `actor` only. Send no
  `event_id`: read each row's id from the acknowledgement (an operational fact's `lane_event_id` is the id the
  service answered for that transition). Send `Sent-At` with every write, and the
  project's Charter activation id as `Activation-Id` when it has one.
- **Send one `Idempotency-Key` per logical write** if a lost answer may be retried, and retry with that key and the
  same rows: the retry appends nothing, or completes a write cut short. Without a key a retry appends again, and a
  write cut short between its rows (a unit's transition without its annotation, part of a batch) stays cut short:
  only a keyed retry completes it. Never reuse a key for a different request: a longer one whose first rows equal
  the stored ones is completed as a retry, which the service cannot tell apart.
- **Name the state you move from.** A writer that decided on a stale read gets `409 TRANSITION_REJECTED` with reason
  `stale_from_lane` (or `stale_from_step` for a Mission move), and nothing is written. Re-read the record and decide
  again; never retry the same row, which is refused the same way.
- **Repair a torn ledger only through the repair operation.**
- **Commit and publish the storage folder yourself, if at all**: the service commits nothing (#404). The ledgers
  are unredacted; **do not publish event ledgers.**

A `201` means the rows are durable.

## Recorded rulings

Each is a recorded ruling, enforced in the service; the wire-visible half is described above.

| Where | Behaviour | Ruling |
|---|---|---|
| Wire | requests are I-JSON and validated against the contract's closed forms; a ledger line is the JCS form of a stored row | ADR-0012 D-1, #436 |
| Order | the record order is ascending `event_id`; `at` is the occurrence time and is compared with no clock and no other row | ADR-0012 D-2, #436 |
| Values | host values are recorded as sent; nothing is stripped, redacted or refused for what it is | ADR-0012 D-1, ADR-0010 D-8 (amended) |
| Retries | a keyed retry is decided from the ledger (equal, a prefix completed once, otherwise `422`); an unkeyed retry appends again; the acknowledgement is `{eventIds}` | FR-037, ADR-0010 D-4 (amended) |
| Log | a torn tail is refused by every write and quarantined only by the explicit repair; LF-only writes | C-006, [#222](https://github.com/open-kitty/spec-kitty-events/issues/222), #436 |
| Request | a stale `from_lane` or `from_step` is `TRANSITION_REJECTED`, for every row, without a force or actor exemption | decision 17; #380, #402 |
| Request | no lane machine, guard, claim rule or dependency gate runs, and no task file is read: a well-formed `wpId` is the work package's identity | #380, Operator rulings "Ledger checks only" and "Drop it" (25 December 2026) |
| Location | each ledger is kept in the service's own storage at `<storage>/<mission_id>/`; no `meta.json`, `kitty-specs/` scan or git is consulted | #404, #418, ADR-0010 |
| Ids | the service mints every `event_id`; a retry is recognised by its `Idempotency-Key`, stored in the rows | #418, Operator rulings of 25 December 2026 |
| Lock | the ledger's own `<ledger>.lock`, not core's `feature_status_lock`: a direct append by another process is not excluded | #404, "Events lock by the ledger" |

## Lifecycle

- **Shutdown.** `POST /api/v1/shutdown` answers `202` at once. The health check then reads
  `draining` and new writes get `SERVICE_DRAINING`. A write or repair still waiting for the turn or
  the ledger lock stops waiting and answers `503 SERVICE_DRAINING`, writing nothing; one already
  holding the lock finishes (D10, #231 4.7). The service waits up to 5 s for the requests
  it holds, a request whose body is still arriving included, and the application's own shutdown
  phase is capped at 2 s, so the process is gone well inside the launcher's 10 s. Then it removes `endpoint.json`, but only while the file still names this instance,
  and exits 0.
- **Idle exit.** After `--idle-timeout` seconds without a request, the service drains and exits
  the same way.
- **Signal exit.** On `SIGTERM`, the launcher's fallback after 10 s, the service still removes its
  own endpoint file.

## How Core starts it

Core's launcher resolves a pinned asset of a release (a native build for the host, or the jar on Java 25), starts
it with the command line above, waits until it is ready and stops it, as
[`LAUNCHER.md`](../../contracts/service-launch/LAUNCHER.md) states. How Core pins and resolves the binary is Core's
and is not verified from this repository. The release carries `linux-x64`, `linux-arm64`, `windows-x64` and the
jar; there is no macOS native build ([ADR 0009](../../docs/adr/0009-macos-runs-the-service-jars.md)), so a Mac runs
the jar.

## Build and test

| Command | What it runs |
|---|---|
| `./gradlew :command-cli:check` | the JVM tests, the `@Tag("native")` twin run, the launcher-contract process tests against the boot jar, and the JaCoCo gates |
| `./gradlew :service-launcher:check` | the shared launcher's unit tests (options, state directory, binding, lock, endpoint file, lifecycle, exit codes), its boundary rules and its JaCoCo gates |
| `./gradlew :command-cli:nativeCompile :command-cli:nativeTest` | the native image and the tagged tests in it, the shared launcher's tagged tests included (GraalVM 25 as `JAVA_HOME`) |
| `./gradlew :command-cli:nativeSmoke -PnativeBinary=<path>` | the launcher contract against a built binary: readiness, the owner-only state directory and endpoint file, a held lock (exit 0), another root (exit 3), a locked write, the shutdown |
| `./gradlew :command-cli:benchmarkTest` | NFR-001: 50 acknowledged units against a Mission log holding exactly 10,000 rows |

Add `-PreleaseVersion=<ver>` to set the version the handshake reports. The `service.yml` legs
`native-command-cli (<target>)` build and smoke the binary on all three native targets.

### The benchmark

`benchmarkTest` (`WriteBenchmarkTest`) posts 50 real claim units against a 10,000-row log and
writes `build/benchmark/write-latency.json` (under `service/command-cli/`) with `logRows`,
`acknowledgedUnits`, `p50Ms` and `p95Ms`; it fails when p95 exceeds the 1 s gate. The latest
run measured p50 about 83 ms and p95 about 97 ms.

### Native access

The status-log lock is `flock(2)` through the Foreign Function and Memory API, so every JVM that
loads the module needs native access. The boot jar's manifest carries
`Enable-Native-Access: ALL-UNNAMED`, the test JVMs pass
`--enable-native-access=ALL-UNNAMED`, and the native image is built with the same
`--enable-native-access=ALL-UNNAMED` build arg. GraalVM 25 enables `ForeignAPISupport` by
default, so no experimental flag is needed.
