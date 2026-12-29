# Mission status API

> The write service, `command-cli`, is a sibling module: [`command-cli/README.md`](./command-cli/README.md).

A read-only, loopback-only service that reads the Mission ledgers the write service keeps in its storage directory and serves what they record over HTTP: the stored lines, in `event_id` order and as written, and the factual projections one fold computes from them (`LedgerFold`, F0–F14, shared with the write service's continuity check; [ADR-0012](../docs/adr/0012-events-13-wire-semantics-record-order-and-factual-projections.md)). It serves `GET /api/v1/missions`, `GET /api/v1/missions/{missionId}`, `GET /api/v1/missions/{missionId}/work-packages/{wpId}`, `GET /api/v1/missions/{missionId}/history`, `GET /api/v1/missions/{missionId}/work-packages/history`, `GET /api/v1/missions/{missionId}/work-packages/{wpId}/history`, `GET /api/v1/events` (a server-sent change stream), `GET /api/v1/openapi.yaml` and the launcher's `GET /api/v1/handshake`, `GET /api/v1/health` and `POST /api/v1/shutdown` (the `service-launch` contract), behind a Host and Origin guard that answers only to `127.0.0.1` and `localhost` on its own port, and a bearer token on every route (#434). Every other path answers 404 by design (`OutOfScopeRoutesTest`). It reads a Mission's two ledgers and lists the storage directory to find the Missions, nothing else (#418). It never writes to the project, takes no lock, starts no process and reads no git state. It judges nothing: no progress, lifecycle status, next action, readiness, lane legality or phases ("Records + factual views", Operator ruling of 25 December 2026; Events records, Core executes). It redacts nothing either: host values are served as written (ADR-0010 D-8, amended), so **do not publish event ledgers**, or what this service serves from them. It reads Events 13 ledgers only: a line written for Events 12 is no stored row, so its ledger is unparseable. Core's launcher starts it as it starts the write service, with the same launcher contract ([`contracts/service-launch/LAUNCHER.md`](../contracts/service-launch/LAUNCHER.md), #434). CI serves the golden ledgers over HTTP, replays a golden request set against the native binary of three targets and compares the response digests, and holds the performance budgets of NFR-001, NFR-002 and NFR-004 (see Tests).

## How to run

Start the built jar as core's launcher does, with the write service's command line (#434; [`contracts/service-launch/LAUNCHER.md`](../contracts/service-launch/LAUNCHER.md)): `java -jar build/libs/mission-status-api.jar serve --root <absolute directory> --state-dir <absolute path> --storage-dir <absolute path> [--idle-timeout <seconds>]`. The native binary takes the same command line; any other exits 2 (the former `--mission-status.project-root`, `--mission-status.storage-dir` and `--mission-status.port` keys included, with no compatibility layer).

- `--root`: the repository's main working tree, the root the write service is started with. Its digest is the handshake's `repositoryId`.
- `--state-dir`: the read service's own directory, `<git common dir>/spec-kitty-read-service` from Core, the sibling of the write service's. It holds `binding.json`, `service.lock`, `endpoint.json` and the launcher's `service.log`; the service creates it owner-only and refuses a link, a directory others can reach, or one inside the storage directory (exit 1).
- `--storage-dir`: the write service's storage directory, whose `<mission_id>/status.events.jsonl` ledgers are read; Core passes both services the same one. Required: there is no default (#465). The read service never creates it: until the write service has, the listing is empty. A start whose root or storage directory disagrees with the state directory's `binding.json`, or on a state directory the write service is bound to, exits 3, `STATE_DIR_ROOT_MISMATCH`.
- `--idle-timeout` (default 1800): the service drains and exits after this many seconds without a request; an open event stream counts as a request.

Once bound (on a port the operating system picks), the service publishes `endpoint.json` with the write service's keys (`schema_version`, `host`, `port`, `token`, `instance_id`, `pid`, `protocol_versions`, `started_at`) and `contract` and `storage_dir`. Every route takes `Authorization: Bearer <token>`; without it the answer is 401 `token_invalid`. `POST /api/v1/shutdown` drains, removes the endpoint file and exits 0; a second instance on the same state directory exits 0 without publishing.

The tuning keys stay packaged in `application.properties`; they are no command-line flags:

- `mission-status.stream.queue-capacity` (default 1024): the capacity of each stream subscriber's queue.
- `mission-status.stream.heartbeat-interval` (default `PT30S`, an ISO-8601 duration): the interval of the idle-stream heartbeat comment.
- `mission-status.stream.max-connections` (default 128): the most event streams open at once. Over the bound a request is answered `503` with the Problem code `stream_capacity_reached`, before anything is subscribed, and it takes no place. The default is NFR-004's 100 connections plus headroom; each stream costs a virtual thread and a queue, and an unscoped stream also costs a full listing of the Missions on connect. A place is freed when the stream ends, which for a client that vanished is at the next heartbeat write.

The service binds `127.0.0.1` only (`server.address`, packaged as `127.0.0.1`). BindGuard refuses any other value, `localhost` included. A configured address that is not loopback (`0.0.0.0`, `::`, a LAN address, a hostname) makes it exit non-zero with a message naming the address, and a port already in use does the same; it never falls back to another port or interface. The `spring.aot.processing` switch (set by the build while it runs the application for ahead-of-time processing) skips only the "unset" case of that check; a non-blank address that is not loopback is refused under the switch too.

The configuration is pinned to the packaged `application.properties` (`ConfigPin`). Spring Boot would also read `./config/application.properties` and `./application.properties` from the working directory, and `SPRING_CONFIG_LOCATION`, `SPRING_CONFIG_ADDITIONAL_LOCATION` and `spring.config.import` could name more files; a service started from inside an untrusted project would then let that project reconfigure it (serve any file through the static-resource handler, write a log file anywhere). None of those is read: the pin fixes where configuration FILES are read from, so a file planted in the working directory cannot take effect. The JVM system properties and the environment (`SPRING_APPLICATION_JSON` included, which can still set `logging.file.name`) are the operator's own and still apply; the command line is the launcher's and carries no property (#434). Static serving stays off regardless. `spring.web.resources.add-mappings` is `false`: there is no static-resource handler, and Spring's and Tomcat's loggers that would echo a request path or Host into the log are raised so that no caller-controlled text reaches the log.

Reads are capped. The event log is read up to 64 MiB (the largest of this repository's 594 is under 1 MiB): a larger one is row L2, `ledger_unreadable`, never an out-of-memory failure. There is no read of the project that is not capped.

Every request is checked before anything is read:

- The `Host` header must be exactly `127.0.0.1:<port>` or `localhost:<port>`, with the service's own port. `[::1]` is not accepted: the service never listens on IPv6, so a client that resolves `localhost` to `::1` first is refused the connection and falls back to `127.0.0.1`. A `Forwarded` or `X-Forwarded-Host` header is refused.
- An `Origin` header is optional. When present it must be `http://` plus one of the two accepted host forms; `null`, another scheme or another port is refused. There is no setting that widens the accepted set.
- `Sec-Fetch-Site: cross-site` is refused: a browser sends no `Origin` on a cross-site GET, and could otherwise fill the stream places. `same-origin`, `same-site`, `none` and an absent header (a non-browser client) pass.
- A refusal is `403` with the Problem code `request_refused`, no `detail` and no echo of the request. An error the container itself routes to its error page (a method it refuses, such as `TRACE`, under an accepted Host) is answered with the shared Problem as well: the status and its reason phrase, with no `path` and no timestamp. A few malformed Host values are answered `400` by the web container itself before the check runs: a Host with a character outside host syntax (such as `@`), a duplicate `Host` header, an HTTP/1.1 request without `Host`, and an HTTP/1.1 absolute-form target that names a foreign authority. The check covers every path, unknown paths and error paths included.

## Routes and scope

The service answers exactly these routes and no others:

- `GET /api/v1/missions` (`listMissions`): a page of Mission overviews (`MissionOverview`), one for each Mission whose ledger the storage directory holds (Operator ruling of 25 December 2026, "The service's own storage"), each with `workPackages: null`. Each serves `missionId` and `mid8`, `ledger` (`read`, `unreadable` or `unparseable`), `stateCounts` (the held states counted by name), `wpTotal`, `transitionCount`, `lastTransition`, `streamCursor` and `conflicts`, and the Mission's own ledger as `missionLedger`, `missionPosition` and `missionPositionConflicts`. The record members are null unless the ledger was read: nothing stands in for a ledger that was not. An unparseable ledger is listed with a count of the lines no row could be read from (`unparseableLines`, `missionLedgerUnparseableLines`), and the other Missions are served. The Mission's identity is its folder name, `<storage>/<mission_id>/`, and its rows' `mission_id`; no `meta.json` and no `kitty-specs/` is read anywhere, so a Mission's slug, friendly name, number, type, target branch and creation date are not served ([#418](https://github.com/open-kitty/spec-kitty-events/issues/418)). The overviews are ordered by `missionId` descending, which for ULIDs is newest first.
- `GET /api/v1/missions/{missionId}` (`getMission`): the overview of one Mission, with its work packages. `GET /api/v1/missions/{missionId}/work-packages/{wpId}` (`getWorkPackage`): one work package's `WorkPackageState` (the state held, the last transition, the force count, the recorded review result with its provenance, the claim slots, the subtasks, the review, the fact and anomaly counts and `conflicts`).
- A per-Mission route finds its ledgers by the path's `missionId` alone: `<storage>/<missionId>/status.events.jsonl` and `mission.events.jsonl`. There is no location parameter. A Mission whose folder is absent, holds no ledger, is a symbolic link or leaves the storage directory is unknown (`404`, with `path_refused` for a link or an escape). A ledger holding a row whose `mission_id` is another Mission's makes the Mission unknown (`404`) on a per-Mission route and leaves it out of the listing with the diagnostic `mission_id_mismatch`.
- `GET /api/v1/missions/{missionId}/history` (`getMissionHistory`): the Mission's own ledger, as stored lines (`{event_id, idempotency_key?, sent_at, activation_id?, row: MissionRow}`) in record order, `order=asc` or `desc`, filtered by a repeatable `eventType`, paged by `after` and `limit`.
- `GET /api/v1/missions/{missionId}/work-packages/history` (`getWorkPackagesHistory`) and `GET /api/v1/missions/{missionId}/work-packages/{wpId}/history` (`getWorkPackageHistory`): the work-package ledger's stored lines (`{event_id, idempotency_key?, sent_at, activation_id?, row: WorkPackageRow}`) for every work package, those a repeatable `wpId` names, or one, in record order, with the page's anomalies (`FoldAnomaly`), paged by `after` and `limit`.
- `GET /api/v1/events` (`streamEvents`): the change stream (`text/event-stream`).
- `GET /api/v1/openapi.yaml`: the contract document, bundled at build time from `contracts/mission-status` and served as it stands.
- `GET /api/v1/handshake`, `GET /api/v1/health` and `POST /api/v1/shutdown`: the `service-launch` operations both services serve (#434, #436): what the service is (`protocolVersions`, `serviceVersion`, `instanceId`, `repositoryId`), whether it is `ready` or `draining`, and the stop.

History serves records: lines that share an `event_id` and are equal as JCS are one record; lines that share one and differ are served as none, reported by their `event_id` (`duplicate_event_id_disagrees`) and mark the projection they touch (`conflicts`, `missionPositionConflicts`). The cursor (`next`, passed back as `after`) is the last served record's `event_id`, opaque; an unusable cursor is `400 invalid_history_cursor`. No line position is served anywhere (Q-4).

Every route, an unknown path and the contract document included, takes the endpoint file's bearer token; a request without it is `401 token_invalid` after the Host and Origin check, before anything else runs.

An unknown or ill-formed Mission id is `404 not_found` on the history routes, as is a work package with no row; a ledger with a line that is no stored row is `409 ledger_unparseable` on the routes that read it, and a ledger that cannot be read is `500` with its code.

Any other path is `404` once the Host and Origin check and the token have passed. There is no generated or interactive API documentation. `/project`, `/drift`, `/ops/invocations` and the artifact routes were removed (#380); `OutOfScopeRoutesTest` keeps the paths at 404.

## Paging

`GET /api/v1/missions` takes `pageSize` and `pageCursor`:

- `pageSize` defaults to 50 and is clamped at both ends: a value above 200 becomes 200 and a value below 1 becomes 1. A value that is not an integer (`abc`, `1.5`) is treated as absent, so the default page is served; there is no `400` for it. Integers beyond 32 bits saturate and are then clamped.
- A `pageCursor` the service did not issue, or an empty one, is refused with `400` and the code `invalid_page_cursor`.

## Stream

`GET /api/v1/events` streams one `row` event per line appended to a Mission's work-package ledger (`RowEvent`: `{missionId, event_id, idempotency_key?, sent_at, activation_id?, row}`, the stored row, unredacted, nothing folded), plus `log-truncated` and `mission-dropped` (the stream no longer carries a Mission, with the code: `ledger_unparseable`, `ledger_unreadable`, `mission_vanished` or `mission_id_mismatch`), with a `: heartbeat` comment while idle. It can be scoped to one Mission with `missionId`. The Mission's own ledger is not streamed; read its history.

- A cursor is an `event_id` (Q-6): a scoped row event carries its `event_id` as its `id:`, and the overview's `streamCursor` is the `event_id` of the last line of the ledger, or the all-zero ULID `00000000000000000000000000` when it holds no row (Q-7; null only when the ledger was not read). A resume from the all-zero ULID delivers every row of the ledger from the start, never a `log-truncated` reset, so a client that read an empty overview and then connects misses no row appended in between; the service never mints that id. A client resumes with the `streamCursor` query parameter or with `Last-Event-ID`; `streamCursor` wins when both are sent. A cursor needs `missionId`. A resume delivers the rows appended after the line holding that `event_id`; the byte position the service reads from is internal and never served.
- `HEAD /api/v1/events` is `405` with `Allow: GET`, answered before a stream place is taken: a `HEAD` request never writes a body, so a disconnect would never release its place.
- A cursor that is no `event_id` is refused `400` with the code `invalid_stream_cursor`, a cursor without `missionId` `400` `cursor_without_mission`, and an unknown `missionId` is `404` before any event. An `event_id` the ledger does not hold is no refusal: the stream opens with a `log-truncated` event (reason `unknown_event_id`).
- A scoped client reconnects with the last `id:` it saw. An unscoped event carries no `id:`, so an unscoped client reconnects and sees only later rows. A subscriber whose queue overflows is closed (never silently dropped); it reconnects the same way.
- A ledger that shrinks or is rewritten under an open stream yields a `log-truncated` event; its reset `streamCursor` is null, and the client resumes from the overview's. A fault in a Mission's ledger (a line that is no stored row included) is handled per scope: a scoped stream sends `mission-dropped` and closes after the rows before the fault, and an unscoped stream sends `mission-dropped` for that Mission and keeps the connection.
- At most `mission-status.stream.max-connections` streams are open at once; a request over the bound is `503` `stream_capacity_reached` (the contract's `default` Problem response), see the configuration keys above.

## Fail-loud reads

The service never answers a fault as a healthy success. Each condition has an observable, and a diagnostic with a stable code and a short Mission id goes to the service log (never a path):

| Condition | Observable |
| --- | --- |
| L1 ledger absent | no Mission: the storage holds a Mission only once the write service has written its first row; a per-Mission route is `404`; no diagnostic |
| L2 ledger unreadable (permission, I/O, symbolic link, larger than 64 MiB) | 200 item with `ledger: unreadable` and no Work Package, plus the diagnostic `ledger_unreadable` |
| L3 a terminated line that is no stored row of its ledger (F0: not I-JSON, not of the contract's form, a flat or Events 12 line), in any Mission | 200 item with `ledger: unparseable` (or `missionLedger: unparseable`) and the count of such lines, the other Missions served; `409 ledger_unparseable` on the routes that read that ledger; diagnostic `ledger_unparseable` |
| L4, L4b unterminated last line (parseable or not) | not yet written: the terminated rows are served (200), the partial line is neither served nor counted, and the cursor stays before it. The write service appends in another process with one `write` then a sync, so a read can meet a row whose newline has not landed; the first read that meets it writes no diagnostic ([#404](https://github.com/open-kitty/spec-kitty-events/issues/404); `500 ledger_torn_tail` is no longer answered). A torn tail that persists stays fail-loud as the diagnostic `ledger_torn_tail`, written by every overview or history read that finds the ledger's stamp (size, modification time, file, terminated length, last terminated line) unchanged since an earlier read that met it; an append in flight changes the stamp, a writer that died mid-line does not (Operator ruling of 25 December 2026, "Add a diagnostic"). The write service's operator-invoked `POST /api/v1/missions/{missionId}/status-log-repairs` repairs it. |
| L5 log shrinks under an open stream | a `log-truncated` event |
| L6 Mission folder or ledger vanishes during a read | the Mission is omitted from the page, diagnostic `mission_vanished` |
| L9 Mission path refused (symbolic link or outside the storage directory) | the Mission is omitted from the page, diagnostic `path_refused` |
| L10 bad terminated line on a stream | stream rows S4: a scoped stream closes, an unscoped one drops the Mission |
| L11 OS failure listing the storage directory | 500 on the listing, diagnostic `mission_dir_unreadable` |
| L11 OS failure stat-ing or resolving one Mission folder | 200 item with `ledger: unreadable` and `missionLedger: unreadable`, nothing of its ledgers served, the other Missions served ([#384](https://github.com/open-kitty/spec-kitty-events/issues/384), the Operator's ruling Q-19); diagnostic `mission_dir_unreadable` with its short id; `GET /missions/{missionId}` for that Mission still answers `500 mission_dir_unreadable` |
| L12 ledger holding a row of another Mission | the Mission is omitted from the page, diagnostic `mission_id_mismatch`; `404` on a per-Mission route |
| L13 a terminated line the fold reads but the contract refuses (an undeclared member, a `null` where the contract allows none, a member of another form the fold does not read) | served as stored (200), no diagnostic: the read side checks a stored line only for the members the fold and the identity check read (F0, `LineDecoder`) and does not validate it against the schema (the Operator's ruling Q-29, "Document the gap"). The strict generated clients (FR-039) may then refuse the whole history page or stream that carries it. The write service stores only rows that validated, so such a line comes from outside it: editing a ledger by hand is unsupported. |

Cases decided beyond the table:

- A Mission is one folder of the storage directory, named by its `mission_id`, so two Missions cannot carry the same id: the `mission_id_duplicate` and `meta_unparseable` diagnostics are gone with `meta.json` (#418). A folder whose name is not a Mission id, and a Mission folder without a ledger, are no Mission and are skipped without a diagnostic.
- **Concurrent reads and the write service.** The read service takes no lock, opens nothing for writing and creates no lock file (the read allowlist is read-only). An unterminated last line is not yet written (L4 above). If the write service's sync fails it cuts the log back to its size before the append; a read in that instant may have served the rows that were then cut. That is a disk failure on the write side; a stream sees the shrink as `log-truncated` (L5), and a history or overview read is a snapshot of the log as it stood. Taking the ledger lock shared would close that window, but it needs a lock file the read service would have to create and is a cost on every read for a failure path, so it is not taken ([#404](https://github.com/open-kitty/spec-kitty-events/issues/404)).
- **A conflicting identity is reported, not decided** (the Operator's ruling Q-30, "Accept and report"). Two lines that share an `event_id` and differ are served as none, reported as `duplicate_event_id_disagrees` and mark the projection they touch (`conflicts`); the work package's state is folded from its other rows. The write service still accepts writes to that work package, judged against that state, and the anomaly stays served beside them; Core or an operator decides which line stands.
- A Work Package with annotation rows but no transition is listed with no state (`state` and `lastTransition` null); it counts toward `wpTotal` and in no state count. A line is a row only when it is a stored row of the contract's form (F0, `LineDecoder`); there is no other notion of a usable row, and a blank line is skipped and counted.

## Read allowlist

The Mission status reads (the overview page, the per-Mission routes and the stream) open exactly these paths, read-only, and list exactly this directory. Nothing else is opened: never `meta.json`, `kitty-specs/`, `tasks/*.md`, `spec.md`, `plan.md` or any other planning artifact, WP frontmatter, `status.json`, `lanes.json`, `.kittify/`, `.git/`, the write service's lock files, or the personal `config.toml`, and nothing outside the storage directory. `<storage>` is the storage directory (`--storage-dir`, by default `<root>/kitty-events`); `<mission_id>` is a Mission id, the only folder name that is read. The service resolves nothing of Core's layout. One path pattern per line; a test compares this list with the `Allowlist` constant in the code, entry for entry and in order.

```
<storage>/<mission_id>/status.events.jsonl
<storage>/<mission_id>/mission.events.jsonl
<storage>/ (names only)
```

What each line is read for:

- `status.events.jsonl` is the Mission's work-package ledger. Its rows' `mission_id` is the Mission's identity: a row naming another Mission refuses the Mission.
- `mission.events.jsonl` is the Mission's own ledger of Mission-level rows (#402), which the write service's `mission-rows` route appends: the Mission history route serves it, and the overview's `missionPosition` is its last `NextStepIssued` or `MissionRunCompleted` in `event_id` order (a `StepTransitionRefused` moves nothing). A Mission folder that holds only this ledger is a Mission, its work-package ledger read as empty. Its faults are its own: when it cannot be read (a link, no regular file, over 64 MiB) or holds a line that is no row, the overview says so in `missionLedger` and serves a null `missionPosition`, the history refuses, and the work-package routes and the stream are served as before. A row of another Mission in either ledger makes the Mission unknown on every route. The change stream does not carry its rows.
- The listing gives the names of the Mission folders only, for the listing and the unscoped stream (Operator ruling of 25 December 2026, "The service's own storage").

### Threat note

Every read opens its target without following a symbolic link in the final path component, and a Mission folder must resolve to a real path inside the storage directory. That guards the final component only. An intermediate directory that is swapped for a link after the containment check has run is not covered: the check and the open are two steps, and the service does not hold a directory handle across them. This residual time-of-check to time-of-use window is accepted for a service that only reads, and it is why the service must run against a storage directory whose owner trusts the processes that can write to it.

### Known residuals

Each of these is accepted for a local, read-only service and is recorded here so that nobody assumes otherwise.

- **Stat, then open, on a final component.** A non-regular file is refused on its stat, before any open, so a FIFO placed there is refused without blocking. A local process that swaps a regular file for a FIFO between the stat and the open can make a request thread block, because Java has no `O_NONBLOCK` open for a file.
- **Intermediate path steps are resolved again between the containment check and the read.** Only a local process that can write to the storage directory can race it (see the threat note above).
- **The ledger cap is per read.** One read holds at most 64 MiB of ledger bytes and then the decoded lines, so concurrent requests multiply that. Size the heap (`-Xmx`) for the number of concurrent ledger reads the deployment allows, not for one.
- **The event stream is capped, not shaped per connection.** At most 128 streams are open at once (`mission-status.stream.max-connections`); the 129th request is answered 503 with the Problem code `stream_capacity_reached` until a stream ends. A vanished client is noticed at the next heartbeat or event write, which is when its place is freed. There is no per-client limit: any local process can use every place.
- **`pageSize` is clamped, not refused (operator ruling).** A value outside 1 to 200 is served as the nearest bound, a value that is not an integer is treated as absent (the default of 50 applies), and `pageInfo.pageSize` reports the size actually used.

## Recorded choices

There is no Python reference any more. The Python package this section compared the service with retired in 13.0.0
(#436, ADR-0011), and with it `tests/test_read_service_goldens.py`, which compared the served goldens with the
package's reducer (#392), and the release gate's version pin. The fold (`LedgerFold`) and the golden ledgers
under `event-log/src/test/resources/ledger-goldens` are the authority for what a ledger records; what the service
does on input it cannot read is its own failure table above (Operator ruling of 23 December 2026, #376). The choices
that remain the service's own:

- **One line rule.** A physical line ends at an LF byte only, so a lone CR, U+2028 or U+0085 does not split a line;
  a CR before the LF is tolerated. A line is read as I-JSON and compared as JCS: a valid line not in JCS form is
  read.
- **Record order, not file order.** Every projection and every history page follows ascending `event_id`; the
  same lines in any order give the same answers, and duplicates and conflicting identities are treated as the
  routes above say.
- **Values as written.** No member is redacted, nulled for its shape or refused for what it is: the read service's
  leak patterns, the strict actor-handle projection and the `projection_refused` drop are gone (ADR-0010 D-8,
  amended). An `eventId` or `wpId` the contract cannot serve cannot occur: the line rule refuses such a line.
- **The ledger stamp.** A changed ledger is detected by its size, modification time, file key, terminated length
  and last-line digest, so a middle-line rewrite with the modification time restored is served stale until the
  next change.
- **A stream stops at a bad line.** A scoped stream closes after the rows before a line that is no stored row.
- **`pageSize` is clamped, not refused** (operator ruling; see Known residuals).

## Release and binaries

The service is released with the contracts and the clients at one version ([ADR 0003](../docs/adr/0003-gradle-build-and-service-release-line.md); the Python package's `v*` line of [ADR 0004](../docs/adr/0004-dual-artifact-line.md) retired in 13.0.0). Native binaries for Linux x64, Linux arm64 and Windows x64 and the JVM jar (which a Mac runs on Java 25: no macOS arm64 native since [ADR 0009](../docs/adr/0009-macos-runs-the-service-jars.md)) are built by `service.yml` and attached by `service-release.yml` to a GitHub release, together with a `.sha256` file each and a `SHA256SUMS`. The Operator cuts a release by pushing a tag of the one release line, `v<semver>` (`v13.0.0-rc.1` first; the `service-v*` line that carried `service-v0.1.0-rc.1` to `rc.5` has ended, ADR 0003 amendment of 2026-12-27); nothing is published from a pull request, and the service has no auto-update. The asset names and how to cut a release are in [service protocol and releases](../docs/guides/service-protocol-and-releases.md).

- The release job attests build provenance for every asset except the checksum files (`actions/attest-build-provenance`). Verify a download with `gh attestation verify <asset> --repo open-kitty/spec-kitty-events --signer-workflow open-kitty/spec-kitty-events/.github/workflows/service-release.yml --source-ref refs/tags/v<semver>`. The `service-v0.1.0-rc.1` to `rc.4` prereleases predate the move to `open-kitty` and have no attestation found under it; check those downloads by their sha256 only (#341).
- Each binary has a `.sha256` file: it shows that a download matches what the build job produced, not where it was built; the attestation does that.
- The binaries are unsigned: Windows SmartScreen warns on first run. Verify a download against its `.sha256` file.
- A release asset carries no Unix file mode. On Linux run `chmod +x <binary>` before the first start.

## Package layout

Root package `org.speckitty.missionstatus`. The service is a read-only query side; the write side is `command-cli`.

The launcher contract (#434) is the write service's, run from the shared module `launcher/` (`:service-launcher`, package `org.speckitty.launcher`), which both services use: the command line, the state directory, its binding and lock, the endpoint file, the token, the drain and the idle watch, the end of the process and the exit codes. The read service adds its own HTTP side of it: `adapter.in.http` holds the bearer check, the activity count (an open event stream counts) and the Service routes, `config` the wiring (`LauncherWiring`) and the start (`MissionStatusApplication.main`, the read-only storage role: it never creates the storage directory).

The build holds the four modules of #6117 decision 12: this `query-service` deployable (`:mission-status-api`), the two libraries extracted from it by #6192 (`domain-model/`, `event-log/`), and the write service (`command-cli/`); and the launcher both services run (`launcher/`, `:service-launcher`, #434). The two libraries keep their package names, so the architecture rules below still cover their classes:

- `domain-model/` holds what both services share and no I/O: `domain.wire` (the I-JSON reader and the RFC 8785 writer, `StoredLine`, `EventIds`, `OccurrenceTime`), `domain.fold` (`LineDecoder`, the one line rule F0, and `LedgerFold`, F1–F14, with its projections and anomalies) and `domain.model` (the Mission id, the Mission position, the diagnostics). State names are open names under one form rule, counted in code points. `DomainModelBoundaryTest` holds it to the JDK packages of rule 1b.
- `event-log/` holds the ledger file mechanics:
  - `adapter.out.filesystem.codec` is the line splitter and its byte rules (`LedgerLineDecoder`);
  - `adapter.out.ledger` holds the ledger lock, `LedgerLocks.forThisOs()`: `flock(2)` through FFM on Linux and macOS, `FileChannel.lock` on Windows. `LedgerLockProcessTest` proves its exclusion across processes (also on Windows, in its own CI job); the lock no longer has to exclude Core's Python holder, so the lock-interop job retired (#436).
  - `adapter.out.statuslog` is the appender: `StatusLogAppender` takes the ledger's own lock, `<storage>/<mission_id>/<ledger>.lock` (`LedgerLockPath`; `LedgerLayout` names the storage layout, #418), and yields one `LockedStatusLogSession`, which refuses a torn tail and permits one LF-terminated append plus sync, with a parent-directory sync when the ledger is created, a truncate-and-force rollback on failure, and the quarantine of a torn tail (`TailRepair`). It takes encoded bytes, never rows. `EventLogBoundaryTest` holds it to itself, `adapter.out.ledger` and `java..`, and the FR-010 rule makes it the only package that opens a ledger for writing.

  Among project modules it depends on `domain-model` only. The ledger package opens and locks files with the JDK alone and reads no row, and it is the one package outside `adapter.out.filesystem` that the query service's architecture rule 7 lets use file APIs. The read side's file reading (`FilesystemMissionEventSourceLedger`) stays in this service; the write side's append adapter is the `statuslog` package above.

The service project (`:mission-status-api`, this directory) holds everything else:

- `application.query`: `MissionStatusQueryService`, `ProjectionCache`, and `stream` (`ChangeFeed`, `StreamSubscriber`, `Resume`, `StreamSettings`).
- `application.query.port.in` and `application.query.port.out` hold interfaces only (`MissionStatusQuery`, `Subscription`; `MissionEventSource`). Their value types are in `dto`, their failures in `exceptions`.
- `application.command`: reserved for the read service. Nothing in `application.query` may depend on it (an architecture rule).
- `domain.readmodel` (`overview`, `paging`, `cursor`).
- `adapter.in.http`, `adapter.out.filesystem` and `config`.

### `command-cli/`

The write service is a separate deployable with its own package tree (`org.speckitty.commandcli`), documented in [`command-cli/README.md`](./command-cli/README.md):

- `domain.authority`: the pure ledger checks over the one fold: record continuity of a transition (`RecordContinuity`) and of a Mission move (`MissionContinuity`), the ledger's identity (`LedgerIdentity`) and the per-unit and batch judging (`UnitJudge`, `batch.BatchJudge`). It runs no lane state machine, guard, claim rule or dependency gate: Core decides legality (#380). `AuthorityPurityTest` keeps it free of IO and frameworks.
- `application.write`: `WriteService` (the check order), `WriteTurn`, `LedgerAppend` (the minted ids and the keyed retry decided from the ledger, FR-037), `OtherLedger`, and the `port` interfaces (`StatusLog`, `RowCodec`). A Mission is addressed by the path's `mission_id` (#418); a work package is known by its well-formed `wpId` alone (#380).
- `adapter.out.statuslog`: `EventLogStatusLog` and `EventLogRowCodec`, the application ports over event-log's appender and the JCS line codec.
- `adapter.out.filesystem` is the only `command-cli` package that writes files — the storage directory's ignore file — held by `WriteOwnershipRulesTest` (FR-010); the endpoint, binding and service-lock files are written by `service-launcher`'s `filesystem` package, held by its `LauncherBoundaryTest`; ledgers go through event-log's `statuslog` package.
- `adapter.in.http` (the edge filters and the write controller) and `config` (the composition root and lifecycle).

## Tests

From the repository root (the Gradle wrapper is there), with placeholders for what is yours. `make test-gradle` (`scripts/verify_all.sh`) writes the contract document and runs `./gradlew verifyAll` over every module:

- `./gradlew :mission-status-api:check :domain-model:check :event-log:check` runs the JVM tests of this service's three projects, the architecture rules, the coverage floors (the JaCoCo gate of `:mission-status-api` counts the libraries' classes and test runs too) and the replay of the native request set against the JVM service. `:mission-status-api` needs the contract document as `-PcontractBundle=<file> -PcontractBundleSha256=<digest>` (or `CONTRACT_BUNDLE` and `CONTRACT_BUNDLE_SHA256`), which `make test-gradle` writes for you. `./gradlew verifyAll` runs `check` in every module of the build, including `:command-cli`, `:service-launcher` and `:contracts`.
- A library test runs as `./gradlew :domain-model:test --tests '*LedgerFoldTest'` (or `:event-log:test`), and a service test as `./gradlew :mission-status-api:test --tests '<pattern>'`. Name the project: an unqualified `./gradlew test --tests '<pattern>'` from the repository root applies the filter to the `test` task of every project, and every project's `test` task except the two libraries' (`filter.isFailOnNoMatchingTests = false`) fails when its filter matches none.
- `./gradlew :mission-status-api:nativeCompile :mission-status-api:nativeTest` builds the native binary and runs the tests tagged for it.
- `./gradlew :mission-status-api:nativeSmoke -PnativeBinary=<path of the built binary>` starts the binary and replays `src/test/resources/nativesmoke/requests.json` byte for byte against its goldens, in two stages: `base` (the golden set, every refusal code, an Events 12 log and an append-while-open stream round trip) and `hostOrigin` (the Host and Origin refusals and their accepted controls). It writes a digest of the response bodies; the four CI legs must write the same digest.
  The replay also counts the service's child processes before and after the requests and requires the count not to move; a child the binary already had when it became ready (on Windows, the console host) is not a process the replay started.
- Performance budgets live in `src/test/java/org/speckitty/missionstatus/perf/PerfBudgets.java` (ADR 2026-10-05-2): the primary assertion is a ratio to a same-run floor; the absolute ceiling only stops a test from waiting unbounded and is amended by measurement, never by a retry. The NFR-001 warm p95 ceiling is 400 ms, amended from the initial 200 ms after two hosted 4-cpu runner measurements of 212 ms and 235 ms (load about 3.9, same-run ratio 27.75 against its limit of 40, so no regression).
- `./gradlew :mission-status-api:test --tests '*LedgerGoldenTest'` serves the golden ledgers (`event-log/src/test/resources/ledger-goldens`, one per fold rule and refusal) over HTTP and compares each answer with its golden.
- `uv run pytest tests/test_service_workflows.py -q` from the repository root runs the Python pins on `service.yml` and the release workflow. Core's `tests/ci/test_mission_status_*.py` pins were not imported with the service.

## Terms

Mission, Work Package and `log_truncated` are the product's own terms and are defined in its glossary. The rest of this list names identifiers of this code, defined here so that they are not mistaken for glossary terms.

- **BindGuard**: the start-up check in `config` that exits non-zero unless the effective `server.address` is the literal `127.0.0.1` before the web server starts, and unless the connector is bound to a loopback address after it starts.
- **ConfigPin**: the start-up listener in `config` that fixes the places a configuration file is read from to the packaged `application.properties`.
- **`LedgerFold`**: the one fold (`domain-model`, F0–F14) both services use: the read routes' projections and the write service's continuity check.
- **stored line**: one ledger line, the JCS form of `{event_id, idempotency_key?, sent_at, activation_id?, row}`.
- **`Diagnostic`**: the record written to the service log when a read hits a fault. It carries a stable code and a short Mission id and never a path.
- **golden ledger**: a stored ledger with the answers the service must serve for it, byte for byte.
