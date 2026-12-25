# Mission status API

> The write service, `command-cli`, is a sibling module: [`command-cli/README.md`](./command-cli/README.md).

A read-only, loopback-only service that reads the Missions of one project directory and serves what their status logs record over HTTP: a page of Mission overviews (identity, the latest recorded state of each work package with its definition, a count of those states and the log's cursor), the Mission-level rows of one Mission, the history of one work package and a complete stream of the recorded rows. It serves `GET /api/v1/missions`, `GET /api/v1/missions/{missionId}/history`, `GET /api/v1/missions/{missionId}/work-packages/{wpId}/history`, `GET /api/v1/events` (a server-sent change stream) and `GET /api/v1/openapi.yaml`, behind a Host and Origin guard that answers only to `127.0.0.1` and `localhost` on its own port. Every other path of the contract answers 404 by design (`OutOfScopeRoutesTest`). It reads a Mission's event log and the few files needed to find it. It never writes to the project, takes no lock, starts no process and reads no git state. It derives nothing a lifecycle executor decides: no progress, lifecycle status, next action, readiness, lane legality or phases ("Records + factual views", Operator ruling of 25 December 2026; Events records, Core executes). It reads Events 13 logs only: a log holding a lane row without a `definition` was written for Events 12 and is refused with `EVENTS_12_LOG` (Operator ruling of 25 December 2026). It is a detached service: no spec-kitty command starts it, and it is not part of the Python package. CI replays a golden request set against the native binary of three targets and compares the response digests, and holds the performance budgets of NFR-001, NFR-002 and NFR-004 (see Tests and Recorded divergences).

## How to run

Start the built jar with `java -jar build/libs/mission-status-api.jar --mission-status.project-root=<project root> --mission-status.port=8787`. The native binary takes the same two properties. The configuration keys are:

- `mission-status.project-root` (required, no default): the project directory to read. The service refuses to start without it, or when it is not a directory.
- `mission-status.port` (default 8787; 0 asks the operating system for a free port).
- `mission-status.stream.queue-capacity` (default 1024): the capacity of each stream subscriber's queue.
- `mission-status.stream.heartbeat-interval` (default `PT30S`, an ISO-8601 duration): the interval of the idle-stream heartbeat comment.
- `mission-status.stream.max-connections` (default 128): the most event streams open at once. Over the bound a request is answered `503` with the Problem code `stream_capacity_reached`, before anything is subscribed, and it takes no place. The default is NFR-004's 100 connections plus headroom; each stream costs a virtual thread and a queue, and an unscoped stream also costs a full listing of the Missions on connect. A place is freed when the stream ends, which for a client that vanished is at the next heartbeat write.

The service binds `127.0.0.1` only (`server.address`, packaged as `127.0.0.1`). BindGuard refuses any other value, `localhost` included. A configured address that is not loopback (`0.0.0.0`, `::`, a LAN address, a hostname) makes it exit non-zero with a message naming the address, and a port already in use does the same; it never falls back to another port or interface. The `spring.aot.processing` switch (set by the build while it runs the application for ahead-of-time processing) skips only the "unset" case of that check; a non-blank address that is not loopback is refused under the switch too.

The configuration is pinned to the packaged `application.properties` (`ConfigPin`). Spring Boot would also read `./config/application.properties` and `./application.properties` from the working directory, and `SPRING_CONFIG_LOCATION`, `SPRING_CONFIG_ADDITIONAL_LOCATION` and `spring.config.import` could name more files; a service started from inside an untrusted project would then let that project reconfigure it (serve any file through the static-resource handler, write a log file anywhere). None of those is read: the pin fixes where configuration FILES are read from, so a file planted in the working directory cannot take effect. The command line and the environment (`SPRING_APPLICATION_JSON` included, which can still set `logging.file.name`) are the operator's own and still apply, as do `--mission-status.*` and `--server.*` keys; static serving stays off regardless. `spring.web.resources.add-mappings` is `false`: there is no static-resource handler, and Spring's and Tomcat's loggers that would echo a request path or Host into the log are raised so that no caller-controlled text reaches the log.

Reads are capped. `meta.json` is read up to 1 MiB: an oversize one is row L7. The event log is read up to 64 MiB (the largest of this repository's 594 is under 1 MiB): a larger one is row L2, `ledger_unreadable`, never an out-of-memory failure. There is no read of the project that is not capped.

Every request is checked before anything is read:

- The `Host` header must be exactly `127.0.0.1:<port>` or `localhost:<port>`, with the service's own port. `[::1]` is not accepted: the service never listens on IPv6, so a client that resolves `localhost` to `::1` first is refused the connection and falls back to `127.0.0.1`. A `Forwarded` or `X-Forwarded-Host` header is refused.
- An `Origin` header is optional. When present it must be `http://` plus one of the two accepted host forms; `null`, another scheme or another port is refused. There is no setting that widens the accepted set.
- `Sec-Fetch-Site: cross-site` is refused: a browser sends no `Origin` on a cross-site GET, and could otherwise fill the stream places. `same-origin`, `same-site`, `none` and an absent header (a non-browser client) pass.
- A refusal is `403` with the Problem code `request_refused`, no `detail` and no echo of the request. An error the container itself routes to its error page (a method it refuses, such as `TRACE`, under an accepted Host) is answered with the shared Problem as well: the status and its reason phrase, with no `path` and no timestamp. A few malformed Host values are answered `400` by the web container itself before the check runs: a Host with a character outside host syntax (such as `@`), a duplicate `Host` header, an HTTP/1.1 request without `Host`, and an HTTP/1.1 absolute-form target that names a foreign authority. The check covers every path, unknown paths and error paths included.

## Routes and scope

The service answers exactly these routes and no others:

- `GET /api/v1/missions` (`listMissions`): a page of Mission overviews. Each serves the Mission's identity from `meta.json` (`missionId`, `mid8`, `slug`, `friendlyName`, `displayNumber`, `missionType`, `targetBranch`, `createdAt`), `ledger` (`read`, `unreadable` or `events_12`), `workPackages` (per work package its latest recorded `state` and `definition`, with the `lastEventId` and `lastTransitionAt` of the row that entered it, as written), `stateCounts` (the held states counted by name), `wpTotal`, `lastTransitionEventId`, `transitionCount` (lane-transition rows only) and `streamCursor`. The record members are null unless `ledger` is `read`: nothing stands in for a log that was not read. Each Mission's status log is the `status.events.jsonl` beside its `meta.json` under `kitty-specs/`. The listing (and the unscoped stream, which follows it) is the one place that enumerates `kitty-specs/` and reads `meta.json`; that carve-out is kept as it is, pending an architectural decision that will likely move it to a Mission/undertaking storage domain ([#404](https://github.com/open-kitty/spec-kitty-events/issues/404)). The state is the package's `diary.reduce` over the log: duplicate ids keep their canonical-minimum row, rows are ordered by `(at, event_id)` as text, and a row applies when its `from_lane` names the state held (record-level continuity only). A work package with annotations and no applied row is listed with no state.
- Every per-Mission route takes `missionDirectory`: the Mission directory whose `status.events.jsonl` is read, relative to the project root, named by the caller as a write names its `missionDirectory` (Operator ruling of 25 December 2026, "The caller passes the ledger path"). It may be any directory under the project root, a path into a checkout under it (`.worktrees/<name>/kitty-specs/<mission>`) included. The project root is the storage boundary, as the write service's `--root` is: the directory must exist, be no symbolic link and resolve inside the root, or the Mission is unknown (`404`, with `path_refused` for a link or an escape). No `meta.json` is read on a per-Mission route: the log's rows say whose it is ([#404](https://github.com/open-kitty/spec-kitty-events/issues/404), Operator ruling "From the rows"), so a log holding a row whose `mission_id` is another Mission's is an unknown Mission (`404`), and an empty or absent log has nothing to contradict. Absent or not of the form (an empty, `.` or `..` segment, a backslash, a control character or any of `< > : " | ? *`) it is `400 invalid_mission_directory` before any file is read. The service resolves nothing of Core's layout: no stored topology, coordination branch, `lanes.json` or coordination worktree.
- `GET /api/v1/missions/{missionId}/history` (`getMissionHistory`): the Mission-level rows of the log (envelope rows with an `event_type`, such as `MissionCreated` or `DecisionPointResolved`, and retrospective rows) in log order, each with its `eventId`, `eventType`, `at` and the row as written (each text value redacted on its own: a secret-shaped value is served as null). Explicitly recorded Mission-level outcomes and decisions are read here; nothing is inferred from them.
- `GET /api/v1/missions/{missionId}/work-packages/{wpId}/history` (`getWorkPackageHistory`): the lane rows the record keeps for one work package, applied or not, and its operational facts, in `(at, event_id)` order, with the anomalies the record reports for it.
- `GET /api/v1/events` (`streamEvents`): the change stream (`text/event-stream`).
- `GET /api/v1/openapi.yaml`: the contract document, bundled at build time from `contracts/mission-status` and served as it stands.

An unknown or ill-formed Mission id is `404 not_found` on both history routes, as is a work package with no row; a log the overview cannot read whole is refused with the overview's `500` codes, and a log written for Events 12 with `422 EVENTS_12_LOG`.

Any other path is `404` once the Host and Origin check has passed. There is no generated or interactive API documentation. `GET /missions/{missionId}` and `GET /missions/{missionId}/work-packages/{wpId}` are in the contract and not served yet (#385); `/project`, `/drift`, `/ops/invocations`, the artifact routes and the work package detail route were removed (#380); `OutOfScopeRoutesTest` keeps the paths at 404.

## Paging

`GET /api/v1/missions` takes `pageSize` and `pageCursor`:

- `pageSize` defaults to 50 and is clamped at both ends: a value above 200 becomes 200 and a value below 1 becomes 1. A value that is not an integer (`abc`, `1.5`) is treated as absent, so the default page is served; there is no `400` for it. Integers beyond 32 bits saturate and are then clamped.
- A `pageCursor` the service did not issue, or an empty one, is refused with `400` and the code `invalid_page_cursor`.

## Stream

`GET /api/v1/events` streams every row in log order, neither deduplicated nor folded: `transition` (a lane row, as the work package history serves it), `operational-fact` (a fact of an unknown `fact_type` included, with no record and its `readingReports`), `annotation`, `mission-event` (a Mission-level row), `log-truncated` and `mission-dropped` (the stream no longer carries a Mission, with the code), with a `: heartbeat` comment while idle. A row that is no usable row of any kind (an unknown `kind`) is skipped. It can be scoped to one Mission with `missionId` and `missionDirectory`, which go together. A row whose members cannot be served is not skipped while the stream goes on: it ends the Mission on the stream with `mission-dropped` `projection_refused`.

- A Tail cursor has the form `<offset>:<sha256 of the last terminated line>`. A scoped event carries it as its `id:`. A client resumes with the `streamCursor` query parameter or with `Last-Event-ID`; `streamCursor` wins when both are sent. A cursor needs `missionId` (and `missionDirectory`).
- `HEAD /api/v1/events` is `405` with `Allow: GET`, answered before a stream place is taken: a `HEAD` request never writes a body, so a disconnect would never release its place.
- A cursor whose text does not parse is refused `400` with the code `misaligned`. The other refusals are `400` `negative`, `400` `cursor_without_mission`, `400` `invalid_mission_directory`, `409` `out_of_range` and `409` `content_mismatch`, and an unknown `missionId` is `404` before any event.
- The cursor invariant is the digest of the last terminated line of any kind, a blank line included.
- A scoped client reconnects with the last `id:` it saw. An unscoped event carries no `id:`, so an unscoped client reconnects and sees only later rows. A subscriber whose queue overflows is closed (never silently dropped); it reconnects the same way.
- A log that shrinks under an open stream yields a `log-truncated` event. A fault in a Mission's log is handled per scope: a scoped stream sends `mission-dropped` and closes after the rows before the fault, and an unscoped stream sends `mission-dropped` for that Mission and keeps the connection. A lane row without a `definition` is such a fault (`EVENTS_12_LOG`). Each log is read whole once when the stream starts watching it: a scoped stream over an Events 12 log is refused `422 EVENTS_12_LOG` before it opens, and an unscoped stream does not watch one.
- Mission ids, event ids and work package ids in event data are projected strictly, a row's `at` is served as written (the records are ordered by it as text), and the actor handles `tool`, `role` and `profile` are projected strictly and are `null` when they look like a token, a path or an address: an event that cannot be represented (an unusable id) is dropped with one `projection_refused` diagnostic.
- At most `mission-status.stream.max-connections` streams are open at once; a request over the bound is `503` `stream_capacity_reached` (the contract's `default` Problem response), see the configuration keys above.

## Fail-loud reads

The service never answers a fault as a healthy success. Each condition has an observable, and a diagnostic with a stable code and a short Mission id goes to the service log (never a path):

| Condition | Observable |
| --- | --- |
| L1 ledger absent (a new Mission) | 200, zero Work Packages, `ledger: read`; no diagnostic |
| L2 ledger unreadable (permission, I/O, symbolic link, larger than 64 MiB) | 200 item with `ledger: unreadable` and no Work Package, plus the diagnostic `ledger_unreadable` |
| L3a, L3b ledger not decodable or parseable, in any Mission | 500 Problem on `/missions` and on the history routes, diagnostic `ledger_unparseable` |
| L3c ledger written for Events 12 (a lane row without a `definition`) | 200 item with `ledger: events_12` and no Work Package, diagnostic `EVENTS_12_LOG` naming the first such line; `422 EVENTS_12_LOG` on the history routes and the scoped stream |
| L4, L4b unterminated last line (parseable or not) | not yet written: the terminated rows are served (200), the partial line is neither served nor counted, and the cursor stays before it. The write service appends in another process with one `write` then a sync, so a read can meet a row whose newline has not landed; the first read that meets it writes no diagnostic ([#404](https://github.com/open-kitty/spec-kitty-events/issues/404); `500 ledger_torn_tail` is no longer answered). A torn tail that persists stays fail-loud as the diagnostic `ledger_torn_tail`, written by every overview or history read that finds the ledger's stamp (size, modification time, file, terminated length, last terminated line) unchanged since an earlier read that met it; an append in flight changes the stamp, a writer that died mid-line does not (Operator ruling of 25 December 2026, "Add a diagnostic"). The write service's operator-invoked `POST /api/v1/missions/{missionId}/status-log-repairs` repairs it. |
| L5 log shrinks under an open stream | a `log-truncated` event |
| L6 Mission directory vanishes during a read | the Mission is omitted from the page, diagnostic `mission_vanished` |
| L7 `meta.json` unusable (invalid JSON, not an object, empty, not UTF-8, unreadable, larger than 1 MiB) | 500, diagnostic `meta_unparseable` |
| L9 Mission path refused (symbolic link or outside the project root) | the Mission is omitted from the page, diagnostic `path_refused` |
| L10 bad terminated line on a stream | stream rows S4: a scoped stream closes, an unscoped one drops the Mission |
| L11 OS failure listing or stat-ing | 500, diagnostic `mission_dir_unreadable` |

Cases decided beyond the table:

- Two Mission directories that carry the same `mission_id` (a copied or backed-up `kitty-specs/<dir>`) are both listed, each once, ordered by `createdAt`, then `missionId`, then the directory name. The opaque page cursor carries the directory name as well, so a page walk ends. One diagnostic `mission_id_duplicate` is written for each such id in a listing. A per-Mission route reads the one directory the caller names, so it never meets the duplicate. The oracle lists them in directory order and has no cursor.
- A per-Mission request is answered from the directory it names only ([#404](https://github.com/open-kitty/spec-kitty-events/issues/404)): a directory that does not exist is a plain `404`; one that is a symbolic link or leaves the root is `404` with `path_refused`; an unreadable directory is `500` `mission_dir_unreadable`; an unreadable log is `500` `ledger_unreadable`; a log holding a row whose `mission_id` is another Mission's is a plain `404`. No `meta.json` is read, so an unusable one (L7) does not affect it.
- **Concurrent reads and the write service.** The read service takes no lock, opens nothing for writing and creates no lock file (the read allowlist is read-only). An unterminated last line is not yet written (L4 above). If the write service's sync fails it cuts the log back to its size before the append; a read in that instant may have served the rows that were then cut. That is a disk failure on the write side; a stream sees the shrink as `log-truncated` (L5), and a history or overview read is a snapshot of the log as it stood. Taking the ledger lock shared would close that window, but it needs a lock file the read service would have to create and is a cost on every read for a failure path, so it is not taken ([#404](https://github.com/open-kitty/spec-kitty-events/issues/404)).
- A `meta.json` that parses but cannot populate the Mission is L7 (`meta_unparseable`). A missing `created_at`, or one without an offset, is refused as L7.
- A `mission_number` beyond 31 bits is L7. The contract carries 32-bit integers, so this is a documented limit.
- A Work Package with annotation rows but no transition is listed with no state (`state`, `definition`, `lastEventId` and `lastTransitionAt` null, as the package's `lane: null`); it counts toward `wpTotal` and in no state count. A well-formed row that is not usable (a referenced row with a missing required key or a state name that is not an open name, an unknown `kind`) is treated as unparseable on a request route and is skipped on a stream. A row with no `kind` and no `definition` is an Events 12 row whatever else it lacks, and a malformed row outranks an Events 12 row before it, as `parse_diary` decides.

## Read allowlist

The Mission status reads (the overview page, the two history routes and the stream) open exactly these paths, read-only, and list exactly this directory. Nothing else is opened: never `tasks/*.md`, `spec.md`, `plan.md` or any other planning artifact, WP frontmatter, `status.json`, `lanes.json`, `.kittify/`, `.git/`, or the personal `config.toml`, and nothing outside the project root. `<mission-dir>` is a Mission directory: one the listing names under `kitty-specs/`, or the one a caller names in `missionDirectory`, anywhere inside the project root. The service finds no directory by itself beyond that listing: it resolves nothing of Core's layout (Operator ruling of 25 December 2026, "The caller passes the ledger path"). One path pattern per line; a test compares this list with the `Allowlist` constant in the code, entry for entry and in order.

```
<mission-dir>/status.events.jsonl
<mission-dir>/meta.json
kitty-specs/ (names only)
```

What each line is read for:

- `status.events.jsonl` is the Mission's status log.
- `meta.json` holds the Mission's identity as created, and is read by the listing only (a per-Mission route reads none, [#404](https://github.com/open-kitty/spec-kitty-events/issues/404)). Its dates other than `created_at` are not read into anything served.
- The listing gives the names of the Mission directories only. It is kept for the listing and the unscoped stream, pending an architectural decision.

### Threat note

Every read opens its target without following a symbolic link in the final path component, and a Mission directory must resolve to a real path inside the project root. That guards the final component only. An intermediate directory that is swapped for a link after the containment check has run is not covered: the check and the open are two steps, and the service does not hold a directory handle across them. This residual time-of-check to time-of-use window is accepted for a service that only reads, and it is why the service must run against a project directory whose owner trusts the processes that can write to it.

### Known residuals

Each of these is accepted for a local, read-only service and is recorded here so that nobody assumes otherwise.

- **Stat, then open, on a final component.** A non-regular file is refused on its stat, before any open, so a FIFO placed there is refused without blocking. A local process that swaps a regular file for a FIFO between the stat and the open can make a request thread block, because Java has no `O_NONBLOCK` open for a file.
- **Intermediate path steps are resolved again between the containment check and the read.** Only a local process that can write to the project can race it (see the threat note above).
- **The ledger cap is per read.** One read holds at most 64 MiB of ledger bytes and then the decoded lines, so concurrent requests multiply that. Size the heap (`-Xmx`) for the number of concurrent ledger reads the deployment allows, not for one.
- **The event stream is capped, not shaped per connection.** At most 128 streams are open at once (`mission-status.stream.max-connections`); the 129th request is answered 503 with the Problem code `stream_capacity_reached` until a stream ends. A vanished client is noticed at the next heartbeat or event write, which is when its place is freed. There is no per-client limit: any local process can use every place.
- **`pageSize` is clamped, not refused (operator ruling).** A value outside 1 to 200 is served as the nearest bound, a value that is not an integer is treated as absent (the default of 50 applies), and `pageInfo.pageSize` reports the size actually used.
- **Run under a UTF-8 locale.** The JVM decodes file names with `sun.jnu.encoding`, taken from the locale. Under a non-UTF-8 locale (for example `LANG=C` or `POSIX`), a Mission directory whose name holds non-ASCII characters cannot be opened by name and is read as vanished.

## Recorded divergences from the Python reference

The authority for what a log records is the package's `spec_kitty_events.diary.reduce`. The conformance goldens under `src/test/resources/conformance` are the service's own output; `tests/test_read_service_goldens.py` (repository root) is the independent leg that reduces every served golden's log with `diary.reduce` and checks the served work packages, `stateCounts`, `wpTotal`, `transitionCount` and `lastTransitionEventId` against it, and that a golden reads `ledger: events_12` exactly when its log holds a lane row without a `definition`. Byte-level parity with core's Python oracle is retired (#389, Operator rulings of 2026-12-23 to 2026-12-25). The differences below are known and kept on purpose (DD ids are entries of `kitty-specs/mission-status-read-api-overview-01M4EMSA/traces/design-decisions.md`):

- Events 13 only (Operator ruling of 25 December 2026): a log with a lane row without a `definition` is refused as a whole with `EVENTS_12_LOG`, the package's `Events12LogError` code (#396). The listing keeps such a Mission with `ledger: events_12`, where the package raises; the problem detail carries the package's message without its row count and event id, because a problem body carries no text read from the log (the diagnostic names the first such line).
- Reducer version: the reduction ports `spec-kitty-events` 13.0.0's `diary.reduce` for referenced rows: canonical-minimum dedup of a duplicated `event_id` (disagreeing duplicates reported), `(at, event_id)` text order, record-level continuity only, the annotation pass, and tolerant reading of operational facts. The 12.x lane fold, its seed and force rules and the approved-departure lift are not ported (#380). The release gate refuses a `service-v*` tag whose `manifest.json` `specKittyEventsVersion` or `StatusReducer.PORTED_EVENTS_VERSION` differs from the package version in `pyproject.toml` (`scripts/release/check_service_events_version.py`, #323).
- DD-81: annotation-only Work Packages enter the snapshot in file order, where the package sorts them; the served list is ordered by `wpId`, so no served field depends on it.
- DD-85: optional members of the wrong type read as absent. Physical lines end at `\n` bytes only, so a lone `\r`, U+2028 or U+0085 does not split a line; a non-text `event_id`, `at` or `wp_id` is refused.
- DD-95, DD-97: an actor handle must match `^[A-Za-z0-9._:-]{1,128}$` and excludes the four resolver sentinels; a value that is neither text nor a record gives three nulls. An actor `"claude\n"` gives a null tool.
- DD-99 to DD-106 are retired with the read-directory resolver (Operator ruling of 25 December 2026, "The caller passes the ledger path"): the service no longer follows core's coordination rule; a caller names the Mission directory. A Mission directory with a segment that is not a safe single segment is refused; `meta.json` nested more than 500 levels is unusable.
- DD-86 to DD-88, DD-104: leak patterns are translated to Python `re` classes, lookbehind is guarded for supplementary characters, and `\b` and `\B` are refused; the stream blank-line cursor uses the last terminated line of any kind.
- DD-101, DD-102: the stamp that detects a changed log is the size, mtime, file key, terminated length and last-line digest, so a middle-line rewrite with the mtime restored is served stale.
- DD-109: a stream closes after the rows before a bad line.
- A5 (landing fold): an `eventId` or `wpId` of a stream event longer than 64 characters, the contract's bound, cannot be served: the stream writes one `projection_refused` diagnostic and stops carrying that Mission with `mission-dropped` `projection_refused` (#387), rather than skipping the row and going on past it. A Mission-level row is served as written, its `eventId` null when it cannot be served as an id.
- DD-110: the overview's `lastTransitionEventId` is served only when it is a ULID; a work package's `lastEventId` is served as written up to 64 characters.
- `createdAt` needs an offset: a `created_at` without one is `meta_unparseable` (landing ruling of 2026-10-13, after FR-004). A row's `at` is served as written everywhere.
- Squad ruling 2 (J8, 2026-10-13): the actor handles `tool`, `role` and `profile` are projected strictly and are nullable, so a token-, path- or address-shaped handle is `null`.

## Release and binaries

The service is released on this repository's `service-v*` line, separate from the package's `v*` line ([ADR 0003](../docs/adr/0003-gradle-build-and-service-release-line.md), [ADR 0004](../docs/adr/0004-dual-artifact-line.md)). Native binaries for Linux x64, Linux arm64 and Windows x64 and the JVM jar (which a Mac runs on Java 25: no macOS arm64 native since [ADR 0009](../docs/adr/0009-macos-runs-the-service-jars.md)) are built by `service.yml` and attached by `service-release.yml` to a GitHub release, together with a `.sha256` file each and a `SHA256SUMS`. The operator cuts a release by pushing a tag of the form `service-v<semver>` (`service-v0.1.0-rc.1` first); nothing is published from a pull request, and this service is not in the package's wheel and has no auto-update. The asset names and how to cut a release are in [service protocol and releases](../docs/guides/service-protocol-and-releases.md).

- The release job attests build provenance for every asset except the checksum files (`actions/attest-build-provenance`). Verify a download with `gh attestation verify <asset> --repo open-kitty/spec-kitty-events --signer-workflow open-kitty/spec-kitty-events/.github/workflows/service-release.yml --source-ref refs/tags/service-v<semver>`. The `service-v0.1.0-rc.1` to `rc.4` prereleases predate the move to `open-kitty` and have no attestation found under it; check those downloads by their sha256 only (#341).
- Each binary has a `.sha256` file: it shows that a download matches what the build job produced, not where it was built; the attestation does that.
- The binaries are unsigned: Windows SmartScreen warns on first run. Verify a download against its `.sha256` file.
- A release asset carries no Unix file mode. On Linux run `chmod +x <binary>` before the first start.

## Package layout

Root package `org.speckitty.missionstatus`. The service is a read-only query side; the write side is `command-cli`.

The build holds the four modules of #6117 decision 12: this `query-service` deployable (`:mission-status-api`), the two libraries extracted from it by #6192 (`domain-model/`, `event-log/`), and the write service (`command-cli/`). The two libraries keep their package names, so the architecture rules below still cover their classes:

- `domain-model/` holds `domain.model`: the Mission status types (Mission, work package, referenced lane row, Mission-level row and snapshot). It holds no closed state vocabulary: state names, subtask statuses included, are open names under one form rule (`PyText.isOpenStateName`). It declares no dependency and uses no `java.io` or `java.nio.file`; `DomainModelBoundaryTest` holds it to the JDK packages of rule 1b.
- `event-log/` holds the event-log reader and fold, the ledger file mechanics, and the status-log appender:
  - `adapter.out.filesystem.codec` is the line decoder and its byte rules;
  - `domain.readmodel.reducer` is the event ordering and `StatusReducer`;
  - `adapter.out.ledger` holds the ledger lock and the torn-tail repair (#6193 follow-up). The lock is `LedgerLocks.forThisOs()`: `flock(2)` through FFM on Linux and macOS, `FileChannel.lock` on Windows, chosen so that it excludes the CLI's `kernel.locks` holder of the same lock file (the lock-interop spike); the status-log appender no longer shares a lock file with Core (#404). `TornTailRepair` is the Java port of the glossary ledger's `_repair_torn_tail`, held byte for byte to the goldens in `src/test/resources/torn-tail/repair-cases.json`, which Python is tested against too.
  - `adapter.out.statuslog` is the status-log appender #160 added: `StatusLogAppender` takes the ledger's own lock, `<missionDirectory>/status.events.jsonl.lock` (`LedgerLockPath`, #404; until then Core's `<gcd>/spec-kitty-locks/<basename>.status.lock`), and yields one `LockedStatusLogSession` for `<mission>/status.events.jsonl`; that session refuses a torn tail and permits one LF-terminated append plus sync, with a parent-directory sync when the log is created and a truncate-and-force rollback on failure. It takes encoded bytes, never rows. `EventLogBoundaryTest` holds it to itself, `adapter.out.ledger` and `java..`, and the FR-010 rule makes it the only package that opens a status event log for writing.

  Among project modules it depends on `domain-model` only; its one library is the Jackson streaming parser, which only the codec may use. `EventLogBoundaryTest` holds each of the four packages to its own allowlist and the module to those four packages. The codec and the reducer open no file; the ledger package opens and locks files with the JDK alone and reads no row, and it is the one package outside `adapter.out.filesystem` that the query service's architecture rule 7 lets use file APIs (the query service sees it only because `event-log` is on its classpath). The read side's file reading (`FilesystemMissionEventSourceLedger`, with the tail-cursor byte rules) stays in this service for now; the write side's append adapter is the `statuslog` package above.

The service project (`:mission-status-api`, this directory) holds everything else:

- `application.query`: `MissionStatusQueryService`, `ProjectionCache`, and `stream` (`ChangeFeed`, `StreamSubscriber`, `Resume`, `StreamSettings`).
- `application.query.port.in` and `application.query.port.out` hold interfaces only (`MissionStatusQuery`, `Subscription`; `MissionEventSource`). Their value types are in `dto`, their failures in `exceptions`.
- `application.command`: reserved for the read service. Nothing in `application.query` may depend on it (an architecture rule).
- `domain.readmodel` (`overview`, `paging`, `cursor`) and `domain.redaction` (with `RecordProjection`, the one projection of a record the history routes and the stream share).
- `adapter.in.http`, `adapter.out.filesystem` and `config`.

### `command-cli/`

The write service is a separate deployable with its own package tree (`org.speckitty.commandcli`), documented in [`command-cli/README.md`](./command-cli/README.md):

- `domain.authority`: the pure ledger checks — the row shapes (`StatusRowShape`, `OperationalFactShape`, `OpenNames`), the `at` gate (`RecordedAt`), the write fold of the state held per work package (`WriteFold`), record continuity (`RecordContinuity`), the Events 12 log refusal (`Events12Log`) and the per-unit and batch judging (`UnitJudge`, `batch.BatchJudge`). It runs no lane state machine, guard, claim rule or dependency gate: Core decides legality (#380). `AuthorityPurityTest` keeps it free of IO and frameworks.
- `application.write`: `WriteService` (the FR-026 check order), `WriteTurn`, `ReplayClassifier`, and the `port` interfaces (`MissionCatalog`, `StatusLog`, `RowCodec`).
- `adapter.out.mission`: Mission discovery on the verified root checkout (`RootCheckout`, `FilesystemMissionCatalog`): a Mission is found by the `mission_id` of its `meta.json`, and no other Core-owned file is read; a work package is known by its well-formed `wpId` alone (#380).
- `adapter.out.statuslog`: `EventLogStatusLog` and `EventLogRowCodec`, the application ports over event-log's appender and canonical row codec.
- `adapter.out.filesystem` is the only `command-cli` package that writes files — the endpoint and service-lock files — held by `WriteOwnershipRulesTest` (FR-010); status logs go through event-log's `statuslog` package.
- `adapter.in.http` (the edge filters and the write controller) and `config` (the composition root and lifecycle).

## Tests

From the repository root (the Gradle wrapper is there), with placeholders for what is yours. `make test-gradle` (`scripts/verify_all.sh`) writes the contract document and runs `./gradlew verifyAll` over every module:

- `./gradlew :mission-status-api:check :domain-model:check :event-log:check` runs the JVM tests of this service's three projects, the architecture rules, the coverage floors (the JaCoCo gate of `:mission-status-api` counts the libraries' classes and test runs too) and the replay of the native request set against the JVM service. `:mission-status-api` needs the contract document as `-PcontractBundle=<file> -PcontractBundleSha256=<digest>` (or `CONTRACT_BUNDLE` and `CONTRACT_BUNDLE_SHA256`), which `make test-gradle` writes for you. `./gradlew verifyAll` runs `check` in every module of the build, including `:java-binding`, `:command-cli` and `:contracts`.
- A library test runs as `./gradlew :event-log:test --tests '*StatusReducerTest'` (or `:domain-model:test`), and a service test as `./gradlew :mission-status-api:test --tests '<pattern>'`. Name the project: an unqualified `./gradlew test --tests '<pattern>'` from the repository root applies the filter to the `test` task of every project, and every project's `test` task except the two libraries' (`filter.isFailOnNoMatchingTests = false`) fails when its filter matches none.
- `./gradlew :mission-status-api:nativeCompile :mission-status-api:nativeTest` builds the native binary and runs the tests tagged for it.
- `./gradlew :mission-status-api:nativeSmoke -PnativeBinary=<path of the built binary>` starts the binary and replays `src/test/resources/nativesmoke/requests.json` byte for byte against its goldens, in two stages: `base` (the golden set, every refusal code, an Events 12 log and an append-while-open stream round trip) and `hostOrigin` (the Host and Origin refusals and their accepted controls). It writes a digest of the response bodies; the four CI legs must write the same digest.
  The replay also counts the service's child processes before and after the requests and requires the count not to move; a child the binary already had when it became ready (on Windows, the console host) is not a process the replay started.
- Performance budgets live in `src/test/java/org/speckitty/missionstatus/perf/PerfBudgets.java` (ADR 2026-10-05-2): the primary assertion is a ratio to a same-run floor; the absolute ceiling only stops a test from waiting unbounded and is amended by measurement, never by a retry. The NFR-001 warm p95 ceiling is 400 ms, amended from the initial 200 ms after two hosted 4-cpu runner measurements of 212 ms and 235 ms (load about 3.9, same-run ratio 27.75 against its limit of 40, so no regression).
- `uv run pytest tests/test_read_service_goldens.py -q` from the repository root checks the served conformance goldens against the package's `diary.reduce` (see Recorded divergences). Run the Gradle tests under a UTF-8 locale (`LC_ALL=C.UTF-8`); under a POSIX locale the JVM cannot represent non-ASCII file names.
- `uv run pytest tests/test_service_workflows.py -q` from the repository root runs the Python pins on `service.yml` and the `service-v*` release line. Core's `tests/ci/test_mission_status_*.py` pins were not imported with the service.

## Terms

Mission, Work Package, Tail cursor and `log_truncated` are the product's own terms and are defined in its glossary. The rest of this list names identifiers of this code, defined here so that they are not mistaken for glossary terms.

- **BindGuard**: the start-up check in `config` that exits non-zero unless the effective `server.address` is the literal `127.0.0.1` before the web server starts, and unless the connector is bound to a loopback address after it starts.
- **ConfigPin**: the start-up listener in `config` that fixes the places a configuration file is read from to the packaged `application.properties`.
- **reducer**: the code that folds a Mission's referenced lane rows into one snapshot of the recorded state of each Work Package (record-level continuity only).
- **referenced lane row**: one row of a Mission's event log that records a Work Package's move between two states named by a `definition`.
- **`Diagnostic`**: the record written to the service log when a read hits a fault. It carries a stable code and a short Mission id and never a path.
- **overview read model**: the per-Mission summary the service derives from `meta.json` and the reduced event log.
- **conformance golden**: a stored expected response that the service must reproduce byte for byte.
