# command-cli: the write service

`command-cli` is the events domain's write service, the canonical event writer of core
ADR 2026-10-22-1 (D-1). One resident process serves one git common dir. Core's launcher starts
it, checks that it is ready, talks to it over loopback HTTP and stops it. It ships as a GraalVM
native binary for linux-x64, linux-arm64 and windows-x64 and as a jar for Java 25 (the way a
Mac runs it, [ADR 0009](../../docs/adr/0009-macos-runs-the-service-jars.md)), on the
`service-v*` release line ([ADR 0003](../../docs/adr/0003-gradle-build-and-service-release-line.md)).

**State of this release.** The write core is built and served (#160, #161):

- the durable status writer: one `O_APPEND` write of encoded JSON lines plus `fsync`, under the
  Mission lock core's Python writer takes, with rollback and a torn-tail refusal;
- the ledger checks, in `domain.authority`: the form of every row, the `at` gate and record
  continuity of every transition row, against the state the record holds as the package's reader
  folds the log (#380, Operator ruling "Ledger checks only", 25 December 2026);
- the protocol edge and its typed body checks (`adapter.in.http.operations`), the write service
  (`application.write.WriteService`) and the durability acknowledgements.

`checkout_append` is served. `coordination_ref_commit` is refused `422 WRITE_LOCATION_UNVERIFIED`
before any Mission lookup until migration step 4, so `statusCommit` is null in every
acknowledgement this release sends. The process contract and the protocol surface are unchanged:
the launcher contract, the handshake, the health check, the request guard, the bearer token, the
protocol version and the size cap, shutdown, idle exit and signal exit.

The service is a ledger: it records, and does not adjudicate (wayfinder ADR-0008 §3). Which state
may follow which, who may move a work package, and its dependencies and evidence are Core's to
decide; the service runs no lane state machine, guard, claim rule or dependency gate, and reads no
task file: a well-formed `wpId` is the work package's identity (Operator ruling, 25 December 2026),
and the Mission is located by its `meta.json` alone. The write fold in `domain.authority.WriteFold` computes
only what record continuity needs (the state held per work package and its last row), and it is
separate from the read service's `StatusReducer` (spec constraint C-010).

## How to run

```bash
java -jar build/libs/command-cli.jar serve --git-common-dir <absolute git common dir> [--idle-timeout <seconds>]
```

The native binary takes the same arguments. That is the whole command line
([`contracts/mission-write/LAUNCHER.md`](../../contracts/mission-write/LAUNCHER.md)):

- `--git-common-dir` is required. It must be absolute and an existing directory.
- `--idle-timeout` is a positive number of seconds. The default is 1800.
- Anything else exits 2 and publishes nothing.

Startup runs in this order:

1. **State directory.** The service prepares `<gcd>/spec-kitty-write-service/` with owner-only
   access (0700, or an owner-only ACL on Windows).
   - If the directory is a symbolic link or not a directory, the process exits 1.
2. **Single-instance lock.** It takes `service.lock` in that directory for its whole life.
   - If another instance holds the lock, it exits 0 without binding or publishing anything.
3. **Identity.** It mints an instance id (ULID) and a token (32 random bytes, base64url).
4. **Server.** It binds `127.0.0.1` on a port the OS picks. BindGuard refuses any other address.
5. **Endpoint file.** It publishes `endpoint.json`: it writes a temporary file, forces it to
   disk and renames it into place, owner-only. The fields are `schema_version` 1, `host`, `port`,
   `token`, `instance_id`, `pid`, `protocol_versions` `[1]` and `started_at`. This matches what
   core's reader accepts (core `src/specify_cli/status/write_service_protocol.py`,
   `read_endpoint_file`).

The service logs to stdout and stderr, which the launcher appends to `service.log`. No log line
carries the token, a request path or a header the caller sent. An unexpected failure on the write or
repair path writes one `WARNING` record that names the operation, the refusal code and the exception
classes only (`application.diagnostics.FailureRecord`): never a message, a host path or row content.

## The HTTP surface

Every path is under `/api/v1`, the contract's server prefix
([`contracts/mission-write/openapi.yaml`](../../contracts/mission-write/openapi.yaml)).

| Operation | Answer |
|---|---|
| `GET /api/v1/handshake` | `protocolVersions` `[1]`, `serviceVersion`, `instanceId`, `repositoryId` (sha256 of the forward-slash real path of the git common dir) |
| `GET /api/v1/health` | `status` `ready` or `draining`, `instanceId` |
| `POST /api/v1/shutdown` | `202`, then drain and exit 0 |
| `POST /api/v1/missions/{missionId}/work-package-transitions` | `201` `DurabilityAck` after one synced append, or a refusal |
| `POST /api/v1/missions/{missionId}/work-package-transitions/batch` | `201` `BatchDurabilityAck` after one synced append (1 to 64 units; a bad unit is named as `#/units/<i>`), or a refusal |
| `POST /api/v1/missions/{missionId}/inner-state-annotations` | `201` `DurabilityAck` after one synced append, or a refusal |
| `POST /api/v1/missions/{missionId}/operational-facts` | `201` `DurabilityAck` after one synced append of one operational fact, checked for structure only (#380), or a refusal |
| `POST /api/v1/missions/{missionId}/status-log-repairs` | `200` `StatusLogRepairAck` (`action` `none`, `completed` or `quarantined`), or a refusal; explicit and operator-invoked, never part of a write (#222) |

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
| 4 | `Spec-Kitty-Write-Protocol: 1`, on the shutdown and the writes | `400 PROTOCOL_VERSION_UNSUPPORTED` |
| 5 | Body cap of 1 MiB, on every request body | `413 REQUEST_TOO_LARGE` |
| 6 | Draining | `503 SERVICE_DRAINING` (no `Retry-After`) |
| 7 | Body shape | `400 REQUEST_MALFORMED` |

Every refusal is the contract's `WriteRefusal`, as `application/problem+json`. It never echoes
the token, a host path, a header or row content. A `TRANSITION_REJECTED` refusal also carries `type`,
the `urn:spec-kitty:write-refusal:<reason>` of `RefusalReason` (`stale_from_lane`);
every other refusal omits it.

## The write path

Three operations reach the status log `<missionDirectory>/status.events.jsonl`:

| Operation | Body | What it writes |
|---|---|---|
| one unit | `TransitionUnit` | the first row is the transition, later rows are its annotations |
| a batch | `TransitionBatch`, 1 to 64 units | the same, for several work packages, in one write |
| a standalone annotation | `AnnotationRequest` | one `kind: annotation` row |

A unit has exactly the members `wpId`, `rows` and `context`. The body checks in
`adapter.in.http.operations.WriteBodies` are written against the contract's schemas and add the
cross-field and row rules: the members are exactly the schema's, a unit's `wpId` must match every
row's `wp_id`, a transition row carries only persisted lane spellings and no `kind`, an
annotation row carries `kind: annotation`, a `delta` with a non-empty value, and a number is
finite. A batch's units must share `missionDirectory`, `writeSurface` and `destinationRef`,
because a batch is one write (one commit, once the coordination surface is served).

### The checks, in order (FR-026)

The first failure answers, and nothing before the lock is written. `WriteService.write` runs
them in this order:

1. **Edge and shape** (outside `WriteService`): the Host/Origin guard, the bearer token, a
   canonical target, the protocol header, the 1 MiB cap, draining, then the body's schema and
   row rules. A failure is one of `403 REQUEST_REFUSED`, `401 WRITE_TOKEN_INVALID`,
   `400 PROTOCOL_VERSION_UNSUPPORTED`, `413 REQUEST_TOO_LARGE`, `503 SERVICE_DRAINING` or
   `400 REQUEST_MALFORMED`. The log codec's row check (`EventLogRowCodec.refusal`) also runs
   first inside the service and answers `400 REQUEST_MALFORMED`.
2. **Surface.** `coordination_ref_commit` answers `422 WRITE_LOCATION_UNVERIFIED` here, before
   any Mission lookup (ADR-0007 D-4; migration step 4 serves it).
3. **Mission.** A root checkout the service cannot verify answers `422
   WRITE_LOCATION_UNVERIFIED`; no `meta.json` with this `mission_id`, or more than one, answers
   `404 MISSION_NOT_FOUND`.
4. **Location.** `422 WRITE_LOCATION_UNVERIFIED` unless `checkout` is `.`, `destinationRef` is
   null, `missionDirectory` resolves to the Mission's own directory under the verified root, and
   the Mission is not coordination-routed. A separate-git-dir or submodule repository has no
   verifiable root, so it answers here too.
5. **Duplicate ids.** An `event_id` twice in one request answers `409
   BOOKKEEPING_DOUBLE_EVENT_ID`, before the lock.
6. **The turn, then the Mission lock.** One fair in-process turn per service instance, then the
   Mission status lock, both bounded by the same deadline.
7. **Read the log.** A log that holds a transition row without a `definition` (an Events 12 log)
   answers `409 EVENTS_12_LOG`; a torn tail, a log the fold cannot reduce, and a read
   fault answer `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`.
8. **Per unit: replay, conflict or new.** Byte equality of the encoded, sanitized rows decides.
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

- The lock is `<gcd>/spec-kitty-locks/<missionDirectory basename>.status.lock` — the key
  `MissionLockPath` builds from the directory's basename, not its slug or mission id, which is
  the lock core's `feature_status_lock` takes.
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
  U+2028, U+2029, VT, FF, FS, GS or RS is unreducible (`500`), because core's row splitter
  would break on it. JSON nesting is capped at 256 and integers at 4300 digits; floats are
  unbounded, as in Python. The request parser takes the same limits, set on its own token factory
  (not a JVM-wide default), so the edge and the log reader agree. The read-back check (step 10)
  decides whether an encoded row can be read back before anything is appended.

### The status-log repair

`POST /api/v1/missions/{missionId}/status-log-repairs` is the only operation that changes a torn
status log. It is never part of a write:

- It verifies the write location the same way a write does, and takes the same in-process turn
  and the same Mission status lock under the same 10 s budget.
- An Events 12 log (one that holds a transition row without a `definition`) is not repaired: the
  answer is `409 EVENTS_12_LOG` and no byte changes.
- It answers one of three actions. A missing, empty or LF-terminated log is `none`, and nothing is
  touched or created. A tail that is exactly one status row, with an `event_id` no earlier row has, which folds after the log's prefix, is
  `completed`: one LF is appended. Any other tail is `quarantined`: the fragment is moved to
  `status.events.jsonl.torn` beside the log, and the log is cut back to its last LF.
- The quarantine copy is written and synced before the log is truncated. The truncate is the only
  step that removes bytes from the log.
- `readableAfterRepair` says whether the log, as it now stands, decodes and folds as the next write
  would. A repair that leaves it `false` is still answered `200`.
- A coordination-routed Mission answers `422 WRITE_LOCATION_UNVERIFIED` until migration step 4.

### Idempotency

- A unit whose rows are all already in the log, with the same encoded bytes, is a **replay**:
  `201` with `replayed: true` and `appendedLines: 0`. Nothing is written and nothing is synced.
- Some ids present and some absent, or any present row that differs in bytes, is `409
  EVENT_ID_CONFLICT`; a batch names the failing unit as `instance: #/units/<i>`.
- The first occurrence of an id in the log is the one compared, mirroring the reducer's
  first-wins rule. Equality is byte equality of the sanitized, sorted-key encoding, so `1` and
  `1.0` stay distinct.
- A replayed unit cannot follow a new unit in the same batch, and a fully replayed batch writes
  nothing and syncs zero times (`fsyncs: 0`).
- A retry after a lost answer is therefore safe with the same `event_id`s and the same rows.

### The 10 s budget

The in-process turn and the Mission lock share one deadline, `now + 10 s` (`ServiceWiring`
constructs `WriteService` with `Duration.ofSeconds(10)`). Waiting out the turn answers `503
SERVICE_BUSY` with `Retry-After: 1`; waiting out the Mission lock answers `409 STATUS_LOCK_HELD`. The repair operation shares this
budget, the turn and the lock. The service never waits unbounded.

### The acknowledgement

The acknowledgement is a `DurabilityAck` per unit (`eventIds`, `appendedLines`, `fsynced`
always true, `statusCommit` null, `replayed`), and a `BatchDurabilityAck` for a batch
(`fsyncs` plus one `DurabilityAck` per unit, in request order).

### The refusal codes this release answers

It answers 16 of the contract's 26 codes. The ten it does not answer are the coordination,
placement and commit codes that belong to ADR-0007's surface (served from migration step 4):
`COORDINATION_REF_MOVED`, `COORDINATION_REF_CHECKED_OUT`, `COORDINATION_LEDGER_UNREADABLE`,
`PROTECTED_BRANCH_REFUSED`, `DESTINATION_REF_NOT_FOUND`, `DESTINATION_REF_INVALID_SHAPE`,
`DESTINATION_REF_NOT_LOCAL`, `COORDINATION_BRANCH_DELETED`, `OWNED_MISSION_PATH_REFUSED` and
`BOOKKEEPING_COMMIT_FAILED`.

| Code | Status | When |
|---|---|---|
| `REQUEST_REFUSED` | 403 | the Host or Origin guard |
| `WRITE_TOKEN_INVALID` | 401 | the bearer token |
| `PROTOCOL_VERSION_UNSUPPORTED` | 400 | the protocol header |
| `REQUEST_TOO_LARGE` | 413 | a body over 1 MiB |
| `REQUEST_MALFORMED` | 400 | the body's shape, a row rule, or a row the read-back cannot read |
| `SERVICE_DRAINING` | 503 | after `/shutdown` or the idle timeout, and for a write or repair still waiting for the turn or the lock |
| `TRANSITION_REJECTED` | 409 | the row does not continue the record (`stale_from_lane`) |
| `EVENTS_12_LOG` | 409 | the Mission's log holds a transition row without a `definition`: it was written for Events 12 |
| `MISSION_NOT_FOUND` | 404 | no `kitty-specs/*/meta.json` with this `mission_id` |
| `STATUS_LOCK_HELD` | 409 | the Mission lock was not free within the 10 s budget |
| `BOOKKEEPING_DOUBLE_EVENT_ID` | 409 | an `event_id` twice in the request |
| `EVENT_ID_CONFLICT` | 409 | the log holds a different row for one of the ids |
| `WRITE_LOCATION_UNVERIFIED` | 422 | the surface or location, or an unverifiable root |
| `SERVICE_BUSY` | 503 | the in-process turn was not free; `Retry-After: 1` |
| `STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED` | 500 | a torn tail, an unreducible log, or a write/sync that was rolled back |

## Binding notes for core's client

The client is core's `transition_port` (#6195). These rules keep it on the supported path:

- **Do not call the service while holding the Mission's status lock.** The service takes the
  same lock, so every write would wait out the budget and answer `STATUS_LOCK_HELD`.
- **Decide legality before you write.** The service records any move that continues the record;
  the lane machine, the guards, the claim rules and dependency gating are Core's. Send no
  `operation` and no `implementationEvidencePresent`: `TransitionUnit` is closed, and either
  answers `400 REQUEST_MALFORMED` (#380).
- **Send `checkout_append` with `checkout: "."`, `destinationRef: null` and `missionDirectory`
  the Mission's directory relative to the root.** `coordination_ref_commit` is refused until
  migration step 4, and `statusCommit` stays null.
- **Repair a torn status log only through the repair operation.** Send `context` as a write does:
  `checkout` `.`, `writeSurface` `checkout_append`, `destinationRef` null and `missionDirectory` the
  Mission's directory. Core's CLI verb that calls it is a core follow-up (spec-kitty/spec-kitty#7482).
- **Name the state you move from, and stamp `at` in `+00:00`.** Continuity is checked against the
  state the record holds, so a writer that decided on a stale read gets `stale_from_lane` and
  nothing is written.

A `201` means the rows are durable. A lost answer is retried with the same `event_id`s and the
same rows: a replay answers `replayed: true` and writes nothing.

## Deliberate divergences from core

Every one is a recorded ruling, and each is enforced in the service. The wire-visible half is
described above; this table is the compact list.

| Where | Behaviour | Ruling |
|---|---|---|
| Log | torn tail refused by every write, repaired only by the explicit repair operation; LF-only writes, a CR before the LF tolerated on read | C-006, decision 10, [#222](https://github.com/open-kitty/spec-kitty-events/issues/222) |
| Log | a raw U+0085/U+2028/U+2029/VT/FF/FS/GS/RS makes the log unreducible (`500`) | R24, [core #7439](https://github.com/open-kitty/spec-kitty/issues/7439) |
| Log | JSON nesting capped at 256, integers at 4300 digits, floats unbounded | decision 16, [core #7439](https://github.com/open-kitty/spec-kitty/issues/7439) |
| Request | a row either of core's read paths (`read_events`, `materialize`) or the fold cannot read back (nesting over 256, a structured actor core's `decode_actor` refuses, the five-key `profile_source` actor no writer may emit, a subtask `uninitialized`, a `shell_pid` that is not absent, null, empty, an integer, or 1–4300 ASCII digits with an optional sign (R28), a transition core would skip as non-lane) is `REQUEST_MALFORMED`; an unexpected failure is `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`, never a Problem without a code | PR #230 squad, decision 22 |
| Request | a non-finite number, or a mixed naive/aware session pair, is `REQUEST_MALFORMED` | decision 9, [core #7440](https://github.com/open-kitty/spec-kitty/issues/7440), [#7441](https://github.com/open-kitty/spec-kitty/issues/7441) |
| Request | a stale `from_lane` is `TRANSITION_REJECTED` + `stale_from_lane`, for every transition row, without a force or actor exemption | decision 17; #380 |
| Request | a transition row without a `definition` is `REQUEST_MALFORMED`, and a log holding one is `409 EVENTS_12_LOG`: Events 12 is not supported | #380, Operator ruling of 25 December 2026 |
| Request | no lane machine, guard, claim rule or dependency gate runs; the WP task-file frontmatter is not read (R15, R18–R23, R25–R30 retired with it) | #380, Operator ruling "Ledger checks only" |
| Request | no task file is read: a write for a well-formed `wpId` with no `tasks/` file is recorded, where core's CLI answers `WP_NOT_FOUND` | #380, Operator ruling "Drop it" (25 December 2026) |
| Location | a coordination-routed Mission answers `422` | R16 |
| Location | `--separate-git-dir` and submodule repositories answer `422` | R17 |
| Location | the root checkout is verified by asking git once at startup; any git failure is `422` | R31 |

The own `meta.json` BOM behaviour is core's (a BOM means the Mission is not found), tracked as
[core #7445](https://github.com/open-kitty/spec-kitty/issues/7445).

## Lifecycle

- **Shutdown.** `POST /api/v1/shutdown` answers `202` at once. The health check then reads
  `draining` and new writes get `SERVICE_DRAINING`. A write or repair still waiting for the turn or
  the Mission lock stops waiting and answers `503 SERVICE_DRAINING`, writing nothing; one already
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
  `src/specify_cli/services/policies.py` `WRITE_SERVICE` and `launcher.py`).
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
  (spec-kitty/spec-kitty#6910, fixed on core `main` at `3dc4ca94f7`).

## Build and test

| Command | What it runs |
|---|---|
| `./gradlew :command-cli:check` | the JVM tests, the `@Tag("native")` twin run, the launcher-contract process tests against the boot jar, and the JaCoCo gates |
| `./gradlew :command-cli:nativeCompile :command-cli:nativeTest` | the native image and the tagged tests in it (GraalVM 25 as `JAVA_HOME`) |
| `./gradlew :command-cli:nativeSmoke -PnativeBinary=<path>` | the launcher contract against a built binary |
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
