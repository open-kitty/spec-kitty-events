# Changelog

All notable changes to spec-kitty-events will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

This is the changelog of the one release line, `v*`, released as GitHub releases only. Up to 12.x a `v*` tag
released the Python package; from 13.0.0 it releases the events-domain services, the contract bundles and the
generated client wheels, all at one version (#436; ADR-0003, amendment of 2026-12-27). The ended `service-v*`
line's released history stays in [`service/CHANGELOG.md`](service/CHANGELOG.md).

## [Unreleased]

## [13.0.0] - 2026-12-29

13.0.0, the full architectural cut (#436, [ADR-0011](docs/adr/0011-events-becomes-java-only.md)): the Java services
are the only Events implementation, the OpenAPI contracts are authoritative and versioned in lockstep with the
release, and consumers use the Python clients generated from them. It is the first final release of the one `v*`
line, so its contracts are the first a consumer can pin as released, and the API reference pages are marked released.
The tag `v13.0.0` publishes, on GitHub only, the same asset set as `v13.0.0-rc.1`: the two services as natives
(linux-x64, linux-arm64, windows-x64) and jars, the contract bundles and tools of `mission-write`, `mission-status`
and `service-launch` at `13.0.0`, and the three client wheels. New with this release, the same files are also
published to GitHub Packages: the jars and the contract bundles to the Maven registry, and one container image per
service, built from its linux natives, to ghcr.io.

Since `13.0.0-rc.1` it adds what Core's lifecycle needs from Events: an authored event recorded as an operational fact,
the attempt that pairs emissions with a progression outcome, and the project (activation) a ledger line can name.
Both services now require the storage directory, so the ledgers no longer sit where a branch switch can take them.
It ships Tomcat and Jackson without the known advisories the release's dependency audit found. The changes since
`13.0.0-rc.1` are below; everything since 12 is in `[13.0.0-rc.1]`. **Clients and both services move together**: a
`13.0.0-rc.1` client refuses an emission, any line carrying `activation_id` and every progression outcome recorded
under 13.0.0 (it carries `attempt_id`). Rows written under `13.0.0-rc.1` are
not migrated: a 13.0.0 client refuses a progression outcome stored without `attempt_id` (see "Breaking" and
[`COMPATIBILITY.md`](COMPATIBILITY.md)). As for `13.0.0-rc.1`, every asset is distributed under the EUPL-1.2 or
later, with `LICENSE` and `NOTICE` in the same release.

### Breaking

- An emission and a progression outcome name their attempt: `attempt_id`, required on both payloads (#459). It pairs
  an attempt's emissions with its progression outcome, taken or refused, across a refusal and a retry. Core names the
  attempt (a ULID per attempt, or the consolidation id); Events records it and links nothing by it. A writer adds it
  to every progression outcome; one without it is refused (`REQUEST_MALFORMED`), and a 13.0.0 client refuses a served
  progression outcome stored without it, such as one written under `13.0.0-rc.1`.
- Both services require `--storage-dir`, and neither has a default storage directory any more (#465). Until
  `13.0.0-rc.1` they kept the ledgers in `<main working tree>/kitty-events`, where a branch switch in that checkout could take the
  ledgers away (`MISSION_LEDGER_NOT_FOUND` on the next write). A start without `--storage-dir` exits 2 and creates
  nothing. The recommended arrangement is a dedicated ledger worktree, which the launching client (Core) keeps open
  and commits and pushes independently of the rest of the checkout; any other directory works the same. Ledgers
  already in the old folder are not moved (ADR-0010, amendment of 2026-12-29).

### Added

- An operational fact records an authored event: `fact_type: emission` (#459), the fifth variant of
  `OperationalFactPayload`. A writer executes a work-package lifecycle transition's `emit` action (Charter
  ADR-0096, `on_transition`) by recording it through `POST /missions/{missionId}/operational-facts`; the stored row
  is the event and its `event_id` the event's identity. Its closed payload names the event type
  (`event: {namespace, type}`), its attempt (`attempt_id`), its provenance (`transition`, `action_index` in authored order, `definition`) and,
  optionally, the `authority` the writer acts under; `at` and `actor` record when and by whom. An action runs before
  the progression is recorded, so the fact names no transition row and stands whatever follows it, a later action
  failing or the progression refused. Events checks the form only; the fold knows the type and moves no state. A client generated from `13.0.0-rc.1` does
  not know the variant and refuses a served row holding one: upgrade clients and services together.
- Ledgers record the project they belong to (#461): a write may carry an `Activation-Id` header, the id of the Charter
  activation the writer's project works under, and the service stores it as the optional `activation_id` of every line
  the write appends, in both of a Mission's ledgers. Both histories and the event stream serve it as sent, so ledgers
  can be aggregated per project. Events never resolves it; a line without it says only that its writer named no
  activation, as in a project without Charter.
  - Move the clients and both services together: one that does not know `activation_id` refuses a line that carries it.

- Every release now also publishes to GitHub Packages (#472). The read service's and write service's jars and the
  contract bundles go to the Maven registry as `org.open-kitty.events:<name>:<ver>`. One container image per service,
  built from its linux natives for `linux/amd64` and `linux/arm64`, goes to
  `ghcr.io/open-kitty/spec-kitty-events/<service>:<ver>`, with a build-provenance attestation in the registry.
  - Nothing is rebuilt: each package is published from the release's own files, after the release exists. A Maven
    artifact therefore has its release asset's sha256 and is covered by the release's attestations.
  - The GitHub release is still the canonical distribution. The client wheels are only there, since GitHub Packages
    has no Python registry.
  - Recorded as ADR-0003's amendment of 2026-12-29 and in the release guide, "GitHub Packages".

### Changed

- `main` carries a development version between tags (#452). After each `v*` tag, a small pull request moves every
  contract module's `info.version`, and its `CHANGELOG.md` top heading, to the next `-SNAPSHOT`: `X.Y.Z-SNAPSHOT`
  after a release candidate `X.Y.Z-rc.N`, and `X.Y.(Z+1)-SNAPSHOT` after a final `X.Y.Z`. A change that needs a minor
  or a major raises it. `main` reopened `13.0.0-SNAPSHOT` after `v13.0.0-rc.1` this way, and moves to `13.0.1-SNAPSHOT` after this tag. Recorded in the release
  guide's "Cut a release" (step 8) and as an amendment of 2026-12-28 to ADR-0003.
- The docs site builds on `@open-kitty/doc-toolkit` 0.10.0 (was 0.9.1) and turns on page comments through the
  Open Kitty Discussions hub (#456). Its `validate` passes `--root ..`, since 0.10.0 keeps command paths inside
  the project root. Generated schema pages take no comments (`feedback: false`, written by
  `scripts/schema_pages.py`): a comment there could not reach the schema the page is rewritten from. The
  diagram cache key moves to 0.10.0 with the pin.
- The contributing guide asks you to sign off with the name you are known by in the project, not necessarily your
  real name, and accepts a GitHub no-reply address (#457). It links the organisation's guidance on the DCO, on
  adding a missing sign-off and on how sign-offs are kept when work lands. The DCO requirement is unchanged.
- A pull request lands with every review finding fixed on its branch, not only the blocking ones (#466; operator
  ruling of 29 December 2026, replacing that part of #326). A finding may be left out only if it takes significant
  effort, needs its own reviewable pull request or needs a significant operator decision. Each one left out is filed
  as an issue the same day and named in the pull request. Review in proportion to risk is unchanged.

### Fixed

- The Python clients generate at a final version (#475). The build gave the generator a final version, such as
  `13.0.0`, as a Groovy string rather than a `String`, and generation failed. A release candidate or a `-SNAPSHOT`
  never took that path, so the first final release found it in its rehearsal.

### Security

- The services run on Spring Boot 4.1.4 (was 4.1.1), so they ship Tomcat 11.0.30 and Jackson 3.1.9 instead of Tomcat
  11.0.24 and Jackson 3.1.5, which carried known advisories (#356): five critical in Tomcat, in features the services
  do not use, and seven high or moderate in Jackson, judged from the code (not
  tested) reachable only by a local client holding the bearer token.
- The three client wheels require `urllib3>=2.8.0` (was `>=2.7.0`), leaving out a urllib3 with three known
  advisories (PYSEC-2026-4175, -4176, -4177). The hashed lock `scripts/ci/python-client/requirements.txt` already
  pinned 2.8.1.

## [13.0.0-rc.1] - 2026-12-27

First release candidate of 13.0.0, the full architectural cut (#436, [ADR-0011](docs/adr/0011-events-becomes-java-only.md);
the Operator's ruling "Option C"). The Java services are the only Events implementation, the OpenAPI contracts are
authoritative, and consumers use clients generated from them; the Python Events domain package is retired, with no
transitional wheel. The tag `v13.0.0-rc.1` publishes, on GitHub only:
- the two services (`mission-status-api`, `command-cli`) as natives for linux-x64, linux-arm64 and windows-x64 and as jars;
- the contract bundles and tools of `mission-write`, `mission-status` and `service-launch`, all at `13.0.0-rc.1`;
- the three generated Python client wheels.

Backwards compatibility is not an objective of this release (ADR-0011). Every break is listed with its reason under
"Breaking" below and in [`COMPATIBILITY.md`](COMPATIBILITY.md), section 13.0.0; nothing here migrates Events 12 data.
Core S1b-α integrates this candidate before `13.0.0` is cut. It is the first release under the EUPL-1.2 or later
(`LICENSE`, `NOTICE`); every earlier release stays available under the MIT License. Every asset carries the
licence: the jars hold `META-INF/LICENSE` and `META-INF/NOTICE`, the two tarballs hold both at their root, the wheels in
their `dist-info`, and each contract states `info.license` (`EUPL-1.2+`); the natives, single executables, are
distributed under the EUPL-1.2 or later with `LICENSE` and `NOTICE` in the same release.

### Breaking

- **The Mission Status API serves records and factual views only** ([#380](https://github.com/open-kitty/spec-kitty-events/issues/380);
  Operator rulings of 25 December 2026, "Records + factual views" and "Require definition, we will not support
  12.x versions anymore"). Events remembers what happened; it does not decide what should happen. Every item below
  is an intentional behaviour change; the shapes the read routes serve in 13.0.0 are #436's entry ("One fold serves
  both services") and the
  [`mission-status` CHANGELOG](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-status/CHANGELOG.md).
  - **No coordination topology.** The service no longer resolves Core's coordination topology: `ReadDirResolver`
    (the stored `topology`, `coordination_branch`, `lanes.json` and the `.worktrees/<slug>-<mid8>-coord`
    directory) is removed, with its resolver cases and the coordination fixtures. Where the service reads a
    Mission's ledgers is #418's entry (ADR-0010).
  - **No Events 12 log is read.** The 12.x lane fold, the seed and force rules, the approved-departure lift and the
    implicit definition are removed. `force` and `reason` are served as written (Operator ruling of 25 December
    2026).
  - **No judgement in the overview.** Removed: `lifecycleStatus`, `progress`, `nextAction`, `statusLaneCounts`,
    `blockedCount`, `topology`, `lastActivityAt`, `acceptedAt`, `mergedAt` and `discardedAt` (no ledger records an
    acceptance, a merge or a discard as a row). A work package's state is its record: a transition applies when
    its `from_lane` names the state the record holds, and no row outranks another, so a review rejection gets no
    precedence over an approval and a stale rejection can no longer reopen completed work
    (open-kitty/spec-kitty#8177, #331).
  - **Removed routes.** `GET /api/v1/project`, the two artifact routes (`/missions/{missionId}/artifacts` and
    `.../artifacts/content`), and from the contract `/drift`, `/ops/invocations` and
    `/missions/{missionId}/work-packages/{wpId}/detail`. The service reads no `.kittify/` file, no git `HEAD` and
    no planning artifact any more.
  - **New routes:** `GET /api/v1/missions/{missionId}/history` (the Mission-level rows as recorded) and
    `GET /api/v1/missions/{missionId}/work-packages/{wpId}/history` (the rows the record keeps for the work
    package, applied or not, and the anomalies reported for it).
  - **A complete change feed.** `GET /api/v1/events` forwards every appended row, and `mission-dropped` says with
    a code why the stream stopped carrying a Mission; `status-transition` and `mission-lifecycle` are removed. A
    row's `at` is served as written.
- The Mission route of #402 widens response enums every `mission-write` route shares, so a client generated from an
  earlier `mission-write` contract meets values it was not generated with (a change to a closed response):
  - **`WriteRefusalReason` gains `stale_from_step`** (`409 TRANSITION_REJECTED`: a `NextStepIssued` or
    `MissionRunCompleted` whose `from_step` is not the Mission's recorded position; the detail is fixed text and
    deliberately names no step: the body never echoes row content) **and `stale_previous_event`**
    (`409 TRANSITION_REJECTED`: an `expectedPreviousEventId` that is not the Mission ledger's last `event_id`).
  - **`WriteRefusalCode` gains `LEDGER_UNPARSEABLE`** (`409`): the Mission's own ledger holds a complete line that
    is no Mission-level row of the Mission; nothing is written and the detail echoes no line. The read service
    reads the same ledger by the same rule (`ledger_unparseable`). A client routes a `409` on its `code`, never its
    status (Operator ruling of 26 December 2026): `TRANSITION_REJECTED` means re-read and decide again,
    `LEDGER_UNPARSEABLE` needs a correction by hand. The work-package routes follow in #431.
  - **`StatusLogRepairAck.quarantinedFile`** takes `mission.events.jsonl.torn` beside `status.events.jsonl.torn`,
    and **`StatusLogRepairAck.ledger`** (new, required: `status` or `mission`) echoes the ledger the repair acted on
    (Operator ruling of 26 December 2026), `status` when the request named none; the ack is closed, so a client
    that validates it must accept the member.
- A row of another Mission in either of a Mission's ledgers refuses every write and repair of it with
  `404 MISSION_NOT_FOUND` (#402; Operator ruling of 26 December 2026, "Write routes too"), as the read service
  answers 404 for the Mission on every route; such a write or repair was accepted before. One in the status ledger
  refuses a `mission-rows` write and a repair of the Mission's own ledger; one in the Mission's own ledger refuses
  every work-package write (unit, batch, annotation, fact) and a repair of the status ledger. The other ledger is
  read without its lock, before the ledger written is locked or read (a torn tail of that one does not hide the
  row); an absent or unreadable other ledger has nothing to contradict.
- The read service serves the Mission's own ledger of Mission-level rows (#402; Operator rulings of 25 December
  2026: factual projections only), `<storage>/<mission_id>/mission.events.jsonl`, which the write service's
  `mission-rows` route appends. The served shapes are those of the
  [`mission-status` contract](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-status/CHANGELOG.md):
  - **`missionPosition`** (on every `GET /missions` item and on `GET /missions/{missionId}`; schema
    `MissionPosition`): `{state: at|ended, step, event, eventId, at}` from the last `NextStepIssued` (at its
    `step_id`) or `MissionRunCompleted` (ended, from its `from_step`) of that ledger in record order, as written
    (an ended position counts as the step it ended from: ruled semantics, Operator, 25 and 26 December 2026); null
    when none is recorded, or when the ledger was not read, which `missionLedger` says. Nothing else is folded and
    no work-package state is read for it. A record, not a status: Events derives no next action, legality or
    completion from it.
  - **`missionLedger`** (`MissionLedgerState`: `read`, `unreadable`, `unparseable`): whether `missionPosition` was
    read from that ledger, so that a ledger that could not be read or holds a line that is no row never looks like
    one that records no move.
  - **A fault of the Mission's own ledger is its own.** It does not take the work-package ledger's routes with it:
    the overview, the work packages, their history and the stream are served, and only
    `GET /missions/{missionId}/history` refuses.
  - **A row of another Mission in either ledger makes the Mission unknown on every route** (Operator ruling of 26
    December 2026): the overview, the history, a work package and its history answer 404, the listing leaves the
    Mission out, and a stream stops carrying it, each with `mission_id_mismatch`. The write service refuses every
    write and repair of such a Mission (`404 MISSION_NOT_FOUND`; "Write routes too").
  - **`GET /missions/{missionId}/history`** serves the Mission ledger's rows as recorded, in record order; an
    unterminated last line is not yet written.
  - **A Mission is a storage folder that holds either ledger:** one recorded only through its own ledger is listed
    and served, its work-package ledger read as empty.
  - **Not yet:** `GET /events` does not carry the Mission ledger's rows: carrying a second ledger is a cursor
    decision, deferred to #425.
- The write service runs no git and resolves nothing from Core's layout (#404, Operator rulings of 25 December 2026, "Configured root" and "Events lock by the ledger"; the architect disposition of the same day). Where the ledgers are kept and how they are addressed is #418's entry below.
  - **No git.** `command-cli serve --git-common-dir <abs>` exits 2; the service is started on a root and a state directory instead (#418 gives the command line). `git rev-parse`, the separate-git-dir and submodule refusals and the `coordination_branch` refusal are gone. The single-instance lock, `endpoint.json` and `service.log` are in the state directory, and the handshake's `repositoryId` is the SHA-256 of the root's real path, no longer of the git common dir's ([`contracts/service-launch/LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md)).
  - **`mission-write`:** `RequestContext` loses `checkout`, `writeSurface` and `destinationRef`, and the `WriteSurface` schema goes; `DurabilityAck.statusCommit` is removed (the service commits and publishes nothing); the ten coordination, placement and commit refusal codes (`COORDINATION_REF_MOVED`, `COORDINATION_REF_CHECKED_OUT`, `COORDINATION_LEDGER_UNREADABLE`, `PROTECTED_BRANCH_REFUSED`, `DESTINATION_REF_NOT_FOUND`, `DESTINATION_REF_INVALID_SHAPE`, `DESTINATION_REF_NOT_LOCAL`, `COORDINATION_BRANCH_DELETED`, `OWNED_MISSION_PATH_REFUSED`, `BOOKKEEPING_COMMIT_FAILED`) are removed; `TRANSITION_REJECTED` (`stale_from_lane`) tells the client to re-read the record and decide again, never to retry the same row.
  - **The ledger's own lock.** The write service locks the ledger's own `<ledger>.lock` instead of Core's `<gcd>/spec-kitty-locks/<basename>.status.lock`. **A Core writer that still appends to a ledger directly is not excluded by the service**; under the Operator's "services only" ruling Core writes status rows through the service and its client. `StatusLogInteropTest`, the interop test against the pinned Core writer, is retired; `LedgerLockProcessTest` tests the new lock across processes.
  - **Torn tails on read.** An unterminated last line is not yet written: every read route serves the terminated rows and no longer answers `500 ledger_torn_tail`, so a read racing the write service's append is never refused. The read service takes no lock. A torn tail that persists is reported as a diagnostic (Operator ruling of 25 December 2026, "Add a diagnostic"): a read that finds the ledger's stamp (size, modification time, file, terminated length and last terminated line) unchanged since an earlier read that met the same unterminated line still answers 200 and writes `ledger_torn_tail` to the service log; the first read that meets it writes nothing.
- The services keep the status ledgers in their own storage, addressed by `mission_id` ([ADR-0010](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0010-events-services-keep-ledgers-in-their-own-storage.md), #418; Operator rulings of 25 December 2026, "Land #416, follow up", "Repository folder for now", "The service's own storage"). It replaces #404's caller-named ledger, which no release carried.
  - **Storage.** `command-cli serve --root <abs> --state-dir <abs> [--storage-dir <abs>] [--idle-timeout <s>]`: a Mission's ledger is `<storage>/<mission_id>/status.events.jsonl`, its lock the sibling `status.events.jsonl.lock`, and the storage defaults to `<root>/kitty-events`, a visible repository folder outside `.kittify/`. A storage directory that is a symbolic link exits 1; the service writes a `.gitignore` (`*.lock`, `*.torn`) into the storage at each start when it has none, syncs the storage and its parent at each start, and syncs the storage before the append that creates a Mission's ledger. A `--storage-dir` with a `.` or `..` segment exits 2. The read service reads the same storage (`mission-status.storage-dir`, same default). Neither reads `kitty-specs/` or `meta.json`, and on a per-Mission route a Mission's identity comes from its ledger's rows.
  - **Addressing.** A request names its Mission in the path only: `RequestContext` is `{actor}`, the read routes take no location parameter, and `422 WRITE_LOCATION_UNVERIFIED` and its response `PlacementRefused` are removed. Every row must carry the path's `mission_id` (`400 REQUEST_MALFORMED` otherwise). The first write of a Mission creates its ledger; a refused first write creates nothing.
  - **Root and state directory.** Core starts the service on the repository's main working tree with `--state-dir <git common dir>/spec-kitty-write-service`; the state directory records the root and storage it was first started with, and a start with others exits 3 (`STATE_DIR_ROOT_MISMATCH`). A state directory inside the storage, or an existing one other users can reach, exits 1.
  - **Listing.** `GET /missions` and the unscoped stream enumerate the storage's Missions; `MissionOverview` serves `missionId`, `mid8` and the record members (the `meta.json` members `slug`, `friendlyName`, `displayNumber`, `missionType`, `targetBranch` and `createdAt`, and `MissionDetail`, are removed), ordered by `missionId` descending (page cursor `v2`). A ledger holding a row of another Mission is left out (`mission_id_mismatch`) and is an unknown Mission on a per-Mission route.
  - **Served routes.** `GET /missions/{missionId}` (the listing's item) and `GET /missions/{missionId}/work-packages/{wpId}` (its entry; `409 ledger_unparseable` when the ledger holds a line that is no row, `500` when it cannot be read) are served.
- The write service mints every row's `event_id`, and a retry names an `Idempotency-Key` (#418; Operator rulings of
  25 December 2026 relayed on #402 and #418: "IDs aren't minted by the client, but by the events service and are
  returned on accepting a PUT / POST call", "All routes, in #418", "Yes, key on all routes", the key kept "In the
  row").
  - A request row carrying `event_id` or `idempotency_key` is `400 REQUEST_MALFORMED`. Under the ledger lock each
    row gets a ULID greater than every id of the ledger (the clock's millisecond and random bits, or the last id
    plus one), so a ledger's ids increase in append order; the acknowledgement's `eventIds` are the minted ids, per
    unit. Ids are capped at the 128-bit ULID range, and an `event_id` at or above 2^128 in a hand-edited ledger is
    ignored when the next id is minted.
  - The optional `Idempotency-Key` header on the five write routes (the four work-package routes and #402's Mission
    route) (1 to 128 of `A-Z a-z 0-9 . _ : -`) is stored as the `idempotency_key` of every line the write appends.
    How a keyed retry is answered is #436's entry ("Retries (FR-037)"): decided from the ledger, a write cut short
    completed once, other rows under the key `422 IDEMPOTENCY_KEY_REUSED` (new). The key names a whole batch.
  - `EVENT_ID_CONFLICT` and `BOOKKEEPING_DOUBLE_EVENT_ID` are removed with replay by `event_id`.
  - The write benchmark (10,000-row ledger, 50 acknowledged units, each under its own key) holds NFR-001: p95 106
    to 121 ms against 104 to 112 ms before the change, on the same host, budget 1 s.
- The read service (`mission-status-api`) gets the write service's launcher contract ([`contracts/service-launch/LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md), #434; Operator ruling of 26 December 2026, "Mirror write launcher"). The read/write split stays: Core launches two services on the same root and storage directory.
  - **Start.** `mission-status-api serve --root <abs> --state-dir <abs> [--storage-dir <abs>] [--idle-timeout <s>]`, the write service's command line. The keys `mission-status.project-root`, `mission-status.storage-dir` and `mission-status.port` are removed with no compatibility layer: any other command line, those keys and any `--server.*` or `--spring.*` property included, exits 2. Core names `<git common dir>/spec-kitty-read-service`, the sibling of the write service's state directory, and passes both services the same `--storage-dir`; the read service never creates the storage directory.
  - **Binding, lock, endpoint.** The state directory's `binding.json` pins the service, the root and the storage directory: another root or storage directory exits 3 (`STATE_DIR_ROOT_MISMATCH`), so a Core in a linked worktree, or one passing another storage directory, is refused by name, and so does the other service on the same state directory, so the two never share a lock or an endpoint file. One instance per state directory (a second exits 0). Once bound on a port the operating system picks, the service publishes `endpoint.json` with the write service's keys (`schema_version`, `host`, `port`, `token`, `instance_id`, `pid`, `protocol_versions`, `started_at`) and its file-safety rules, and the two keys both services now add (below). The exit codes are the write service's.
  - **Token.** Every route, an unknown path and the contract document included, takes `Authorization: Bearer <token>` from the endpoint file (the scheme name in any case); without it the answer is `401`, the shared Problem `token_invalid`, after the Host/Origin guard. The `mission-status` contract declares the bearer scheme `readToken` and the `401` on every operation; the published Python client sends the token given as `access_token`.
  - **Service routes and stop.** `GET /api/v1/handshake`, `GET /api/v1/health` and `POST /api/v1/shutdown`, the write service's three (the shutdown takes no protocol header: the read routes have one major). The service drains after a shutdown or `--idle-timeout` seconds (default 1800) without a request, ends its open event streams, removes its endpoint file and exits 0; an open event stream keeps it up. On `SIGTERM` it still removes its endpoint file. The handshake's `serviceVersion` is the build's `-PreleaseVersion`, as the write service's.
  - **Both endpoint files** (the write service's too) carry `contract` (`{"name": "mission-status" | "mission-write", "version": <the contract's info.version>}`) and `storage_dir` (the real path of the storage directory the service bound, forward slashes), so Core reads both with one reader.
  - **One launcher.** Both services run the launcher from one module, `service/launcher` (`:service-launcher`, package `org.speckitty.launcher`): the command line, the state directory, its binding and lock, the endpoint file, the token, the drain, the idle exit, the end of the process and the exit codes, moved from `command-cli` with their tests and coverage gates. The write service's command line, messages and exit codes are unchanged, and so is its behaviour except in two points both services share: its `binding.json` records the service too, so the read service on its state directory, or a `binding.json` written before this change (by development builds only, since #418), exits 3 until the file is removed; and its bearer check accepts the scheme name in any case (`bearer <token>`, RFC 9110), where it accepted `Bearer` only. (The in-process guard of the single-instance lock is now kept per state directory, by its real path, rather than once per process; a service process takes one lock, so only tests, which hold several, see the difference.) The moved tests that ran in the write service's native test image still do: command-cli's native test run compiles the launcher's tests tagged `native` into its image (170 tagged tests on the JVM twin; floor 160), and both services' `nativeSmoke` check the binary's owner-only state directory and endpoint file, a start on a held lock (exit 0) and one with another root (exit 3).
- **A state name is at most 64 code points and compared by code point** (#436, WP09; #386 item 2, Operator ruling Q-10; [`contracts/mission-write/CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/CHANGELOG.md)). `StateName` (a transition's `to_lane`, a subtask status, a progression's `from_state` and `transition.to`) and `TransitionRow`'s `from_lane` take `maxLength: 64`, counted in Unicode code points. The write service refuses a longer name (`400 REQUEST_MALFORMED`), and both services read a stored line holding one as unparseable (`409 LEDGER_UNPARSEABLE`, `ledger_unparseable`). Names are equal exactly when their code points are: no Unicode normalisation, no case folding. No state name Core writes today is longer than 13 characters.
- **Every contract pattern ends with the anchor guard `(?![\s\S])`** (#436, WP09; #386 item (b), Operator ruling Q-15; the contract CHANGELOGs). Every `pattern` of `mission-write`, `mission-status` and `service-launch` ends with `(?![\s\S])` in place of a bare `$`, which Python's `re` and Java's `Matcher.find` also match before a final line break. The generated Python clients now refuse a value with a trailing line break (a Mission id, a state name, a work-package id, a time, an idempotency key), as the services already did; no other value changes form.
- **The launch routes are their own contract, `service-launch`** (#436, FR-035). [`contracts/service-launch`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/openapi.yaml) holds `GET /handshake`, `GET /health` and `POST /shutdown` for both services, the `endpoint.json` schema ([`schemas/EndpointFile.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/schemas/EndpointFile.yaml)) and one [`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md), merged from the write service's and the read service's. `mission-write` and `mission-status` carry ledger routes only, and the read service's served contract document no longer lists the three routes. The services serve them unchanged, at the same paths.
  - **Breaking for a generated client:** the `mission-write` and `mission-status` clients lose their `ServiceApi`. The handshake, the health and the shutdown come from the new wheel `openkitty-events-service-launch-client` (`openkitty_events_service_launch_client`), which every release ships beside the two others; `POST /shutdown` there takes the `Spec-Kitty-Write-Protocol` header as optional (the write service requires it, the read service takes none).
  - `LAUNCHER.md` states the bearer rule for both services: the scheme name is case-insensitive (RFC 9110), the token is compared exactly.
  - `ProtocolVersion` moves to `contracts/_shared/`; its form is unchanged.
- **Every contract module carries the release version** (#436, FR-052; Operator ruling "Full lockstep"). `mission-write` (`1.0.2-SNAPSHOT`), `mission-status` (`1.0.1-SNAPSHOT`) and the new `service-launch` are all `13.0.0-SNAPSHOT`, then `13.0.0-rc.N`, then `13.0.0`; the per-module `1.0.Z` line is closed, and the generated clients' versions move with it (`13.0.0.dev0` on `main`). [`contracts/versioning-and-compatibility.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/versioning-and-compatibility.md) states the rule and the "adds only in a major" rule: the generated clients refuse an unknown member of a closed response, so a member added to a served closed form waits for a major release unless it goes into a declared open object. `breaking_check.py` and `release_check.py` refuse a module on another version (`VERSION_NOT_LOCKSTEP`).
- **The write protocol's major is `2`** (#436, FR-052). The write service speaks major `2` only: its handshake and endpoint file list `[2]`, and a write, repair or shutdown with `Spec-Kitty-Write-Protocol: 1` is refused with `400 PROTOCOL_VERSION_UNSUPPORTED`. A client negotiates `2` from the handshake. The read service's major stays `1`.
- **Typed Mission-level rows, one envelope of 33 variants** (#436, WP08; #432; [`contracts/mission-write/CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/CHANGELOG.md)). Every item is breaking:
  - **One row form, `MissionRow`.** `POST /missions/{missionId}/mission-rows` takes `MissionRow`s, a `oneOf` of 33 closed variants (`StepTransitionRefused` among them, #436 WP09's entry) told apart by `event_type`, each the envelope `event_type`, `mission_id`, `at`, `definition` and its own closed `payload`. The journal, lifecycle and decision envelopes are gone: `row_version`, `timestamp`, `aggregate_id`, `aggregate_type`, `schema_version`, `project_uuid` and `project_slug` are refused, and `mission_id` and `definition` move from the payload to the envelope. The 29 types of the Mission ledger stay (the ten with no Core writer as enablers); `RetrospectiveCaptured`, `RetrospectiveCaptureFailed` and `RetrospectiveSkipped` are added (without `lamport`, `wp_id`, `force`, `execution_mode` and `schema_version`). `MissionNextInvoked` (retired) and `ProjectInitialized` (a project-level row) are refused as unknown types.
  - **`FollowUpRecorded`** is a commit with its `commit_sha` or a pull request with its `pr_number` (`FollowUpCommit`, `FollowUpPullRequest`), never both or neither.
  - **Open and closed.** Only `cleared_merge`, `significance_score`, the items of `actual_participants` and the Retrospective rows' `policy_source` hold the writer's own members; every other object is closed, and `DecisionTimeoutExpired`'s `raci_snapshot` is the typed `ResolvedRaciSnapshot`.
  - **The stored line.** A Mission ledger line is the JCS form of `StoredMissionRow`, `{event_id, idempotency_key?, sent_at, row}`, `row` the request's row unchanged, as a work-package line is. A flat Mission-level line of 12.x or an earlier 13.0.0 snapshot is no row: both services refuse such a ledger (`LEDGER_UNPARSEABLE`, `ledger_unparseable`); there is no upcaster.
  - **Validated against the contract.** The write service validates the request against `MissionRowsRequest` (networknt, JSON Schema 2020-12) and reads no schema from the Python package; a row not of its form answers `400 REQUEST_MALFORMED` with a fixed detail and `#/rows/<index>`. `at` is the occurrence time, checked for its profile and the calendar, never against the service clock.
  - **Record order and retries.** The Mission's position is the last move in `event_id` order (lines that share an id and differ move nothing), and `expectedPreviousEventId` names the greatest `event_id`. A keyed retry follows FR-037 as on the work-package routes: a write cut short is completed once instead of refused.
  - **The read service** serves each record of `GET /missions/{missionId}/history` in the stored form, as on the work-package history routes.
- **One fold serves both services, and the read contract serves its projections and the stored lines as written** (#436 WP04, #440). `LedgerFold` in `domain-model` implements F0–F14 in ascending `event_id` order for the write service's continuity check and every read route; `WriteFold`, `StatusReducer`, `ReferencedFold`, `EventOrdering`, `CanonicalKey` and the `Py*` classes are deleted. One line reader (F0) decides what a ledger line is, on both sides: a blank line is skipped and counted, a line that is no stored row of a known kind is unparseable (`409 LEDGER_UNPARSEABLE` on a write, `409 ledger_unparseable` on a work-package read route, `ledger: unparseable` in the listing). Any other exception is a defect: `500 SERVICE_FAULT` on a write or repair, `500` on a read, never `409` (#440).
  - **Breaking for every read client** ([`contracts/mission-status/CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-status/CHANGELOG.md)): record order (`event_id`, not `at` or file order); no line position (`seq`) is served anywhere (Q-4); history items are the nested stored form (`{event_id, idempotency_key?, sent_at, row}`), typed by the `mission-write` row schemas and unredacted, and JCS-equal duplicates are served as one record; new `WorkPackageState` and flat `MissionOverview` shapes, the overview counting an unparseable ledger's unreadable lines (`unparseableLines`, `missionLedgerUnparseableLines`); the history cursor is the last served record's `event_id` (`after`/`next`, opaque) with `limit`, a new all-work-packages history route and Mission history with `eventType` and `order`; the stream sends one `row` event per appended line.
  - **Removed:** the three-handle `Actor`, `reviewVerdict`, and the read service's redaction with its `leak-patterns.json` (ADR-0010 D-8 amended: no redaction; do not publish ledgers).
  - **Conflicting duplicate identities are marked, not resolved by line position:** lines that share an `event_id` and differ fold none of them, are served as no record, are reported by their `event_id`, and mark the work package (`conflicts`), the overview and the Mission position (`missionPositionConflicts`). JCS-equal duplicates fold once.
  - **The read side reads what a newer writer stores where the contract is open:** an operational fact of an unknown `fact_type` or closed value is served as written and reported (F13); `ReadRefusalCode` and `FoldAnomalyReason` are open enums. Claim slots come from annotations only (FR-038).
  - The golden ledgers move to `service/event-log/src/test/resources/ledger-goldens` (one per fold rule and refusal), served over HTTP by `LedgerGoldenTest`.
- **The event stream resumes from an `event_id`; no byte position is served** (#436 WP04, Q-6, "event_id outward"; [`contracts/mission-status/CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-status/CHANGELOG.md)). **Breaking for every stream client:** a row event's SSE `id` is its `event_id`, and `Last-Event-ID` and `streamCursor` take an `event_id`; the overview's `streamCursor` is the `event_id` of the last line of the work-package ledger, a string (was the `{offset, invariant}` object); for a ledger with no row it is the all-zero ULID `00000000000000000000000000` (Q-7, "Zero ULID"), and it is null only when the ledger was not read. A resume delivers the rows appended after the line holding that `event_id`; a resume from the all-zero ULID delivers every row of the ledger from the start, whatever it holds, never a `log-truncated` reset, so a client that read an empty overview and then connects misses no row (the write service never mints that id). An `event_id` the ledger does not hold opens the stream with `log-truncated` (new reason `unknown_event_id`) instead of a refusal; `log-truncated` loses `detectedAtOffset` and its reset `streamCursor` is null. A cursor that is no `event_id` is `400 invalid_stream_cursor`. **Removed:** the `offset:digest` text form (`StreamCursorString`), the `{offset, invariant}` `StreamCursor` object, the refusal codes `negative`, `misaligned`, `out_of_range` and `content_mismatch` and the stream's `409` answer, and the replay of a whole ledger from offset 0 (a client with no cursor connects live; the all-zero ULID replaces it). The read service keeps the position after recently served lines by `event_id` (bounded) and reads from it when that line still hashes to it, and scans the ledger otherwise.
- **Every write carries a `Sent-At` header, stored as `sent_at`** (#436 WP04, Q-5; [`contracts/mission-write/CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/CHANGELOG.md)). The five write routes (not the repair) require `Sent-At`, the client's claim of when it sent the write, in the form of `at`; a missing or malformed value is `400 REQUEST_MALFORMED`. The service stores it as the `sent_at` of every line the write appends (`StoredWorkPackageRow`, `StoredMissionRow`: `{event_id, idempotency_key?, sent_at, row}`), serves it as sent, never compares it with its clock or with `at`, and no projection uses it. It is no part of a retry's equivalence: a keyed retry with a fresh `Sent-At` is recognised, its stored lines keep the first attempt's value, and lines appended to complete a prefix carry the retry's. A stored line without `sent_at` is unparseable. `recorded_at` is removed from the four DecisionPoint rows and `FollowUpRecorded`. Generated clients take `Sent-At` as a required argument of each write operation.
- **`contracts/lint/ruleset.yaml`:** `response-schema-closed` no longer flags an `x-open` object.
- **The Python Events domain package retires** (#436, WP05; [ADR-0011](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0011-events-becomes-java-only.md)). This is the last entry of the package line. `src/spec_kitty_events/` is deleted whole: the Pydantic models and event-type constants, the generated JSON Schemas and `generate.py`, the producer contract (`registry.json`, `data/`, `composed/`, `envelope.read.schema.json`, its fixtures and the total-order cases), the conformance package with its fixtures and the packaged gate (`pytest --pyargs spec_kitty_events.conformance`), the reducers (the status diary, the dossier and `reduce_mission_dossier`), the persistence helpers and the Python upcaster. Its tests, its pytest-bdd scenarios and the schema and corpus generators (`scripts/generate_fact_data_schema.py`, `scripts/generate_upcast_corpus.py`, `scripts/conformance/`) go with it, and so do the Java binding (`java/`, which held only the Java upcaster) and the 347-case upcast corpus. No transitional wheel or adapter is published. Consumers use the OpenAPI contracts under `contracts/` and the Python clients each release ships; a ledger written for Events 12 is read with a 12.x release of the package or a `service-v*` release up to `service-v0.1.0-rc.5`. The CloudEvents type registry moved to `contracts/cloudevents/` (see the service line's entry). The interim notice that the unreleased package no longer described the services' wire (#436, WP03) is removed with it, and so are `contracts/lane-vocabulary.md`, `contracts/total-order.md`, `scripts/check_version_not_amended.py` (#180) and the version line `tests/test_compatibility_doc.py` pinned to `__version__`. `pyproject.toml` and `uv.lock` now describe the development tooling only. The package's local test image (`Dockerfile`) is removed, and with it `SECURITY-POSITION.md`, which was kept only because that image copied it; Core's security position is Core's own file.
- **CloudEvents is a convention of the contract, with its registry in `contracts/cloudevents/`** (#436, WP05, FR-031; [ADR-0001](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0001-cloudevents-envelope.md) amended, [ADR-0011](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0011-events-becomes-java-only.md)). The envelope schema (`contracts/cloudevents/envelope.schema.json`, `$id` `urn:org.open-kitty:schema:envelope.v2`) and the type registry (`contracts/cloudevents/registry.json`) are written by hand and moved out of the retired Python package. The registry holds one type per stored row form, 36 in all: the three work-package kinds and the 33 Mission-level variants under their type names, with `org.open-kitty.run.step.refused.v2` new for `StepTransitionRefused`. An entry's `dataschema` is a `$ref` to its stored-row component (`StoredWorkPackageRow`, `StoredMissionRow`) and its `row` a `$ref` to the variant, so `data` is the stored row as the ledger holds it and no schema is copied. Breaking for any reader of the 12.x convention: the per-type `data` schemas, the `composed/` rows, the read profile, the legacy shapes, the `dataschema` URN base, the `schemaversion`, `lamportclock` and `nodeid` attributes (record order is the ULID `event_id`, carried as `id`; Operator ruling of 27 Dec 2026) and the project scope (`project.initialized.v1`, and `wp.review.rolledback.v1`, which is no stored form) are gone, and `source` names a Mission only. No route speaks CloudEvents, and the Python and Java upcasters are retired. `contracts/tools/cloudevents_check.py`, run with the contract tools and by `:contracts:check` (so by `verifyAll`), proves that every registry `$ref` resolves and that every stored form has exactly one type; `citation_check.py` retires with the package its citations mostly resolved into.
- **One release line, `v*`** (#436 WP07; the Operator's ruling "One v13.0.0 line"; ADR-0003, amendment of
  2026-12-27). A `vX.Y.Z[-pre]` tag publishes, on GitHub only and never on PyPI, the natives of both services for
  linux-x64, linux-arm64 and windows-x64 (no macOS: a Mac runs the jar, not qualified there), their JVM jars, the
  contract bundles, the contract tools and the three client wheels, each with its `.sha256` and a provenance
  attestation, all at one version: every contract module's `info.version` is the release version. The order is
  `v13.0.0-rc.1`, Core's integration, further release candidates if needed, then `v13.0.0`.
  - The `service-v*` line has ended; its releases stay as published and its notes stay in `service/CHANGELOG.md`.
    ADR-0004 (two independent lines) is superseded. Pin a `v*` tag and each asset's sha256 instead of a `service-v*`
    tag; the asset names are unchanged apart from the version.
  - `conformance-fixtures-<ver>.tar.gz` is no longer an asset: what it staged retired with the Python package.
  - The release notes are one section of `CHANGELOG.md`: `scripts/changelog.py collect --version` folds both
    fragment folders into it; `--service-version` is gone.
  - The release environment admits `v*` tags and a tag ruleset protects them, once the Operator has applied both
    settings (before the first `v13` tag); the daily release-protection audit expects them, and it audits the `v13`
    and later releases as it audited the `service-v*` ones.
- **The Events 13 wire: typed work-package rows, nested stored rows, JCS lines and `event_id` record order** (#436, WP03; [ADR-0012](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0012-events-13-wire-semantics-record-order-and-factual-projections.md), [`contracts/mission-write/CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/CHANGELOG.md)). Every item is breaking:
  - **The stored line.** A work-package line is the JCS form (RFC 8785) of `{event_id, idempotency_key?, sent_at, row}` (`sent_at` from the `Sent-At` header, #436 WP04's entry), `row` the request's row unchanged (`StoredWorkPackageRow`). Both services read every line by one rule: I-JSON, compared as JCS, a valid non-JCS line read. A flat line of 12.x or of an earlier 13.0.0 snapshot is not read as a work-package row (both services refuse such a ledger as unparseable; there is no upcaster).
  - **Typed, closed rows.** `WorkPackageRow` is a `oneOf` of `TransitionRow`, `AnnotationRow` and `OperationalFactRow` on `kind`; every form is closed except `policy_metadata`, `evidence`, `review_result` and `review`. An undeclared member, whatever its name, a request row with an `event_id`, a duplicate member, a non-finite number or an unpaired surrogate is `400 REQUEST_MALFORMED`. Fact payloads and their values are closed; `AuthorityBasis` is replaced by `AssertedAuthority`/`VerifiedAuthority`.
  - **`TransitionUnitRequest`** `{transition, annotation?}` replaces `TransitionUnit`: a claim is recorded only by its annotation; a transition carries none.
  - **`AnnotationRow` gains `policy_metadata` and `authority`**, recorded as written and projected into no slot, also on a terminal work package.
  - **Record order is `event_id`; `at` is occurrence time.** Continuity folds in `event_id` order; lines that share an `event_id` and differ as JCS are a conflict of which none folds (#438). `at_regressed` and the check of `at` against the service clock are removed: a delayed observation is recorded.
  - **Retries (FR-037).** A keyed retry is decided from the ledger: equal rows append nothing, a write cut short is completed once, anything else is `422 IDEMPOTENCY_KEY_REUSED`; an unkeyed retry appends again. `DurabilityAck` is `{eventIds}`: `fsynced`, `appendedLines` and `replayed` are removed, so the answers are byte-identical.
  - **Refusals.** The reason is a `reason` member (`stale_from_lane`, `stale_from_step`, `stale_previous_event`); `WriteRefusalCode` and `WriteRefusalReason` are open enums; `SERVICE_FAULT` (500) is added for a defect.
  - **Host values are served as sent** (ADR-0010 D-8, amended): an actor's `profile_source` is the writer's vocabulary, no longer checked against `profile` or a closed list.
  - **Status-log repair** quarantines every torn tail to `<ledger>.torn`; it no longer completes a torn line.
  - **The Python-parity write path is gone**: the row sanitizer, the Python float and `json.dumps` encoders, the canonical key of transitions and their parity tests (FR-027).
  - **The generated Python clients** refuse an unknown member of a closed form and an unknown value of a closed enum (only `WriteRefusalCode` and `WriteRefusalReason` keep one), and keep absent apart from `null`.

### Migration

- For Core's clients (#402, #427, #428): write every Mission-level row through
  `POST /missions/{missionId}/mission-rows` (`MissionsApi.record_mission_rows` with a `MissionRowsRequest` in the
  generated Python client), in the `MissionRow` forms of the `mission-write` contract, naming the Mission in each
  row's `mission_id`, sending no `event_id`, and sending an `Idempotency-Key` and `Sent-At`. The client changes are
  listed in `docs/guides/python-client.md`.
  - **On `409 stale_from_step`**, re-read the Mission's `missionPosition` (`GET /missions/{missionId}`): the
    refusal names no position. Decide again from it and write a new move; never retry the same row.
    `stale_previous_event` is answered only to a request that names an `expectedPreviousEventId`.
  - **On `409 LEDGER_UNPARSEABLE`**, the Mission's own ledger holds a line that is no Mission-level row of the
    Mission. No repair corrects it (`status-log-repairs` with `ledger: mission` handles a torn last line only):
    correct the line in `<storage>/<missionId>/mission.events.jsonl` by hand, with the services stopped.
  - **Missions in flight at the upgrade** (Operator ruling of 26 December 2026: "both, the default being: 'finish
    your open work before upgrading'. The 'log them again' path being documented, as consumer guidance, but not
    automated"): finish a Mission's open work before upgrading. A consumer that must carry a pre-13 Mission across
    may log it again through the Mission route: its first move is a `NextStepIssued` with `from_step: null` and
    `step_id` the step the Mission is at, with the frozen definition reference if it has one, otherwise a
    `user-defined` marker labelled as re-logged. The services re-log nothing
    ([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md#missions-in-flight-at-the-upgrade-their-mission-level-rows)).
- For Core's launcher and client (#404): stop passing `--git-common-dir` (#418's entry below gives the command line), compare the handshake's `repositoryId` with the SHA-256 of the root's real path, write every status row through the service (its lock is no longer Core's), and on `409 TRANSITION_REJECTED` (`stale_from_lane`) re-read the record and decide again. The Python write client loses `RequestContext.checkout`, `RequestContext.write_surface`, `RequestContext.destination_ref`, the `WriteSurface` class and `DurabilityAck.status_commit`.
- For Core's launcher and clients (#418): start the write service with `serve --root <main working tree> --state-dir <git common dir>/spec-kitty-write-service` (the first `worktree` of `git worktree list --porcelain`, so every worktree reaches one service), and the read service with the same root (#434 gives its command line). Send `context` as `{"actor"}` only, name the Mission in the path and in every row's `mission_id`, and send no `event_id`: read the ids from the acknowledgement (a fact's `lane_event_id` is the id answered for that lane row). Send `Sent-At` and an `Idempotency-Key` with every write, so that a retry is safe, and reuse it only to retry that write with byte-identical rows (`at` included: a re-stamped `at` is `422 IDEMPOTENCY_KEY_REUSED`). The generated Python clients' changes are listed in `docs/guides/python-client.md`.
  - **No migration; finish open Missions first; Core does not seed** (Operator decision of 25 December 2026, "No migration, Core seeds", superseded 26 December 2026 where it describes Core's behaviour: "Ask Events to reword"). Events does not read or move the ledgers under `kitty-specs/`, and they are not served. The default is to finish open Missions before upgrading; Core 4.0 closes and keeps a Mission made by an earlier Core (FR-010, open-kitty/spec-kitty#8581). Only `agent mission create` writes a Mission's first row: for a `mission_id` with no ledger, Core refuses (`MISSION_LEDGER_NOT_FOUND`) and writes nothing. After the upgrade, a Mission already in progress has no rows in the storage. Seeding is consumer guidance only, never automated: a consumer that must carry such a Mission across writes, through the service, one seed row per work package, a lane transition from `from_lane: null` to the state the work package is in. The seed records a transition that did not happen as such; it marks where the record starts in the new storage, and it is indistinguishable from a real transition except by its `reason`.
    - Seed every work package that should stay visible, settled ones (`done`) included. An unseeded work package is absent from the read model, and a later transition from the state it had (a reopen, say) is refused (`409`, `stale_from_lane`).
    - Give the seed `at`: the time of seeding (now); `actor`: the actor performing the seeding; `reason`: a fixed text, such as `seeded at the 13.0.0 upgrade`.
    - Point an operational fact's `lane_event_id` at the seed's id or a later one, from the acknowledgement; an id from the old ledger is reported as `lane_event_id_unknown`.
  - **The user commits `kitty-events/`** with their ordinary commits; neither Core nor the service commits it. The service writes a `.gitignore` into it that leaves out the lock and quarantine files (again at a start that finds it deleted). Git takes no lock: a checkout, reset, stash, pull or merge that rewrites the folder while the service writes can lose acknowledged rows, and a merge can conflict or leave ids out of order; a conflicted merge leaves conflict markers, the Mission is then unreducible, and writes to it are refused until the file is fixed by hand. The standing rule is to keep the ledgers in a dedicated ledger worktree and commit them frequently. **The default storage, `<main working tree>/kitty-events`, does not follow that rule**: the dedicated worktree is opt-in (Operator decision of 26 December 2026, "Opt-in, documented"). Create the ledger worktree, then start the write service with `--storage-dir <ledger worktree>/kitty-events` and the read service with the same `--storage-dir`, before the write service's first start: `binding.json` pins the storage, and a start with another exits 3 (re-binding: stop the service, move the ledgers, remove `<state-dir>/binding.json`; `LAUNCHER.md`).

### Added

- The release workflow checks the release notes and the contract versions before it builds (#314): on a `v*` tag
  push, `service-release.yml` refuses the tag unless `scripts/changelog.py release-check --version <ver>` and
  `contracts/tools/release_check.py --release-version <ver>` pass (the version's `CHANGELOG.md` section, no pending
  fragment, every contract module at exactly the tag's version with its heading). A rehearsal only warns.
- `service.yml` runs the contract checks on every pull request that touches `contracts/` (#151, the runner part):
  `breaking_check.py` against the latest final `v13` or later release tag (a release candidate is never a baseline,
  the Operator's ruling Q-27; before the first final one every module reports its initial line) and `release_check.py`. The job is advisory: `service-gate` does not need it. The rest of #151 stays open.
- `breaking_check.py` prints every finding, with no cap of 20 lines per kind (#403), and takes its baseline from the
  latest final `vX.Y.Z` tag of the release line instead of a per-module `contract-<module>-v*` tag.
- Each release publishes a Python client generated from each service contract, as a wheel with its `.sha256` (#388,
  Operator decision of 2026-12-24): `openkitty_events_mission_status_client-<version>-py3-none-any.whl` and
  `openkitty_events_mission_write_client-<version>-py3-none-any.whl` (distributions
  `openkitty-events-mission-status-client`, `openkitty-events-mission-write-client`), and the launch client of
  #436's `service-launch` entry. Core installs them in place of its hand-written `write_service_protocol.py` shapes
  ([ADR-0002](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0002-events-domain-owns-its-services.md),
  amended 2026-12-24). Consumer guide:
  [Python client of the services](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/guides/python-client.md).
  The wheels are on no package index and never on PyPI.
  - A wheel is versioned with its contract's `info.version` in PEP 440 form, which is the release version
    (`13.0.0-rc.1` is `13.0.0rc1`). The asset table of
    [ADR-0003](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0003-gradle-build-and-service-release-line.md)
    lists them; `SHA256SUMS`, the attestation and the publish job cover them as every other asset.
  - A wheel's name does not identify its bytes. They depend on the contract and also on the generator pin, the
    templates and model view in `contracts/build.gradle`, the generator options, the packer, `LICENSE` and `NOTICE`. Identify
    a client by the release tag and the wheel's sha256, and reinstall when the pin moves
    (`pip install --force-reinstall` or a fresh virtual environment). Within one commit the build is reproducible:
    CI packs the wheels twice on Linux and requires the same bytes; that is not guaranteed across generator
    versions.
  - A release refuses any contract whose `info.version` ends in `-SNAPSHOT`, with `SNAPSHOT_RELEASE_REFUSED`, in
    the gate of the tag run and the rehearsal before anything is built, and again when the assets are assembled
    (Operator decision of 2026-12-24, "Finalise contracts on release"), so a snapshot's wheel is never published.
  - Generated from the released bundle by `./gradlew :contracts:pythonClient_<module>` with the
    openapi-generator Gradle pins and Charter's Python options, and packed with the standard library only by
    `scripts/release/python-client-wheel.py`. What the clients refuse and keep (closed forms and enums refused,
    open objects and open enums kept) is #436's entry and the guide's.
  - No generated type name is numbered: each titled object schema of the bundle is one class named after its
    title. The generator is given a model view of the bundle (`pythonClientView_<module>`) with each such schema
    once under its title; two occurrences that differ in substance fail the build until the contract gives one a
    distinct title. The packer refuses a client with a model class whose name ends in a digit
    (`NUMBERED_MODEL_NAME`).
  - `service.yml`'s `gradle` job generates the clients twice and requires the same wheel bytes, installs them
    offline over hashed, pinned requirements (`scripts/ci/python-client/requirements.txt`) and drives the jars it
    built through them (`scripts/ci/python-client/check.sh`). `scripts/release/service-release-assets.sh` runs
    `python-client-wheel.py verify` on each wheel for its bundle's version: its file name and version, METADATA
    and WHEEL, a self-consistent RECORD and no numbered class name. That the wheel was generated from the bundle
    rests on the release run's artifacts and attestation.
- The write service records Mission-level rows (#402; Operator rulings of 25 December 2026: Events is a ledger,
  continuity is by state and per Mission, the expected tail is optional). `POST /api/v1/missions/{missionId}/mission-rows`
  (`recordMissionRows`, contract `mission-write`) takes `MissionRowsRequest` (`rows`: 1 to 64 Mission-level rows,
  written together or not at all; `context`; optional `expectedPreviousEventId`) and appends them to the Mission's
  own ledger, `<storage>/<mission_id>/mission.events.jsonl`, with its own lock `mission.events.jsonl.lock`, beside
  and independent of the work-package ledger. The answer is one `DurabilityAck` with the minted `eventIds` in row
  order; `Idempotency-Key` and `Sent-At` work as on the other routes. The row forms are #436's `MissionRow` entry;
  the refusals and enum values the route adds are listed under Breaking.
  - **Mission continuity.** Only `NextStepIssued` and `MissionRunCompleted` move the Mission. The ledger's last
    `NextStepIssued` (at its `step_id`) or `MissionRunCompleted` (ended, from its `from_step`) in record order is
    the Mission's recorded position; a new move's `from_step` must equal it: a `NextStepIssued`'s null only when
    none is held; an ended position counts as its step (ruled semantics, Operator, 25 and 26 December 2026). Within
    one write each move is checked against the position the earlier moves leave. A back-edge and a move after the
    end are recorded; no step graph is known. The other rows are checked on form only: no phase order, decision
    ordering, resolve-once rule or finality, and none moves the position.
  - **One rule for a ledger line, shared with the read service:** a complete line that is no Mission-level row of
    the Mission refuses the write (`409 LEDGER_UNPARSEABLE`) and appends nothing; a row of another Mission is
    `404 MISSION_NOT_FOUND`, in this ledger or in the Mission's work-package ledger (Operator ruling of 26 December
    2026, "Write routes too"; listed under Breaking).
  - **Repair of the Mission's own ledger.** A torn last line of `mission.events.jsonl` refuses every Mission-level
    write (`500`, nothing written), as a torn work-package ledger refuses a work-package write.
    `POST /missions/{missionId}/status-log-repairs` takes an optional `ledger` (`status`, the default, or
    `mission`), and with `mission` completes a tail that is one Mission-level row of the Mission or quarantines any
    other to `mission.events.jsonl.torn`. A complete line that is no row is not repaired: the repair reports
    `readableAfterRepair: false` and the line is corrected by hand.
- **The 13.0.0 contract additions of 27 December** (#436, WP09; Operator rulings Q-8, Q-9, Q-11 and Q-13; [`contracts/mission-write/CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/CHANGELOG.md)). Each added member is optional, recorded and served as written, and read by no projection, and a row without it is unchanged; one row variant is new (the last item):
  - **`agent` and `model` beside `actor`** (#261) on the 13 Mission lifecycle rows whose payload carries the handle `actor` (`MissionCreated`, `MissionStarted`, `MissionClosed`, `MissionCompleted`, `MissionCancelled`, `PhaseEntered`, `SpecifyStarted`, `SpecifyCompleted`, `PlanStarted`, `PlanCompleted`, `TasksStarted`, `TasksCompleted`, `WPCreated`): the harness and the model as the harness reports it, text or `null`, never inferred.
  - **`authority`** (#429) on `NextStepIssued`, `NextStepAutoCompleted` and `MissionRunCompleted`: the `AuthorityRecord` of a work-package transition, asserted or verified against its source.
  - **`guard_outcomes`** (#393) on `NextStepIssued` and `MissionRunCompleted`, the rows that record a step transition taken: a list of `GuardOutcome`, now a schema of its own that `ProgressionOutcomeFact` shares, its form unchanged.
  - **`StepTransitionRefused`** (#393, Q-13), a 33rd Mission row variant: a step transition refused because no guard set passes, `{run_id, from_step, event, actor, guard_outcomes, authority?}`, with `NextStepIssued`'s `from_step`, `event` and `actor`, `guard_outcomes` required and never empty, and the optional `authority`. Core may write it when it refuses; it moves no position and has no continuity check.
- The required `acceptance` check now covers the read service (#436, landing review): three `@jvm-only` scenarios
  under `tests/scenarios/status-read/` (a Mission's overview, a work package's history paged by its cursor, and the
  event stream resumed from the all-zero ULID), bound by a new `:mission-status-api` runner that `./gradlew scenarios`
  runs against the read service over HTTP.

### Changed

- **The services' Gradle group is `org.open-kitty`**
  ([#332](https://github.com/open-kitty/spec-kitty-events/pull/332)). It was
  `org.speckitty.missionstatus` for the mission-status service and `org.speckitty.commandcli`
  for the command CLI. Neither is published to a Maven registry, and the Java package names
  are unchanged. The copyright holder is Open Kitty Community (`NOTICE`).
- The required `acceptance` check installs its test, lint and build tools from `uv.lock`
  (`uv sync --frozen`), not unpinned from the package index. A new upstream release, such as
  mypy 2.5.0 on 2026-12-16, can no longer change what the check runs (#337, #341). The unused
  `candidate_*` and `verification_profile` inputs of `.github/workflows/acceptance.yml`, left
  over from the retired cross-repo harness, are removed.
- The whole-suite `ci` workflow runs `make test-full` from its own checkout on a GitHub-hosted
  runner. It no longer depends on a Blacksmith runner (none had been acquired since 2026-12-03),
  the former org's `spec-kitty-factory-ci` App, or a clone of `spec-kitty-planning`, so it posts
  no `[ci]` verdict comment: the run's result is the verdict. The PR-lane canary
  (`ci-pr-lane-canary.yml`), which only checked that verdict lane, is retired (#341).
- A newer push to a pull request cancels that PR's superseded docs build, as the other PR
  workflows already did; a Pages publish is never cancelled (#341).
- The documentation site's canonical URLs and the README's links name
  `open-kitty.github.io/spec-kitty-events`; the former `spec-kitty.github.io` address no longer
  serves the site (#341).
- The release and verification commands in the service guides name `open-kitty/spec-kitty-events`,
  including the `gh attestation verify --signer-workflow` identity that releases built after the
  move are signed with (#341).
- Known limitation: the attestations of the `service-v0.1.0-rc.1` to `rc.4` prereleases, built
  before the move, are not found under `open-kitty/spec-kitty-events`. Check those downloads by
  their sha256 only; this cannot be repaired retroactively (#341).
- The README and the documentation cite core and this repository as `open-kitty/spec-kitty` and
  `open-kitty/spec-kitty-events` (the repositories were transferred; issue numbers are unchanged) and
  no longer link the former org's private repositories (#341).
- `LICENSE-MIT` keeps the original `Copyright (c) 2026 Spec Kitty, Inc.` notice above
  `Copyright (c) 2026 Open Kitty Community`, the holders of the MIT grant (#341; `NOTICE`).
- Comments and `COMPATIBILITY.md` no longer cite issues of the former private programme repositories
  (`EXPERIMENTAL-spec-kitty-events#N`, `planning#N`, `PROGRAM.md`); each sentence keeps its technical meaning.
  `AGENTS.md` and the contributing guide name this repository's rules and its charter as the binding process
  instead of the private programme constitution (#341).
- The contracts' prose (`mission-write` path and schema descriptions, `LAUNCHER.md`,
  `versioning-and-compatibility.md`, `contracts/README.md`) and the service docs cite `open-kitty/spec-kitty` and
  `open-kitty/spec-kitty-events` instead of the former `spec-kitty` org, and no longer cite the former private
  programme repositories (#341).
- `AGENTS.md` (and `CLAUDE.md`, its symlink) names the repository `open-kitty/spec-kitty-events`
  and no longer binds sessions to the unreadable `EXPERIMENTAL-spec-kitty-planning/PROGRAM.md`:
  the rules it restates are the ones applied, and `PROGRAM.md` section numbers are historical
  references (#350).
- The README, the docs pages outside the ADRs and changelog, and `service/command-cli/README.md`
  link the `open-kitty` repositories instead of the former `spec-kitty` organisation (#350).
- `AGENTS.md` (and `CLAUDE.md`, its symlink) and the contributing guide ask a PR to describe the review actually performed
  and its material limitations, instead of calling a subagent of the implementing session not
  independent because it shares the author's model and briefing; the held copy of Purpose before
  proxy takes `DIRECTIVE_056`'s current wording (#358).
- The power-loss durability limitation on macOS is documented: the write service's `fsync` is
  not `F_FULLFSYNC` (#359). The `jar-journey (macos)` gating set by the same decision (Operator,
  2026-12-19, option B, recorded in
  [ADR-0009](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0009-macos-runs-the-service-jars.md))
  does not ship: the job was removed before this release (#407).
- The docs site builds on `@open-kitty/doc-toolkit` 0.9.0 (was 0.8.2), with `astro` 7.4.13
  (the toolkit's new peer floor, which leaves out the Vite releases of the dev-server advisory)
  and Node 22.23 in the `docs-build` job (#371). Each Markdown docs page now links its source file on
  GitHub, and each authored page an "Edit page" view; the schema pages that
  `scripts/schema_pages.py` generates carry `editUrl: false` and have no edit link. `llms.txt`
  opens with a version stance (the site documents `main`; where the releases are), and `llms.txt` and `api/index.json` name the doc-kitty MCP server
  (`@open-kitty/doc-kitty-mcp`), with a note in `docs/guides/docsite.md`.
- **The write service is a ledger: it checks the record, and decides no legality**
  ([#380](https://github.com/open-kitty/spec-kitty-events/issues/380); Operator rulings "Recorder only" and
  "Operational facts in Events 13", 24 December 2026, and "Ledger checks only" and "Require definition, we will
  not support 12.x versions anymore", 25 December 2026). These are deliberate behaviour changes, not preserved
  compatibility (open-kitty/wayfinder ADR-0008 §3). Which moves are allowed is not decided by Events: Charter
  defines it and Core executes those definitions (spec C-008). The checks a row gets in 13.0.0 are #436's entries
  ("The Events 13 wire", "One fold serves both services").
  - **Events 12 is not supported.** A transition row must carry a non-null `definition`; a row without one is
    `400 REQUEST_MALFORMED`. Gone with 12.x: the closed lane vocabulary (`unknown_lane`), the 12.x fold
    (`TransitionFold`'s lane arbitration with its force and reconstruction-seed exemptions, `EventOrdering`'s
    approval-aware order and first-wins dedup), the split of a work package at its first referenced row, and the
    Python-equality event ids (`TransitionId`, `EventIds`). A ledger written for Events 12 is read with a 12.x release of the package or a
    `service-v*` release up to `service-v0.1.0-rc.5`.
  - **Removed from command-cli:** the lane state machine (`LaneMachine`), its guards (`Guards`,
    `PipelineGuards`), the claim and start rules (`ClaimRules`, `ActorCompatibility`), dependency gating
    (`DependencyVerdict`), the cancellation and implementer projections (`StateProjections`), the claim, verdict
    and runtime slot folds (`AnnotationFold` and the slots of `TransitionFold`), and the work-package task-file
    frontmatter readers (`adapter.out.mission`: `DiskMissionFacts`, `Frontmatter`, `Yaml12Schema`, `FactValues`)
    and the task-file lookup (`TasksFiles`). The divergences R15, R18–R23 and R25–R30, which governed that
    frontmatter, retire with it.
  - **Removed from the contract:** the request members `TransitionUnit.operation` (and the `WriteOperation`
    schema and pin) and `TransitionUnit.implementationEvidencePresent`; the codes `WP_ALREADY_CLAIMED`,
    `DEPENDENCIES_NOT_SATISFIED` and `WP_NOT_FOUND`. A move the lane machine refused is now recorded when it
    continues the record.
  - **A work package is known by its id** (Operator ruling "Drop it", 25 December 2026). The service no longer
    reads Core's `tasks/` folder: a well-formed `wpId` is the work package's identity, so a write for a work
    package without a task file is recorded, where it was `404 WP_NOT_FOUND`. No Core-owned file is read on the
    write side (#418 locates a Mission by its id).
  - **`force` and `reason` are recorded as written:** no row is refused because of them, and neither `force` nor
    any actor is exempt from record continuity (Operator ruling of 25 December 2026).
  - **Subtask statuses are open state names.** The closed subtask vocabulary and the `skipped`/`not_applicable`
    aliases are gone.
  - New `POST /api/v1/missions/{missionId}/operational-facts`: one `kind: "operational_fact"` row. Record
    consistency, such as a `lane_event_id` that names no lane row, is not refused; the reader reports it.
  - **Tests.** The status-transition parity corpus (12.x logs, Core's 12.x lane machine) no longer binds the
    service: the `TRANSITION-007` scenario, the `:command-cli` Cucumber-JVM runner, `ProtocolCorpusTest`, the
    core-extracted `ack-bytes.json` resource and the fold-differential corpus with `FoldDifferentialTest` are
    removed.
- One rule for a definition string in both services, the contract's (#402), a widening: the strings of a
  `definition` (a lane row's, an operational fact's, a Mission row's) are non-empty, with no surrounding
  whitespace and no C0 or C1 control, DEL or line or paragraph separator. A soft hyphen, a NO-BREAK SPACE or another
  format character inside one is now recorded by the write service and read by the read service, where the former
  `str.isprintable` rule refused it.
- The documentation no longer requires a SaaS consumer or the CLI↔SaaS contract (#420). The
  Operator ruled on 2026-12-25 to drop the remaining SaaS requirements before 13.0.0
  ("The SaaS system is gone and will not be maintained any longer"). `COMPATIBILITY.md` drops
  SaaS from the 13.0.0 prerequisites, the CLI↔SaaS contract migration step, the list of consumers
  the policy covers and the cross-repo release gates; the charter's "Central CLI-SaaS API Contract"
  no longer binds payload changes to `spec-kitty-saas`.
- Citations that pointed at Core `main` for Core ADRs 2026-10-22-1 and 2026-10-27-1 and of Core's events-domain-move plan, which Core retired in Operation Alexandria, now point at `open-kitty/spec-kitty@e1ff192f`; `docs/architecture/services/read-write-split.md` and `write-service-protocol.md` gain a short historical note on the alternatives those records rejected (#424).
- The work-package write routes (unit, batch, annotation, fact) refuse a status log that holds a complete line the status reader cannot read with `409 LEDGER_UNPARSEABLE`, as the Mission route refuses its own ledger (#431; Operator ruling of 26 December 2026 on #428, "Keep, make consistent"). Such a line (not JSON, not an object, invalid UTF-8 or a raw line separator, an object of no known kind, or a row whose fields the reader refuses, a float or numeric `event_id` included) answered a bare `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`; the read service reports the same kinds of line as `ledger_unparseable` (`409` on its work-package read routes; one line reader serves both services, #436). This is an intentional behaviour break; the generated types are unchanged. Nothing is written, and the detail echoes no line. A client routes a `409` on its `code`, never its status: `TRANSITION_REJECTED` means re-read the record and decide again, `LEDGER_UNPARSEABLE` means the ledger needs a fix by hand (the status-log repair leaves the line and reports `readableAfterRepair: false`). A torn tail keeps its meaning: an unterminated last line is not yet written, the write still answers `500`, and the repair completes or quarantines it. The `mission-write` contract documents the code on every work-package route.
- **The documentation describes Events 13.0.0 as built** (#436, WP06; FR-060 to FR-062, SC-009). [`COMPATIBILITY.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/COMPATIBILITY.md) lists every 13.0.0 break with its reason: the Python package, its conformance gate, reducers, dossier rows, upcasters and the Java binding retired; the checks that no longer run and what replaces them; `event_id` record order, JCS lines, nested stored rows, host values served as sent and no redaction, `kind` on every row, one Mission envelope, absent apart from `null`, `Sent-At`, state names of at most 64 code points, the `(?![\s\S])` anchor guard; retries decided from the ledger and the `{eventIds}` acknowledgement; the read contract (no `seq`, history items in stored form, the `event_id` stream resume and the all-zero ULID); strict generated clients and "adds only in a major"; lockstep versions; `service-launch`; CloudEvents as a convention without `lamportclock` and `nodeid`. The docs home, context, glossary, API pages, architecture pages, guides, `contracts/README.md`, both service READMEs, `LAUNCHER.md`'s Missions-in-flight and retry sections and `tests/scenarios/README.md` describe the contracts, the two services and the three generated clients; `docs/api/ledger-write-contract.md` and the archived 2.4.0 dossier page are removed (#365 item 3), and the services' research pages are marked as historical records. The Python client guide is rewritten for the three wheels: what the clients refuse and keep, and why the generator is set so (FR-036, FR-039). Every page that names a mechanism Events retired says that Events no longer applies it and that this does not commission Core to reproduce it (spec C-008). Draft notes for Wayfinder's lander are in `kitty-specs/events-13-full-cut-01MASNQX/research/wayfinder-drafts.md`.
- The contracts now state what the services do where the landing review found them silent or inaccurate (#436): an
  `Idempotency-Key` names one logical write, and reusing it for a different, longer request is the client's error,
  which the service completes as a retry and cannot tell apart; `IDEMPOTENCY_KEY_REUSED` also covers two lines stored
  under the key that share an `event_id` and differ; a unit's, a batch's or a Mission write's rows are appended in one
  write, and only a keyed retry completes one cut short (no longer "together or not at all"); a stream resume relies
  on the ledger's file order being its `event_id` order; a `duplicate_event_id_disagrees` conflict is reported, not
  decided, and writes to its work package stay accepted (the Operator's ruling Q-30); the read side serves a line the
  fold reads as stored, without validating it against the schema (Q-29). `WorkPackageHistoryItem` and
  `MissionHistoryItem` take the stored-row forms by reference. `getMission`'s `WorkPackageHistoryRefusal` 404 body and
  its declared 500 are recorded in the `mission-status` changelog.
- The contract tools now run in CI under the required `service-gate` (#436, landing review M4): a new
  `contract-tools` job of `service.yml` runs `example_check`, `layout_check`, `structure_check`, `leak_scan`,
  `enum_pin_check`, `provisional_check`, `cloudevents_check`, `gradle_pin_check`, `lint_check` (vacuum, as
  `pins.json` pins it) over the bundles, and every planted negative case (`run_negative_cases`, with the JDK, the
  pinned Gradle, vacuum and oasdiff, so none is skipped). Two baseline failures are fixed: `StatusLogRepairAck`'s
  conditional `quarantinedFile` refinements carry a description, and the `gradle_pin_check` fixtures hold the
  verification metadata where the root build keeps it. `verify_pins` is not run: it judges core's `contracts*.yml`
  workflows, which this repository does not have; `contracts/README.md` now describes what runs.
- **The checks follow the Python package's retirement under the same names** (#436, WP05, C-003). The required `acceptance` check runs the scenario contract and every Gradle project's `scenarios` task (the Cucumber-JVM `@jvm` scenarios, whose task fails unless the count and the set that ran equal what the tags select) and the development tooling's tests; it builds and type-checks no package. `service-gate` and `docs-build` keep their names. `service.yml` drops the package and `java/` paths and the `fromisoformat-vectors` job (the vectors had no reader left); `docs-site.yml` drops the package's schema paths, and `scripts/schema_pages.py` renders the contract's JSON Schema (the CloudEvents envelope) instead of the package's 168 schema pages, which are deleted with the `docs/events/` and producer-row sections. `sonar.yml` scans the Java sources only. `publish-release.yml` is deleted (#436's WP07 gives the release tags their workflow), and the service release no longer runs `scripts/release/check_service_events_version.py`, whose package-version pin retired with the package. `make test-java` is gone; `make test-fast`, `test-floor` and `test-full` run the tooling tests.
- **An `event_id` is a ULID: its first character is `0` to `7`** (#436). Twenty-six characters of base 32 hold 130 bits and a ULID 128, so an id above `7ZZZ…` names no ULID; such an id sorted after every id the service mints and fixed a Mission's record order and position for good. `EventId`, `expectedPreviousEventId`, the stream cursor and the CloudEvents `id` now take the ULID form; a ledger line carrying another id is unparseable (409, corrected by hand), and a request or cursor naming one is refused with 400. The services never minted one.
- **The read refusal bodies carry the open `ReadRefusalCode`** (#436, FR-029, FR-039): `StreamRefusal`, `WorkPackageHistoryRefusal` and `PageCursorRefusal` no longer close their `code` to their own values, so a code a later release adds on those routes reaches a client's generic handling instead of failing its decoding. The values served today are unchanged.
- The write contract now states that a keyed retry is recognised before any ledger check: continuity judges only what the retry still appends, and `expectedPreviousEventId` only a write none of whose rows is stored, so an equal replay is never refused as stale (#436). The services already behaved so.
- The served counters (`wpTotal`, `transitionCount`, the `StateCounts` values, `forceCount`, `factCount`, `anomalyCount`) and `StatusLogRepairAck.movedBytes` carry the ±(2^53−1) bound the other served integers carry (#436, FR-023).
- `contracts/tools/breaking_check.py` no longer reports a value added to an open enum (`x-enum-open: true`) as breaking; the module's version must still move (#436, #151). A value added to a closed enum still is.
- `breaking_check.py` reports an optional member added to a closed request form as breaking, as `contracts/versioning-and-compatibility.md` makes a form that accepts what it refused a major change; it was reported only when the member also surfaced in a response (#436). A new optional parameter is not raised, and the other request widenings are named in that document as not reported.
- `contracts/tools/release_check.py` no longer prints a `gh release create contract-<module>-v<ver>` command (`GH_RELEASE_ARGS`) or takes `--args-file`: the one `v*` release publishes the bundles as its assets, and no per-module tag or release is made (#436). It still builds, checksums and verifies each bundle under its version, lockstep and CHANGELOG rules.
- The docs site builds on `@open-kitty/doc-toolkit` 0.9.1 (was 0.9.0) and wears the Open Kitty theme from
  `@open-kitty/design` 0.1.1 in place of the toolkit's Spec Kitty theme (#444). The Build Kitty logo and its
  Aegean-blue accent layer are removed, as product-line logos are no longer used: the Open Kitty shield is the
  logo and favicon, and `docs/guides/docsite.md` describes the Open Kitty theme. The site keeps listing
  `starlight-openapi`, `@astrojs/markdown-satteri` and `playwright` at the versions the toolkit pins.

### Removed

- The release no longer ships `mission-status-api-<ver>-macos-arm64` or
  `command-cli-<ver>-macos-arm64`, and `service.yml` builds the `native` and `native-command-cli`
  legs on linux-x64, linux-arm64 and windows-x64 only. macOS stays supported: on a Mac, each
  service runs as its jar on Java 25. This is the operator decision of
  2026-12-18 ([open-kitty/wayfinder#81](https://github.com/open-kitty/wayfinder/pull/81), option C),
  recorded with its rationale in
  [ADR-0009](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0009-macos-runs-the-service-jars.md),
  which amends ADR-0003 (#352).
  - No macOS job replaces the native in CI (#407): the jars are expected to run on macOS, but CI does not
    qualify them there.
  - Releases already published keep their macOS assets.
- `service.yml` no longer compares core and the services byte for byte (#389). The Operator retired byte-level
  core-vs-Java parity on 2026-12-23 and confirmed on 2026-12-24 that this covers the read-side compare too: each
  component's contract is the authority.
  - **`nightly-corpus` is gone.** It ran core's Python oracle at the pinned SHA against the read service's jar
    over core's `kitty-specs/` corpus, on the schedule and on dispatch. Core retires its
    `mission_status_corpus_compare.py` on the same basis.
  - **`write-core-parity` is gone.** Its three core drift checks (`status_append`, the status-transition parity
    corpus and the ack bytes) no longer run.
  - #436 retires the rest of the core coupling in CI (its `lock-interop` entry).
- The service pipeline no longer runs on macOS. `jar-journey (macos)`, the macOS `lock-interop`
  leg and the nightly schedule that ran that leg are removed from `service.yml`, and
  `service-gate` needs no macOS job. On #387 (head `c61a736`) the hosted macOS runner was not
  acquired three times in a row, so `service-gate` stayed red although the same tree had passed at
  `f52592a`. The Operator, 2026-12-25: "stop retrying, disable the MacOs builder in a separate
  PR, same as for charter. the Mac builder seems slow/flaky." (#407)
  - The read service's golden replay against `java -jar` of its boot jar, which only the macOS jar
    journey ran, now runs on Linux in the `gradle` job of every `service` run, release runs
    included.
  - The release guide's "Qualify on macOS" step is gone.
  - On macOS the jars are expected to run on Java 25, but CI no longer qualifies them there. The
    product code keeps its macOS paths, so the checks can still be run on a Mac by hand.

  Recorded in
  [ADR-0009](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0009-macos-runs-the-service-jars.md),
  amendment 2026-12-25 (#407).
- The `contracts/` policy documents no longer carry the discontinued hosted product's contracts (#421; Operator: "The SaaS system is gone and will not be maintained any longer"). `contracts/coordination-message.md` and `contracts/durable-work-observation.md` are removed with the package modules they governed, and `contracts/README.md` loses their rows and its "Teamspace Projection Inputs" section. `contracts/versioning-and-compatibility.md` drops the TeamSpace-ingress validity domain. The OpenAPI modules, the services and their behaviour are unchanged; the read service's flow tests keep proving that an unknown config key changes no answer and that the personal `config.toml` is never read, with a neutral key in place of the hosted `[hosted] drain`.
- **Lock interop with core is retired** (#436, FR-042; the Operator's ruling "Retire it"). `service.yml` loses the `lock-interop` job and the `detect` step's reading of `service/core-pin.json`; the pin, `PythonPeer` and `LockInteropSpikeTest` (with the spike's other test code) are deleted. No CI job checks out core: the services have no test-time coupling to core ([ADR-0002](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0002-events-domain-owns-its-services.md) decision 4 and the charter's Package Boundary and Services rules, amended). `service-gate` keeps its name and needs the remaining jobs. `LedgerLockProcessTest`, the Events-owned ledger lock across two processes, stays and runs in `verifyAll` on Linux.
- **The Windows run of the ledger lock test is kept as its own job** (#436; the Operator's ruling "Keep it"). `service.yml` gains `ledger-lock (windows)`, which runs only `./gradlew :event-log:test --tests '*LedgerLockProcessTest'` on `windows-2025` with no core checkout and no Python, checks that the class ran with nothing skipped, and is needed by `service-gate`.
- **The contracts no longer cite a source for every property** (#436, Operator ruling Q-24). The lint rule `resource-property-cited` and every `x-source` member are removed: the citations pointed at the Python sources that retired with the package, at Core's sources, or at an unfilled Mission template, and the contract is itself the authority over the wire (ADR-0011). `x-derived` stays only where it states a rule the description does not, naming a contract property or the Java class that carries the rule; the false `inputs: [row]` on `event_id`, `idempotency_key` and `sent_at` are gone. Only `x-` annotations change; no value is accepted or refused differently.
- **Changes filed for 13.0.0 and superseded by the full cut before release** (#436, Operator ruling Q-25, "Prune and rewrite"). Their fragments were deleted, so these notes describe what ships; git history keeps their texts. Each was superseded as follows:
  - #298 and #328 (the write fold's and the read service's scalar parity with the package's decoders): shipped in the `service-v0.1.0-rc.5` tag; the cut supersedes them, because the contract schemas, not the package's decoders, now decide which scalars a row may hold.
  - #337 (an interim cadence for the macOS `lock-interop` leg): superseded before any release by the removal of the macOS jobs (#407), and the `lock-interop` job itself is retired.
  - #377 (open state names and `definition` on the package's lane rows): the package is retired; the contracts' `StateName` and `definition` carry the rule.
  - #379 (typed operational facts in the package): the package is retired; the contracts' `OperationalFactRow` carries them.
  - #380 (the 12.x status-transition parity corpus removed from the package): the corpus went with the package; `COMPATIBILITY.md` 13.0.0 records it.
  - #382 (the producer contract's `definition`, open state names and facts; the sync-lane mappings and `doing` removed): the producer contract retired with the package.
  - #389 (CI stops checking the packaged parity fixtures for drift): the fixtures and the jobs retired with the package.
  - #394 (`validate_transition` and the 12.x lane rules removed from the package): the package is retired.
  - #396 (`definition` required; Events 12 logs refused with `EVENTS_12_LOG`): Events 12 data is not read at all, and `EVENTS_12_LOG` is removed with the special case.
  - #397 (the domain reducers reduced to factual reconstruction): the reducers are retired; the read service serves the factual projections.
  - #402 (Mission-level rows in the package's envelopes, and their migration note): replaced by the one typed Mission envelope of the contracts; the guidance for Missions in flight is in `COMPATIBILITY.md` 13.0.0.
  - #411 (redacted `evidence` and review members in work-package history): redaction is removed; history serves the stored rows as written.
  - #414 (`SECURITY-POSITION.md` points to Core's position and describes a library and two services): the file is removed; it was kept only because the retired package's test image copied it.
  - #418 (an optional `idempotency_key` on the package's rows): the stored row's `idempotency_key` in the contracts carries it.
  - #421 (the hosted-product modules, event types and fixtures removed from the package): the package is retired.
  - open-kitty/spec-kitty#8177 (unforced review rejections in `validate_transition`; the fold judges `from_lane` continuity only): `validate_transition` is retired, and the one fold orders by `event_id`.

### Fixed

- The `pr:pause-ci` label works again: `.github/workflows/pr-pause-ci.yml` runs on `pull_request`
  instead of `pull_request_target`, whose every run had ended in a startup failure since
  2026-12-06 (#341). On a PR from a fork the pause cannot cancel runs or post the failing gates,
  because the token is read-only there.
- Removing the label no longer leaves the PR blocked. GitHub posts the pause's failing checks into
  one of the gates' own check suites, and re-running that suite copied them in after its jobs, so
  they outranked the real results. Resume now renames each of them (`pr:pause-ci (resumed): <gate>`,
  neutral) before it re-runs the gates (#341).
- `service.yml`'s `native` and `native-command-cli` legs restore the Gradle cache as the `gradle`
  job does. Before this, every leg resolved its dependencies cold from Maven Central and failed
  on its 429 responses (#337, #341). A release run still neither restores nor saves the cache.
- On a pull request, `native` and `native-command-cli` run on linux-x64 only; a push to `main`,
  a dispatch and the `service-release` build (tag push or rehearsal) run every release target, so
  every release stays gated on every platform. A regression specific to linux-arm64 or windows-x64
  is now caught on `main` after the merge instead of on the PR (Captain's ruling of 2026-12-17, #341).
- The write service (`command-cli`) now exits within the launcher's 10 s stop budget (NFR-003)
  when it is stopped during a stalled write. On macOS its jar exceeded the budget: closing the
  web server blocked on the stalled connection, and nothing bounded that close (#354).
  - `server.shutdown=immediate` is set explicitly. Spring Boot 4 defaults to a graceful
    web-server phase, which the configuration's comment said was off. The service's own drain
    (5 s at most) stays the only wait for requests in flight.
  - The application close is bounded at 1 s (`ProcessShutdown.CLOSE_BUDGET`). After that the
    lock is released and the process exits whether or not the close has returned.
  - The production exit halts the process if the shutdown hooks are still running 1 s after
    `System.exit` (`ProcessExit`). Spring's hook waits for a close in progress, so without this
    it could still hold the process.
  - The stop is bounded at 5 + 1 + 1 = 7 s against the 10 s budget. The ledger stays consistent:
    a write is acknowledged only after its fsync under the Mission lock, no append starts once the
    drain has begun, and a row torn by an ended process is refused and quarantined, never read.
    A new process test stops the service during a stalled write and then checks that the next
    instance finds the acknowledged row complete and nothing partial, and appends after it.
- `service/command-cli/README.md` ("How core binds it") now gives core's binary resolution order
  as core implements it at `75752b6`: the explicit path, then the pinned native (cache, offline
  asset directory or download), then the jar on Java 25, then a refusal. It no longer lists the
  `spec_kitty.service_binaries` entry point that core removed (open-kitty/spec-kitty#8366). The
  section also states that core pins only the read service today (#361).
- `service.yml`'s Gradle jobs no longer re-download the plugin classpath that setup-gradle's post-build cleanup purged from the cache entry `main` saves; those downloads were the source of the Maven Central 429 bursts traced in #363.
  - The cleanup dropped the root build's plugin classpath (the Spring Boot, dependency-management and GraalVM buildtools plugins) from that entry as "not used", so every job that restored it fetched about 239 files from Maven Central, which throttles bursts with 429.
  - The jobs now set `cache-cleanup: never`. In a diagnostic run, restoring a cache saved this way took the build from 239 downloads to none.
  - Only `native-command-cli (linux-x64)` was diagnosed.
  - The effect starts once a `main` run has saved an entry without cleanup.
- One Mission folder that cannot be read no longer fails the whole Mission listing: `GET /api/v1/missions`
  lists that Mission with `ledger: unreadable` and `missionLedger: unreadable`, nothing of its ledgers served, and
  serves the other Missions (#384, the Operator's ruling Q-19 of 27 December 2026). The diagnostic
  `mission_dir_unreadable` names its short id. Only a storage directory that cannot be listed still answers
  `500 mission_dir_unreadable`, and `GET /api/v1/missions/{missionId}` for that one Mission still refuses with it.
- The generated `mission-write` Python client now refuses an undeclared member on `StoredWorkPackageRow` and
  `StoredMissionRow`, as on every other closed form (#436, landing review M2). No operation reaches these two forms,
  and the generator left them open: it read their OpenAPI 3.1 `additionalProperties: false` as "any member" and kept
  unknown members in `additional_properties`. The model view in `contracts/build.gradle` now drops a closed form's
  `additionalProperties: false`, which the `disallowAdditionalPropertiesIfNotPresent` option already closes.
- Every generated client's `from_dict` now refuses an explicit `null` for an optional member the contract does not
  make nullable (an annotation's or a step's `authority`, `guard_outcomes`, a stored row's `idempotency_key`, among
  others) instead of taking it and dropping it in `to_dict` (#436, landing review). `scripts/ci/python-client/exercise.py`
  probes both.
- A non-zero number that binary64 rounds to zero, such as `1e-400`, is now refused with 400 `REQUEST_MALFORMED`
  wherever it stands in a write body, and a stored line holding one is unparseable (#436, landing review). The write
  service stored it as `0`, another value than the one sent; Q-23's rule is that every number accepted is stored as
  the value sent. A zero in any form is accepted as before.
- A number whose exponent lies outside the reader's range (for example `1e2147483648` or `0.1e-99999999999`) is a malformed request (`400 REQUEST_MALFORMED`) and, on a ledger line, an unparseable line (`409`), never a fault (`500 SERVICE_FAULT`), which the exact number reader briefly answered before 13.0.0.
- The write service no longer acknowledges a write whose stored line its own ledger reader refuses (#436, landing
  review M1). A stored row carries the row one level deeper than a standalone annotation or fact body, or a
  transition unit's annotation, so a body nested to the JSON reader's limit of 500 levels was acknowledged (201) and
  left a line that made every later read and write of that ledger answer 409. The service now reads every line it
  would append back by the ledger's own line rule first, and refuses the write with 400 `REQUEST_MALFORMED`,
  appending nothing, when one does not read back.
- A state directory bound by a development build before #434 (`binding.json` with a root and a storage directory but no service) still exits 3 with `STATE_DIR_ROOT_MISMATCH`, but now says so and advises removing the stale state directory or pointing `--state-dir` at a new one; before, it advised starting again with the same flags, which cannot succeed (#436, from the review of #442). Nothing migrates such a binding.
- **A write can no longer leave a ledger its own reader refuses** (#436, Operator ruling Q-23). A number that is no integer literal but whose magnitude lies above 2^53−1 and below 1e21 (`1e16`, `9007199254740992.0`, `-1e20`), in any member of a write, an open one included, is now refused with `400 REQUEST_MALFORMED`. Before, the write was acknowledged with 201, JCS stored the number as an integer literal outside ±(2^53−1), and every later read and write of that ledger answered 409. Both services read a stored line by the same rule.
- **One Mission folder the service cannot search no longer fails the whole listing** (#384, Q-19). A folder of mode `000`, or readable without execute, failed the stat by which `GET /api/v1/missions` finds its ledgers, and the listing answered `500 mission_dir_unreadable`; it is now listed with both ledgers `unreadable` and the other Missions are served. Only a storage directory that cannot be listed still refuses the listing.
- A stream resumed from a kept position now passes over a JCS-equal copy of the resumed line appended later, as a resume that scans the ledger does, so a client is not sent the same `id` twice (#436).
- The client-wheel packer (`scripts/release/python-client-wheel.py`) runs at the declared Python 3.10 floor: below 3.11 it reads TOML with `tomli`, declared as a dev dependency for those versions (#447). Its release-gate tests in `tests/test_service_workflows.py` and `tests/test_python_client_wheel.py` now run at the floor that `ci.yml`'s `suite` uses, where 18 had failed since 25 Dec 2026. The release workflows keep running it with the runner's Python 3.12, unchanged.

### Security

- The daily release-protection audit now expects the `service-release` environment's single-maintainer posture: administrators may bypass the approval, and the maintainer who pushes a release tag may approve its own release. It had failed every day since 2026-12-02 on these two settings alone, so a real drift would have been hidden in a check that was always red. The live settings are unchanged. The audit still reports any other drift and either setting being changed back. The guide records this as accepted risk D9, to revisit when a second maintainer joins (#329).

### Compatibility

- **Core's refuse-versus-serve detection through parity corpora is given up** (#436, [#376](https://github.com/open-kitty/spec-kitty-events/issues/376)). With the Python package and the parity jobs retired, nothing detects any longer, automatically, that Core's Python and the read service disagree on whether the same bytes are refused or served, nor that they report the same line. The read service's own failure table (`service/README.md`) defines what it does on input it cannot read; the fold's tests and the golden ledgers served over HTTP (`LedgerGoldenTest`) verify it.
- **Do not publish event ledgers** (#436, FR-062). The services record and serve what a writer sends, host values included, with no redaction, and the authority sources rows name are identifiable. Treat the storage directory, and what the read service serves from it, as private to the machine and the people who run it.
- **Missions in flight: finish them before upgrading; Core does not seed** (#436, FR-061; ADR-0010 D-6, amended on 26 December 2026). Events builds no migration machinery. A consumer that must carry a pre-13 Mission across logs it again through the generated write client (its first move from `from_step: null`, one transition per work package from `from_lane: null`); that is consumer guidance only, and nothing automates it ([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md)).
- **A retry with an `Idempotency-Key` appends once; a retry without one appends again** (#436, FR-037). Send one key per logical write, and retry with that key and the same rows.

## [12.0.0] - 2026-12-16

Major release. It ships:
- the move of the CloudEvents identifiers to `org.open-kitty`: event `type`s, the `dataschema`
  base and the registry's `type_prefix`, with no alias for the old values (see Breaking; #334);
- `diary.reduce`'s refusal of rows the contract does not type (`wp_id`, `release_runtime_claim`,
  JSON floats), set on `main` as `11.5.1` (#298);
- the organisational move to Open Kitty: the copyright holder, the Java binding's Gradle group
  and the docs toolkit (#332, #335), and repository process changes (#326, #333);
- distribution as a **GitHub release only**: from this version the package is no longer published
  to PyPI. The release `v12.0.0` carries the wheel, the sdist, a `SHA256SUMS` and build
  provenance; install it by the wheel's URL (README) or pin a git SHA. Earlier versions stay on
  PyPI (#339).

`11.5.1` was set on `main` (#298) but never tagged, so its changes first ship here.
`COMPATIBILITY.md` keeps the `11.5.1` and `12.0.0` entries apart, and a consumer moving from
`11.5.0` reads both. The envelope `schema_version` stays `3.0.0`. No `service-v*` release is
built against this version yet; the services carry no event identifiers. Notes:
`docs/changelog/2026-12-16-12-0-0-open-kitty-event-identifiers.md`.

### Breaking

- **Event `type`s and the `dataschema` base move to `org.open-kitty`** (#334). Every
  CloudEvents `type` `ai.spec-kitty.<name>.v<N>` is now `org.open-kitty.<name>.v<N>`, the
  `dataschema` base `urn:ai.spec-kitty:schema:` is now `urn:org.open-kitty:schema:`, and the
  registry's `type_prefix` is `org.open-kitty`. There is no alias for the old values: an event
  carrying an `ai.spec-kitty.*` type no longer decodes. Producers, core included, and consumers
  move in the same release. ADR-0001 records the amendment. This is a contract break, so it
  ships in a major release: core's `spec-kitty-events>=11.5.0,<12` range must not pick it up in
  an 11.x. Event logs persisted with the old prefix fail closed and need rewriting before this
  version reads them.

### Added

- An architecture page for the BDD scenario suite, `docs/architecture/bdd-scenario-suite.md`
  (#122, epic #121). It covers what the suite proves, its layout, the closed tag vocabulary, the
  pytest-bdd and Cucumber-JVM bindings (`jvm-runners.json`, the `events.scenarios` plugin), where
  the required `acceptance` and `service-gate` checks run it, and how to add an area or a JVM
  runner. The architecture index, the section registry and the contributing guide link to it.
  Docs only: nothing changes in the package or its contract.

### Changed

- `spec_kitty_events.diary.reduce` refuses a JSON float in a transition's `event_id`, `wp_id` or `at`, or an annotation's `wp_id` or `at`, with `DiaryError` (#298, operator ruling 2026-11-29). Python's `str(float)` (`1e+16`, `1e-05`, `10000000.0`) has no spelling the write service's fold reproduces, so neither reads such a log. Before, a float transition `event_id`, `wp_id` or `at` reduced (a lone row), and a float annotation `wp_id` or `at` was keyed or sorted by its `str`. No conformance fixture carried one; the fold-differential corpus now holds a refused case for each field.
- `spec_kitty_events.diary.reduce` follows the Events contract for `wp_id` and `release_runtime_claim` (#298, operator re-ruling 2026-12-01). Core's decoder coerces both; the package reader no longer does.
  - A transition or annotation whose `wp_id` is not a string (a number, boolean, `null`, list or object) raises `DiaryError`. Before, a transition kept the raw value as its key and an annotation was keyed by `str(wp_id)`, so `wp_id: 1` on both kinds reduced to two work packages, `1` and `'1'`.
  - An annotation whose `delta.release_runtime_claim` is not a boolean (`1`, `"yes"`, `0`, `""`) raises `DiaryError` instead of being read with `bool()`. `true` releases the claim; `false`, and `null` (read as absent), do not.
  - A writer that emits such rows breaks the contract and fixes its writer. No conformance fixture carries one.
- The agent guidance (`AGENTS.md`, which `CLAUDE.md` links to) adopts the binding
  "Purpose before proxy" engineering directive. The directive's text is held there until
  the foundation pack carries it. The local review rule changes from "exactly one
  adversarial-squad review per PR" to a review proportionate to risk, and a PR must now say
  how independent its review was. `docs/guides/contributing.md` follows. Required checks,
  the conformance gate and release gates are unchanged. Repository process only, with no
  effect on the package (#326).
- **The copyright holder is now Open Kitty Community** (#332). Spec Kitty, Inc. is shutting
  down and the Open Kitty community takes the project over. `LICENSE` and the package's
  `authors` name Open Kitty Community. The licence stays MIT, and contributors keep their own
  copyright.
- **The Java binding's Gradle group is `org.open-kitty`** (#332), so its coordinates are
  `org.open-kitty:spec-kitty-events-java`, previously `ai.spec-kitty`. The binding is not
  published to a registry, so nothing resolves the old coordinates. Its Java package names
  are unchanged.
- **The docs site builds on `@open-kitty/doc-toolkit` 0.8.2** (#335), previously `@spec-kitty/doc-toolkit`
  0.6.0. doc-kitty moved to the `open-kitty` organization, and GitHub Packages ties an npm scope to
  its owner, so `site/package.json`, `site/.npmrc`, the site's imports and the docs-site workflow use
  `@open-kitty`. The toolkit moves two minors as well: the 0.7.0 and 0.8.x behavior (sidebar child
  cap, paged hub listings, print mode, PlantUML rendered by the toolkit) applies to the site.

### Removed

- **The `cross-repo-harness-tests` required check is retired** (#333). Its harness repository
  stays outside the open-kitty organisation, so the check can no longer run. Pull requests,
  forks included, now need `acceptance`, `service-gate` and `docs-build`, and the fork-PR
  harness re-run of #95 is gone. ADR-0005 carries the amendment.

## [11.5.0] - 2026-11-30

Minor release. It ships:
- the events-side write core: the `status_log` encoder and the status-transition parity
  corpus (#160, #161, #155);
- the M2 parity work, including core's unforced edge graph, a narrowing that ships as a minor
  by ruling D4 (see Breaking; #237);
- the optional `profile_source` actor key (#263);
- the claim-fold fixes for spec-kitty/spec-kitty#7794 (#299) and #297;
- the BDD scenario suite (#121).

`11.4.0` was set on `main` by the write core but never tagged, so its changes first ship here.
`COMPATIBILITY.md` keeps the `11.4.0` and `11.5.0` entries apart, and a consumer moving from
`11.3.0` reads both. The envelope `schema_version` stays `3.0.0`. The `service-v*` line records
its releases in `service/CHANGELOG.md` (ADR 0004); `service-v0.1.0-rc.3` is built and tested
against this version. Notes: `docs/changelog/2026-11-30-11-5-0-write-core-edge-graph-claim-fold.md`.

### Breaking

- `validate_transition()` and `reduce_status_events()` now admit exactly core's unforced edge graph (`wp_state.py` at spec-kitty `512567ee`) plus `None -> planned`, in a minor release, `11.5.0` (#237; #231 item 4.6; ruling D4). Unforced edges removed: `for_review -> approved`, `for_review -> done`, `for_review -> in_progress`, `for_review -> planned`, `in_review -> for_review`, `genesis -> blocked` and `blocked -> blocked`. Producers must force those moves with a reason (and a `review_ref` where required), as core does. Force semantics and guards are unchanged. The fixtures `wp-status-changed-unforced-for-review-to-in-progress-with-review-ref-valid` and `lifecycle-wp-status-changed-summary-done-valid` are now forced events (their unforced forms are new invalid fixtures), and `zeitgeist_attrs/valid/wp_status_changed_done_drops_evidence.json` is rerouted from `for_review` to `in_review` in `payload.from_lane` and `expected_attrs.from_lane` (same id, still valid and unforced; Zeitgeist consumers' golden `expected_attrs` change). Three packaged fixtures changed in all. The package docstring now lists `spec_kitty_events.status_log` (#231 item 4.3).

  This narrows the accept/reject boundary (`contracts/versioning-and-compatibility.md` classifies that as breaking); it ships as a minor by ruling D4 (maintainer, 2026-11-09; operator DM-01M758AR, "Full D4"), a recorded exception, because the package mirrors core's write authority. Consequences for consumers: `spec_kitty_events.conformance.validate_event("WPStatusChanged", ...)` now rejects these unforced moves; `reduce_lifecycle_events` (which delegates to `reduce_status_events`) is affected too; historical append-only logs that already hold such unforced moves now reduce differently in `reduce_status_events` (the event becomes a `TransitionAnomaly` and the WP keeps its earlier lane), while `diary.reduce` / `spec_kitty_events.status.reduce`, the reducer core uses, applies no edge check and is unchanged, so the two package reducers can disagree on such history (`force=True` applies to new events only; existing history cannot be rewritten). Whether spec-kitty-saas ingress validates with `validate_event` or reduces with `reduce_status_events` is not verifiable from this repo: consumers must pin `11.5.0` deliberately, and the central CLI-SaaS contract must record the narrowed acceptance (follow-up: #258).

### Added

- The public `spec_kitty_events.status_log` module on the package line — `sanitize_status_row`,
  `encode_status_row` and their refusals — together with the `status_append` conformance
  family, so any binding can produce and check the exact status-row bytes (#160).
- The status-transition parity corpus,
  `src/spec_kitty_events/conformance/status_transition_parity/`: a language-neutral
  `(prior log, tasks files, request) -> outcome` set generated from core's real entry points,
  with the `write-core-parity` CI job keeping it free of drift against the pinned core SHA
  (#155).
- 168 generated schema reference pages on the docs site (#195): one page per payload
  schema under the event families, the shared schemas, the normative envelope and the
  producer-row pages; the three envelope pages label the normative envelope against its
  CloudEvents profile. Each payload page names its registered event type. `scripts/schema_pages.py --check` guards them against drift from the source
  schemas and runs in `make lint` and in the docs build, which now also triggers on
  `contracts/`, `schemas/` and producer-contract changes.
  - Diagrams render at build time in CI from digest-pinned images (ADR-0006) — Mermaid
    through Playwright Chromium and PlantUML through a pinned server container — so the
    published pages carry rendered `.dk-diagram` figures with no client-side drawing.
- A black-box BDD suite for the event contract, first slice (#197, epic #121): Gherkin
  scenarios under `tests/scenarios/<area>/<behaviour>/<behaviour>.feature`, bound by
  pytest-bdd (new in the `dev` dependency group) and run on every PR in `make test-fast` and
  the CI suite. The `envelope/` area (Python binding only) describes the
  `conformance/fixtures/class_taxonomy/` fixtures without copying them: canonical envelopes
  are accepted, invalid ones are refused with the code their fixture pins, an unregistered
  event type is refused, and legacy lanes resolve as pinned. Nothing changes in the package
  or its public API.
  - `scripts/ci/scenario_contract.py` (stdlib only, no JDK) checks the layout, the closed tag
    vocabulary (`@promise:PR-EVENTS-<AREA>-NNN`, unique across the suite; `@wip` with owner
    and start date; the `@jvm` binding tag), that every step binds exactly once, each area's
    `README.md` steps table and its `PROMISES.md` binding declarations. Step definitions are
    read through a registry keyed by binding name; until D3 (#199) or D4 (#270) adds a `jvm`
    source, any `jvm` claim is a `BAD_BINDING_DECLARATION`. Every rule has a broken fixture
    under `tests/fixtures/scenario_contract/`.
  - The required `acceptance` check runs the contract check and the scenarios as named steps
    on every PR, since `ci.yml`'s `suite` is label-gated and not required.
  - The class-taxonomy fixture lister and the eight-class envelope verdict are now shared,
    test-only helpers in `tests/support/`, used by the conformance class, determinism and
    strict-journal tests as well as the scenarios.
- The BDD suite's second slice (#198, epic #121): two new Python-bound scenario areas under
  `tests/scenarios/`, run by the required `acceptance` check with no workflow change. They
  describe the packaged fixtures without copying them, and reuse the `envelope/` step wording
  where it fits. Nothing changes in the package or its public API.
  - `ledger/` holds `persistence.append_event` to the `conformance/fixtures/ledger_append/`
    write contract (#118, #120): an accepted append adds exactly the pinned `expected_line`, a
    refused append leaves the ledger byte-identical (or absent), a torn tail is refused, and
    NaN is refused.
  - `replay/` folds every `lifecycle/replay` and `decisionpoint/replay` stream to the
    `<stem>_output.json` it pins (#119, #120), in file order and with its rows reversed or
    shuffled.
  - The append runner and the stream-to-output pairing are test-only helpers in
    `tests/support/`.
- BDD scenarios for two more contract areas, and the first Cucumber-JVM binding of them (#199,
  scope D3 of #117). `tests/scenarios/upcast/` states how a legacy log row is read into a
  CloudEvent (mapped to the exact golden bytes its corpus case pins, passed through with its
  pinned codes, idempotent, refused in strict use with the first pinned code), driven by the
  upcast corpus groups `cli`, `conformance` and `diary`. `tests/scenarios/compatibility/` states
  the 8.0.0 cutover boundary: `validate_event` accepts what the removed gate refused, and the
  strict journal profile refuses it with the codes each `cutover_boundary` fixture pins.
  - Every `upcast/` scenario is tagged `@jvm` and runs twice on the same feature files: under
    pytest-bdd and under Cucumber-JVM 7.20.1 (the version core's `acceptance-jvm/` uses) against
    the Java `Upcaster`. The new `:java-binding:scenarios` task runs it through Cucumber's CLI as
    part of `check`, so of `verifyAll` and the required `service-gate`; `service.yml` now also
    builds when `tests/scenarios/` changes.
  - `scripts/ci/scenario_contract.py` registers a `jvm` step source: it reads Cucumber-JVM step
    annotations from Java source as text (no JDK), so an `@jvm` step without exactly one Java
    definition fails the required `acceptance` check. A binding may now take several step
    folders (`--steps jvm=DIR` repeated), for D4 (#270).
  - The step helpers stay test-only (`tests/support/upcast_corpus.py`,
    `tests/support/cutover_boundary.py`, C-007); no package API changes.
- A nightly, informational SonarCloud scan for the Python package and the JVM modules
  (#232). `.github/workflows/sonar.yml` runs on `schedule` and `workflow_dispatch` only, never
  on `pull_request`, so it adds no required check: it generates its own Python and JaCoCo
  coverage in the same job from the scanned revision, skips green when `SONAR_TOKEN` is absent,
  and reports the quality gate in the run summary. See `docs/guides/contributing.md`.
- `diary.decode_actor` accepts an optional fifth key `profile_source` on the structured
  status actor: `{role, profile, tool, model}` or those four plus `profile_source` ∈
  {`invocation`, `flag`, `agent_string`, `wp_frontmatter`, `null`}, `null` exactly when
  `profile` is `null` (core's rule). Unknown keys and sources still fail closed. The producer
  contract's `actorbinding` (`lane.transitioned.v1`, `wp.innerstate.changed.v1`) and the
  registry's lifted `actor` schema gain the same optional member, so the Python and Java
  CloudEvents validators accept it too. New valid and invalid producer-row fixtures, a
  status-diary replay golden, eleven upcast corpus cases and the packaged decoder/schema parity
  gate `conformance/test_status_actor.py`. Unblocks core spec-kitty/spec-kitty#6721 (#263).
- BDD suite D4: the `tests/scenarios/status/` area, 16 promises driven by the committed fixtures and corpus, never copying them (#270).
  - `append/`: every `status_append` fixture is appended as its pinned bytes, or refused with its pinned refusal class.
  - `replay/`: every `status_diary/replay` stream reduces to its recorded output, in its recorded, reversed and a shuffled order.
  - `transition/`: the parity corpus is well formed, names its refusals from the closed vocabularies, and reaches every reason or explains it in `unreachable.json`. `validate_transition`'s edge check admits exactly the edges the corpus accepts unforced (of those, only the review-rejection family still needs force, as documented), refuses every illegal twin unless forced, and refuses every one-request case the corpus refuses as `illegal_transition`.
  - `actor/`: the 4-key and 5-key structured status actor decode to themselves, and the `profile_source` null-ness and unknown-value fixtures are refused, by the decoder and the `actorbinding` schema alike.
  - Cucumber-JVM binds two promises against the services, through `verifyAll` and `service-gate`: `APPEND-003` (`@jvm`) against `service/event-log`'s `StatusRowEncoder`, and `TRANSITION-007` (`@jvm-only`: there is no Python write fold) against `service/command-cli`'s authority over every domain-layer parity case.
- BDD suite: JVM runners are scoped (#284). `tests/scenarios/jvm-runners.json` names each Cucumber-JVM runner's Gradle project, glue package and areas. The new build-logic plugin `events.scenarios` registers each project's `scenarios` task from it (`:java-binding`, `:event-log`, `:command-cli`), and the contract check reads it too: a runner's Java steps serve only its areas, a JVM-claiming scenario outside every runner is `JVM_SCENARIO_NOT_RUN`, and a malformed registry, a missing glue folder or overlapping areas is `BAD_RUNNER`. The `acceptance` contract step passes the registry.
- BDD suite: the `@jvm-only` tag and the `jvm` promise Binding, for a promise only the JVM services implement, the mirror of an area bound in Python only. The contract check binds such a scenario against the `jvm` step source alone, pytest-bdd skips it, and it never combines with `@jvm` (operator ruling on #289).
- BDD suite: the `@manual` tag, with a required non-empty `@manual-reason:<text>`, for a specified promise this repository's CI cannot run (a host, OS, peer or operator-run step it lacks). It does not gate, pytest-bdd skips it with its reason (only when both tags are present), it never combines with `@wip`, a reason never appears without it, neither tags an `Examples:` block, and its promise keeps Binding `manual` in `PROMISES.md` (#276).

### Changed

- `java/` now builds with Gradle: a root Kotlin DSL build (Gradle 9.8.1, `build-logic/`
  conventions, a version catalog, strict dependency verification). Run it with
  `./gradlew verifyAll` or `make test-java`. Maven is removed. The binding's dependencies and
  test count are unchanged.
- `.gitignore` ignores the Gradle build output (`.gradle/`, `build/`, `build-logic/build/`,
  `java/build/`) in place of Maven's `java/target/`.
- The docsite uses `@spec-kitty/doc-toolkit` 0.5.0 (was 0.4.0).
- `.gitattributes` checks out `*.bat` (`gradlew.bat`) with CRLF line endings.
- `.dockerignore` ignores the Gradle build output (`**/.gradle`, `**/build-logic/build`,
  `**/java/build`) in place of Maven's `**/java/target`.
- BDD suite coverage hardening (#121):
  - `PR-EVENTS-LEDGER-002` is now proven over a non-empty ledger for a validation refusal, and
    the packaged `ledger_append` runner checks each document's keys and that a
    `LedgerValidationError` document over a well-formed ledger exists (#279).
  - Every document pinning `LedgerTornTailError` must carry a non-empty `existing_ledger` that
    does not end in LF, checked in the packaged runner and in the `ledger/` selection step (#280).
  - `tests/support/ledger_append.py` types its built input as `persistence.LedgerInput` instead
    of silencing mypy (#282).
  - Each Cucumber-JVM `scenarios` task fails unless Cucumber ran exactly as many scenarios as the
    `@jvm`/`@jvm-only` tags select, asked of `scripts/ci/scenario_contract.py --jvm-count <project>`
    (outline rows counted one each), and drops every `CUCUMBER_*` environment variable before it
    starts. The task now needs `python3`, or `-Pscenarios.python=<exe>` (#286).
  - The `upcast/` area binds the `edge` and `transport` corpus groups, in Python and on the JVM:
    new promises `PR-EVENTS-UPCAST-008` to `010`, and `edge`/`transport` rows for `006` and `007`,
    so the strict-use `ALREADY_CLOUDEVENT` exemption runs; a guard fails if a corpus group goes
    unbound or no strict-use case pins that code (#287).
- The BDD scenario contract check (`scripts/ci/scenario_contract.py`) refuses more and checks
  more (#302, #304, #305, #306): any tag on an `Examples:` block, a `jvm-runners.json` entry the
  Gradle build would not run, and a Java regex step that `java.util.regex` would refuse; and it
  now checks the set of JVM scenarios that ran, not only their number.
  - No tag may sit on an `Examples:` block (`EXAMPLES_TAG`). pytest-bdd 9 turns such tags into
    raw pytest marks, so none works there: `@promise:` and `@defect:` raised
    `PytestUnknownMarkWarning`, and a promise on Examples alone satisfied `MISSING_PROMISE`.
    The tag reaches no row (#302).
  - Each Cucumber-JVM `scenarios` task compares the set of scenarios that ran, not only their
    number. A new `scenarioPickles` task writes `scenario_contract.py --jvm-pickles <project>`:
    each selected scenario as the JUnit XML names it (Feature name, plus the long pickle name
    with `#<block>.<row>` for an outline row). The `scenarios` task declares that file as an
    input and fails on any scenario missing from the report or not expected in it. The check
    refuses two selected scenarios of one runner under one name (`DUPLICATE_JVM_PICKLE`). The
    count check stays, and no counter is kept in the registry (#304).
  - Runner entries are refused (`BAD_RUNNER`) in these cases (#305):
    - a second entry names the same project;
    - `testSources` is not the project's own `src/test/java`, which also refuses a folder that
      belongs to a nested project;
    - the plugin is only declared (`apply false`, `.apply(false)`, `version "…" apply false`);
    - a `projectDir` is set in a form the check cannot read, for a project a runner names.
    The settings reader also reads Kotlin's nested block comments and a Groovy `include` that
    continues onto the next line.
  - Regex-mode Java step expressions are refused (`UNSUPPORTED_EXPRESSION`) where
    `java.util.regex` refuses them and Python does not. That covers a `{` that does not start a
    quantifier, so `^I have {int} cukes$` and `{,n}`; an illegal repetition range; an unclosed
    nested class; `(?P`, `(?#` and `(?(`; and Python's inline flags `a` and `L`. Both modes
    compile with `re.ASCII`, as Java's `\d`, `\w` and `\s` are ASCII, so `{int}` and `{word}`
    match as in Cucumber; an inline `(?u)`, which ASCII mode cannot express, is refused too.
    The Java/Python gaps that remain are listed in `tests/scenarios/README.md` (#306).
- The BDD scenario contract check (`scripts/ci/scenario_contract.py`) is stricter, closing six
  review minors of #121 in one pull request (#281, #285, #288, #290, #291, #295).
  - Java step expressions are read by a port of cucumber-expressions 17.1.0 (the version the
    Gradle build pins), so the check accepts and refuses what Cucumber does: the `{float}`
    regex is Cucumber's (`2.` and `1e5` no longer match; `1,000.5` does), only whitespace and
    `\ / { } ( )` can be escaped, an alternative made only of optionals is refused, and
    whitespace may stand inside an optional (#285).
  - `check_tree()` called without step sources reads what the CLI reads: `python`, plus the
    JVM runners of `tests/scenarios/jvm-runners.json` for the real tree only. The CLI no longer
    loads the real registry for a `--features` fixture tree. The acceptance no-JDK workflow
    test also forbids `java ` and `sdk` (#288).
  - `@wip`, `@wip-owner:` and `@wip-since:` on an `Examples:` block are refused (`EXAMPLES_TAG`):
    pytest-bdd turns them into raw marks, so the row failed instead of running as an xfail
    (#290). `@manual` with `@jvm` or `@jvm-only` is refused
    (`MANUAL_WITH_JVM`) instead of silently dropping the JVM claim (#291).
  - Each `jvm-runners.json` entry is checked against the Gradle build: its project is included
    in `settings.gradle.kts`, its `testSources` lie in that project's directory, and the
    project's build file applies `id("events.scenarios")` (#295).
  - `tests/scenarios/README.md` states that a shared step wording may be bound per area, with
    the area README saying what it means there (#281).
- Pull requests record their changelog entry as a fragment,
  `docs/changelog/unreleased/<issue>-<slug>.md`, instead of editing `CHANGELOG.md` (#175,
  ADR 0005), so parallel pull requests stop colliding on `[Unreleased]`. The folder holds
  entries, not pages: the docs build leaves it out.
  - `scripts/changelog.py` checks the fragments, previews `[Unreleased]`, and `collect`s
    them into `CHANGELOG.md` at release time in the existing shape; the released history is
    untouched.
  - `make lint` runs `check` and `guard`; `guard` fails a pull request that edits
    `[Unreleased]` by hand.
  - `publish-pypi.yml` runs `release-check` before it builds (no pending fragment, a section
    for the tagged version) and pins its actions by commit SHA, per the charter's Quality Gates.
- The page lists in `docs/changelog/README.md` and `docs/adr/README.md` are generated from
  the pages when the docsite builds (`scripts/docs_index.py`, #176, ADR 0005), so a pull
  request that adds a changelog page or an ADR no longer edits either index. `make lint`
  runs `--check`, which keeps the committed index free of a hand list.
- The required-check workflows report on every pull request (#177, ADR 0005 D3).
  - `service.yml` and `docs-site.yml` drop their pull-request path filters so `service-gate`
    and `docs-build` always report; an in-job diff of the PR's SHAs skips the heavy work when
    the change misses their paths.
  - A `pr:pause-ci` label pauses a PR's CI (`pr-pause-ci.yml`, as in core).
  - Every action in the changed workflows is pinned by commit SHA.
- The repository does not use a GitHub merge queue (#177, ADR 0005 D3, amended 2026-11-02): in
  core a queue duplicated CI runs instead of avoiding reruns. No workflow runs on `merge_group`.
  The ruleset on `main` requires the checks `acceptance`, `cross-repo-harness-tests`,
  `service-gate` and `docs-build`, with "up to date before merging" off. `ci.yml`'s `suite`
  keeps its squad-label gate and is no longer a required check, so it no longer runs on
  `opened` and `ready_for_review`.
- The docs site now runs on doc-kitty 0.6.0 (#181), whose native exclusion keeps
  `docs/changelog/unreleased/` out of the site: the loader `exclude:` in
  `site/astro.config.mjs` drops the folder from routes, sidebar, search, sitemap, rss,
  llms.txt and the ADR hub, and the local gates skip it through `--exclude` in
  `npm run validate` (toolkit ADR-0070). The docs-site workflow's stopgap that removed
  the folder from its checkout is gone; fragments are now excluded natively everywhere.
  - ADR 0005 carries a dated amendment recording that the fragments folder holds entries,
    not pages, and that no docs gate flags it any more.
- Changelog fragments may use `section: Compatibility` (#186). `collect` writes it last
  under `[Unreleased]`, where every released section that has one already carries it.
- The two release lines keep separate changelogs (#196, ADR 0004 amended 2026-11-29). Service
  (`service-v*`) entries are fragments in `docs/changelog/unreleased-service/` and fold into
  `service/CHANGELOG.md`; package (`v*`) entries stay in `docs/changelog/unreleased/` and fold
  into `CHANGELOG.md`. A package release no longer collects service entries.
  - `scripts/changelog.py collect --version X.Y.Z` reads only the package folder;
    `collect --service-version service-vX.Y.Z` reads only the service folder and cuts the
    service section; `preview --line service` and `release-check --service-version` do the same
    for the service line. `check` and `guard` (`make lint`) cover both folders and both changelogs.
  - `guard` also allows a filing correction: whole `[Unreleased]` entries moved out, each found
    verbatim in the other line's changelog. The service entries recorded under `CHANGELOG.md`'s
    `[Unreleased]` since the cutover moved this way into `service/CHANGELOG.md`, under the
    `service-v0.1.0-rc.1` and backfilled `service-v0.1.0-rc.2` sections.
  - The docs site and its local gates leave `docs/changelog/unreleased-service/` out, as they do
    `docs/changelog/unreleased/`.
- The packaged status-transition parity corpus
  (`spec_kitty_events.conformance`, `status_transition_parity/`) gains eight `oracle: protocol`
  cases for `policy_metadata.wp_window` (#229), so it has 266. No event schema, payload model or
  accept/reject boundary changes; the write service that relays the key ships on the `service-v*`
  line (`service/CHANGELOG.md`).
- The packaged `spec_kitty_events.conformance` `status_transition_parity` corpus gains an
  optional `implementationEvidencePresent` key (boolean or null) on a request unit, in
  `case.schema.json`, `status_transition_parity/README.md` and `conformance/README.md`. It is
  core's request-only `implementation_evidence_present`: it is never part of a unit's rows.
  `scripts/conformance/generate_transition_parity.py` passes it to core's `emit_status_transition`
  and names it on the wire unit only when a case sets it. Five oracle-backed cases are added,
  generated by running core at the pinned SHA: `guard-evidence-explicit-false` (refused with
  `implementation_evidence_required`), `guard-evidence-explicit-true`,
  `guard-evidence-explicit-true-subtasks-incomplete` (refused for subtasks, so the field never
  affects that half), `guard-evidence-explicit-false-forced` and
  `guard-evidence-explicit-false-other-transition` (both accepted). `unreachable.json` drops its
  `partial` entry for `implementation_evidence_required`, because both halves are now reached, and
  restates why no wire request can produce `workspace_context_required`. Consumers that validate
  units against their own copy of the schema must allow the new key (#236; #224).
- `spec_kitty_events.status_log` now sanitises tuples recursively, as core's sanitiser does, so a PII key inside a tuple-held object is dropped (#237; #231 item 4.1).
- `encode_status_row` and `sanitize_status_row` refuse unencodable input with typed errors: new `IntegerTooLarge` (an integer past the interpreter's int-to-str digit limit, no longer misreported as `NonFiniteNumber`), `NonStringKey` and `UnsupportedValue`, all `StatusRowRefused` subclasses. `NonFiniteNumber` is raised only for non-finite floats. Core leaks a bare `ValueError`/`TypeError` for oversized integers and non-JSON values, but for non-string keys (`int`/`float`/`bool`/`None`) core's `serialize_event_line` coerces them through `json.dumps` and writes the row, as the `11.4.0` encoder did; `NonStringKey` is a deliberate narrowing, and none of these inputs is reachable from `json.loads` (#237; #231 item 4.2). Oversized integers now raise `IntegerTooLarge` instead of `NonFiniteNumber`.
- Session timestamps are parsed with the CPython 3.11 `fromisoformat` port on every interpreter, instead of the interpreter's own `fromisoformat` on 3.11+. Output on 3.11+ is now core-exact for malformed or edge-case session timestamps (for example `+00:00:00.000001`), and bytes no longer differ between 3.10, 3.11 and 3.13; on 3.11+ the `session_duration_s` bytes for some malformed timestamps change from `11.4.0` (#237; #231 item 4.4).
- **The nightly Sonar scan now sees coverage for every Java module and imports every module's JaCoCo report (#234, #235).**
  - Before: only `service/` and `service/command-cli/` produced JaCoCo XML, so `java/` showed zero coverage; library types came from the whole `modules-2` cache glob; the workflow scanned after a cancel, passed an unused `GITHUB_TOKEN` to the scan, and did not say in its step summary which build steps failed.
  - After: `./gradlew verifyAll` writes one JaCoCo XML per Gradle project with main sources, the collect step warns for each missing report and lists the imported reports, the scan resolves library types from explicit Gradle classpaths (`sonarLibraries`, with a warned fallback to the cache glob), the analysis steps use `!cancelled()`, the scan carries `SONAR_TOKEN` only, and the step summary lists each failed build step. `tests/test_sonar_workflow.py` pins these properties. The scan stays informational and no coverage gate changed.

### Fixed

- A pull request from a fork no longer fails the required `cross-repo-harness-tests` check: GitHub
  withholds the secrets the harness needs from fork runs, so the gate job is skipped there (a pass
  to the required check) and a `cross-repo-harness-tests deferred (fork PR)` job reports it. A
  maintainer reviews the fork diff, then runs the harness on an upstream branch at the same head
  before merge (`docs/guides/contributing.md`, "Pull requests from forks"); no workflow hands a
  secret to fork code on its own (#95).
- The agent guide (`AGENTS.md`) no longer says `service.yml` runs on a merge group, a leftover
  of the merge queue that #177 removed (#191).
- `spec_kitty_events.diary.reduce_parsed` no longer lets an earlier annotation's `agent`, `shell_pid` or `shell_pid_created_at` replant override a later claim's triple (#297). An `{agent: stale}` annotation, then a re-claim by codex with pid 222, used to reduce to `agent=stale, shell_pid=222`. It now reduces to `agent=codex, shell_pid=222`. A later real claim, ordered after the annotation by `(at, event_id)`, now owns the whole triple over any earlier annotation, released or not, as the spec-kitty/spec-kitty#7794 fix did for `release_runtime_claim`: the annotation's triple replants are skipped, and a slot the later claim did not write keeps its transition-fold value. An annotation ordered after the claim, or with no later claim, replants as before, and the annotation's other slots always fold. The fold-differential corpus (`scripts/conformance/generate_fold_differential.py`) now records each work package's claim triple beside its lane, and adds eight `claim-*` cases, so Python and the write service's Java fold are compared on claim slots. The packaged replay fixture `status_diary_claim_release_order` gains a WP03 that replants an agent before a later claim, and its golden output and upcast cases are regenerated.
- `spec_kitty_events.diary.reduce_parsed` no longer erases a re-claim's `agent`, `shell_pid` and `shell_pid_created_at` when an earlier `release_runtime_claim` annotation folds (spec-kitty/spec-kitty#7794): claim, release, then a re-claim by another agent used to reduce to `agent=None`, `shell_pid=None`, and now keeps the later claim's triple. A release ordered after the claim by `(at, event_id)`, or with no later claim, clears as before.

### Compatibility

- `ledger_append` gains one invalid document, `ledger_append/invalid/invalid_payload_existing_ledger.json`
  (manifest id `ledger-append-invalid-payload-existing-ledger`, `min_version` `11.5.0`): the
  `invalid_payload` input appended over the well-formed ledger `{"prior": 1}\n` is refused with
  `LedgerValidationError`, and the ledger is left byte-identical. Additive: no validator, schema
  or accept/reject boundary moves, and the Python reference already behaves this way. A second
  binding that opens, truncates or rewrites the ledger before it validates now fails this
  document; before, every validation refusal started from an absent file. See `COMPATIBILITY.md` (#279).
- The status-transition parity corpus now has 266 cases, and a unit may carry the optional
  `implementationEvidencePresent` key. The packaged `case.schema.json` is closed on the unit
  (`additionalProperties: false`), so a consumer validating against its own copy of the schema
  from an earlier release rejects the five cases that use the key: refresh that copy. `unreachable.json`
  no longer carries a `partial` entry for `implementation_evidence_required`; its `partial` object may
  be empty or absent (#248).
- A status log row whose actor carries `profile_source` is refused by every reader before
  `11.5.0`, which fails the whole reduction. Writers must not emit the fifth key until every
  reader of the log has `11.5.0` as its floor (core raises its floor in
  spec-kitty/spec-kitty#6721). See `COMPATIBILITY.md` (#263).

## [11.3.0] - 2026-10-27

Minor release. It adds the CloudEvents envelope profiles, the full type registry, a
read-time upcaster for legacy log rows, its corpus and a Java binding (#92, step 2 of
spec-kitty/spec-kitty#6117). No 3.0.0 accept or reject boundary changes. The envelope
`schema_version` stays `3.0.0`, and the status-diary reducer is unchanged.

### Added

- `spec_kitty_events.cloudevents`, which provides:
  - `upcast()` and `upcast_line()`, which read a legacy row (the 3.0.0 envelope, diary
    lane and annotation rows, and CLI lifecycle, decision, journal and retrospective rows)
    as a CloudEvent. They never rewrite it. In strict use they raise `UpcastError`; in
    permissive use they pass the row through with a named issue.
  - `canonical_bytes()`.
  - `validate_cloudevent()` (non-normative; needs the `conformance` extra).
  - `diary_row()`.
- Registry entries for the eight strict types that had none (`mission.started.v1`,
  `mission.completed.v1`, `mission.cancelled.v1`, `mission.closed.v1`,
  `mission.phase.entered.v1`, `wp.review.rolledback.v1`, `harness.observed.v1`,
  `work.observed.v1`), with their data schemas and fixtures. Every entry gains a `transport`
  mapping from the 3.0.0 envelope.
- The read envelope profile (`envelope.read.schema.json`, `composed/read/`, and
  `row_schema(..., profile="read")`).
- The upcast corpus (`producer_contract/fixtures/upcast/`, 363 cases) and its packaged gate,
  including equal reduced state on every status-diary replay fixture. It is regenerated and
  checked by `scripts/generate_upcast_corpus.py`.
- A Java 25 binding (`java/`, Maven, not published) that runs the same corpus, and
  `make test-java`, which is part of `make test-full`. `scripts/ensure_jdk25.sh` provisions
  Temurin 25 when no JDK 25 is present.

### Changed

- **The `LICENSE` copyright holder now reads `Spec Kitty, Inc.`** It briefly read
  `Spec Kitty, Inc. and contributors` (#47). The Repo Licensing Policy settles the
  holder line as the legal entity alone and rules out contributor-style holders, so
  this repo no longer differs from the rest of the org. The MIT grant and warranty
  disclaimer are byte-for-byte unchanged, and contributor copyright is unaffected:
  the holder line never conveyed it, and git history remains the record.
- ADR 0001 is Accepted with every question decided: writers switch on the 4.0 GA critical
  path (3a), a later major retires `3.0.0` (3b), the further choices are confirmed, and the
  reducer's switch to Lamport ordering is post-GA.
- The non-normative producer contract's `dataschema` base is now
  `urn:ai.spec-kitty:schema:`, replacing the placeholder `https://schemas.example.invalid/`.
  The existing envelope schema is the write profile, and the `INTERIM` markers are lifted.
- The lane data schema gains an optional `summary` member, taken from the 3.0.0 payload.

## [11.2.1] - 2026-10-19

Patch release. No model or schema changes its accept or reject boundary, and the envelope
`schema_version` is unchanged.

### Changed

- `strict._REQUIRED_SCHEMA_VERSION` is bound to `lifecycle.SCHEMA_VERSION`, one source for
  the value, pinned by a unit test.
  ([#130](https://github.com/spec-kitty/spec-kitty-events/issues/130))

### Added

- Invalid conformance fixtures for `GatePassed`, `BuildRegistered` and `BuildHeartbeat`.
  ([#132](https://github.com/spec-kitty/spec-kitty-events/issues/132))

## [11.2.0] - 2026-10-19

Minor release, additive. One new producer-row kind and two exported RACI actor-id sentinel
constants; no existing schema, fixture or model changes its accept or reject boundary, and
the envelope `schema_version` is unchanged.

### Added

- **Producer row `run.decision.timeoutexpired.v1`** (type
  `ai.spec-kitty.run.decision.timeoutexpired.v1`, legacy discriminator
  `DecisionTimeoutExpired`). Its `data` schema mirrors core's `TimeoutExpiredPayload`, with
  valid, invalid and legacy-invalid row fixtures and generated composed schemas. The
  registry now holds 28 row kinds. The name drops the underscore because the registry's
  name grammar is `[a-z0-9]` segments (as in `capturefailed`).
  ([#134](https://github.com/spec-kitty/spec-kitty-events/issues/134))
- **Cross-anchor test** `tests/test_decision_timeout_producer_row.py`: the row and the
  `DecisionTimeoutExpired` payload schema must agree on property names, required members,
  enums and bounds, and the two deliberate differences are pinned (row `actor_id` nullable,
  operator ruling R2; row `raci_snapshot` an open object).
- **RACI actor-id sentinels.** `HUMAN_IN_CHARGE_ACTOR_ID` (`"human-in-charge"`) and
  `UNKNOWN_ACTOR_ID` (`"UNKNOWN"`), exported from `spec_kitty_events` and
  `spec_kitty_events.decision_significance`. A producer that resolves a RACI binding with no
  `actor_id` maps an inferred human binding to `human-in-charge` and any other unattributable
  binding (llm/service with no id) to `UNKNOWN`. `actor_id` stays any non-empty string.
  Two valid `decision_significance` fixtures use the sentinels.
  ([#136](https://github.com/spec-kitty/spec-kitty-events/issues/136))

## [11.1.0] - 2026-10-19

Minor release, additive. No existing schema, fixture or model changes its accept or reject
boundary, and the envelope `schema_version` is unchanged.

### Added

- **Decision-significance events.** New `decision_significance` module with the event types
  `SignificanceEvaluated` and `DecisionTimeoutExpired`, mirroring core's payload models. `SignificanceEvaluated` matches what core persists; `DecisionTimeoutExpired` has no core producer yet and its name is this package's. Also adds the
  `RaciRoleBinding` and `ResolvedRaciSnapshot` models, generated JSON Schemas, and validator
  dispatch. `actor_id` is required and non-empty, which is narrower than core
  (`str | None`); a core follow-up is filed. `RuntimeActorIdentity` is unchanged.
- **Conformance fixtures.** New categories `decision_significance` and `lifecycle`; invalid
  fixtures for 18 lifecycle event types that had none; a lifecycle replay stream with a golden
  snapshot and a packaged runner; valid `WPStatusChanged` fixtures for the genesis, in_review,
  approved, blocked and canceled lanes.
- **`WPStatusChanged` `summary` coverage** on rework and `done` transitions.
  ([#62](https://github.com/spec-kitty/spec-kitty-events/issues/62))
- **Reconciliation record** `docs/architecture/lifecycle-reconciliation.md` covering
  `lifecycle`, `project_lifecycle`, `mission_audit` and `mission_next` against core's use, and
  correcting the stale core pin (`>=11.0.0,<12`, not `>=10.5.1,<11`).
  ([#119](https://github.com/spec-kitty/spec-kitty-events/issues/119))

## [11.0.0] - 2026-10-18

### Breaking

- **Glossary payloads now carry the shapes core emits.** All seven existing glossary payload
  models renamed, retyped or reshaped fields (for example `term_surface` -> `term`,
  `conflicts` -> `findings`, `actor` as an object). Old names are rejected, with no aliases;
  see the field map in `COMPATIBILITY.md`. ([#120](https://github.com/spec-kitty/spec-kitty-events/issues/120))
- **`SemanticConflictEntry` and `semantic_conflict_entry.schema.json` are removed.**
  Use `GlossaryFinding`.
- **`ReducedGlossaryState` and `ClarificationRecord` are reshaped.**
  - `term_candidates` is keyed by `term`; it was `(scope_id, term_surface)`.
  - `term_senses` is keyed by `(scope, term_surface)`; it was `(scope_id, term_surface)`.
  - A new `checkpoints` field holds the latest `StepCheckpointed` per `step_id`.
  - `ClarificationRecord` gains `conflict_id`, which correlates the request and its
    resolution, and its `semantic_check_event_id` becomes optional. ([#120](https://github.com/spec-kitty/spec-kitty-events/issues/120))
- **`LOCAL_ONLY_EVENT_TYPES` is removed**, as 10.8.0 announced. Importing it now raises
  `ImportError`. ([#120](https://github.com/spec-kitty/spec-kitty-events/issues/120))
- **`Event.lamport_clock` is optional.** Code that reads it as an `int` must handle `None`.
  - `event.schema.json` no longer requires it. The strict profile still does, so unclocked
    envelopes are for local ledgers only.
  - Unclocked envelopes sort **before every clocked one**, by `(timestamp, event_id)`,
    the same rule as ADR 0001's total order (`total_order.order_key`).
  - Unclocked envelopes are never concurrent, so each forms a singleton group in the
    conflict, lifecycle and status-rollback grouping.
  - `merge` raises on unclocked input, and `work_replay` refuses it (LW-10).
  - The envelope `schema_version` stays `3.0.0`.
  ([#120](https://github.com/spec-kitty/spec-kitty-events/issues/120))
- **`status_event_sort_key` returns a 4-tuple.** It now returns
  `(1 if clocked else 0, lamport_clock or 0, utc_timestamp_iso, event_id)`, where the time part is the instant in UTC, instead of
  `(lamport_clock, timestamp_iso, event_id)`. Callers that unpack the tuple or compare it
  with stored 3-tuples must update. ([#120](https://github.com/spec-kitty/spec-kitty-events/issues/120))
- **A deferred decision can now be reopened by a resolve.** Streams that reduced to
  `invalid_transition` now reduce to RESOLVED, and every reduced state carries
  `reopened_from_deferred`. ([#120](https://github.com/spec-kitty/spec-kitty-events/issues/120))

Existing reducer goldens changed only by the added `reopened_from_deferred: false` key. No
committed replay behaviour changed.

### Added

- **`StepCheckpointed` is registered** with a payload model, committed schema and
  conformance entries. ([#120](https://github.com/spec-kitty/spec-kitty-events/issues/120))
- **One canonical ordering key for mixed clocked and unclocked streams**
  (`ordering.canonical_order_key`), used by every in-package ordering site. Unclocked
  envelopes are never concurrent. ([#120](https://github.com/spec-kitty/spec-kitty-events/issues/120))
- **`reduce_decision_point_records`, `DECISION_POINT_TERMINAL_REOPEN` and
  `DecisionPointFoldError`**: decisions written with `append_event` now fold back, and the
  anomaly kind `unfoldable_terminal_combination` reports impossible terminal sets.
  ([#120](https://github.com/spec-kitty/spec-kitty-events/issues/120))
- **New 11.0.0 conformance fixtures** for glossary, reopen, ordering, unclocked envelopes
  and `ledger_append`. ([#120](https://github.com/spec-kitty/spec-kitty-events/issues/120))

### Removed

- `LOCAL_ONLY_EVENT_TYPES`, `SemanticConflictEntry` and `semantic_conflict_entry.schema.json`.

### Fixed

- **The wheel now ships every conformance fixture.** `ordering/`, `timestamp_semantics/`,
  `dossier/replay/canonical_output_snapshot.json` and `zeitgeist_attrs/README.md` were
  missing from built wheels, so the packaged gate could fail from a clean install.
  `tests/test_wheel_contents.py` now guards the globs.

## [10.8.0] - 2026-10-18

### Added

- **Core's guarded ledger write path now has something to import.** Core imports
  `from spec_kitty_events.persistence import append_event` behind a fail-closed guard,
  but the module did not exist, so every write took core's local fallback. This release
  adds `append_event(event, path)`, the reference write path for a local JSONL ledger.
  - It accepts an `Event`, a flat dict carrying `event_type`, or a registered payload model.
  - It validates strictly and refuses unknown or invalid input before touching the file.
  - It appends exactly one LF-terminated line with a single `O_APPEND` write, and refuses
    a ledger with a torn tail.
  - The new packaged `ledger_append` fixtures pin the line bytes so a second binding can
    be held to them. For JSON-native records the bytes equal core's fallback.

  ([#118](https://github.com/spec-kitty/spec-kitty-events/issues/118))

### Deprecated

- **`LOCAL_ONLY_EVENT_TYPES` is retired as a concept.** `MissionReopened` and
  `FollowUpRecorded` are canonical events and were not added to it. The empty set stays
  exported, with no runtime warning, through 10.x and is removed in 11.0.
  ([#118](https://github.com/spec-kitty/spec-kitty-events/issues/118))

## [10.7.0] - 2026-10-18

### Added

- **Three mission-lifecycle events core emits are now validatable against the packaged
  contract.** `MissionReopened` and `FollowUpRecorded` were modelled in Python but had no
  committed JSON Schema or conformance fixtures (they were "model-layer only"), so a
  consumer could not validate them against the shipped corpus; and `ReviewerSelfApproval`
  was modelled only in the `producer_contract` subsystem, not the lifecycle layer. This
  release adds committed schemas and valid/invalid fixtures for all three plus a
  `ReviewerSelfApproval` payload in `project_lifecycle` (mirroring the committed producer
  row), so the core ledger read-side, SaaS projectors and future bindings validate them
  from one source of truth. Additive and fail-closed; no existing contract changed.
  (mission-lifecycle-reconciliation; [#119](https://github.com/spec-kitty/spec-kitty-events/issues/119))

## [10.6.0] - 2026-10-17

### Added

- **Readers no longer crash on a `skipped` subtask.** A CLI can mark a work-package
  subtask `skipped`, and the shipped `wp.innerstate.changed.v1` schema already allowed
  it, but the Python binding typed subtask values as `Lane`, so `parse_diary` and
  `WPInnerStateDelta.from_dict` raised `ValueError: 'skipped' is not a valid Lane`.
  The new `SubtaskStatus` enum (the ten active `Lane` values plus `skipped`) is now the
  subtask vocabulary; `Status` and the new `SubtaskValue` alias point at it. The input
  alias `not_applicable` is accepted on parse and normalized to `skipped`; it is never
  serialized. Any other unknown value still raises.
- `is_terminal_subtask()` and `TERMINAL_SUBTASK_STATUSES` report `done` and `skipped`
  as terminal. A `status_diary` replay fixture pins a `skipped` subtask.

## [10.5.3] - 2026-10-17

### Fixed

- **The total-order contract shipped inside the package again matches its canonical
  source (`#110`).** The wheel ships a copy of `contracts/total-order.md` at
  `spec_kitty_events/producer_contract/total-order.md`, and the package guarantees the
  two are byte-identical. A documentation fold (`#108`) updated the canonical file's
  ADR-0001 back-reference from "still Proposed" to "Accepted" but left the packaged copy
  stale, so the copy-equality contract test went red on `main`. The packaged copy is
  re-synced. Packaging only — no validator, schema, fixture or behaviour change.

## [10.5.2] - 2026-10-15

### Changed

- **The status contract now says which backward review moves need `force` and which
  need a review reference (spec-kitty-events#48).** Before, the contract described
  only the review-rejection family (`* -> planned`, which requires `force=True` and a
  `reason`), so consumers could not tell how the `-> in_progress` rewinds from
  `for_review`, `in_review` and `approved` were gated. After, the `status` module
  docstring names them as a second, force-exempt family that requires a non-empty
  `review_ref` (forced or not), nine conformance fixtures pin it, and the status-diary
  reducer documents how it treats each edge: `in_review -> in_progress` and
  `for_review -> in_progress` with a `review_ref` are rejection rollbacks, while
  `approved -> in_progress` is an approved departure judged by `from_lane`
  continuity, which is why consumers must not force it.

### Compatibility

- No validator change and no behaviour change: documentation, contract clarification
  and conformance fixtures only. Envelope schema stays `3.0.0`; patch release. See
  `COMPATIBILITY.md`.

## [10.5.1] - 2026-10-15

### Fixed

- **A real departure from `approved` is no longer lost to a clock-ahead approval
  (spec-kitty-events#101, for spec-kitty/spec-kitty#4941).** `diary._order_transitions`
  sorted lane transitions by `(at, event_id)`, so a non-seed `approved -> …`
  departure (a reviewer's `approved -> in_progress` rejection, or an
  `approved -> done`) that carried an earlier `at` than the `in_review -> approved`
  approval it left — a reviewer whose clock ran ahead, or a teammate's approval
  arriving through `git pull` and the status-log union merge driver, which also
  orders by `at` — sorted before its own approval and was dropped by arm-(ii)
  `from_lane` continuity as causally stale, so a rejection recorded after an
  approval was silently lost and the WP stayed `approved`. A non-seed departure
  from `approved` now has its **sort** `at` lifted to the `at` of the approval it
  followed (`_approved_departure_sort_at`), so it sorts after its approval and
  applies. Each departure first binds to the latest approval stamped at or before
  it; only a departure with no such approval is lifted, so a clock-ahead first
  approval cannot capture a later rework cycle's departure. Rework stamped below a
  lifted departure is carried after it rather than dropped as stale.
  The stored `at` is untouched; the equal-`at` behaviour (spec-kitty-events#87)
  and every un-skewed log are unchanged.

### Compatibility

- Patch-level behaviour change to `diary.reduce` / `reduce_parsed`: only lane and
  verdict values on clock-skewed logs differ. The snapshot shape, the `3.0.0`
  envelope, `validate_strict_envelope`, `spec_kitty_events.Lane`, the
  `#69`/`#81`/`#6061` rulings and the Lamport `reduce_status_events` path are
  unchanged. See `COMPATIBILITY.md`.

## [10.5.0] - 2026-10-14

### Added

- **Producer row schemas and registry (spec-kitty-events#92, for
  spec-kitty/spec-kitty#6185).** New `spec_kitty_events.producer_contract`: a registry of the
  27 row kinds the Spec Kitty producer emits (`ai.spec-kitty.<name>.v1`), one
  self-contained JSON Schema per kind for the CloudEvents `data` member, a minimal envelope
  schema, and loaders; `row_schema()` and `legacy_row_form_schema()` compose the schema of a
  whole CloudEvents line and of the persisted legacy line from those pieces. Producer
  conformance fixtures (valid, invalid, legacy-invalid) ship in the wheel and run under
  `pytest --pyargs spec_kitty_events.conformance`. Non-normative until the ADR 0001 cutover
  release; names, prefix, `dataschema` base and lifted members are interim and await
  maintainer confirmation.
- **Total order over event-log rows.** New `spec_kitty_events.total_order` and
  `contracts/total-order.md`: Lamport clock, then time, then id, then source, with every
  clockless row first, error rows set aside rather than dropped, and deterministic dedupe
  on `(source, id)`; thirteen packaged fixtures (the nine worked examples of
  spec-kitty#6185 and four edge cases). No reducer uses it yet.

### Compatibility

- Minor release: additive modules, data files and fixtures. No existing accept/reject
  boundary moves; the `3.0.0` envelope, `validate_strict_envelope`, the diary reducer and
  `spec_kitty_events.Lane` are unchanged. See `COMPATIBILITY.md`.

## [10.4.6] - 2026-10-13

### Fixed

- **A migrated `done` work package no longer reopens at an equal timestamp
  (spec-kitty-events#87).** When a mission's real `in_review -> approved` and
  `approved -> done` events carried the same `at` timestamp and the `done`
  sorted before its approval by `event_id`, reducing the log dropped the `done`
  and treated the approval as never built upon, so a later rollback-shaped
  `migration:` seed reopened the WP (`done` → `in_progress`, verdict reverting
  to `changes_requested`). `reduce()` / `reduce_parsed()` now order a real
  `approved -> …` after its same-`at` approval, so the equal-`at`
  `approved -> done` applies and settles the approval and the WP stays
  `done`/`approved`. The sort tie-break is the whole fix; `_is_bare_sibling` is
  unchanged.
  Ordering changes only when a same-WP, same-`at` real approval exists; the
  spec-kitty-events#81, spec-kitty#6061 and spec-kitty#6058 outcomes, the
  snapshot shape, the `3.0.0` envelope schema and the Lamport reducer are
  unchanged.

## [10.4.5] - 2026-10-13

### Fixed

- **A rollback-shaped reconstruction seed never takes a lane against the real
  lifecycle (spec-kitty#6061).** A `migration:` seed restating a rejection
  (`in_review -> in_progress|planned|claimed` with a verdict) took the lane
  through the rollback exemption whatever the WP had done since, so a `done` WP
  could be reopened and a compatibility repair back to `planned` overridden.
  `reduce()` / `reduce_parsed()` now apply a rollback seed only when it continues
  the lane in force, or against its bare sibling approval
  (spec-kitty-events#81), or an earlier rollback seed; a seed that loses still
  folds its payload. An applied rollback seed yields to a later real event, and a
  seed never uses the forward-seed-setter exemption. Equal-`at` outcomes no
  longer depend on `event_id` order. Real-against-real arbitration, `force` and
  seedless logs are unchanged, as is the snapshot shape. One verdict change: a
  losing rejection seed followed by a losing approval seed records `approved`
  (it was `changes_requested`). New golden replay
  `status-diary-replay-seed-lane-authority`.

## [10.4.4] - 2026-10-12

### Fixed

- **Migrated missions keep their claim attribution and backfilled verdicts when a
  reconstruction seed loses the lane contest (spec-kitty#6058).** A
  `migration:` seed (`backfill_runtime_state`, `verdict_provenance_backfill`) is
  minted to preserve a work package's historical agent, shell pid, process-start
  baseline and review verdict. When a real event already holds the lane and the
  seed fails the `from_lane` continuity rule, `reduce()` / `reduce_parsed()`
  dropped it whole, so the preserved payload vanished from the snapshot and the
  mission-state audit reported it as drift. The reducer now folds the seed's
  payload even though the seed does not win the lane, per slot and only where no
  real event has written that slot: `agent`, `shell_pid` and
  `shell_pid_created_at` (with the same value acceptance as an applied
  `planned -> claimed`, through one shared helper) and `review_result`. Lanes are
  unchanged and real events always win: a real claim, a real verdict or a real
  verdict-less `in_review` exit keeps its slot whether the seed sorts before or
  after it, a real write of `shell_pid` voids a seed-supplied
  `shell_pid_created_at`, a seed that loses to a same-timestamp rollback folds
  nothing, and no losing seed touches `lane`, `actor`, `last_event_id`,
  `last_transition_at` or `force_count`. Two seeds that share an `event_id` now
  resolve by content (the canonical-minimum row), not by file order. New golden
  replay `status-diary-replay-seed-payload-fold`.

## [10.4.3] - 2026-10-12

### Fixed

- **A backfilled rejection is no longer buried by a bare concurrent approval
  (spec-kitty#4941).** This closes the `approval after rejection` sibling of the
  `10.4.0` (#69) `rejection after approval` mirror. `10.4.1`'s reconstruction-seed
  exemption (a `migration:` seed as current setter must not reject a WP's real
  later lifecycle) was unconditional, so it also lifted arm (ii)'s
  `from_lane`-continuity drop when the seed was itself a committed **rejection**.
  The hazard: a backfilled rejection cycle leaves the WP in `in_progress` (the
  rejection branched off `in_review`), then a bare `in_review -> approved`
  approval carrying no rework between it and the rejection branches off that same
  `in_review` state — it is causally concurrent with the rejection, not a rework
  following it — yet the seed exemption let it win, resolving the WP to verdict
  `approved` when it should stay `changes_requested`. The reducer now narrows the
  seed exemption: it yields to the real lifecycle only for a seed that is a
  forward restatement, never for a seed that is a rollback/rejection, which keeps
  the rejection's authority and drops the concurrent approval regardless of its
  wall-clock `at`. The `10.4.1` #5967 cancel/rework cases are unaffected (their
  seeds are not rollbacks and their real setters are not seeds), and the
  rollback / `force=True` exemptions are untouched. Public API and serialized
  shapes are byte-identical; this is a reduction-decision fix only.

## [10.4.2] - 2026-10-11

### Fixed

- **A migration/backfill reconstruction seed no longer buries a work package's
  real recorded lifecycle (spec-kitty#5967 follow-up).** 10.4.1 generalized
  `from_lane` continuity to every non-rollback current setter. That correctly
  closed the cancel/rework split-brain, but it also let a reconstruction *seed*
  reject a WP's later real transitions: a corpus migration (actor
  `migration:backfill_runtime_state`) seeds e.g. `planned -> claimed` at the
  genesis instant, the real log then records `planned -> blocked -> ... ->
  approved`, and because the seed (applied first by `at`) became the current
  setter every real step carried a `from_lane` that no longer matched the
  seeded lane and was dropped — stranding the WP at the seeded lane. The
  reducer now recognises a reconstruction seed (`_is_reconstruction_seed`: an
  actor identity prefixed `migration:`) and does not let it, as current setter,
  reject a later transition. The seed still sets its own lane when nothing
  supersedes it; it only yields to the WP's recorded live lifecycle when one
  exists. The #5967 cancel/rework fix is unchanged — those setters are real
  decisions, not seeds — and the rollback / `force=True` exemptions are
  untouched.

## [10.4.1] - 2026-10-11

### Fixed

- **The `status.events.jsonl` reducer now enforces `from_lane` continuity for
  every current setter, not only a rollback setter (spec-kitty#5967).** The #69
  precedence fix dropped a causally-stale forward transition (its `from_lane`
  did not match the lane in force) only while the current lane had been set by a
  review *rollback*. Two further split-brain shapes escaped that narrow gate,
  because the current setter was a forward transition: a lead's pushed
  `in_progress -> canceled` was overwritten by a teammate's stale
  `in_progress -> for_review` (current setter = the cancel), and a reviewer's
  pushed `in_review -> planned` rejection that the implementer had already
  reclaimed was overwritten by a second reviewer's stale `in_review -> approved`
  (current setter = the `claimed -> in_progress` rework claim). In both the
  stale event's `from_lane` does not match the lane in force, so enforcing
  `from_lane` continuity for *all* non-rollback setters drops it without
  special-casing cancel or rework. Unchanged: a rollback event is authoritative
  and always applies, `force=True` is the deliberate break-glass override, and a
  genuine forward step whose `from_lane` IS the current lane is unaffected.

## [10.4.0] - 2026-09-24

### Changed

- **The `LICENSE` copyright holder now reads `Spec Kitty, Inc. and
  contributors` (#47).** It previously said `Spec Kitty Contributors`, a
  placeholder that predated the settled legal entity. The line now names the
  legal entity while preserving contributor copyright ownership; the MIT grant
  and warranty disclaimer are byte-for-byte unchanged.

### Fixed

- **The `status.events.jsonl` reducer no longer overwrites a causally-concurrent
  rejection with a later approval (#69).** Before: `reduce()`/`reduce_parsed()`
  arbitrated rollback precedence only when the two competing events shared the
  EXACT SAME wall-clock `at`; a stale `in_review -> approved` approval carrying
  a *later* `at` than an already-committed `in_review -> planned` rejection
  silently won, reverting the WP from `planned` back to `approved`. After: a
  forward transition never overwrites an applied rollback unless its
  `from_lane` matches the lane the rollback left the WP in (i.e. it causally
  followed the rollback rather than branching off the same prior `in_review`
  state) — arbitrated regardless of timestamp ordering. `_is_rollback_event`
  is also widened to recognize `in_review -> planned` (the canonical
  `move-task --to planned` rejection shape), not just the legacy
  `-> in_progress` shape. A genuine rework chain following a rejection is
  unaffected. Every downstream consumer that reduces the diary (the CLI, the
  SaaS repo dossier) inherits the corrected precedence; the new packaged
  conformance fixture pair `status-diary-replay-concurrent-reject-beats-approve
  [-output]` pins it for consumers that verify against the conformance suite.

## [10.3.0] - 2026-09-18

Bounded cross-mission coordination messages (issue #54, design spike
planning#2163, policy decision planning#2188 resolved by the Live Work
ADR's standing team-scoped publish authorization): one new volatile event
type, `CoordinationMessage`, carried through the existing
`zeitgeist_attrs` transport — the smallest shared contract that makes one
published frame a *message* another agent can act on. Payload contract
only; the CLI send wrapper (spec-kitty#4269) is the future producer and
nothing here advertises a runtime tool.

### Added

- **`spec_kitty_events.coordination_message`** —
  `CoordinationMessagePayload` with the closed
  fact/proposal/question/answer/closure `kind` vocabulary; a stable scoped
  `message_id`; an untrusted logical-agent `sender_agent_id` label (the
  authenticated principal is server-derived, never a payload field); a
  required publishing `scope` (the frame ref and the
  `coordination/<scope>` aggregate); a mention-shaped `addressed_to` whose
  bare-ident grammar makes a cross-scope target unexpressible; authored
  `body` prose (one printable line, <=240 UTF-8 bytes, error not
  truncation, per HIC-TEAM-TRUST-BOUNDARY-BOUNDED-PROSE-2026-09-14);
  1-3 comma-free `evidence_refs` joined onto one bounded attr; a closed
  `requested_action` enum (review/answer/unblock/decide); `ttl_s` expiry
  (1 s - 7 d, default one day); `reply_to` thread linkage required for
  answer/closure and never self-referential; `contract_version` gated on
  both codec directions; `FORBIDDEN_COORDINATION_KEYS` (server-owned
  identity, authority, and delivery-outcome claims, plus privacy) enforced
  inside the payload model.
- **`zeitgeist_attrs` wiring** — the family joins `VOLATILE_EVENT_TYPES`,
  `PAYLOAD_MODEL_BY_EVENT_TYPE` (`scope` as the frame ref), and the
  contract-version tables; `_encode_scalar` gains a `tuple[str, ...]`
  comma-join arm (the `evidence_refs` wire form; decode treats the joined
  value as opaque like every payload value).
- **16 conformance fixtures** (8 valid, 8 invalid) in the
  `zeitgeist_attrs` category covering the issue's required list —
  oversized body, false sender, cross-scope target, stale reply, unknown
  version, malicious prose (shape-level and shape-valid-data cases),
  answer/closure matching, duplicate-intent republication, and the
  multibyte 240-byte boundary — plus the unit suite
  `tests/unit/test_coordination_message.py`. The "to"-direction rejection
  runners (in-repo and packaged) now build the payload inside the raises
  block so creation-time payload rejections are nameable fixture outcomes.
- **Contract doc** `contracts/coordination-message.md`: server-derived vs
  untrusted claims, sender-vs-account identity, target semantics (a
  mention is not privacy), outcome semantics (acceptance is not delivery),
  idempotency/expiry/reply matching, and the prose-framing mitigations.

## [10.2.0] - 2026-09-14

Dedicated inline `summary` attr for `WPStatusChanged` moments
(spec-kitty/spec-kitty#4327, resolving its Required 1; issue #60). Robert's
2026-09-14 decision: prose may travel on the relay inside a dedicated,
producer-validated attr; the 240-byte per-attr bound stays. 10.2.0 rather
than an in-place 10.1.0 amendment because `scripts/check_version_not_amended.py`
spends a version once it has been declared on main, adopted or not.

### Added

- **`StatusTransitionPayload.summary`** — an optional, producer-supplied
  one-line gist of a WP transition for the NOW view. `WPStatusChanged`
  joins `SUMMARY_SOURCE_EVENT_TYPES`, so `to_zeitgeist_attrs` projects the
  field as the bounded derived `summary` attr (the same pattern the
  `*Completed` and Ops invocation kinds use), while the raw field is
  `UNBROADCAST_FIELDS`-local alongside `reason`: the full note stays in the
  journal, `review_ref` stays a pointer, and prose reaches the relay only
  through the bounded summary attr. Decode accepts frames with and without
  the key.

## [10.1.0] - 2026-09-13

Durable live-work contracts (spec-kitty/spec-kitty-events#55, planning#2268
"Zeitgeist Live Work"): one versioned typed work-observation contract shared
by CLI, SaaS and Zeitgeist, landing before any producer enablement. Durable
work never rides the lossy volatile codec (`zeitgeist_attrs`); it reuses the
standard `Event` envelope's event_id/correlation/causation/schema semantics
with `event_type="WorkObservation"`, `aggregate_id` from `work_aggregate_id`
(`mission/<id>` when mission-bound, `repo/<id>` for repository-bound work
before any mission), and all identity in the payload. Contract:
`contracts/durable-work-observation.md`.

### Added

- **`spec_kitty_events.work_observation`** — the closed 25-kind
  `WorkKind` vocabulary across six families (lifecycle incl. mission
  review/retrospective captured/failed/skipped; session/delegation/binding;
  tool/file/test actions with a typed lifecycle `ActionState`
  (started/running/result/cancelled — outcome and test counts only at
  `result`, correlated to the live activity through a shared `ActivityRef`);
  the nine narrative kinds; durable peer messages; recorded coverage gaps),
  the identity sub-models (producer/instance/monotonic sequence, stable
  logical session surviving reconnect and credential rotation, actor with
  distinct agent profile and factory attempt — independent dimensions that
  combine, so a factory worker carries profile and attempt together,
  rename-safe canonical mission and repository identity, cross-repo
  programme links), mission binding conditional on semantic kind (required
  for the lifecycle kinds; repository-bound work exists without inventing
  one, and `session.binding_changed` records the later binding),
  metadata-only file capture with a typed `FileOperation`
  (read/edit/create/delete/rename, rename `destination_path`, and a
  repository-relative path grammar that accepts spaces and Unicode while
  failing closed on traversal/absolute/control-character paths), artifact
  references (content hash, byte length, media type, completeness),
  source provenance with honest limitations, `FORBIDDEN_WORK_KEYS`
  (server-owned fields and the privacy set), safe `x-`-namespaced
  extensions, `canonical_work_hash`, `work_aggregate_id`, typed
  `WorkRejectionReason`/`TypedRejection`,
  and `negotiate_work_contract` (same-major semver rule per
  `contracts/versioning-and-compatibility.md`).
- **`spec_kitty_events.work_replay`** — the machine-tested stream semantics
  every consumer agrees on: exact duplicate (idempotent), same event ID with
  a different canonical hash (typed `ID_PAYLOAD_CONFLICT`, first observation
  stands), late/out-of-order arrival (accepted and flagged), sequence gaps
  (recorded as data), and `replay_order_key` — `(lamport_clock, node_id,
  sequence, event_id)`; no client timestamp ever establishes authoritative
  total order.
- Conformance fixtures `work_observation/{valid,invalid,replay}` (40 valid,
  24 invalid, two replay streams with golden classifications) covering the
  acceptance scenarios: one human + two concurrent agents, delegated
  session, credential rotation, retry attempt, same-name missions,
  mission/repo rename, cross-repo programme linkage, full narrative,
  failed/skipped retrospective, redaction, and missing coverage — plus the
  #56 fix-round scenarios: started/running/cancelled tool activity with
  activity correlation, a running test with no invented counts, a
  repository-bound session before any mission and its later binding, a
  factory principal retaining profile and attempt identity, and the full
  file-operation set incl. rename destination and spaces/Unicode paths.
  Registered in the manifest and the `work_observation` loader category.
- 19 new JSON schemas (payload + identity/action/provenance sub-models) —
  the TS/OpenAPI inputs for browser consumers — and 25 durable
  `SupportRow`s in `SUPPORT_MATRIX` (one per kind, `family="work"`,
  `durability="durable"`), published in `support_matrix.json`.
- `WorkObservation` admitted to the strict profile: `STRICT_EVENT_TYPES`
  and `validate_strict_envelope`'s forbidden-key walk now union
  `FORBIDDEN_WORK_KEYS` for the type.
- Contract document `contracts/durable-work-observation.md`, including the
  producer-owner map for LW-01–LW-05, LW-08, LW-10, LW-11.

### Compatibility

- Additive: every existing event contract keeps its accept/reject boundary
  (minor bump per `contracts/versioning-and-compatibility.md`). Producers
  MUST capability-gate `WorkObservation` emission until each intended
  consumer (saas#1814 ingestion, zeitgeist#304 relay, saas#1816
  projections) can validate it — the `10.1.0` `min_consumer_package` on the
  25 new support-matrix rows is that floor.

## [10.0.6] - 2026-09-02

### Fixed

- The Zeitgeist attrs contract now documents that both encode and decode
  reject unknown Ops Invocation contract versions, and a unit test pins
  `CONTRACT_VERSIONED_EVENT_TYPES` to the keys of
  `KNOWN_CONTRACT_VERSIONS_BY_EVENT_TYPE`
  (EXPERIMENTAL-spec-kitty-events#225).

## [10.0.5] - 2026-09-02

### Fixed

- Removed the stale duplicate of the `to_zeitgeist_attrs` control-character
  known-issue text. It survived both as a "known gap, not yet closed" bullet
  under `9.0.2` and as an `8.2.1 > Known issues` section, while the encode-side
  rejection it describes has in fact shipped
  (EXPERIMENTAL-spec-kitty-events#64, closed by #104). The shipped behavior is
  now recorded once, in past tense, under its dated `8.2.1` entry
  (EXPERIMENTAL-spec-kitty-events#203).

## [10.0.4] - 2026-09-01

### Changed

- Removed an unreachable timezone-awareness branch from
  `from_zeitgeist_attrs`: the timestamp shape check already requires a UTC
  offset before `datetime.fromisoformat` is called. The unit tests for naive
  timestamps now pin the shape-check rejection explicitly. No runtime
  behavior changes (EXPERIMENTAL-spec-kitty-events#216).

## [10.0.3] - 2026-09-01

### Fixed

- Corrected `mission_created_mission_id_present`'s conformance floor from
  `9.0.0` to `8.2.0`, matching the earliest released codec that reproduces the
  fixture's derived `summary` attribute, and aligned `COMPATIBILITY.md`'s
  `MissionCreated` history with that floor
  (EXPERIMENTAL-spec-kitty-events#197).

## [10.0.0] - 2026-08-29

### Breaking

- `from_zeitgeist_attrs` now rejects an `occurred_at` timestamp that mixes
  ISO-8601's basic and extended spellings (for example,
  `20260825T09:00:00Z` or `2026-08-25T090000Z`). ISO-8601 requires one
  spelling across the date and time. A positive calendar-date shape check
  also rejects reduced-precision mixes, arbitrary single-character
  separators, and week-date mixes that Python 3.11+ could accept while
  Python 3.10 rejected them. Valid basic and reduced-precision one-spelling
  timestamps now decode consistently on every supported interpreter by
  reshaping only the private parsing candidate. Minute- and seconds-precision
  UTC offsets remain valid in both their colon-separated and basic spellings,
  so `datetime.isoformat()` output from historical `zoneinfo` timestamps still
  round-trips (EXPERIMENTAL-spec-kitty-events#193).
## [9.1.6] - 2026-09-01

### Changed

- No behavior change. Strict-typing fixes so `mypy --strict` (the public
  release acceptance gate) passes: `zeitgeist_attrs` summary helpers now
  read subclass payload fields via `getattr` (matching `_decision_summary`'s
  existing idiom), and the packaged conformance test imports
  `RuntimeActorIdentity` from its defining module with explicit callable
  typing. Packaging: added `[project.urls]`; README license section now
  states MIT (matching LICENSE and the classifier).

## [9.1.5] - 2026-08-31

### Fixed

- Decode now rewrites a noncanonically-spelled derived `detail_ref` to the
  canonical `event_id` spelling, keeping decoded `VolatileMoment` attrs
  self-consistent (follow-up to the `9.1.2` decode guard; see
  COMPATIBILITY.md "decoded detail refs follow canonical event IDs",
  EXPERIMENTAL-spec-kitty-events#223).

### Changed

- Factored the ISO-8601/RFC-3339 timestamp shape-normalization helper
  (previously byte-identical across `strict.py`, `retrospective.py`, and
  `conformance/timestamp_semantics.py`) out into a private `_iso8601`
  module. No behavior change: each module re-exports it under its existing
  local name, so consumer imports are unaffected
  (EXPERIMENTAL-spec-kitty-events#143).

## [9.1.4] - 2026-08-30

### Added

- A packaged `zeitgeist_attrs` conformance fixture now rejects an inbound
  `OpsInvocationStarted` frame missing its required derived `detail_ref`
  attr, covering the decode requirement introduced with the Ops Invocation
  moment contracts (EXPERIMENTAL-spec-kitty-events#192).

## [9.1.3] - 2026-08-30

### Fixed

- `to_zeitgeist_attrs` now checks a contract-versioned payload's
  `contract_version` against `KNOWN_CONTRACT_VERSIONS_BY_EVENT_TYPE` before
  encoding, using the same `UnknownContractVersionError` as decode. A
  producer on this version can no longer emit an Ops Invocation frame that
  this same version refuses to decode
  (EXPERIMENTAL-spec-kitty-events#191).

## [9.1.0] - 2026-08-30

### Added

- Ops/Invocations bounded moment contracts: `OpsInvocationStarted` and
  `OpsInvocationCompleted` join the volatile vocabulary so operations can
  share the Team Kitty timeline with missions without reusing mission event
  kinds (EXPERIMENTAL-spec-kitty-events#78). Each payload carries a stable
  `invocation_id`, `action`, a projected `actor` label, a bounded `scope`,
  an `attempt` counter for retry correlation, an explicit `contract_version`
  (default `1`), and an optional unbroadcast `request_summary` /
  `result_summary` that folds into the derived, bounded `summary` attr;
  `OpsInvocationCompleted` additionally carries a required `outcome`
  (`success`/`failure`). Both kinds derive an opaque `detail_ref` attr
  (`"<event_type>:<event_id>"`) via the new `DETAIL_REF_SOURCE_EVENT_TYPES`
  mechanism, first implementing the previously-reserved `DETAIL_REF_SYNTAX`.
  `invocation_id` + `attempt` together express start/completion/retry
  correlation and idempotency: a stable `invocation_id` ties every attempt
  of the same logical invocation together, while `attempt` disambiguates
  retries of the same invocation.
- `from_zeitgeist_attrs` now validates a decoded kind's `contract_version`
  attr against a new `KNOWN_CONTRACT_VERSIONS_BY_EVENT_TYPE` table (via the
  new, generic `CONTRACT_VERSIONED_EVENT_TYPES` opt-in mechanism) and raises
  the new `UnknownContractVersionError` on a version this package does not
  know how to interpret, rather than silently misinterpreting a future
  payload-shape revision's attrs. Currently opted in by the two Ops
  Invocation kinds only; existing kinds are unaffected.
- Nine new golden `zeitgeist_attrs` conformance fixtures cover the Ops
  Invocation kinds: minimal/with-summary/retry-attempt Started, success/
  failure-with-summary Completed, a multibyte 240-byte truncation boundary,
  an over-bound raw field, an unknown `contract_version`, and a missing
  required `outcome` key.

This is explicitly post-MVP scope only: the CLI emitter, SaaS view, and
detail-read service that would resolve a `detail_ref` are not implemented
here.

## [9.1.1] - 2026-08-30

### Fixed

- `_parse_iso8601` (`strict.py`, backing the packaged/exported
  `validate_strict_envelope`), `_assert_iso8601_timestamp` (`retrospective.py`),
  and `_extract_envelope_timestamp` (the packaged conformance helper
  `timestamp_semantics.py`) now reshape a timestamp's fractional-second
  digit count, basic/extended format, reduced time precision, and numeric
  offset before calling `datetime.fromisoformat`, so those ISO-8601
  spellings parse identically on Python 3.10 and 3.11+ instead of
  splitting by interpreter (EXPERIMENTAL-spec-kitty-events#135, the mirror
  of #122's rejection-split fix at these three sibling call sites).

## [9.0.2] - 2026-08-29

### Fixed

- `strict.validate_strict_envelope`, the retrospective payload validators,
  and the conformance timestamp helper now reject a doubled trailing `Z`
  case-insensitively. A malformed mixed-case value such as
  `...00zZ` can no longer be normalized into a form that some supported
  interpreters accept (EXPERIMENTAL-spec-kitty-events#124).

### Fixed

- `COMPATIBILITY.md`'s `8.0.0` migration recipe for callers outside
  `strict.STRICT_EVENT_TYPES` no longer crashes on a present-but-null (or
  otherwise non-string) `aggregate_id`. The third check used
  `record.get("aggregate_id", "").split("/", 1)[0]`, whose default only
  applies when the key is *absent* — a wire record carrying
  `aggregate_id: null` still raised `AttributeError` instead of mirroring
  `strict.py`'s own `isinstance(aggregate_id, str)` guard, which treats a
  non-string as not-forbidden rather than raising
  (EXPERIMENTAL-spec-kitty-events#93, MINOR from PR #84 pass 2).
- `from_zeitgeist_attrs`'s docstring no longer claims "values are not
  reparsed here" as a blanket statement — `event_id` and `occurred_at` are
  reparsed (via `normalize_event_id` and `datetime.fromisoformat`
  respectively); the opacity claim now scopes to payload values only, with
  the two envelope-sourced exceptions stated. Also dropped the two
  unreachable-false `is not None` presence guards around that reparsing:
  `event_id`/`occurred_at` are unconditionally required for every event
  type (`ENVELOPE_ATTR_KEYS` is unioned into every kind's required keys),
  so the earlier missing-keys check always raises first when either is
  absent (EXPERIMENTAL-spec-kitty-events#67, consolidating the same defect
  class as #61).
- Added a `make test-floor` target (Python 3.10, the version `pyproject.toml`'s
  `requires-python = ">=3.10"` promises) and wired it into `make test-full`, so
  version-sensitive regression guards actually run on the declared support
  floor. GitHub Actions are off programme-wide, so the `.github/workflows/`
  3.10/3.11/3.12 matrix never runs; without this, a guard that only has teeth
  on 3.10 (e.g. a trailing-Z `datetime` normalization that 3.12 accepts
  unaided) could pass on the default interpreter while being dead code on the
  floor, and a later refactor could delete it with the suite staying green
  (EXPERIMENTAL-spec-kitty-events#123). This supersedes the narrower
  `make test-full-310` lane added for #141, which ran only the
  timestamp-parsing test files on 3.10 — `test-floor` runs the whole suite on
  3.10, a strict superset, so that lane and its `TIMESTAMP_PARSING_TESTS` list
  were removed as of this change to avoid running the same tests on 3.10
  twice.
- `test-floor` now runs in its own `UV_PROJECT_ENVIRONMENT` (`.venv-floor`)
  instead of the default `.venv`. `uv run --python 3.10` replaces whatever
  `.venv` it is pointed at, so with `test-full: test-floor` sharing the
  default `.venv`, `test-floor` running first silently downgraded
  `test-full`'s own coverage recipe to 3.10 too — dropping default-interpreter
  coverage from `test-full` entirely, the opposite of the intended "3.10 as
  well as the default interpreter" (squad finding on PR #130).
- `from_zeitgeist_attrs` now enforces the same `event_id`/`occurred_at`
  contract the envelope itself guarantees, instead of the weaker
  emptiness/parses-at-all checks closing #28 left behind
  (EXPERIMENTAL-spec-kitty-events#62). `event_id` must match one of the
  three shapes `normalize_event_id` accepts (26-char Crockford-base32 ULID,
  36-char hyphenated UUID, 32-char bare hex UUID) and is canonicalized to
  its normalized case in the returned `VolatileMoment.attrs`, so two
  spellings of the same id dedupe identically; `occurred_at` must parse as
  ISO-8601 *and* be timezone-aware, since the encoder only ever emits an
  aware `datetime`'s `isoformat()` and every downstream comparison (the
  72-hour feed window, the staleness guard) is against an aware "now".

## [9.0.1] - 2026-08-29

### Fixed

- `zeitgeist_ref_for` now rejects a derived `ref` carrying control
  characters, matching the check the module's decode side
  (`from_zeitgeist_attrs`) already applies to attrs values
  (EXPERIMENTAL-spec-kitty-events#106). The frame's `ref` is derived from
  the same slug/id fields (`mission_slug`, `run_id`, ...) that ride as
  attrs values, so it was the one field this module emits that a producer
  could still smuggle a control character through unchecked.

## [9.0.0] - 2026-08-28

### Breaking

- **`StatusTransitionPayload` (`WPStatusChanged`) and `MissionClosedPayload`
  (`MissionClosed`) now accept a `mission_id` key in their `zeitgeist_attrs`
  projection that every `<9.0.0` decode of these two families rejected as
  unknown.** `from_zeitgeist_attrs`'s closed key vocabulary for a kind is
  derived from its payload model's fields (`_schema_keys_for_model`); before
  this release neither model declared `mission_id`, so a `<9.0.0` consumer's
  decode of an attrs frame carrying that key raised
  `ZeitgeistAttrsError("attrs carry keys outside the ... schema")` instead of
  decoding it. This is exactly the "previously-rejected envelope now
  accepted" case `contracts/versioning-and-compatibility.md` classifies as
  major, regardless of the change being additive at the Pydantic-model
  level — the accept/reject *boundary* moved, and consumers pinned to the
  previous major fail closed on the new key the moment a producer emits it.
  `MissionCreatedPayload` is unaffected by this classification: it already
  declared `mission_id` before this release (prior, unrelated work), so its
  decode boundary already admitted the key — this bump only widens
  `StatusTransitionPayload`/`MissionClosedPayload`.
  `REF_FIELD_BY_EVENT_TYPE` itself is unchanged — `PhaseEntered` keeps
  `mission_id` as its ref and the other three keep `mission_slug` as
  theirs; only the attrs vocabulary widens
  (EXPERIMENTAL-spec-kitty-events#69, resolving
  EXPERIMENTAL-spec-kitty-planning#1012, squad MAJOR on PR #196).

### Added

- `StatusTransitionPayload` (`WPStatusChanged`) and `MissionClosedPayload`
  (`MissionClosed`) now declare an optional `mission_id` field (default
  `None`). When a producer populates it, `mission_id` rides alongside
  `mission_slug` in the `to_zeitgeist_attrs` projection for all three
  mission-scoped families, so a consumer can join one of their moments
  against a `PhaseEntered` moment (whose frame ref is `mission_id`) for the
  same mission aggregate.
- `tests/unit/test_zeitgeist_attrs.py::test_head_encode_rejected_by_previous_major_decode_boundary`
  pins the breaking boundary directly: it encodes `mission_id` onto both
  families with this release's models, then decodes the identical attrs
  against a reconstructed `<9.0.0` closed key set and asserts the decode
  raises — a durable regression guard against re-additivizing this change.

### Required consumer action

Producers (`spec-kitty`, `spec-kitty-saas`) MUST capability-gate rollout of
populating `mission_id` on `WPStatusChanged`/`MissionClosed` exactly like the
`6.0.0` `genesis`-lane precedent: do not populate the field for a broadcast
until every consumer that will read it has upgraded its
`spec-kitty-events` pin to `>=9.0.0`. A producer that populates `mission_id`
while any live consumer is still pinned `<9.0.0` causes that consumer's
`from_zeitgeist_attrs` to raise on decode, silently dropping the moment
(mirrors `contracts/lane-vocabulary.md`'s "Consumers cannot be assumed to be
typed" rollout risk). Bump the `spec-kitty-events` constraint to `>=9.0.0`
before relying on the new key; omitting `mission_id` remains fully
compatible with every prior major.

Per `PROGRAM.md` §2: bump the pinned rev/version in every consumer that adopts
`9.0.0` and name each one in that PR's Blast radius section.

## [8.2.1] - 2026-08-27

### Breaking

- **Attrs keys are rejected when any dot-separated segment is forbidden, on
  both encode and decode.** Before PR #139, `_forbidden_key_hits` checked only
  an exact key or its trailing segment, so a key such as `token.sub`,
  `url.href`, `team.name`, or `a.token.b` passed even though it contained a
  member of `FORBIDDEN_ATTR_KEYS`. Starting at implementation commit
  `d18a67a` (merged as `1e21a29`), every segment is scanned and those shapes
  raise the existing forbidden-key error instead. This security fix is a
  breaking accept/reject-boundary widening under
  `contracts/versioning-and-compatibility.md`: envelopes that previously
  encoded and decoded successfully are now rejected
  (EXPERIMENTAL-spec-kitty-events#133; documentation follow-up #208).

  The package still declared `8.2.1` when this took effect. That version had
  already been declared at earlier trees, so the exact pin is the only
  unambiguous historical boundary; the later `9.0.0` bump belongs to the
  unrelated `mission_id` widening and must not be read as this fix's original
  release. Consumers moving an exact git pin across `1e21a29` must remove or
  rename attrs whose dot segments match `FORBIDDEN_ATTR_KEYS` before rollout.

### Changed

- At the original version-declaration commit, bumped the patch version only —
  no source-code change. PR #139 later changed behavior while the package
  still declared `8.2.1`; the `### Breaking` entry above records that distinct
  exact-commit boundary. `8.2.0` had been
  declared at two distinct trees on `main`: the commit three consumers had
  already adopted (`c93dbfbf`, pinned by `EXPERIMENTAL-spec-kitty`,
  `-saas`, and `-zeitgeist`), and a later repo-wide `ruff format` pass
  (`b67b7e0`) that also carried a real behaviour change to
  `from_zeitgeist_attrs`'s `event_id` handling — validated against the
  three `normalize_event_id` shapes and rewritten in the decoded output,
  instead of only rejected when empty and passed through verbatim. Per
  `PROGRAM.md` §2 ("a shared package's version number is spent once"),
  `8.2.0` keeps its single adopted meaning at `c93dbfbf`; every tree from
  `b67b7e0` onward is `8.2.1` (EXPERIMENTAL-spec-kitty-events#170).

### Fixed

- `to_zeitgeist_attrs` now rejects a value carrying a non-printable
  character (`not str.isprintable()`) on encode — the same check
  `from_zeitgeist_attrs` already enforced on decode
  (EXPERIMENTAL-spec-kitty-events#64, closed by PR #104). Previously only
  decode rejected control characters, so a producer whose
  `actor`/`review_ref`/id field carried a stray control character could
  broadcast successfully while a consumer's decode raised, silently
  dropping the moment; encode now fails closed with the same
  `ZeitgeistAttrsControlCharacterError` before that attrs dict ever
  reaches the relay.

## [8.2.0] - 2026-08-27

### Added

- Bounded moment-attribute projections for `DecisionPointOpened`,
  `DecisionPointResolved`, the `Specify`/`Plan`/`Tasks` `Started`/`Completed`
  lifecycle kinds, and a derived `summary` attr on `MissionCreated` and the
  three artifact-lifecycle `*Completed` kinds (EXPERIMENTAL-spec-kitty-events#77).
  `to_zeitgeist_attrs` now builds this `summary` attr, when the kind has one,
  by joining a fixed, per-kind, deterministic sequence of source fields with
  `"; "`; it is the one attr this module allows to carry short prose, and an
  oversize `summary` is truncated (never rejected) to the 240-UTF-8-byte
  bound with a trailing `"…"` marker, always split on a whole codepoint, and
  omitted entirely rather than emitted empty when every source field is
  blank. Every other attr keeps the module's existing fail-closed,
  identifiers-only contract unchanged. `DecisionPointOpened`/
  `DecisionPointResolved` reuse the existing discriminated-union payload
  models unchanged (ADR vs. interview origin surfaces); `_schema_keys`/
  `_required_schema_keys` now compute the union/intersection of allowed and
  required keys across a kind's variants instead of assuming one payload
  model per event type. 16 new golden fixtures (14 valid, 2 invalid) cover
  max-boundary + multibyte truncation, missing optional prose, multiple
  decision options, and round-trip decode for every newly-added event type.
  `WPStatusChanged` is not given a `summary`: `StatusTransitionPayload` has
  no bounded prose source field today, and adding one is out of scope for a
  contract/projection-only change.

### Fixed

- `from_zeitgeist_attrs` now rejects an empty `event_id` and an
  `occurred_at` that does not parse as ISO-8601, instead of decoding a
  malformed envelope-sourced attr into a `VolatileMoment` a downstream
  renderer would crash on or fail to dedupe
  (EXPERIMENTAL-spec-kitty-events#28).
- Keep E2 mission-run support-matrix `min_consumer_package` aligned with
  `strict_since` and the conformance fixture `min_version` floor.
- `zeitgeist_ref_for` now enforces `ZEITGEIST_ATTRS_MAX_BYTES` on the frame
  `ref` it returns, matching the module's documented bound instead of
  relying on every ref field also riding as a bounded attr value.
- `PhaseEntered`'s frame `ref` now derives from the required `mission_id`
  instead of the optional display/back-compat `mission_slug`, so a valid
  payload without that compat field no longer loses identity on the relay.
- **`zeitgeist_attrs` bounds now match zeitgeist's `EventArgs` schema**
  (spec-kitty-events#16): the relay's schema bounds attrs keys at ≤64
  *characters* and bounds values (and `ref`) at ≤240 characters **and**
  independently at ≤240 UTF-8 bytes (`maxLength` and `maxUtf8Bytes: 240`
  both present since zeitgeist commit `30d3ab4415`, closing zeitgeist#20).
  The byte bound is the one that actually binds, since byte count is
  always ≥ character count; `from_zeitgeist_attrs`'s existing UTF-8-byte
  check on values now cites that schema as its authority. The
  release-visible change is a new `ZEITGEIST_ATTR_KEY_MAX_CHARS = 64`
  bound, now enforced on keys by both `to_zeitgeist_attrs` and
  `from_zeitgeist_attrs`, which was previously unchecked (keys only went
  through the 240-byte value scan).

## [8.1.0] - 2026-08-26

Reducer unification, step 1 of 3
(EXPERIMENTAL-spec-kitty-events#41; milestone "Dossier hardening", Repo
Dossier decision D): the CLI's status reducer moved into this package so the
CLI and Team Kitty's repo dossier reduce `status.events.jsonl` with one
implementation.

### Added

- **`spec_kitty_events.diary`** — the Spec Kitty status diary
  (`status.events.jsonl`) contracts and the deterministic
  diary → kanban-state reducer, moved verbatim from the CLI's
  `specify_cli/status/{models,reducer}.py` (plus the pure halves of its
  store/paths/mission-metadata helpers). Public entry points:
  `reduce(events: Iterable[dict]) -> State` (raw wire rows in, reduced
  state out), `parse_diary(rows) -> EventStream` (row partition), and
  `reduce_parsed(transitions, annotations)` (the typed fold). Also reachable
  as `spec_kitty_events.status.reduce` / `.State`.
- Conformance fixtures `status_diary/replay/*.jsonl` with pinned golden
  outputs (`*_output.json`): fresh mission, a WP through every display lane,
  out-of-order + duplicate rows, and unknown non-lane event kinds ignored.
  Loader helper: `load_reducer_output(fixture_id)`.
- Row-partition contract, unchanged from the CLI store: `kind == "annotation"`
  folds as an off-axis runtime-state annotation; an unknown `kind` fails loud
  (`DiaryError`); rows carrying an `event_type` key or a `retrospective.*`
  `event_name` are ignored in place — never fatal.

### Changed

- `Lane` in the diary module is declared `(str, Enum)` with an explicit
  `__str__` instead of `enum.StrEnum`, because this package still supports
  Python 3.10; the reducer's string snapshot slots are unchanged.
- `State` serializes to exactly the shape the CLI writes as `status.json`,
  minus the CLI-side `retrospective` attachment (computed by the CLI after
  reduction).

## [8.0.0] - 2026-08-25

E2 (EXPERIMENTAL-spec-kitty-planning#3): the offline sync/replay story is
deleted. The CLI→SaaS sync transport it served is no longer part of the
design (see `design/ephemeral-team-status.html` in the planning repo) —
mission/WP status reaches Team Kitty through each team's own Zeitgeist
relay, not through this package's sync contracts.

### Breaking

- **Removed `spec_kitty_events.sync`** — `SYNC_*` constants,
  `SyncIngest*`/`SyncRetryScheduled`/`SyncDeadLettered`/`SyncReplayCompleted`
  and `ExternalReferenceLinked` payloads, `ReducedSyncState`,
  `reduce_sync_events`, and their JSON schemas. It had no production
  consumers.
- **Removed `spec_kitty_events.legacy`** (`legacy_envelope_v1`):
  `LegacyEnvelopeNormalizer`, `NormalizedEnvelope`,
  `UnnormalizableLegacyDiagnostic`, `RECOGNIZED_LEGACY_SHAPES`. Legacy-shape
  promotion was only ever consumed by the offline replay path.
- **Removed `spec_kitty_events.cutover`**: `CUTOVER_ARTIFACT`,
  `assert_canonical_cutover_signal`, and the rest of the artifact API.
  Consequence for consumers of `validate_event`: the envelope-level
  cutover gate (missing/wrong `schema_version`, forbidden legacy keys or
  event/aggregate names) is gone from that function's result — envelopes
  with a missing or non-canonical `schema_version="3.0.0"` signal can now
  pass `validate_event` when their payload shape validates. Fail-closed
  envelope gating still exists as the opt-in strict profile:
  `spec_kitty_events.strict.validate_strict_envelope` enforces
  `schema_version == "3.0.0"`, the recursive forbidden-key walk, and the
  full envelope key set. The forbidden legacy aggregate-name prefixes the
  gate also carried (`feature`, `feature_catalog`) are re-homed onto the
  same profile — `strict.FORBIDDEN_LEGACY_AGGREGATE_NAMES` rejects them with
  the new `FORBIDDEN_AGGREGATE_NAME` error code (issue #10) — so a strictly
  validated live path fails closed on every legacy surface again.
  `validate_event` itself stays lenient. The five conformance fixtures that
  exercised the removed gate were deleted with it; the moved boundary is
  pinned by `conformance/fixtures/cutover_boundary/`.
- Removed fixture categories: `sync`, `legacy`, and the top-level `replay`
  streams; `load_fixtures("sync")` now raises `ValueError`.
- Consumers must pin `>=8.0.0`; there are no compatibility aliases.

### Required consumer action

Bump to `spec-kitty-events==8.0.0` in `spec-kitty` and `spec-kitty-saas`.
Any code importing `spec_kitty_events.sync`, `.legacy`, or `.cutover`
must be deleted or re-homed onto the strict profile / `forbidden_keys`
modules.

E2 (spec-kitty-rearchitecture): volatile mission/WP vocabulary + zeitgeist attrs codecs.

### Changed

- **Breaking:** the support matrix moved `WPStatusChanged`, `MissionCreated`,
  `MissionClosed`, and `PhaseEntered` from `journal` to `volatile`
  durability, and added six volatile rows for the mission-run family
  (`MissionRunStarted`, `NextStepIssued`, `NextStepAutoCompleted`,
  `DecisionInputRequested`, `DecisionInputAnswered`, `MissionRunCompleted`;
  `introduced_in=2.3.0`). `SUPPORT_MATRIX` is now 30 rows (14 journal +
  16 volatile) and `support_matrix_digest()` changed accordingly —
  downstream candidates pinning the digest must re-pin.
- The strict journal profile (`STRICT_EVENT_TYPES`, now 25 types) admits the
  six mission-run types. `NextStepPlanned` stays excluded: its payload
  contract is reserved. `validate_strict_envelope` therefore accepts
  mission-run envelopes with `schema_version="3.0.0"`.
- `RuntimeActorIdentity` and the six `mission_next` payload models now
  reject unknown extra fields (`extra="forbid"`), matching every other
  strict payload family; their generated JSON schemas gained
  `additionalProperties: false`.

### Added

- `spec_kitty_events.zeitgeist_attrs`: the single owner of the mapping
  between the volatile families and zeitgeist's bounded event-frame attrs
  (`{str: str}`, ≤16 keys, ≤240 B per key/value, no forbidden keys).
  `to_zeitgeist_attrs(payload, envelope)` projects a volatile payload onto
  deterministic bounded attrs, leading with two envelope-sourced entries —
  `event_id` (Team Kitty dedupes moments on it) and `occurred_at` (the
  producer-declared occurrence time; relay receipt time carries neither).
  `from_zeitgeist_attrs()` validates inbound attrs against the kind's
  closed key vocabulary and returns a frozen `VolatileMoment`
  (`kind`, `ref`, `attrs`). Encoding never truncates: an oversize value
  raises instead, so that moment does not broadcast.
- Moments are identifiers and transition facts only. Declared unbroadcast —
  they stay in the local journal and are never part of any moment:
  structured shapes (`StatusTransitionPayload.evidence`,
  `DecisionInputRequestedPayload.options`) and free-text prose
  (`friendly_name`, `purpose_tldr`, `purpose_context`, a decision's
  `question` and `answer`, a forced transition's `reason`). Every family
  carries its actor as one canonical label string under `actor`
  (`actor_label`) — never as a field-for-field identity breakdown.
- Conformance fixtures for both codec directions under
  `conformance/fixtures/zeitgeist_attrs/` (13 valid goldens pinning exact
  attrs bytes per volatile type, 4 invalid rejections), registered in
  `manifest.json` under the new `zeitgeist_attrs` category.
- `MissionCreatedPayload` and `MissionClosedPayload` gained an optional
  plain-string `actor` (opaque identifier of who created/closed the
  mission). Optional — not required — because producers built these
  payloads without it before 8.0.0; requiring it would fail every in-flight
  emission at upgrade. It rides under the moment's `actor` key so a
  MissionCreated/Closed moment can say WHO (E2E-MVP §1.1).

### Fixed (PR #11 fix round 3)

- `RuntimeActorIdentity.actor_label` is exactly the required opaque
  `actor_id`; it no longer falls back to `display_name`. The previous
  display-name preference leaked free text onto the relay and made any
  oversize `display_name` raise at the 240-byte bound, dropping the whole
  moment. Goldens that pinned a display name now pin the actor id.
- The six mission-run payloads (`MissionRunStarted`, `NextStepIssued`,
  `NextStepAutoCompleted`, `DecisionInputRequested`,
  `DecisionInputAnswered`, `MissionRunCompleted`) gained optional
  `mission_id` / `mission_slug`. Without them, `extra="forbid"` rejected
  every mission-run event the live CLI producer emits
  (`specify_cli/sync/emitter.py` injects both keys post-hoc), breaking the
  CLI→Teamspace ingress under both strict and lenient validation; both keys
  now also ride/decode as moment identifiers.
- `conformance/test_pyargs_entrypoint.py` excludes the `zeitgeist_attrs`
  codec category from its event-fixture collection (those documents are
  `{payload, expected_attrs}` codec specifications, not envelopes) and pins
  the exclusion with a guard test: without it,
  `pytest --pyargs spec_kitty_events.conformance` failed all 13 codec
  entries while the in-repo suite stayed green.
- Known consumer follow-up: spec-kitty-saas#73 — stray `mission_key` in
  `apps/collaboration/tests/test_mission_next_conformance.py` (:24, :93,
  :113) fails `extra_forbidden` against 8.0.0; drop it when bumping this
  package there.

## [7.0.0] - 2026-08-21

F1-T1 (spec-kitty-rearchitecture, M1): strict journal profile + HarnessObservation.

### Breaking

- `MissionStartedPayload`, `MissionCompletedPayload`, `MissionCancelledPayload`,
  `PhaseEnteredPayload`, and `ReviewRollbackPayload` now reject unknown extra
  fields (`ConfigDict(extra="forbid")`; previously `frozen=True` only, so
  extras were silently ignored). No field was renamed or removed. The
  real spec-kitty producer output for `MissionStarted`/`PhaseEntered`/
  `MissionCompleted` (which already sends `mission_slug`) stays valid,
  because `mission_slug` is added to those three models (see `### Added`)
  *before* this hardening lands.
- `ValidationErrorCode` (closed enum) gains two members:
  `UNKNOWN_EVENT_TYPE`, `UNSUPPORTED_SCHEMA_VERSION`. Any code that
  exhaustively matches on `ValidationErrorCode` values must handle them.

### Added

- `spec_kitty_events.strict`: `STRICT_PROFILE_ID` (`"journal/v1"`),
  `STRICT_ENVELOPE_KEYS` (the 14 `Event` fields, all required present
  under the strict profile — nullable ones as explicit `null`),
  `STRICT_EVENT_TYPES` (19 admitted event types), `STRICT_TIMESTAMP_RULES`,
  and `validate_strict_envelope(record)` — a pure, deterministic,
  collect-all structured validator over a raw envelope dict. `Event`
  itself is unchanged and stays lenient; this is an opt-in profile for
  new producers/readers (the forthcoming F2 journal writer/reader, D1
  projector, Z1 client).
- `spec_kitty_events.harness_observation`: a new, volatile
  `HarnessObservation` event family. `ObservationKind` (closed, six
  members: `presence`, `lane_signal`, `focus_started`, `focus_heartbeat`,
  `focus_paused`, `focus_ended`), `PAYLOAD_ID_BY_KIND` (total map to
  `harness.<kind>.v1`), `HARNESS_OBSERVATION_PAYLOAD_IDS` (exactly six),
  `FORBIDDEN_OBSERVATION_KEYS` (v1), and `HarnessObservationPayload`
  (`extra="forbid"`, per-kind required/optional/forbidden field matrix).
  No time/TTL/user/team identity field exists on the payload by design —
  observations are never reduced into mission/WP state.
- `mission_slug: Optional[str] = None` added to `MissionStartedPayload`,
  `MissionCompletedPayload`, and `PhaseEnteredPayload` (display/back-compat
  field; `mission_id` remains the identity) — matches the shape the live
  spec-kitty producer (`sync/emitter.py` `emit_mission_started` /
  `emit_phase_entered` / `emit_mission_completed`) already emits.
- New JSON schema: `harness_observation_payload.schema.json`. Regenerated
  `mission_started_payload`, `mission_completed_payload`,
  `mission_cancelled_payload`, `phase_entered_payload`, and
  `review_rollback_payload` schemas (`additionalProperties: false`; three
  gain an optional `mission_slug` property).
- `spec_kitty_events.strict.SupportRow` / `SUPPORT_MATRIX` (24 rows: 18
  journal + 6 observation, exactly six payload IDs) and
  `support_matrix_digest()` — the machine-readable support matrix
  described in the F1 contract-freeze draft §3.4, generated to
  `support_matrix.json` (package data) by `schemas/generate.py` and
  covered by its `--check` drift gate. `MissionReopenedPayload` and
  `FollowUpRecordedPayload` (6.1.0) previously had no committed JSON
  schema (see the `[6.1.0]` entry below); both now do
  (`mission_reopened_payload.schema.json`,
  `follow_up_recorded_payload.schema.json`), since every support-matrix
  row must have one.
- Real fixture files for the `harness_observation` category
  (`conformance/fixtures/harness_observation/{valid,invalid}/`, 11
  fixtures) and a ninth conformance class, `envelope_strict_journal`
  (`conformance/fixtures/class_taxonomy/envelope_strict_journal/`, 7
  fixtures pinning the strict-profile-only negatives with an ordered
  `expected_error_codes` list), plus a replay golden proving
  `HarnessObservation` is never reduced into mission/WP state
  (`conformance/fixtures/harness_observation/replay/`) and a built-wheel
  content test (`tests/test_wheel_contents.py`).
- README.md's `**Package Version**` line is now pinned to
  `spec_kitty_events.__version__` by a regression test (same shape as
  the pre-existing `COMPATIBILITY.md` pin).

### Fixed

- `pyproject.toml`'s `harness_observation/{valid,invalid,replay}`
  package-data globs, added ahead of any matching file, now resolve —
  the fixtures named above exist and are verified present in a real
  built wheel by `tests/test_wheel_contents.py`.

### Known gaps carried into this release (see `COMPATIBILITY.md`)

- Replay/property-based reducer-determinism goldens R3 (timestamp
  ordering invariance) and R4 (hypothesis permutation property test) are
  not added; R1, R2, R5, R6 are covered.
  (`tests/integration/test_lifecycle_replay.py`,
  `tests/property/test_lifecycle_determinism.py`.)
- T7 (re-running the timestamp-semantics consumer-substitution fixture
  against a `HarnessObservation` envelope) is not added.
- C5's dedicated mirror test (asserting the exact symbol list
  spec-kitty's `tests/contract/spec_kitty_events_consumer/
  test_consumer_contract.py` imports) is not added; the full suite
  passing and `__init__.py`'s exports being purely additive is indirect,
  not dedicated, evidence.
- `contracts/README.md` table rows for the new module/contract are not
  updated.
- Local-appender canonicalization (the `.kittify/canonical-events.jsonl` /
  `status.events.jsonl` rows written by
  `spec-kitty/src/specify_cli/status/lifecycle_events.py`) is out of scope
  for this package; those rows fail the strict profile today and are left
  untouched (fixture-backed: `class_taxonomy/envelope_strict_journal/
  local_appender_envelope_5_0_0.json`, X10).

## [6.1.0] - 2026-06-14

### Added

- **Canonical contracts for two post-mission lifecycle events** (`MissionReopened`,
  `FollowUpRecorded`) — additive, wire-compatible. Added `MissionReopenedPayload`
  and `FollowUpRecordedPayload` pydantic models (`ConfigDict(frozen=True,
  extra="forbid")`), the `MISSION_REOPENED`/`FOLLOW_UP_RECORDED` type constants,
  membership in `MISSION_EVENT_TYPES`, package-root re-exports, and
  `_EVENT_TYPE_TO_MODEL` registry entries. Field shapes mirror the producer call
  sites in `spec-kitty/src/specify_cli/status/lifecycle_events.py`
  (`emit_mission_reopened` / `emit_follow_up_recorded`) and the mission
  data-model `mission-lifecycle-dispatch-drg-closeout-01KV0S99/data-model.md`.
  `MissionReopened` carries `mission_id`, `mission_slug`, `reason`, `reopened_by`,
  `reopened_at`, and optional `cleared_merge`. `FollowUpRecorded` carries
  `mission_id`, `mission_slug`, a `follow_up_type` discriminator (`"commit"`/`"pr"`),
  conditional `commit_sha`/`pr_number`, `recorded_by`, and `recorded_at`; a
  model-level validator enforces the commit-vs-pr conditional-required rule.
  Consumer: spec-kitty mission `01KV0S99` (PR Priivacy-ai/spec-kitty#1926).
  No JSON-schema entry yet (the schema layer is optional secondary).
- **`reduce_lifecycle_events` post-mission semantics** for the two new events.
  Because `MissionReopened`/`FollowUpRecorded` are members of
  `MISSION_EVENT_TYPES`, they now flow through the lifecycle reducer with
  explicit handlers placed *before* the generic post-terminal guard (which would
  otherwise misfire and flag them as `Event after terminal state` anomalies).
  A `MissionReopened` is valid only when the mission is terminal and transitions
  it to the new actionable `MissionStatus.REOPENED` state (non-terminal, so a
  fresh `MissionCompleted` is processed normally); a `FollowUpRecorded` is valid
  only when terminal and leaves `mission_status` unchanged (a recorded fact).
  Inverse contract: either event arriving before completion (mission not in a
  terminal state) is itself flagged as a `… before completion` anomaly. All
  other event semantics and existing anomaly detection are preserved.
- `MissionStatus.REOPENED = "reopened"` enum member (actionable, NOT in
  `TERMINAL_MISSION_STATUSES`).

## [6.0.0] - 2026-06-07

### Breaking

- **`genesis` added to the canonical `Lane` vocabulary** (major bump per
  `contracts/lane-vocabulary.md`: adding a canonical lane is a contract change).
  `genesis` is the non-display, pre-finalize **origin** lane: a work-package
  with no recorded lane events derives as `genesis` until `finalize-tasks` seeds
  it to `planned`. It is producer-side only — never a display/summary lane.
  Consumers that exhaustively switch over `Lane` (or pin `len(Lane) == 9`) must
  handle the new member. The on-wire envelope `schema_version` is **unchanged**
  at `3.0.0` — this widens the accepted lane value set without changing the
  wire-format shape.

### Added

- `Lane.GENESIS = "genesis"` enum member.
- `(genesis -> planned)` as a first-class allowed transition (the finalize-tasks
  seed; no `force` required). `genesis -> canceled` is allowed via the generic
  non-terminal cancel rule. All other edges into/out of `genesis` are rejected.
- `CANONICAL_TO_SYNC_V1[genesis] = planned` and
  `CANONICAL_TO_SYNC_V2[genesis] = planned` (sync mappings remain total).
- `NON_DISPLAY_LANES = {Lane.GENESIS}` and ordered `DISPLAY_LANES` so consumers
  do not infer board, summary, or UI lanes from every `Lane` member.
- Regenerated `lane.schema.json` / `status_transition_payload.schema.json` to
  include `genesis`.

### Migration

- Downstream consumers (CLI, `spec-kitty-saas`) must update their
  `spec-kitty-events` constraint to `>=6.0.0` and accept `from_lane="genesis"`
  on `WPStatusChanged`. Until they do, a genesis seed cannot fan out as a valid
  payload — producers gate on the installed package's lane capability.
- Consumers that render board columns, lane filters, summary chips, or progress
  rows must derive those surfaces from `DISPLAY_LANES`, not `Lane`, because
  `genesis` is canonical on the wire but not user-displayable.

## [5.2.0] - 2026-05-22

### Added

- **Canonical event-type contracts for seven previously-uncontracted SaaS-bound events** (additive, wire-compatible). Added pydantic payload models and `_EVENT_TYPE_TO_MODEL` entries for `WPAssigned`, `BuildRegistered`, `BuildHeartbeat`, `HistoryAdded`, `ErrorLogged`, `DependencyResolved`, `MissionOriginBound`. Each model uses `ConfigDict(frozen=True, extra="forbid")`. Field shapes are derived from the canonical producer call sites in `spec-kitty/src/specify_cli/sync/emitter.py` (commit `43305c12c`, lines 720–1431). Mission: `canonical-producer-contracts-legacy-envelope-01KS7JM3`. Canonical authority: `kitty-specs/canonical-producer-contracts-legacy-envelope-01KS7JM3/data-model.md`.

- **`LOCAL_ONLY_EVENT_TYPES` machine-readable classification surface** (additive). New `frozenset[str]` exported from the package root. Empty in this release — every CLI-emitted event audited as of `spec-kitty` `43305c12c` routes through `SpecKittyEventEmitter._emit()` (the SaaS-bound central path). The surface is published so downstream consumers (CLI canonical-producer lint, SaaS adapter) can import the set and adjust enforcement without re-shipping a contract.

- **`legacy_envelope_v1` named compatibility contract** (additive). New `spec_kitty_events.legacy` module exporting `LegacyEnvelopeNormalizer`, `NormalizedEnvelope`, `UnnormalizableLegacyDiagnostic`, `NormalizationResult`, `LEGACY_ENVELOPE_CONTRACT_NAME`, and `RECOGNIZED_LEGACY_SHAPES`. Three named legacy shapes are recognized in v1: `pre_3_0_envelope` (pre-3.0 envelopes missing `project_uuid`; minted via deterministic `uuid5(NAMESPACE_URL || 'spec-kitty-events/legacy', f'{node_id}/{build_id}')`), `feature_keys_envelope` (retired `feature_slug` / `feature_number` keys mapped to `mission_slug` / `mission_number`), and `awaiting_review_synonym` (payload `to_lane = "awaiting-review"` mapped to canonical `"in_review"`). Un-normalizable rows surface as structured `UnnormalizableLegacyDiagnostic` rather than silent passes. Audit-preserving: both result variants carry the original `raw` dict. Phase 3 (`spec-kitty-saas#274`) consumes this contract to replace the implicit `_should_validate_strict_envelope()` carve-out. Canonical authority: `kitty-specs/canonical-producer-contracts-legacy-envelope-01KS7JM3/contracts/legacy-envelope-v1.md`.

- **Legacy-envelope conformance fixtures**. Added `conformance/fixtures/legacy/pre_3_0_envelope_normalizes.json` (normalization-success) and `conformance/fixtures/legacy/unrecognized_legacy_diagnostic.json` (un-normalizable). Both registered in `manifest.json` under `event_type: "LegacyEnvelope"` with `fixture_type: "legacy_normalization"`.

### Changed

- **`validate_event()` enforces `validate_transition()` for `WPStatusChanged`** (semantically tighter, wire-compatible). When the pydantic shape layer accepts a `WPStatusChanged` payload, `validate_event()` now also runs the `status.validate_transition()` business-rule check. Unforced backward review-rejection transitions (the rc14→rc22 drift signature) now fail through the public conformance gate with `ModelViolation` entries that preserve the documented routing substrings `force=True` and `review-rejection`. The new behavior is gated behind a `_SEMANTIC_VALIDATORS` registry so future event types with business rules plug in additively. Mission: `canonical-producer-contracts-legacy-envelope-01KS7JM3`.

- **Pyargs conformance entrypoint extracts `.input` from wrapper fixtures**. Fixtures whose on-disk shape is `{class, expected, input, notes, [expected_error_code]}` (class_taxonomy, historical_row_raw, lane_mapping_legacy, legacy normalization) are now correctly routed: the test extracts `entry["input"]` before calling `validate_event`. Lane-mapping and legacy-envelope fixtures are excluded from the `validate_event` parametrization via `event_type` / `fixture_type` filters and exercised by dedicated tests. Diagnostic-taxonomy fixtures whose `event_type` is a sentinel (e.g. `"<missing>"`) are also excluded.

- **Stale `wp-status-changed-invalid-lane` fixture corrected**. The fixture's `to_lane` value was `"in_review"`, which has been canonical since 3.0. Replaced with `"in_reveiw"` (typo) so the Lane enum genuinely rejects it. Manifest notes updated.

- **Stale `alias_doing_normalized` fixture corrected**. The fixture used `from_lane: planned, to_lane: doing` which after alias normalization (`doing → in_progress`) produced an illegal `planned → in_progress` transition. Changed `from_lane` to `claimed` so the resulting `claimed → in_progress` transition is legal under `_ALLOWED_TRANSITIONS`. The fixture's original intent (alias normalizes to canonical) is preserved.

## [5.1.0] - 2026-05-17

### Changed

- **Executable timestamp semantics** (additive, wire-compatible). The
  `Event.timestamp` field's documentation, model docstring, and committed
  JSON Schema description now explicitly state that the value is the
  producer-assigned wall-clock occurrence time, and that consumers MUST NOT
  substitute server-receipt, import, drain, or replay time for it. The wire
  identifier (`timestamp`) is unchanged. Mission:
  `executable-event-timestamp-semantics-01KRNME2`.
  Canonical authority: `kitty-specs/teamspace-event-contract-foundation-01KQHDE4/data-model.md`
  (Timestamp Semantics: Rules R-T-01 producer wins, R-T-02 no name collision,
  R-T-03 ordering invariance).

### Added

- **Backward-transition replay conformance fixture** (additive,
  wire-compatible). Added the review-rejection cycle replay fixture under
  `conformance/fixtures/edge_cases/replay/` and included it in package data so
  consumers can exercise forced backward-transition handling directly from the
  wheel.

- `spec_kitty_events.conformance.assert_producer_occurrence_preserved` and
  `spec_kitty_events.conformance.TimestampSubstitutionError` — reusable
  consumer-side conformance helper and typed error for asserting that a
  consumer's persisted occurrence-time value equals the producer's canonical
  `timestamp`. Consumers SHOULD add a regression test calling this helper
  against the new committed fixtures in
  `src/spec_kitty_events/conformance/fixtures/timestamp_semantics/`.

### Migration Note

Consumers that previously stored server-receipt, import, drain, or replay
time under a column or field literally named `timestamp` (and used that value
as canonical event occurrence time in projections, scorecards, audit logs,
or activity feeds) must:

1. Add a separately named slot for receipt time (recommended: `received_at`).
2. Preserve the producer's `timestamp` end-to-end through ingestion and
   projection.
3. Add a regression test calling
   `assert_producer_occurrence_preserved(envelope, persisted_occurrence_time)`
   against the "old producer / recent receipt" fixture to prove the ingestion
   path does not collapse the two values.

## [5.0.0] - 2026-05-01

> **Package 5.0.0; envelope schema remains 3.0.0.** This release is a
> major **package** bump for contract behaviour changes; the on-wire
> envelope `schema_version` is unchanged at `3.0.0` (the
> cutover-contract version pinned by
> `spec_kitty_events.cutover.CUTOVER_ARTIFACT.cutover_contract_version`).
> Producers must continue to emit `schema_version="3.0.0"`.

### Breaking Changes

- **`in_review` is now a canonical lane** (FR-001, FR-002). Consumers that
  previously rejected `in_review` as an unknown lane now accept it. Update
  consumer code that switches on the lane vocabulary's exact membership.

- **Payload contracts reconciled** (FR-003, FR-004). `MissionCreatedPayload`,
  `WPStatusChangedPayload`, and `MissionClosedPayload` are now the single
  source of truth; CLI and SaaS producers must conform. See the reconciliation
  log in `kitty-specs/teamspace-event-contract-foundation-01KQHDE4/contracts/payload-reconciliation.md`.

- **Recursive forbidden-key validator** (FR-005). The package now rejects
  envelopes containing legacy keys (`feature_slug`, `feature_number`,
  `mission_key`, plus the audit-derived expansion) at any depth, including
  inside array elements. The public cutover gate
  (`assert_canonical_cutover_signal`) now routes through the recursive
  walker too — pre-bump it only checked the top level and the immediate
  payload.

### Added

- `ValidationError` and `ValidationErrorCode` for structured rejection
  reporting (NFR-006).
- `forbidden_keys` module with `FORBIDDEN_LEGACY_KEYS` and the recursive
  validator.
- Eight-class conformance fixture suite covering canonical envelopes,
  historical synthesized envelopes, every rejection class, raw historical
  rows, and lane-mapping legacy.
- `COMPATIBILITY.md` section: local-CLI compatibility vs TeamSpace ingress
  validity.

### Fixed

- `MissionClosed` payload disagreement between CLI emission and library
  model (resolved per the reconciliation log).

---

## 4.0.0 — 2026-04-23

### Breaking

- **DecisionPoint contract frozen for Decision Moment V1.** `DecisionPointOpenedPayload`, `DecisionPointDiscussingPayload`, and `DecisionPointResolvedPayload` are now Pydantic v2 discriminated unions keyed by `origin_surface` (`"adr"` or `"planning_interview"`). Existing 3.x ADR producers must add `origin_surface: "adr"` to every DecisionPoint payload.
- **`DecisionPointResolved` (interview variant) requires `terminal_outcome`** (`"resolved" | "deferred" | "canceled"`). No grace period — 4.x validators fail closed. Cross-field constraints on `final_answer`/`rationale`/`other_answer` are enforced by a Pydantic `model_validator`.

### Added

- `DecisionPointWidened` event type for Slack-backed widening of an interview-origin Decision Moment. Carries `channel`, `teamspace_ref`, `default_channel_ref`, `thread_ref`, `invited_participants`, `widened_by`, timestamps.
- `WIDENED` state in `DecisionPointState` enum. Duplicate `DecisionPointWidened` for the same `decision_point_id` is idempotent.
- Interview-origin fields on `DecisionPointOpened`: `origin_flow` (`charter`/`specify`/`plan`), `question`, `options`, `input_key`, `step_id`.
- V1 projection fields on `ReducedDecisionPointState`: `origin_surface`, `origin_flow`, `question`, `options`, `input_key`, `step_id`, `widening`, `terminal_outcome`, `final_answer`, `other_answer`, `summary`, `actual_participants`, `resolved_by`, `closed_locally_while_widened`, `closure_message`.
- Shared models: `SummaryBlock`, `TeamspaceRef`, `DefaultChannelRef`, `ThreadRef`, `ClosureMessageRef`, `WideningProjection`, `ParticipantExternalRefs`.
- `ParticipantIdentity` extended with optional `external_refs` (Slack/Teamspace IDs carried losslessly for replay).
- New reducer anomaly kind: `origin_mismatch` (events for the same `decision_point_id` with inconsistent `origin_surface`).
- Six golden replay fixtures for every V1 scenario, plus invalid conformance fixtures for schema enforcement.

### Unchanged / compatible

- `DecisionInputRequested` and `DecisionInputAnswered` payloads remain 3.x-compatible.
- ADR semantics on `DecisionPointOpenedAdrPayload`, `DecisionPointDiscussingAdrPayload`, `DecisionPointResolvedAdrPayload` are preserved exactly.
- `DecisionPointOverridden` accepts existing 3.x payloads; the optional new `origin_surface` field is additive.

### Behaviour rules

- `DecisionInputAnswered` is emitted ONLY when a real final answer is written back. Deferred and canceled terminal outcomes do NOT emit a `DecisionInputAnswered`.
- When the mission owner answers locally while a widened Slack discussion is open, `DecisionPointResolved.closed_locally_while_widened=true` is set. `closed_locally_while_widened=true` is only legal when a prior `DecisionPointWidened` exists for the same `decision_point_id`; otherwise the reducer raises an `invalid_transition` anomaly and the field is projected as `false`.

### Migration

- 3.x ADR producers: add `origin_surface: "adr"` to every DecisionPoint payload. No other field changes required.
- 3.x `DecisionInput*` producers: no changes required.
- New interview-origin producers (`spec-kitty#757`, `spec-kitty#758`): use `DecisionPointOpenedInterviewPayload`, `DecisionPointWidenedPayload`, `DecisionPointDiscussingInterviewPayload`, `DecisionPointResolvedInterviewPayload`.

### Internal

- `DECISIONPOINT_SCHEMA_VERSION` bumped from `"2.6.0"` to `"3.0.0"`.

---

## 3.3.0 — Mission Analytics Contracts (2026-04-22)

### Added

- Added canonical analytics payload contracts:
  `TokenUsageRecordedPayload` and `DiffSummaryRecordedPayload`.
- Added `TOKEN_USAGE_RECORDED`, `DIFF_SUMMARY_RECORDED`, and
  `ANALYTICS_EVENT_TYPES` exports.
- Added committed JSON schemas and conformance fixtures for the analytics
  payload family.

### Why

- `spec-kitty` and `spec-kitty-saas` now have a canonical contract surface for
  Mission Scorecard token/cost accounting and diff-summary reporting.
- Downstream consumers no longer need repo-local telemetry schemas for these
  analytics records.

## 2.9.0 — Approved Lane Contract (2026-04-04)

### Added

- Added canonical `Lane.APPROVED` to the status state model.
- Added `SyncLaneV2`, `CANONICAL_TO_SYNC_V2`, and `canonical_to_sync_v2()` for
  consumers that need an explicit `approved` board column.
- Added committed `sync_lane_v2.schema.json`.

### Changed

- `SyncLaneV1` remains locked for existing inputs, and now maps the additive
  `approved` canonical lane to legacy `done`.
- Expanded status transition validation to cover the full 8-lane workflow used
  by current Spec Kitty runtimes:
  `in_progress -> approved`, `for_review -> approved`, `approved -> done`,
  `for_review -> planned`, `approved -> in_progress`, and `approved -> planned`.
- `approved` transitions now require evidence, matching runtime emission.

### Migration

- Consumers that only need the legacy 4-lane sync model can stay on
  `canonical_to_sync_v1()`.
- Consumers that need to distinguish `approved` from `done` should move to
  `canonical_to_sync_v2()` or consume canonical `Lane` values directly.

## 2.4.0 — Mission Dossier Parity Event Contracts (2026-02-21)

### Added

**Domain events (4 new event types)**:
- `MissionDossierArtifactIndexedPayload` — emitted when an artifact is catalogued
- `MissionDossierArtifactMissingPayload` — emitted when an expected artifact is absent
- `MissionDossierSnapshotComputedPayload` — emitted when a dossier snapshot is computed
- `MissionDossierParityDriftDetectedPayload` — emitted when drift vs baseline is detected

**Provenance payload objects**:
- `LocalNamespaceTuple` — 5-field namespace key for collision-safe parity baseline scoping
- `ArtifactIdentity` — canonical artifact identity (path, class, run, wp scoping)
- `ContentHashRef` — content fingerprint (hash, algorithm, size, encoding)
- `ProvenanceRef` — source trace (event IDs, git SHA/ref, actor metadata)

**Reducer**:
- `MissionDossierState` — deterministic dossier projection output
- `reduce_mission_dossier(events)` — pure reducer: filter → sort → dedup → namespace-check → fold
- `NamespaceMixedStreamError` — raised when event stream spans multiple namespace tuples

**Conformance infrastructure**:
- 8 new JSON schemas in `src/spec_kitty_events/schemas/`
- 13 fixture cases + 2 replay streams in `conformance/fixtures/dossier/`
- `dossier` fixture category registered in `load_fixtures()`
- 5 new conformance test categories (§7.6)

### Key Invariants

- `artifact_class` is exclusively in `ArtifactIdentity` — never a top-level event payload field
- `manifest_version` is exclusively in `LocalNamespaceTuple` — never in event payloads
- Reducer sort key: `(lamport_clock, timestamp, event_id)` — three-field total order
- `NamespaceMixedStreamError` carries both expected and offending namespace tuples in the message

### Migration: spec-kitty consumers

**Version pin**: `spec-kitty-events>=2.4.0,<3.0.0`

No breaking changes. All existing exports (Event envelope, WPStatusChanged,
lifecycle, collaboration, glossary, mission-next families) are unchanged.

To emit dossier events:

```python
from spec_kitty_events import (
    MissionDossierArtifactIndexedPayload,
    LocalNamespaceTuple,
    ArtifactIdentity,
    ContentHashRef,
    MISSION_DOSSIER_ARTIFACT_INDEXED,
)
```

Always include a full `LocalNamespaceTuple` with all 5 required fields.
Use `validate_event(payload_dict, event_type)` to validate before emitting.

To reduce a dossier event stream:

```python
from spec_kitty_events import reduce_mission_dossier, NamespaceMixedStreamError

try:
    state = reduce_mission_dossier(events)
except NamespaceMixedStreamError:
    # partition stream by namespace first
    ...
```

### Migration: spec-kitty-saas consumers

**Version pin**: `spec-kitty-events>=2.4.0,<3.0.0`

No breaking changes. Import the four dossier payload models for ingestion-side validation:

```python
from spec_kitty_events import (
    MissionDossierArtifactIndexedPayload,
    MissionDossierArtifactMissingPayload,
    MissionDossierSnapshotComputedPayload,
    MissionDossierParityDriftDetectedPayload,
)
from spec_kitty_events.conformance import validate_event, load_replay_stream
```

Use fixture replay streams for integration test baselines:

```python
events = load_replay_stream("dossier-replay-happy-path")
events = load_replay_stream("dossier-replay-drift-scenario")
```

Namespace collision prevention: always include the full `LocalNamespaceTuple` when
keying parity baselines. The reducer rejects mixed-namespace streams; callers must
partition by namespace before calling `reduce_mission_dossier()`.

---

## [2.3.1] - 2026-02-17

### Added

- **Canonical replay fixture stream**: `full_lifecycle.jsonl` in
  `conformance/fixtures/mission_next/replay/` -- 8-event JSONL stream covering
  the full mission-next lifecycle. Each line is a complete `Event` envelope.
  Consumers replay through projections for integration testing.
- `load_replay_stream()` in `spec_kitty_events.conformance` for programmatic
  replay fixture access.

### Fixed

- **First tagged release with mission-next contracts**: v2.3.0 was committed
  but never tagged. This release (v2.3.1) is the first tagged release shipping
  the mission-next reducer with all three correctness guards:
  - Lifecycle `MissionCompleted` alias collision rejected via payload validation
  - `run_id` consistency enforced on all post-start events
  - Malformed payloads converted to anomalies (no reducer crash)

## [2.3.0] - 2026-02-17

### Added

- **Mission-next runtime contracts**: 7 event type constants (`MissionRunStarted`,
  `NextStepPlanned`, `NextStepIssued`, `NextStepAutoCompleted`,
  `DecisionInputRequested`, `DecisionInputAnswered`, `MissionRunCompleted`)
  and `MISSION_NEXT_EVENT_TYPES` frozenset.
- `RuntimeActorIdentity` value object mirroring the runtime's `ActorIdentity`
  schema (human, llm, service actor types with provider/model/tool metadata).
- 6 typed payload models for run-scoped mission execution events.
- `MissionRunStatus` enum (`RUNNING`, `COMPLETED`) with `TERMINAL_RUN_STATUSES`.
- `MissionNextAnomaly` and `ReducedMissionRunState` reducer output models.
- `reduce_mission_next_events()` — deterministic reducer for mission run state
  materialization with step tracking, decision lifecycle, and anomaly detection.
- Compatibility alias — `"MissionCompleted"` accepted as `"MissionRunCompleted"`
  for run-scoped events during migration window.
- `NextStepPlanned` reserved constant (payload contract deferred until runtime emits).
- 7 new JSON Schema files for mission-next models (44 total).
- 9 conformance payload fixtures (6 valid, 3 invalid) in `mission_next/` category.
- Hypothesis property tests for reducer determinism (200 permutations) and
  idempotent dedup (100 examples).
- 22 new exports (total package exports: 126).

## [2.2.0] - 2026-02-17

### Added

- **UUID event ID acceptance** (backward-compatible): Envelope fields (`event_id`,
  `causation_id`, `correlation_id`) now accept ULID (26-char Crockford base32),
  hyphenated UUID (36-char), and bare hex UUID (32-char).
- `normalize_event_id()` public function for canonical ID normalization.
  Exported in `__init__.py`.
- JSON Schema patterns widened for all 3 inbound formats with strict Crockford
  base32 validation for ULIDs.
- 2 new conformance fixtures: `event-uuid-hyphenated`, `event-uuid-bare`.

### Changed

- **ULID canonicalization**: 26-char ULID IDs are now uppercased to canonical form
  and validated against Crockford base32 charset (I, L, O, U rejected).
- **UUID canonicalization**: UUID IDs lowercased to canonical hyphenated form.

## [2.1.0] - 2026-02-15

### Added

- **Collaboration event contracts** (Feature 006):
  - 14 new event type constants and `COLLABORATION_EVENT_TYPES` frozenset
  - 3 identity/target models: `ParticipantIdentity`, `AuthPrincipalBinding`, `FocusTarget`
  - 14 typed payload models for participant lifecycle, drive intent, focus, step execution,
    advisory warnings, communication, and session linking
  - `ReducedCollaborationState` materialized view with 15 fields
  - `reduce_collaboration_events()` -- dual-mode reducer (strict/permissive) with seeded roster
    support
  - `UnknownParticipantError` for strict mode enforcement
  - `CollaborationAnomaly` for non-fatal issue recording
  - 17 new JSON Schema files for collaboration models (28 total)
  - 7 conformance payload fixtures (5 valid, 2 invalid)
  - Hypothesis property tests for reducer determinism
  - Performance benchmark (10K events in <1s)
- 36 new exports (total package exports: 104)
- SaaS-authoritative participation model documentation
- Canonical envelope mapping convention

### Changed

- **Version**: Graduated from `2.0.0rc1` to `2.1.0`.
- **Public API**: 104 exports in `__init__.py` (up from 68 in 2.0.0rc1). Added 14 event type
  constants, 3 identity/target models, 14 payload models, 3 reducer/error models, and
  `COLLABORATION_EVENT_TYPES` frozenset and `reduce_collaboration_events` function.

## [2.0.0rc1] - 2026-02-12

### Added

- **Lane Mapping Contract** (Feature 005, WP01): `SyncLaneV1` enum with 4 consumer-facing lanes
  (`planned`, `doing`, `for_review`, `done`), `CANONICAL_TO_SYNC_V1` immutable mapping, and
  `canonical_to_sync_v1()` function. Consumers import this instead of hardcoding the 7-to-4 lane
  mapping. See [COMPATIBILITY.md](COMPATIBILITY.md) for the full mapping table.
- **JSON Schema Artifacts** (Feature 005, WP02): 11 JSON Schema files generated from Pydantic v2
  models, committed as canonical contract documents. Build-time generation script with CI drift
  detection (`python -m spec_kitty_events.schemas.generate --check`). Schemas available via
  `load_schema()` and `list_schemas()` from `spec_kitty_events.schemas`.
- **Conformance Validator API** (Feature 005, WP03): `validate_event()` with dual-layer validation
  (Pydantic primary + JSON Schema secondary). Returns structured `ConformanceResult` with separate
  `model_violations` and `schema_violations` buckets. Graceful degradation when `jsonschema` is not
  installed (unless `strict=True`).
- **Canonical Fixtures** (Feature 005, WP04): Manifest-driven fixture suite with `load_fixtures()`
  and `FixtureCase` dataclass for programmatic access. Categories: `events`, `lane_mapping`,
  `edge_cases`. Bundled as package data.
- **Conformance Test Suite** (Feature 005, WP05): Pytest-runnable via
  `pytest --pyargs spec_kitty_events.conformance`. Manifest-driven tests covering all event types,
  lane mappings, and edge cases. Consumer test helpers: `assert_payload_conforms()`,
  `assert_payload_fails()`, `assert_lane_mapping()`.
- **`[conformance]` Optional Extra** (Feature 005, WP06):
  `pip install spec-kitty-events[conformance]` adds `jsonschema>=4.21.0,<5.0.0` for full
  dual-layer validation.

### Changed

- **Version**: Graduated from `0.4.0-alpha` to `2.0.0rc1` (PEP 440 compliant).
- **SCHEMA_VERSION**: Updated to `"2.0.0"` (locked for the 2.x series lifetime).
- **Public API**: 68 exports in `__init__.py` (up from 65 in 0.4.0-alpha). Added `SyncLaneV1`,
  `CANONICAL_TO_SYNC_V1`, and `canonical_to_sync_v1`.

### Migration from 0.4.x

> Full migration guide in [COMPATIBILITY.md](COMPATIBILITY.md).

1. **Update dependency pin**:
   ```toml
   # pyproject.toml
   dependencies = [
       "spec-kitty-events>=2.0.0rc1,<3.0.0",
   ]
   ```

2. **Replace hardcoded lane mappings** with the canonical contract:
   ```python
   # Before (consumer code):
   LANE_MAP = {"planned": "planned", "in_progress": "doing", ...}
   sync = LANE_MAP[lane_value]

   # After:
   from spec_kitty_events import Lane, SyncLaneV1, canonical_to_sync_v1
   sync_lane = canonical_to_sync_v1(Lane.IN_PROGRESS)  # SyncLaneV1.DOING
   ```

3. **Replace local status enums** with `SyncLaneV1` import:
   ```python
   # Before:
   class MyStatus(str, Enum):
       PLANNED = "planned"
       DOING = "doing"
       ...


   # After:
   from spec_kitty_events import SyncLaneV1
   # Use SyncLaneV1.PLANNED, SyncLaneV1.DOING, etc.
   ```

4. **Add conformance CI step** (recommended):
   ```bash
   pip install "spec-kitty-events[conformance]>=2.0.0rc1,<3.0.0"
   pytest --pyargs spec_kitty_events.conformance -v
   ```

5. **Event model changes**: The `Event` model now requires `correlation_id` (ULID) and includes
   `schema_version` (default `"1.0.0"`) and `data_tier` (default `0`). If you construct `Event`
   instances directly, add `correlation_id` to your constructors.

## [0.4.0-alpha] - 2026-02-09

### Added

- **Canonical Event Contract** (Feature 004): `correlation_id`, `schema_version`, `data_tier`
  fields on `Event` model. Mission lifecycle event contracts: `MissionStarted`, `MissionCompleted`,
  `MissionCancelled`, `PhaseEntered`, `ReviewRollback` with typed payload models.
- **Lifecycle Reducer**: `reduce_lifecycle_events()` with cancel-beats-re-open precedence,
  rollback-aware phase tracking, and deterministic ordering.
- **Mission Constants**: `SCHEMA_VERSION`, `MISSION_EVENT_TYPES`, `TERMINAL_MISSION_STATUSES`,
  `MissionStatus` enum.
- **Lifecycle Output Models**: `LifecycleAnomaly`, `ReducedMissionState`.

## [0.3.0-alpha] - 2026-02-08

### Added

- **Status State Model Contracts** (Feature 003): 7-lane canonical status model with `Lane` enum,
  transition validation, and deterministic reducer.
- **Enums**: `Lane` (7 lanes), `ExecutionMode` (worktree | direct_repo).
- **Evidence Models**: `RepoEvidence`, `VerificationEntry`, `ReviewVerdict`, `DoneEvidence`.
- **Transition Models**: `ForceMetadata`, `StatusTransitionPayload` (immutable, cross-field
  validated), `TransitionValidationResult`, `TransitionError`.
- **Reducer**: `reduce_status_events()` with rollback-aware precedence, `WPState`,
  `TransitionAnomaly`, `ReducedStatus`.
- **Utilities**: `normalize_lane()` (alias handling), `validate_transition()`,
  `status_event_sort_key()`, `dedup_events()`.
- **Constants**: `TERMINAL_LANES`, `LANE_ALIASES`, `WP_STATUS_CHANGED`.

## [0.2.0-alpha] - 2026-02-07

### Added

- **GitHub Gate Observability Contracts** (Feature 002): `GatePayloadBase`, `GatePassedPayload`,
  `GateFailedPayload` models. `map_check_run_conclusion()` for deterministic mapping from GitHub
  `check_run` conclusion strings to event types. `UnknownConclusionError` exception.
- Ignored conclusions (`neutral`, `skipped`, `stale`) logged with optional callback.

## [0.1.1-alpha] - 2026-02-07

### Added

- `project_uuid` field on `Event` model (required, `uuid.UUID`).
- `project_slug` field on `Event` model (optional, `str`, default `None`).

### Breaking Changes

- All `Event()` constructors must now include `project_uuid` parameter.

## [0.1.0-alpha] - 2026-01-27

### Added

- **Core Event Model**: Immutable `Event` with causal metadata (Pydantic frozen). ULID event IDs,
  Lamport clocks, causation chains.
- **Lamport Clocks**: `LamportClock` with `tick()`, `update()`, `current()`.
- **Conflict Detection**: `is_concurrent()`, `total_order_key()`, `topological_sort()`.
- **CRDT Merge Functions**: `merge_gset()` (grow-only sets), `merge_counter()` (with dedup).
- **State-Machine Merge**: `state_machine_merge()` with priority-based winner selection.
- **Error Logging**: `ErrorLog` with append-only semantics and retention policy.
- **Storage Adapters**: Abstract base classes (`EventStore`, `ClockStorage`, `ErrorStorage`) and
  in-memory implementations.
- **Type Safety**: Full `mypy --strict` compliance, `py.typed` marker (PEP 561).

---

[2.3.1]: https://github.com/Priivacy-ai/spec-kitty-events/compare/v2.3.0...v2.3.1
[2.3.0]: https://github.com/Priivacy-ai/spec-kitty-events/compare/v2.2.0...v2.3.0
[2.2.0]: https://github.com/Priivacy-ai/spec-kitty-events/compare/v2.1.0...v2.2.0
[2.1.0]: https://github.com/Priivacy-ai/spec-kitty-events/compare/v2.0.0rc1...v2.1.0
[2.0.0rc1]: https://github.com/Priivacy-ai/spec-kitty-events/compare/v0.4.0-alpha...v2.0.0rc1
[0.4.0-alpha]: https://github.com/Priivacy-ai/spec-kitty-events/compare/v0.3.0-alpha...v0.4.0-alpha
[0.3.0-alpha]: https://github.com/Priivacy-ai/spec-kitty-events/compare/v0.2.0-alpha...v0.3.0-alpha
[0.2.0-alpha]: https://github.com/Priivacy-ai/spec-kitty-events/compare/v0.1.1-alpha...v0.2.0-alpha
[0.1.1-alpha]: https://github.com/Priivacy-ai/spec-kitty-events/compare/v0.1.0-alpha...v0.1.1-alpha
[0.1.0-alpha]: https://github.com/Priivacy-ai/spec-kitty-events/releases/tag/v0.1.0-alpha
