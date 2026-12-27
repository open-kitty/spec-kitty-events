# command-cli: the write service

`command-cli` is the events domain's write service, the canonical event writer of core
ADR 2026-10-22-1 (D-1). One resident process serves one repository root and keeps the status
ledgers in its own storage directory ([ADR-0010](../../docs/adr/0010-events-services-keep-ledgers-in-their-own-storage.md),
[#418](https://github.com/open-kitty/spec-kitty-events/issues/418)). Core's launcher starts
it, checks that it is ready, talks to it over loopback HTTP and stops it. It ships as a GraalVM
native binary for linux-x64, linux-arm64 and windows-x64 and as a jar for Java 25 (the way a
Mac runs it, [ADR 0009](../../docs/adr/0009-macos-runs-the-service-jars.md)), on the
`service-v*` release line ([ADR 0003](../../docs/adr/0003-gradle-build-and-service-release-line.md)).

**State of this release.** The write core is built and served (#160, #161):

- the durable status writer: one `O_APPEND` write of encoded JSON lines plus `fsync`, under the
  ledger's own lock (`<ledger>.lock`), with rollback and a torn-tail refusal;
- the ledger checks, in `domain.authority`: the form of every row, the `at` gate and record
  continuity of every transition row, against the state the record holds as the package's reader
  folds the log (#380, Operator ruling "Ledger checks only", 25 December 2026);
- the protocol edge and its typed body checks (`adapter.in.http.operations`), the write service
  (`application.write.WriteService`) and the durability acknowledgements.

**Ledgers addressed by `mission_id` (#418).** The service is started on a root (`--root`) and keeps
each Mission's status log at `<storage>/<mission_id>/status.events.jsonl`, in the storage directory
it was started with (`--storage-dir`, by default `<root>/kitty-events`). A request names its Mission in
the path and nothing else: no location travels, so there is nothing to verify, and the request
context is the actor only. Every row must carry the path's `mission_id`. The first write of a Mission
creates its ledger. The service mints every row's `event_id` and answers it; a client retries a write
safely by sending an `Idempotency-Key`, which the service stores in the rows it appends. It runs no
git, reads no `meta.json` and scans no `kitty-specs/`; the user's ordinary commits carry the storage
folder, which holds a `.gitignore` for the lock and quarantine files, and neither Core nor the service
commits it (`LAUNCHER.md`). A storage directory that is a symbolic link exits 1. The handshake, the health check, the request guard, the bearer token, the protocol
version and the size cap, shutdown, idle exit and signal exit are unchanged.

The service is a ledger: it records, and does not adjudicate (wayfinder ADR-0008 §3). Which state
may follow which, who may move a work package, and its dependencies and evidence are Core's to
decide; the service runs no lane state machine, guard, claim rule or dependency gate, and reads no
task file: a well-formed `wpId` is the work package's identity (Operator ruling, 25 December 2026),
and the Mission's ledger is the one its storage keeps for the path's `mission_id` (#418). The write fold in `domain.authority.WriteFold` computes
only what record continuity needs (the state held per work package and its last row), and it is
separate from the read service's `StatusReducer` (spec constraint C-010).

## How to run

```bash
java -jar build/libs/command-cli.jar serve --root <absolute directory> --state-dir <absolute path> [--storage-dir <absolute path>] [--idle-timeout <seconds>]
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
- `--storage-dir` is optional, absolute. It is where the ledgers are kept; without it,
  `<root>/kitty-events`, a visible folder of the repository that Core can commit like any other file
  (Operator ruling of 25 December 2026, "Repository folder for now"). It is created on the first start
  that holds the service lock.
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
   `token`, `instance_id`, `pid`, `protocol_versions` `[1]` and `started_at`. This matches what
   core's reader accepts (core `src/specify_cli/status/write_service_protocol.py`,
   `read_endpoint_file`). Since #434 it also carries `contract` (`mission-write` and the contract's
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
| `GET /api/v1/handshake` | `protocolVersions` `[1]`, `serviceVersion`, `instanceId`, `repositoryId` (sha256 of the forward-slash real path of the root, #404) |
| `GET /api/v1/health` | `status` `ready` or `draining`, `instanceId` |
| `POST /api/v1/shutdown` | `202`, then drain and exit 0 |
| `POST /api/v1/missions/{missionId}/work-package-transitions` | `201` `DurabilityAck` after one synced append, or a refusal |
| `POST /api/v1/missions/{missionId}/work-package-transitions/batch` | `201` `BatchDurabilityAck` after one synced append (1 to 64 units; a bad unit is named as `#/units/<i>`), or a refusal |
| `POST /api/v1/missions/{missionId}/inner-state-annotations` | `201` `DurabilityAck` after one synced append, or a refusal |
| `POST /api/v1/missions/{missionId}/operational-facts` | `201` `DurabilityAck` after one synced append of one operational fact, checked for structure only (#380), or a refusal |
| `POST /api/v1/missions/{missionId}/mission-rows` | `201` `DurabilityAck` after one synced append of 1 to 64 Mission-level rows to the Mission's own ledger (#402; a bad row is named as `#/rows/<i>`), or a refusal |
| `POST /api/v1/missions/{missionId}/status-log-repairs` | `200` `StatusLogRepairAck` (`action` `none`, `completed` or `quarantined`), or a refusal; explicit and operator-invoked, never part of a write (#222); `ledger: mission` repairs the Mission's own ledger (#402) |

The service reads and writes Events 13 logs only (Operator ruling of 25 December 2026: "Require
definition, we will not support 12.x versions anymore"). Every transition row gets the same ledger
checks and nothing else (#380):

- **Form.** The row carries a non-null `definition` (package `13.0.0`); a row without one is an
  Events 12 row, `400 REQUEST_MALFORMED`. Its state names are open, kept as written, and its
  `from_lane` is `null` when no state is held.
- **An Events 12 log is refused whole.** A Mission whose log holds any transition row without a
  `definition` answers `409 EVENTS_12_LOG` to every write and to the status-log repair,
  and nothing is written; the detail says to use `service-v0.1.0-rc.5`, the last release of the
  write service that served Events 12.
- **The `at` gate.** An RFC 3339 UTC date-time with an upper-case `T` and `+00:00`, range-checked,
  no more than five minutes ahead of the service's clock (`REQUEST_MALFORMED` otherwise), because
  the record orders a work package's rows by `at` as text. A row already in the log is read as
  before; the service has no route that removes one.
- **Record continuity.** The row's `from_lane` names the state the record holds for the work package,
  exactly as written, as the package's reader folds the log (rows sharing an `event_id` keep the
  canonical minimum; the rest apply in `(at, event_id)` order when their `from_lane` names the state
  held), and the row comes after the work package's last transition row in that order. Otherwise it
  is `TRANSITION_REJECTED` with `stale_from_lane`. Neither `force` nor any actor is exempt. `force` and
  `reason` are recorded as written: no row is refused because of them, so a forced row with a null or
  blank `reason` is recorded (Operator ruling of 25 December 2026; Core's write policy owns that rule).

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
the token, a host path, a header or row content. A `TRANSITION_REJECTED` refusal also carries `type`,
the `urn:spec-kitty:write-refusal:<reason>` of `RefusalReason` (`stale_from_lane`);
every other refusal omits it.

## The write path

Four operations append to the status log `<storage>/<missionId>/status.events.jsonl` (a fifth, the
Mission-level route, appends to the Mission's own ledger beside it; see below):

| Operation | Body | What it writes |
|---|---|---|
| one unit | `TransitionUnit` | the first row is the transition, later rows are its annotations |
| a batch | `TransitionBatch`, 1 to 64 units | the same, for several work packages, in one write |
| a standalone annotation | `AnnotationRequest` | one `kind: annotation` row |
| an operational fact | `OperationalFactRequest` | one `kind: operational_fact` row |

### Mission-level rows (#402)

`POST /missions/{missionId}/mission-rows` (`MissionRowsRequest`: `rows`, `context`, optional
`expectedPreviousEventId`) appends the Mission's own rows to `<storage>/<missionId>/mission.events.jsonl`,
under its own lock `mission.events.jsonl.lock`; it never writes the status ledger (it reads it only for a row of
another Mission, which answers `404 MISSION_NOT_FOUND`, check 2), and the work-package routes refuse a
Mission-level row. Each row is a `MissionRow` of the contract (#436, FR-004): one of 33 closed variants told
apart by `event_type`, each the envelope `event_type`, `mission_id`, `at`, `definition` and its typed
`payload`. The body is validated against the contract's `MissionRowsRequest` (`WriteSchemas`, as for the
other routes; no schema is read from the Python package), every row must name the path's Mission in
`mission_id`, and its `at` must be a date the calendar has (never compared with the service clock). A row is
stored as a `StoredMissionRow`, `{event_id, idempotency_key?, row}`, one JCS line. The authority then holds the
Mission as a subject (`MissionContinuity`, beside `RecordContinuity`, over `MissionLedgerLine` and
`MissionPosition` of `domain-model`): the last `NextStepIssued` (at its `step_id`) or `MissionRunCompleted`
(ended from its `from_step`) in `event_id` order is the recorded position, and a new move must name it as its
`from_step` (a `NextStepIssued`'s null only when none is held; a `MissionRunCompleted` always names a step);
otherwise `409 TRANSITION_REJECTED` with reason `stale_from_step` and a fixed detail that names no step (the
client re-reads `missionPosition`). Every other row moves nothing and has no continuity, `StepTransitionRefused`
(a step transition refused because no guard set passes, #393) included, though it names a `from_step`. The ledger is read by the rule the read service applies to it
(`MissionLedgerLine`): a complete line that is no stored Mission-level row of the Mission answers
`409 LEDGER_UNPARSEABLE` and nothing is appended. A named `expectedPreviousEventId` that is not the ledger's
greatest `event_id` is `409` `stale_previous_event`. Ids, the `Idempotency-Key` (a keyed retry decided from the
ledger: equal, a prefix completed once, otherwise `422`), the lock and the single synced append are
`LedgerAppend`'s and the write path's, as for the other routes. No step graph, terminal set or legal move is
known.

A unit has exactly the members `wpId`, `rows` and `context`. The body checks in
`adapter.in.http.operations.WriteBodies` are written against the contract's schemas and add the
cross-field and row rules: the members are exactly the schema's, a unit's `wpId` must match every
row's `wp_id`, a transition row carries only persisted lane spellings and no `kind`, an
annotation row carries `kind: annotation`, a `delta` with a non-empty value, and a number is
finite. Every row carries the path's `mission_id` and no `event_id` or `idempotency_key` (the service
mints the one and stores the other). The context is exactly `actor`. A batch is one append to one
ledger: every unit's rows name the path's Mission.

### The checks, in order (FR-026)

The first failure answers, and nothing before the lock is written. `WriteService.write` runs
them in this order:

1. **Edge and shape** (outside `WriteService`): the Host/Origin guard, the bearer token, a
   canonical target, the protocol header, the 1 MiB cap, draining, then the body's schema and
   row rules. A failure is one of `403 REQUEST_REFUSED`, `401 WRITE_TOKEN_INVALID`,
   `400 PROTOCOL_VERSION_UNSUPPORTED`, `413 REQUEST_TOO_LARGE`, `503 SERVICE_DRAINING` or
   `400 REQUEST_MALFORMED`. The log codec's row check (`EventLogRowCodec.refusal`) also runs
   first inside the service and answers `400 REQUEST_MALFORMED`.
2. **The Mission.** The path's `missionId` is an upper-case ULID, and every row names it
   (`400 REQUEST_MALFORMED` otherwise, #418). When the storage holds no ledger for it, the write is
   judged against the empty record first; a refusal there creates nothing (no folder, no lock file).
   Before that, and before the turn, the Mission's other ledger (`OtherLedger`: the Mission's own
   ledger for a work-package write, the status ledger for a `mission-rows` write) is read without its
   lock; a complete row of it naming another Mission answers `404 MISSION_NOT_FOUND`, as the read
   service answers 404 for the Mission on every route (Operator ruling of 26 December 2026, "Write
   routes too"). An absent other ledger, or one that cannot be read, has nothing to contradict.
3. *(retired: the surface, Mission lookup and location checks of ADR-0007, `meta.json` and #404's
   `missionDirectory`)*
4. *(retired)*
5. *(retired with client-sent ids, #418: an `event_id` twice in a request)*
6. **The turn, then the ledger lock.** One fair in-process turn per service instance, then the
   ledger's own lock, both bounded by the same deadline.
7. **Read the log.** A row of the log whose `mission_id` is not the request's Mission answers
   `404 MISSION_NOT_FOUND` (the ledger is another Mission's; an empty or absent log has nothing to
   contradict, and a first write creates it). A log that holds a transition row without a `definition` (an Events 12 log)
   answers `409 EVENTS_12_LOG`. A complete line the fold cannot read (not JSON, no object, a row
   the status reader refuses) answers `409 LEDGER_UNPARSEABLE` (#431), as the Mission route answers
   its own ledger: the line is corrected by hand. A torn tail (an unterminated last line, not yet
   written) and a read fault answer `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`.
8. **Ids and the key** (`application.write.LedgerAppend`, #418). With an `Idempotency-Key` the
   ledger holds, the request is a replay when its rows, given those rows' ids and the key, encode to
   exactly the rows stored under the key (`201`, nothing appended), and `422
   IDEMPOTENCY_KEY_REUSED` otherwise. Else the service mints each row's `event_id`, greater than
   every id of the ledger, and stores the key, when one was sent, as each row's `idempotency_key`.
9. **The ledger checks over the new units, in order** (`domain.authority.BatchJudge`): the row's
    `at`, then the log folded with the unit appended (a row the fold cannot read is `400
    REQUEST_MALFORMED`), then record continuity (`stale_from_lane`). A later unit sees the earlier units of the same request as
    if they had landed.
10. **Read-back** (`application.write.AppendVerifier`). Before anything is appended, the encoded
    bytes of every new row are decoded with the log reader's codec, each to exactly one row, and
    the log followed by those rows is folded with the fold the next write uses. A row that fails
    either is `400 REQUEST_MALFORMED`, with `instance: #/units/<i>` for a batch unit, and nothing
    is written. The read-back refuses JSON nesting beyond 256, an integer beyond 4300 digits, an
    actor object the fold cannot decode, and a unit the fold rejects.
11. **One append and one sync** of every new unit, then `201`. The append is the last step.

### Durability

`StatusLogAppender` and its `LockedStatusLogSession` (in `service/event-log`, package
`adapter.out.statuslog`) do the write:

- The lock is the ledger's own, `<storage>/<missionId>/status.events.jsonl.lock` (`LedgerLockPath`):
  keyed by the ledger file, so every service writing the same storage takes the same lock (several
  services started on one root with different state directories included). It is a sibling file, never the ledger: a first write takes it
  before the ledger exists, and on Windows a byte-range lock is mandatory, so a lock on the ledger
  would block its readers. It is created on first use and never removed. **It is not Core's
  `feature_status_lock`** (`<gcd>/spec-kitty-locks/<basename>.status.lock`, which this service took
  until #404). Under the Operator's "services only" ruling Core writes status rows through the
  service and its client and knows no ledger path; nothing enforces that order, so a process that
  appends to a ledger file directly is not excluded.
- Under the lock the whole log is read and its tail checked. A last byte that is not LF is a
  torn tail: every write refuses it (`500`), and no write repairs it. The explicit repair
  operation does, under the same lock; see [The status-log repair](#the-status-log-repair)
  ([#222](https://github.com/open-kitty/spec-kitty-events/issues/222)).
- All new rows — one unit or a whole batch — go out in one `O_APPEND` write of complete JSON
  lines, then `force()`. When the log did not exist, its parent directory is synced too.
- If the write or the sync fails (a short write included), the log is truncated back to the size it
  had before the write and forced, then the answer is `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`.
  If the log's size is not the one read under the lock, nothing is written and the answer is `500`
  as well. One session permits one append.
- Writes are LF-only on every OS; a CR before the LF is tolerated on read. A log holding a raw U+0085,
  U+2028, U+2029, VT, FF, FS, GS or RS is unreadable (`409 LEDGER_UNPARSEABLE`, #431), because core's row splitter
  would break on it. JSON nesting is capped at 256 and integers at 4300 digits; floats are
  unbounded, as in Python. The request parser takes the same limits, set on its own token factory
  (not a JVM-wide default), so the edge and the log reader agree. The read-back check (step 10)
  decides whether an encoded row can be read back before anything is appended.

### The status-log repair

`POST /api/v1/missions/{missionId}/status-log-repairs` is the only operation that changes a torn
status log. It is never part of a write:

- It finds the Mission's ledger in the storage as a write does; a Mission the storage holds no
  ledger of is `404 MISSION_NOT_FOUND`, and nothing is created. It takes the same in-process turn
  and the same ledger lock under the same 10 s budget. A Mission with a row of another Mission in
  either of its ledgers, the one repaired or the other, is not repaired (`404 MISSION_NOT_FOUND`;
  Operator ruling of 26 December 2026, "Write routes too").
- An Events 12 log (one that holds a transition row without a `definition`) is not repaired: the
  answer is `409 EVENTS_12_LOG` and no byte changes.
- It answers one of three actions. An empty or LF-terminated log is `none`, and nothing is
  touched. A tail that is exactly one status row, with an `event_id` no earlier row has, which folds after the log's prefix, is
  `completed`: one LF is appended. Any other tail is `quarantined`: the fragment is moved to
  `status.events.jsonl.torn` beside the log, and the log is cut back to its last LF.
- The quarantine copy is written and synced before the log is truncated. The truncate is the only
  step that removes bytes from the log.
- `readableAfterRepair` says whether the log, as it now stands, decodes and folds as the next write
  would. A repair that leaves it `false` is still answered `200`.
- **The Mission's own ledger (#402).** With `"ledger": "mission"` in the request (the default is
  `"status"`) the repair acts on `mission.events.jsonl` under its own lock instead, the same way: a
  tail that is exactly one Mission-level row of the Mission, with a new `event_id`, which the ledger
  reads with (`MissionContinuity.held`, the `MissionLedgerLine` rule) is `completed`; any other tail
  is quarantined to `mission.events.jsonl.torn`. A torn tail of that ledger refuses every
  Mission-level write (`500`) until it is repaired. A complete line that is no row of the Mission
  (`409 LEDGER_UNPARSEABLE` on a write) is not a torn tail: the repair answers `none` with
  `readableAfterRepair: false`, and the line is corrected by hand. The acknowledgement's `ledger`
  echoes the ledger the repair acted on (`status` when the request named none).

### Ids and idempotency (#418)

- **The service mints every `event_id`.** A request row carries none (`400 REQUEST_MALFORMED`
  otherwise). Under the ledger lock each new row gets a ULID greater, as text, than every
  ULID-shaped id the ledger holds and than the ids minted before it in the write: the clock's
  millisecond and 80 random bits, or the last id plus one when that would not be greater (the same
  millisecond, a clock that went back, or an id a client minted ahead of the clock before #418). A
  ledger's ids therefore increase in append order, so rows of equal `at` read in append order; the id's
  time part is the service's clock, not the row's `at`. The acknowledgement names the ids in row order.
- **`Idempotency-Key`** (optional header on the four write routes; 1 to 128 of
  `A-Z a-z 0-9 . _ : -`, sent once) names one write in the Mission's ledger. The service stores it as
  the `idempotency_key` of every row the write appends, so the ledger alone recognises a retry, after a
  restart and in a clone of the storage.
- A request whose key the ledger holds is a **replay** when its rows, given those rows' ids and the
  key, encode to exactly the rows stored under the key, in order: `201` with the first write's
  `eventIds`, `replayed: true`, `appendedLines: 0` (and `fsyncs: 0` for a batch). Nothing is written
  and nothing is synced. Equality is byte equality of the sanitized, sorted-key encoding, so `1` and
  `1.0` stay distinct. The key names a whole batch.
- Any other request with that key is `422 IDEMPOTENCY_KEY_REUSED`, and nothing is written.
- A request without a key is always new. Retrying it after a lost answer appends its rows again with
  new ids; a repeated transition row is then refused by record continuity, a repeated annotation or
  fact is recorded twice. Send a key.

### The 10 s budget

The in-process turn and the ledger lock share one deadline, `now + 10 s` (`ServiceWiring`
constructs `WriteService` with `Duration.ofSeconds(10)`). Waiting out the turn answers `503
SERVICE_BUSY` with `Retry-After: 1`; waiting out the ledger lock answers `409 STATUS_LOCK_HELD`. The repair operation shares this
budget, the turn and the lock. The service never waits unbounded.

### The acknowledgement

The acknowledgement is a `DurabilityAck` per unit (`eventIds`, the ids the service minted for the
unit's rows in row order; `appendedLines`; `fsynced` always true; `replayed`; `statusCommit` is
removed, #404), and a `BatchDurabilityAck` for a batch (`fsyncs` plus one `DurabilityAck` per unit,
in request order).

### The refusal codes this release answers

It answers every one of the contract's 13 codes. The ten coordination, placement and commit codes
of ADR-0007's surface are removed (#404), and so are `WRITE_LOCATION_UNVERIFIED`,
`BOOKKEEPING_DOUBLE_EVENT_ID` and `EVENT_ID_CONFLICT` (#418).

| Code | Status | When |
|---|---|---|
| `REQUEST_REFUSED` | 403 | the Host or Origin guard |
| `WRITE_TOKEN_INVALID` | 401 | the bearer token |
| `PROTOCOL_VERSION_UNSUPPORTED` | 400 | the protocol header |
| `REQUEST_TOO_LARGE` | 413 | a body over 1 MiB |
| `REQUEST_MALFORMED` | 400 | the body's shape, a row rule (a row without the path's `mission_id`, or with an `event_id` or `idempotency_key`), an `Idempotency-Key` not of its form, or a row the read-back cannot read |
| `SERVICE_DRAINING` | 503 | after `/shutdown` or the idle timeout, and for a write or repair still waiting for the turn or the lock |
| `TRANSITION_REJECTED` | 409 | the row does not continue the record (`stale_from_lane`): re-read the record and decide again; never retry the same row |
| `EVENTS_12_LOG` | 409 | the Mission's log holds a transition row without a `definition`: it was written for Events 12 |
| `LEDGER_UNPARSEABLE` | 409 | the ledger written holds a complete line it cannot be read with: in the Mission's own ledger (#402) a line that is no Mission-level row of the Mission, in the status log (#431) a line the status reader cannot read; fix the line by hand (the repair reports `readableAfterRepair: false`; a re-read or retry changes nothing: route a `409` on its code) |
| `MISSION_NOT_FOUND` | 404 | a repair of a Mission the storage holds no ledger of, or a row of another Mission in either of the Mission's ledgers, whichever one the request writes or repairs |
| `STATUS_LOCK_HELD` | 409 | the ledger lock was not free within the 10 s budget |
| `IDEMPOTENCY_KEY_REUSED` | 422 | the `Idempotency-Key` names an earlier write with other rows |
| `SERVICE_BUSY` | 503 | the in-process turn was not free; `Retry-After: 1` |
| `STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED` | 500 | a torn tail, or a write/sync that was rolled back |

## Binding notes for core's client

The client is core's `transition_port` (#6195). These rules keep it on the supported path:

- **Write status rows only through the service** (Operator ruling "services only"). Core knows no
  ledger path; the service takes the ledger's own lock, which a direct append to a ledger file does
  not take.
- **Decide legality before you write.** The service records any move that continues the record;
  the lane machine, the guards, the claim rules and dependency gating are Core's. Send no
  `operation` and no `implementationEvidencePresent`: `TransitionUnit` is closed, and either
  answers `400 REQUEST_MALFORMED` (#380).
- **Name the Mission in the path, and in every row's `mission_id`.** Send `context` as `actor` only.
  Send no `event_id`: read each row's id from the acknowledgement (an operational fact's
  `lane_event_id` is the id the service answered for that lane row). Send an `Idempotency-Key` with
  every write and reuse it only to retry that write. Commit and publish the storage folder yourself:
  the service commits nothing (#404).
- **Repair a torn status log only through the repair operation.** Send `context` as a write does. Core's CLI verb that calls it is a core follow-up (open-kitty/spec-kitty#7482).
- **Name the state you move from, and stamp `at` in `+00:00`.** Continuity is checked against the
  state the record holds, so a writer that decided on a stale read gets `409 TRANSITION_REJECTED`
  with `type` `urn:spec-kitty:write-refusal:stale_from_lane`, and nothing is written. Re-read the
  record and decide again; never retry the same row, which is refused the same way.

A `201` means the rows are durable. A lost answer is retried with the same `Idempotency-Key` and the
same rows: a replay answers `replayed: true` with the first write's ids and writes nothing.

## Deliberate divergences from core

Every one is a recorded ruling, and each is enforced in the service. The wire-visible half is
described above; this table is the compact list.

| Where | Behaviour | Ruling |
|---|---|---|
| Log | torn tail refused by every write, repaired only by the explicit repair operation; LF-only writes, a CR before the LF tolerated on read | C-006, decision 10, [#222](https://github.com/open-kitty/spec-kitty-events/issues/222) |
| Log | a raw U+0085/U+2028/U+2029/VT/FF/FS/GS/RS makes the log unreadable (`409 LEDGER_UNPARSEABLE`, #431) | R24, [core #7439](https://github.com/open-kitty/spec-kitty/issues/7439) |
| Log | JSON nesting capped at 256, integers at 4300 digits, floats unbounded | decision 16, [core #7439](https://github.com/open-kitty/spec-kitty/issues/7439) |
| Request | a row either of core's read paths (`read_events`, `materialize`) or the fold cannot read back (nesting over 256, a structured actor core's `decode_actor` refuses, the five-key `profile_source` actor no writer may emit, a subtask `uninitialized`, a `shell_pid` that is not absent, null, empty, an integer, or 1–4300 ASCII digits with an optional sign (R28), a transition core would skip as non-lane) is `REQUEST_MALFORMED`; an unexpected failure is `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`, never a Problem without a code | PR #230 squad, decision 22 |
| Request | a non-finite number, or a mixed naive/aware session pair, is `REQUEST_MALFORMED` | decision 9, [core #7440](https://github.com/open-kitty/spec-kitty/issues/7440), [#7441](https://github.com/open-kitty/spec-kitty/issues/7441) |
| Request | a stale `from_lane` is `TRANSITION_REJECTED` + `stale_from_lane`, for every transition row, without a force or actor exemption | decision 17; #380 |
| Request | a transition row without a `definition` is `REQUEST_MALFORMED`, and a log holding one is `409 EVENTS_12_LOG`: Events 12 is not supported | #380, Operator ruling of 25 December 2026 |
| Request | no lane machine, guard, claim rule or dependency gate runs; the WP task-file frontmatter is not read (R15, R18–R23, R25–R30 retired with it) | #380, Operator ruling "Ledger checks only" |
| Request | no task file is read: a write for a well-formed `wpId` with no `tasks/` file is recorded, where core's CLI answers `WP_NOT_FOUND` | #380, Operator ruling "Drop it" (25 December 2026) |
| Location | the service keeps each ledger in its own storage at `<storage>/<mission_id>/`; no `meta.json`, `kitty-specs/` scan or git is consulted, and Mission identity comes from the path and the log's rows (R16, R17 and R31 retired) | #404, #418, ADR-0010 |
| Ids | the service mints every `event_id`; a retry is recognised by its `Idempotency-Key`, stored in the rows, not by client ids | #418, Operator rulings of 25 December 2026 |
| Lock | the ledger's own `<ledger>.lock`, not core's `feature_status_lock`: a direct core append is not excluded | #404, "Events lock by the ledger" |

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

## How core binds it

This section describes the binding core's code implements (#6195; core
`docs/plans/events-domain-move/plan.md` §4 step 7), as read at core `main` `75752b6`. Every
`service-v*` release since `service-v0.1.0-rc.2` carries this write service. Core's `pins/`
holds only `read-service` there: core does not pin the write service, so no core release
launches it today.

- **Pin.** `spec-kitty service vendor` writes `pins/<service>.source.yaml` from the release's
  `SHA256SUMS`. The asset prefix is `command-cli` (core `src/kernel/service_pin.py`,
  `DEFAULT_ASSET_PREFIXES`). The release carries `linux-x64`, `linux-arm64`,
  `windows-x64` and `jvm`; core's `macos-arm64` target has no build (ADR 0009), so a Mac
  resolves to the jar.
- **Resolve.** Core resolves the binary in this order (core
  `src/specify_cli/services/resolution.py`):
  1. `SPEC_KITTY_WRITE_SERVICE_BINARY`, accepted only when its bytes are the pinned host build or
     the pinned jar;
  2. the pinned native build for the host, from the cache, an offline asset directory or a
     download, digest-checked;
  3. the jar on Java 25, only when no native build is pinned for the host, or when the native
     build is unavailable and the jar is already in the cache or the asset directory;
  4. otherwise, a refusal.

  Core re-hashes the chosen file just before it runs it. The `spec_kitty.service_binaries`
  entry-point slot that once stood second is gone (open-kitty/spec-kitty#8366, #361).
- **Launch.** Core starts the binary with
  `<argv prefix> serve --git-common-dir <abs> [--idle-timeout <s>]` (core
  `src/specify_cli/services/policies.py` `WRITE_SERVICE` and `launcher.py`), as read at `75752b6`.
  From #404 the command line is `serve --root <abs> --state-dir <abs> [--idle-timeout <s>]`, and from
  #418 it takes `[--storage-dir <abs>]` too, with the root being the repository's main working tree:
  core's launcher has to change to start this release (see LAUNCHER.md).
- **Bind.** Core calls
  `bind_event_bridge(*, emitter_factory, transition_port)` (core
  `src/runtime/next/_internal_runtime/events.py`).
  - The transition port's `record_work_package_transition(transition)` (core
    `src/runtime/next/event_bridge.py`) sends one `TransitionUnit` to
    `POST /api/v1/missions/{missionId}/work-package-transitions`.
  - It builds the unit with `transition_unit_from` (core
    `src/specify_cli/status/write_service_protocol.py`).
  - The runtime emitter half has no operation in protocol major 1.
- **Path prefix.** The contract's `/api/v1` prefix is the one core's launcher calls
  (open-kitty/spec-kitty#6910, fixed on core `main` at `3dc4ca94f7`).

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
