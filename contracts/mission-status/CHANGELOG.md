# Changelog

All notable changes to the `mission-status` contract are recorded here, newest first. The
module version is the `info.version` of `openapi.yaml`.

## 13.0.0-SNAPSHOT

### Histories and the stream serve a line's `activation_id` (#461)

**Breaking against `13.0.0-rc.1`** (within the `13.0.0` major). `RowEvent` gains the optional `activation_id`, and the
items of the three history routes gain it with the stored rows of `mission-write` they nest: the id of the Charter
activation the writer's project worked under, as sent, absent when the write sent none. A client generated from
`13.0.0-rc.1` refuses a line that carries it; upgrade clients and services together. No projection reads it, the
overviews do not serve it, and lines of one ledger that differ in it are no anomaly.

### Served progression outcomes carry their attempt (#459)

**Breaking.** A served progression outcome (history items, stream row events) requires `attempt_id`. A 13.0.0 client
refuses a progression outcome line stored without it, such as one written under `13.0.0-rc.1`; the service still
reads such a line (its line reader checks the generic members only) and folds it.

### History and the stream serve the emission fact (#459)

**Breaking against `13.0.0-rc.1`** (within the `13.0.0` major). The work-package history items and the stream's row
events nest `StoredWorkPackageRow`, whose operational fact payload gains the `EmissionFact` variant
(`fact_type: emission`, see `mission-write`). A client generated from `13.0.0-rc.1` refuses an item holding one;
upgrade clients and services together. The fold knows the fact type (no `fact_type_unknown`) and counts it in
`factCount`; it moves no state, and a later refused progression changes nothing of it.

## 13.0.0-rc.1

### The contract states its licence

`info.license` is `EUPL-1.2-or-later` (SPDX `EUPL-1.2+`), so the bundle in the release names the licence it is
distributed under (EUPL-1.2 Art. 5; the Operator's ruling "Before rc.1").

### `getMission` names its 404 body and declares its 500; descriptions (#436, landing review)

**Changed.** `GET /missions/{missionId}` (`getMission`) now answers its `404` with the `WorkPackageHistoryRefusal`
body (response `MissionHistoryNotFound`, `code` `not_found`), as every other route of the Mission does, instead of the
generic `Problem`, and declares `500` with `ReadRefusal` (response `ReadFailed`: `ledger_unreadable`,
`mission_dir_unreadable`, `internal_error`), which it already answered undeclared. A client generated from an
earlier contract decoded both through `default`.

**Clarified.** `WorkPackageHistoryItem` and `MissionHistoryItem` now take the write contract's
`StoredWorkPackageRow` and `StoredMissionRow` by reference (with their own title, description and examples) instead
of copying their members: one representation of the stored row; the bundled form is unchanged. `FoldAnomalyReason`
says that a `duplicate_event_id_disagrees` conflict is reported, not decided: writes to the work package stay
accepted, judged against the state its other rows fold to, and the anomaly stays served (the Operator's ruling
Q-30). The event stream states that a resume serves the lines after the resumed one in the ledger's order, which
the service's appends keep equal to `event_id` order; over a ledger reordered by hand (unsupported) a resume can
skip a row or serve one again. No value is accepted or refused differently.

### The read refusal bodies carry the open `ReadRefusalCode`; served counters are bounded (#436 review)

**Changed.** `StreamRefusal.code`, `WorkPackageHistoryRefusal.code` and `PageCursorRefusal.code` are now the open
`ReadRefusalCode` (FR-029, FR-039) instead of a closed `enum` or `const` of their own, so a code a later release adds on
these routes is routed to generic handling by the status instead of failing a client's decoding. The values served
today are unchanged, and so is each body's `status`. `StreamRefusal.code` is no longer provisional: its rationale
(no `event_id` cursor) was settled by Q-6. `wpTotal`, `transitionCount`, the `StateCounts` values, `forceCount`,
`factCount` and `anomalyCount` carry the bound `maximum: 9007199254740991` (2^53−1, FR-023) that the other served
integers carry.

### Source citations removed (#436, Q-24)

No schema, property or parameter carries `x-source` any more, and the lint rule that required a citation on every
property of a resource schema is gone: the citations pointed at Python sources that retired with the package, or at
a Mission's scratch file, and the contract is itself the authority over the wire (ADR-0011). `x-derived` stays only
where it states a rule the description does not, its inputs naming a contract property or the Java class that
carries the rule. No validation changes; only `x-` annotations are removed.

### A stream cursor is a ULID: its first character is `0` to `7` (#436)

**Breaking.** `StreamCursor`, `LastEventId` and the `cursor` parameter take the ULID form of `EventId`
(`^[0-7][0-9A-HJKMNP-TV-Z]{25}`); a cursor above 2^128 names no row the service can hold, and is now `400
invalid_stream_cursor` instead of a `log-truncated` reset. A ledger line whose `event_id` is above 2^128 is
unparseable.

### A Mission folder that cannot be read is listed as unreadable (#384, #436 WP07, Q-19)

`GET /missions` no longer refuses the whole listing with `500 mission_dir_unreadable` when one Mission folder
cannot be read, or cannot be searched (mode `000`, or read without execute, so that even the stat by which the
listing finds its ledgers fails): that Mission is listed with `ledger` and `missionLedger` `unreadable` and every member read from
its ledgers null, and the other Missions are served. Only a storage directory that cannot be listed still answers
`500 mission_dir_unreadable`. No value or member is added: `LedgerState` and `MissionLedgerState` describe the
case under `unreadable`.

### Every pattern ends with the anchor guard `(?![\s\S])` (#386 item (b), #436 WP09, Q-15)

**Breaking.** The module's own patterns (`MissionId`, `WpId`, `StreamCursor`, `HistoryCursor` and the `after`
parameter, `MissionOverview`'s `mid8`) and those it takes from `mission-write` end with `(?![\s\S])` in place of
a bare `$`, so no engine, Python's `re` included, reads a value with a trailing line break as of the form. The
generated client now refuses such a served value; the service never serves one.

### Mission history serves `StepTransitionRefused`, which moves no position (#393, #436 WP09, Q-13)

`MissionHistoryItem`'s row may be the new `mission-write` variant `StepTransitionRefused` (a step transition
refused because no guard set passes, with its guard outcomes), served as stored. `MissionPosition` states that it
moves nothing: the position is still the last `NextStepIssued` or `MissionRunCompleted`.

### The rows it serves carry the 27 December additions (#436 WP09, Q-8 to Q-11)

The history items type their `row` by the `mission-write` row schemas, so they follow that module's 13.0.0
additions: `MissionHistoryItem`'s row may carry `agent` and `model` (the lifecycle rows, #261), `authority` (the
three step rows, #429) and `guard_outcomes` (`NextStepIssued`, `MissionRunCompleted`, #393), served as stored;
no projection reads them, and the Mission position is unchanged. A `StateName` (a work package's `to_lane`,
`from_lane`, a subtask status, a progression's states) is at most 64 code points and compared by code point
(**breaking**, #386 item 2): a stored line holding a longer name makes its ledger unparseable (F0), as any line not of
the form does.

### One fold and the read contract (#436 WP04)

**Breaking for every client.** The read routes serve the one fold's projections (`LedgerFold`, F0–F14) and the
stored lines as written:

- **Record order.** Every projection folds in ascending `event_id`; `at` is the occurrence time only. History is
  served in record order (`event_id`), not in file order.
- **No `seq` anywhere (Q-4).** No projection, history item, page, cursor, event or anomaly carries a line
  position: the same lines in any order fold to the same state, exactly (FR-010). JCS-equal lines that share an
  `event_id` (from copied or merged ledgers) are served as one record.
- **History items are the stored form:** `WorkPackageHistoryItem` `{event_id, idempotency_key?, sent_at,
  row: WorkPackageRow}` and `MissionHistoryItem` `{event_id, idempotency_key?, sent_at, row: MissionRow}`,
  typed by the `mission-write` row schemas, with no other wrapper and unredacted (`WorkPackageHistoryPage`,
  `MissionHistoryPage`: `rows`, the page's `anomalies` (`FoldAnomaly`), `next`). `sent_at` is the client's
  `Sent-At` of the write that appended the line (Q-5), served as sent.
- **The history cursor is the last served record's `event_id`** (`HistoryCursor`, opaque), passed as `after`, with `limit` (1–500, default 100). New route
  `GET /missions/{missionId}/work-packages/history` (repeatable `wpId`); `GET /missions/{missionId}/history`
  takes a repeatable `eventType` and `order=asc|desc`, serves the Mission's own ledger alone and no longer
  merges status-ledger rows. An unusable cursor is `400 invalid_history_cursor`.
- **New state and overview shapes:** `WorkPackageState` (`state`, `lastTransition`, `forceCount`,
  `reviewResult` with its provenance, the claim slots including `implementer`, `subtasks`, `review`,
  `factCount`, `anomalyCount`, `conflicts`) and a flat `MissionOverview` (`ledger`, `stateCounts`, `wpTotal`,
  `transitionCount`, `lastTransition`, `streamCursor`, `conflicts`, `workPackages`, `missionLedger`,
  `missionPosition`, `missionPositionConflicts`, and, for an unparseable ledger only, `unparseableLines` and
  `missionLedgerUnparseableLines`: a count of the lines no row could be read from, which have no `event_id` and
  are reported by count alone, Q-4). The listing serves each overview with `workPackages: null`.
- **Conflicting duplicate identities are marked**, not resolved by line position: lines that share an `event_id`
  but differ are served as no record; `conflicts` on the work package and the overview,
  `missionPositionConflicts` beside the position, and a `duplicate_event_id_disagrees` anomaly naming the
  `event_id`.
- **`LedgerState` is `read | unreadable | unparseable`, closed;** `events_12` is gone. An unparseable line (F0)
  answers `409 ledger_unparseable` on the work-package routes and is listed as `ledger: unparseable`; a defect
  answers `500` (#440).
- **`/events`:** one `row` event per appended line (`RowEvent`: `{missionId, event_id, idempotency_key?, sent_at,
  row}`), plus `log-truncated` and `mission-dropped` (codes `ledger_unparseable`, `ledger_unreadable`,
  `mission_vanished`, `mission_id_mismatch`). The `transition`, `annotation`, `operational-fact` and
  `mission-event` events are gone.
- **The event stream resumes from an `event_id` (Q-6, "event_id outward").** Clients see and send only `event_id`s:
  a `row` event's SSE `id` is its `event_id`; `streamCursor` and `Last-Event-ID` take one (`EventId`); the
  overview's `streamCursor` (`StreamCursor`, now `string | null`) is the `event_id` of the last line of the
  work-package ledger, null only when the ledger was not read. A resume delivers the rows appended after the
  line holding that `event_id` (after the last one when JCS-equal duplicates share it). An `event_id` the ledger
  does not hold opens the stream with `log-truncated`, reason `unknown_event_id` (new), instead of a refusal.
  `LogTruncatedEvent` is `{missionId, reason, streamCursor: null}`: `detectedAtOffset` is gone and the reset
  cursor is null. `StreamRefusal` has two codes, both `400`: `invalid_stream_cursor` (new: a cursor that is no
  `event_id`) and `cursor_without_mission`; `GET /events` declares no `409`. **Removed:** `StreamCursorString`
  (the `offset:digest` text), the `{offset, invariant}` form of `StreamCursor`, the codes `negative`,
  `misaligned`, `out_of_range` and `content_mismatch` (from `StreamRefusal` and `ReadRefusalCode`), and the
  resume from offset 0 that replayed a whole ledger: a client without an `event_id` connects live. The byte
  position stays internal to the read service.
- **An empty ledger's resume point is the all-zero ULID (Q-7, "Zero ULID").** The overview of a read work-package
  ledger with no row serves `streamCursor: "00000000000000000000000000"`, not null. The stream accepts it as
  `streamCursor` or `Last-Event-ID` as the point before every row: it delivers every row of the ledger from the
  start, whether or not the ledger holds rows by then, and never answers it with `log-truncated`. So a client that
  reads an empty overview and then connects misses no row appended in between. The service never mints that id,
  so it is never a row's; it stays a valid `EventId`. New example `MissionOverview.empty.yaml`.
- **Open enums for read refusals and anomalies:** `ReadRefusalCode` and `FoldAnomalyReason` are
  `x-enum-open`; a client keeps an unknown value.
- **Removed:** `Actor`/`ActorHandle` (the three-handle actor), `Events12Refusal` and the `422` answers,
  `HistoryRecord` and its kinds, `MissionHead`, `WorkPackage`, `WorkPackageSummary`, `reviewVerdict`, the
  `projection_refused` code and every redaction (ADR-0010 D-8 amended: no redaction; do not publish ledgers).

### `Problem` gains an optional `reason` (#436)

`_shared`'s `Problem` gains the optional `reason` member the write refusals use (`mission-write`'s
`WriteRefusalReason`). No read route sets it. The read service reads the stored lines the write service now
writes (`{event_id, idempotency_key?, sent_at, row}`, JCS).

### The launch routes move to `service-launch` (#436)

**Breaking for a generated client.** `GET /handshake`, `GET /health` and `POST /shutdown`, with `Handshake`,
`Health`, `HealthStatus`, `ProtocolVersion` and `LAUNCHER.md`, move to the new
[`service-launch`](../service-launch/openapi.yaml) contract, which both services share (FR-035); this
contract carries the ledger routes only, and the contract document the service serves at
`GET /api/v1/openapi.yaml` no longer lists the three routes. The service serves them unchanged, at the same
paths, in the write service's shapes as before. A client generated from this contract loses its
`ServiceApi`; it takes the handshake, the health and the shutdown from the
`openkitty-events-service-launch-client` wheel.

### Full lockstep: the module carries the release version (#436)

**Breaking for a version reader.** The module's `info.version` moves from `1.0.1-SNAPSHOT` to `13.0.0-SNAPSHOT`: every
contract module now carries exactly the release version (`13.0.0-SNAPSHOT` on `main`, then `13.0.0-rc.N`, then
`13.0.0`; Operator ruling "Full lockstep", [`../versioning-and-compatibility.md`](../versioning-and-compatibility.md)).
The per-module `1.0.Z` line is closed, and the entries below, recorded under `1.0.1-SNAPSHOT`, which was never released,
are part of `13.0.0`. The generated Python client's version moves with it (`13.0.0.dev0`). No schema changes.

### The write service's launcher contract (#434)

By the Operator's ruling of 26 December 2026, "Mirror write launcher". Still within `1.0.1-SNAPSHOT`.
**Intentional breaks:** every route now takes a bearer token, and the service is started only as the write
service is; a client that sends no token gets `401`, and a launcher that passes the former keys gets exit 2.

- **New [`LAUNCHER.md`](../service-launch/LAUNCHER.md):** the read service is started with the write service's command line,
  `serve --root <abs> --state-dir <abs> [--storage-dir <abs>] [--idle-timeout <s>]`, keeps a `binding.json`
  naming the service, the root and the storage directory (the other service, another root or another storage
  directory exits 3, `STATE_DIR_ROOT_MISMATCH`), a single-instance lock and an
  `endpoint.json` with the write service's keys and `contract` and `storage_dir`, binds an ephemeral port on
  `127.0.0.1`, drains and exits after `POST /shutdown` or its idle timeout, and exits with the write service's
  codes. Core names `<git common dir>/spec-kitty-read-service`, the sibling of the write service's state
  directory, and passes both services the same storage directory. The keys `mission-status.project-root`,
  `mission-status.storage-dir` and `mission-status.port` are removed, with no compatibility layer.
- **Security scheme `readToken` (new, bearer), applied to every operation:** a request without the endpoint
  file's token, on any path, is answered `401` with the shared Problem `token_invalid` and
  `WWW-Authenticate: Bearer` (new response `TokenInvalid`, declared on every operation). The Host/Origin guard
  still answers first. The scheme name is case-insensitive (`bearer` is accepted); the token is not.
- **Service operations (new, tag `Service`), the write service's three:** `GET /handshake` (schema `Handshake`:
  `protocolVersions`, `serviceVersion`, `instanceId`, `repositoryId`), `GET /health` (schema `Health`: `status`,
  `instanceId`; `HealthStatus` is `ready` or `draining`) and `POST /shutdown` (`202`). Unlike the write
  service's shutdown it takes no protocol header: the read routes have one major (`ProtocolVersion` 1), and no
  header of their own.

### The Mission's own ledger: history and position (#402)

By the Operator's rulings of 25 December 2026 for #402 (Events is a ledger: factual projections only).
Still within `1.0.1-SNAPSHOT`. **Three intentional breaks:** `missionPosition` and `missionLedger` are new
required members of the closed `MissionOverview` (a client that validates it must accept both), and a Mission
with a row of another Mission in its own ledger, which was served `200` (with a null position), is now `404` on
every route:

- **`MissionHead.missionPosition` (new, required, nullable), schema `MissionPosition` (new):**
  `{state: at|ended, step, event, eventId, at}` from the last `NextStepIssued` (at its `step_id`) or
  `MissionRunCompleted` (ended, from its `from_step`) of the Mission's own ledger
  `<storage>/<missionId>/mission.events.jsonl`, as written; null when none is recorded or that ledger was not
  read. Served on `GET /missions` items and `GET /missions/{missionId}`; nothing else is folded, and no
  work-package state is read for it.
- **`MissionHead.missionLedger` (new, required), schema `MissionLedgerState` (new: `read`, `unreadable`,
  `unparseable`):** whether `missionPosition` was read from that ledger, so a null position from a ledger that
  could not be read, or holds a line that is no row, is told apart from one that records no move.
  `MissionOverview` holds `missionPosition` null unless `missionLedger` is `read`. A fault of the Mission's own
  ledger is its own: `ledger`, the work packages, their routes and the streams are served as before; only the
  history refuses (`500 ledger_unreadable`).
- **A row of another Mission in either ledger makes the Mission unknown on every route** (Operator ruling of
  26 December 2026): the overview, the history and the work-package routes answer 404, the listing and the
  unscoped stream leave the Mission out, and a scoped stream refuses it, with `mission_id_mismatch`. Such a row
  outranks a status log that cannot be read: the history answers 404 there too, not `500 ledger_unreadable`.
  The write service answers the same Mission `404 MISSION_NOT_FOUND` on every write and repair (Operator
  ruling of 26 December 2026, "Write routes too"; `mission-write` changelog).
- **The open objects of Mission-level rows** (`MissionReopened.cleared_merge`, `significance_score`, and each
  item of `DecisionPointResolved.actual_participants`, whose `ParticipantIdentity` takes members it does not
  declare) are served without credential-named members, as a lane row's `evidence` is (#411).
- **`GET /missions/{missionId}/history`** serves the Mission ledger's rows after the status log's Mission-level
  rows, as recorded and in ledger order.
- **One rule for a line of the Mission's own ledger, with the write service** (`MissionLedgerLine` of
  `domain-model`): a row is exactly one of the 29 Mission-level `.v2` types, with a text `event_id` and a
  `payload` naming the Mission, whose move (if it moves the position) can be read. Any other complete line
  (not JSON, `{}`, a row of another `event_type`) refuses the history (`500 ledger_unparseable`) and serves no
  `missionPosition` (null, with the diagnostic), as the write service refuses to append to it
  (`LEDGER_UNPARSEABLE`); a row naming another Mission makes the Mission unknown (above), as the write
  service answers `MISSION_NOT_FOUND`. An unterminated last line is
  not yet written.
- **A Mission is a storage folder that holds either ledger:** one recorded only through its own ledger is
  listed and served, its status log read as empty.
- **The Mission's own ledger also holds the ten lifecycle-envelope rows of its history** (#427:
  `SpecifyStarted`, `SpecifyCompleted`, `PlanStarted`, `PlanCompleted`, `TasksStarted`, `TasksCompleted`,
  `WPCreated`, `ReviewerSelfApproval`, `MissionReopened`, `FollowUpRecorded`): rows of the ledger by the same
  rule, served in the history, and none moves `missionPosition`.
- **And the four decision-envelope rows** (#427, #428: `DecisionPointOpened`, `DecisionPointResolved`,
  `DecisionPointDeferred`, `DecisionPointCanceled`, the package's `.v2` forms): rows of the ledger by the same
  rule, served in the history with their `at` as the record's time, and none moves `missionPosition`.
- **And eight further Mission-scope rows** (#428: `SignificanceEvaluated`, `DecisionTimeoutExpired`,
  `DecisionAuthorityDenied`, `MissionStarted`, `MissionClosed`, `MissionCompleted`, `MissionCancelled`,
  `PhaseEntered`, the package's `.v2` forms): rows of the ledger by the same rule, served in the history, and
  none moves `missionPosition` (`PhaseEntered` records a phase, not a step). 29 types in all.
- **An ended position counts as the step it ended from.** `missionPosition` `{state: ended, step: X}` is the
  position the write service checks the next move's `from_step` against, as `{state: at, step: X}` is. This is
  ruled semantics (Operator, 25 and 26 December 2026; option (a), agreed with Core S1b), not an
  implementation detail: there is no reserved "ended" step.
- **Not yet:** `GET /events` does not carry the Mission ledger's rows. A stream cursor is a position in one
  log, so carrying a second ledger is a cursor decision, deferred to
  [#425](https://github.com/open-kitty/spec-kitty-events/issues/425).

### Ledgers addressed by `mission_id` in the service's own storage; #411 members; value redaction (#418, #411)

[spec-kitty-events#418](https://github.com/open-kitty/spec-kitty-events/issues/418) and
[#411](https://github.com/open-kitty/spec-kitty-events/issues/411), by the Operator's rulings of 25 December
2026: "Land #416, follow up" (both contracts address a ledger by `mission_id`, with storage the service
configures), "The service's own storage" (the listing and the unscoped stream enumerate the ledgers of the
service's storage, identity from the rows; no `kitty-specs/` scan and no `meta.json` read anywhere), the
detail routes served in 13.0.0, #411 "as written", and "Redact the value". Still within the unreleased
`1.0.1-SNAPSHOT`. **Every change below is an intentional break**, read against the #404 state of this
SNAPSHOT:

- **No route takes a location.** The parameters `missionDirectory` (`MissionDirectory`,
  `EventsMissionDirectory`), the schemas `MissionDirectory` and `MissionDirectoryRefusal`, the response
  `MissionDirectoryRefused` and the `StreamRefusal` code `invalid_mission_directory` are removed. A Mission
  is its `missionId`; the service reads the ledger its storage keeps for that id
  (`<storage>/<missionId>/status.events.jsonl`, the write service's). An unknown Mission, or one whose
  ledger holds a row of another Mission, is a 404 (diagnostic `mission_id_mismatch`). A client that still
  sends `missionDirectory` finds it ignored.
- **The listing reads the storage.** `GET /missions` lists one overview per Mission whose ledger the storage
  holds; nothing is read from `kitty-specs/` or `meta.json`. **`MissionIdentity` is removed**, and with it
  `slug`, `friendlyName`, `displayNumber`, `missionType`, `targetBranch` and `createdAt`: they came from
  `meta.json` only and leave the API until a storage-domain decision. `MissionOverview` is `MissionHead`,
  closed. The order is `missionId` descending (a ULID begins with its creation time); the page cursor is
  `v2.` plus the base64 of the last `missionId`, and a `v1.` cursor is refused (`invalid_page_cursor`).
- **`GET /missions/{missionId}` is served** and answers a `MissionOverview`, the listing's item.
  **`MissionDetail` is removed**: it had become the same members as `MissionOverview` (the #418 item on the
  `MissionDetail`/`MissionIdentity` restructuring), so one schema serves both routes.
- **`GET /missions/{missionId}/work-packages/{wpId}` is served** and answers a `WorkPackage` (its entry in
  `workPackages`); an unknown work package is a 404, an Events 12 log a 422 `EVENTS_12_LOG`, an unreadable
  log a 500.
- **The unscoped stream follows the storage's ledgers**, as the listing does. A row appended later that
  names another Mission is not sent: the stream stops carrying the Mission with a `mission-dropped` event
  whose code is the new `mission_id_mismatch`. The stream events' `missionId` is the id the ledger is kept
  under, no longer read from `meta.json`.
- **`HistoryTransitionRecord` gains four required members (#411):** `evidence` and `reviewResult` (the row's
  JSON objects as written, or null), `reviewRef` and `executionMode` (text as written, or null). The stream's
  `TransitionEvent.record` carries them too.
- **Redaction is per value on every row:** a value a secret-shaped text is left in, after host paths
  (`[path]`) and addresses (`[email]`) are replaced, is served as null and the rest of the row is served.
  Work-package rows (`reason`, `policyMetadata`, the #411 objects, fact payloads, annotation deltas, what
  tolerant reading reported) follow the rule Mission-level rows already had; no row is refused for a
  leftover secret (`projection_refused` remains for a strict member, an id, a state name or a definition
  member, that cannot be served).
- **Secret-named and credential-named members are left out of `evidence` and `reviewResult`** (Operator
  decisions of 25 December 2026, "Drop secret-named members", and of 26 December 2026, "Also drop secret-ish
  names"): in these two objects, which Core populates, a member is not served, at any depth and whatever its
  value, when its name holds secret-shaped text or denotes a credential; the rest of the object and the row
  is served. A name denotes a credential when, cut into segments at every character that is neither a letter
  nor a digit and at camelCase boundaries and compared in lower case, its last segment is `password`,
  `passwd`, `secret`, `token`, `apikey`, `credential` or `credentials`, or its last two segments are
  `api key`, `private key`, `access key`, `client secret` or `auth token`: `password`, `api_key`, `apiKey`,
  `clientSecret`, `private_key` and `AUTH_TOKEN` are left out, `token_count`, `api_key_present`,
  `secret_santa` and `tokens_used` are served. Member names everywhere else (fact payloads,
  `policyMetadata`, annotation deltas) are still served as written; the open objects of Mission-level rows
  (`MissionReopened.cleared_merge`, `significance_score`) and a decision row's `actual_participants` items
  drop credential-named members the same way since #402 (above).
- **A Mission folder without a ledger is no Mission**, and a ledger that disappears is `mission_vanished`.

### Per-Mission identity from the rows; the listing keeps meta.json (#404)

[spec-kitty-events#404](https://github.com/open-kitty/spec-kitty-events/issues/404), by the Operator's
rulings of 25 December 2026 ("From the rows"; the listing and the unscoped stream left as they are,
pending an architectural decision). Still within the unreleased `1.0.1-SNAPSHOT`. **Intentional
breaks**, read against the text below and against `1.0.0-SNAPSHOT`:

- **A per-Mission route reads no `meta.json`.** `missionDirectory` (`MissionDirectory`,
  `EventsMissionDirectory`) names a directory under the project root, a path into a checkout under it
  included; the Mission is unknown (404) when the directory does not exist, is a link or leaves the
  root, or when its log holds a row whose `mission_id` is not the `missionId` asked for. An empty or
  absent log has nothing to contradict. A `meta.json` in that directory is not read, so an unusable
  one no longer refuses a per-Mission route.
- **`MissionHead` no longer carries the `meta.json` members.** `slug`, `friendlyName`,
  `displayNumber`, `missionType`, `targetBranch` and `createdAt` move to the new open schema
  `MissionIdentity`, which only `MissionOverview` composes (`allOf: [MissionHead, MissionIdentity]`):
  the listing serves exactly what it served. `MissionDetail` (the unserved `getMission`) composes
  `MissionHead` alone, so it carries none of them.
- **The listing and the unscoped stream are unchanged.** They still enumerate `kitty-specs/` and read
  each `meta.json`; that carve-out is kept, pending an architectural decision.
- **An unterminated last line is not yet written.** The read service no longer refuses a log whose
  last line has no newline (`ledger_torn_tail`, rows L4 and L4b): every route serves the terminated
  rows and the cursor stays before the partial line, so a read racing the write service's append is
  never refused. A stream already ignored it. **A torn tail that persists is reported as a
  diagnostic** (Operator ruling of 25 December 2026, "Add a diagnostic"): a read that finds the log
  unchanged since an earlier read that met the same unterminated line (an equal ledger stamp: size,
  modification time, file, terminated length and last terminated line) still answers 200 with the
  terminated rows and writes `ledger_torn_tail` to the service log; the first read that meets it, an
  append possibly in flight, writes nothing. `WorkPackageHistoryUnreadable` no longer lists
  `ledger_torn_tail`, and `MissionHead.ledger` and `getWorkPackageHistory` state the rule.
- The event data's `missionId` (`x-derived` of the event schemas) is the `missionId` a scoped stream
  was asked for, and on the unscoped stream the `mission_id` of the `meta.json` the listing read.

### Records and factual views (#380)

Records and factual views
([spec-kitty-events#380](https://github.com/open-kitty/spec-kitty-events/issues/380), part of the
Events 13 mission; it consumes the package's #377 and #379 and ships with package `13.0.0`). Not yet
released. `1.0.0-SNAPSHOT` shipped inside the `service-v0.1.0-rc.5` pre-release, so by the versioning
rule in [`contracts/README.md`](../README.md) (pre-final-release line `1.0.Z`) this change opens
`1.0.1-SNAPSHOT` instead of rewriting it. A consumer pinned to `rc.5` keeps the old bundle until it
moves its pin. **Every change below is an intentional behaviour change, not a compatible extension.**

Three Operator rulings of 25 December 2026 decide it. "Records + factual views": the read service serves
what the status log records (per-work-package history, the latest recorded state of each work package
with its definition, a count of those states, the Mission-level rows as recorded and a complete change
feed) and derives nothing a lifecycle executor decides. "Require definition, we will not support 12.x
versions anymore": a status log holding a lane row without a `definition` was written for Events 12 and
is not read. "The caller passes the ledger path": the read service resolves nothing of Core's layout to
find a Mission's status log; the caller names the Mission directory. Events records and does not adjudicate (open-kitty/wayfinder ADR-0008 §3); interpreting an
undertaking's states, deciding its progress and its next action are Core's.

### What breaks

Read against `1.0.0-SNAPSHOT`:

- **The caller names the ledger.** `GET /missions/{missionId}/history`,
  `GET /missions/{missionId}/work-packages/{wpId}/history` (and the unserved `getMission` and
  `getWorkPackage`) take a required query parameter `missionDirectory` (`MissionDirectory`): the
  Mission directory whose `status.events.jsonl` is read, relative to the project root, as a write's
  `RequestContext.missionDirectory` names it. The directory must hold a `meta.json` whose `mission_id`
  is the `missionId` asked for; otherwise the Mission is unknown (404). Absent or not of the form (an
  empty, `.` or `..` segment, a backslash, a control character or any of `< > : " | ? *`): **400
  `invalid_mission_directory`** (`MissionDirectoryRefusal`, response `MissionDirectoryRefused`).
  `GET /events` takes `missionDirectory` with `missionId` (the two go together; either without the
  other, or a malformed one, is 400 with the new `StreamRefusal` code `invalid_mission_directory`). The
  service no longer resolves the Mission's coordination topology: no stored `topology`, no
  `coordination_branch`, no `lanes.json`, no `.worktrees/<slug>-<mid8>-coord` directory. The listing
  reads the status log beside each `meta.json` under `kitty-specs/`, and so does an unscoped stream.
  The per-Mission routes no longer scan every Mission for the id, so `mission_id_duplicate` is
  written by the listing only.
- **Events 12 logs are refused.** A Mission whose status log holds any lane row without a
  `definition` (a mixed log included) is listed with `ledger: events_12` and every record member
  null; its history routes and its scoped event stream answer **422 `EVENTS_12_LOG`**
  (`Events12Refusal`, response `Events12Ledger`), whose detail says the log was written for Events 12
  and must be read with an Events 12.x release. The log is neither served raw nor folded. The 12.x lane
  fold, its seed and force rules and the approved-departure ordering are gone.
- `MissionHead` (and so `MissionOverview` and `MissionDetail`) is rewritten to the record. It serves the
  Mission's identity from `meta.json` (`missionId`, `mid8`, `slug`, `friendlyName`, `displayNumber`,
  `missionType`, `targetBranch`, `createdAt`), the new `ledger` (`LedgerState`: `read`, `unreadable`,
  `events_12`), `workPackages` (each a `WorkPackageSummary`: `wpId`, `state`, `definition`,
  `lastEventId`, `lastTransitionAt`, as the last applied lane row wrote them), `stateCounts`, `wpTotal`,
  `lastTransitionEventId`, `transitionCount` and `streamCursor`. `1.0.0`'s `lastEventId` and
  `eventCount` are renamed `lastTransitionEventId` and `transitionCount`: they name and count
  lane-transition rows only, so a Mission whose log holds Mission-level rows and no lane row reads
  `transitionCount: 0` with a `streamCursor` past those rows, not "nothing recorded". The record members
  (`workPackages`, `stateCounts`, `wpTotal`, `lastTransitionEventId`, `transitionCount`,
  `streamCursor`) are served only when `ledger` is `read`; when it is `unreadable` or `events_12` each is
  **null** (nothing was read, so no empty list, zero count or cursor at offset 0 with the empty-input
  digest, which means "an empty log", stands in for it). `MissionOverview` and `MissionDetail` state
  this as a condition on `ledger`. Removed members: `lifecycleStatus`, `progress`,
  `nextAction`, `statusLaneCounts`, `blockedCount`, `topology`, `lastActivityAt`, `acceptedAt`,
  `mergedAt`, `discardedAt`, and from `MissionDetail` `phases`, readiness and staleness. No log of this
  repository records an acceptance, a merge or a discard as a row, so the `meta.json` dates are not
  served (they are not part of the status record).
- A row's `at` is served as written everywhere (`lastTransitionAt`, the history records, the stream):
  the records are ordered by it as text. An offset-less `at` is no longer nulled or dropped.
- The event stream (`GET /events`) is a complete feed of the rows, in log order, without
  deduplication and without folding. Its events are `transition` (`TransitionEvent`, the record as the
  history route serves it), `operational-fact` (`OperationalFactEvent`), `annotation`
  (`AnnotationEvent`), `mission-event` (`MissionLevelEvent`), `log-truncated` and `mission-dropped`
  (`MissionDroppedEvent`). `status-transition` (`StatusTransitionEvent`) and `mission-lifecycle`
  (`MissionLifecycleEvent`) are removed. Annotations and Mission-level rows of any type, which were
  dropped, are forwarded. A fact of a `fact_type` the reader does not know is forwarded with
  `record: null` and its `readingReports` (`OperationalFactEvent.readingReports`, required, empty when
  reading reported nothing). When the stream stops carrying a Mission it sends `mission-dropped` with the
  code (`EVENTS_12_LOG`, `ledger_unparseable`, `ledger_unreadable`, `mission_vanished`,
  `projection_refused`): on a Mission-scoped stream as its last event, on an unscoped one for that
  Mission while the others go on. A row whose members cannot be served is no longer skipped while the
  stream goes on past it: it ends the Mission on the stream with `projection_refused`. The values of a
  Mission-level row are redacted one by one (a secret-shaped text is served as null), on the stream and
  on the Mission history route alike, so one such value no longer refuses the whole Mission history.
  Each log is read whole once when the stream starts watching it, and an unscoped stream does not
  watch an Events 12 log. The cursor and its resume semantics are unchanged. This closes the stream gap of
  [spec-kitty-events#385](https://github.com/open-kitty/spec-kitty-events/issues/385).
- Removed paths: `/project` (`Project`, `ProjectHealth`), `/drift` (`DriftReport` and its
  vocabularies), `/ops/invocations` (`OpsInvocation` and its vocabularies), `/missions/{missionId}/artifacts`
  and `/artifacts/content` (`ArtifactListing`, `ArtifactContent` and their vocabularies), and
  `/missions/{missionId}/work-packages/{wpId}/detail` (`WorkPackageDetail`, `DependencyRef`): none of
  them serves a record of the status log. Removed vocabularies: `StatusLane`, `LifecycleStatus`,
  `Topology`, `ChangeState`; removed schemas that carried the derived views: `MissionProgress`,
  `StatusLaneCounts`, `MissionPhase`, `Readiness`, `Staleness`, `LaneComparison`, `HistoryEntry`,
  `Subtask`, `SubtaskProgress`, `Review`, `ReviewCycle`, `ReviewOverride`, `ReviewResult`,
  `ReviewVerdict`, `Assignment`, `Cancellation`, `Workspace`, `OwnedFile`, `Authored` and the artifact
  references. Their enum pins are removed.
- The unserved #385 schemas `WorkPackage` and `MissionDetail` are stripped to their recorded members:
  `WorkPackage` is a `WorkPackageSummary`; `MissionDetail` is a `MissionHead`.
- `getWorkPackage` (`GET /missions/{missionId}/work-packages/{wpId}`, still unserved) lost its
  `includePrompt` query parameter (`IncludePrompt`, removed) and its `1.0.0` body members: `title`,
  `phaseLabel`, `authored`, `ownedFiles`, `dependencies`, `requirementRefs`, `executionMode`,
  `taskType`, `priority`, `mergeTargetBranch`, `trackerRefs`, `statusLane`, `assignment`, `subtasks`,
  `subtaskProgress`, `implementerOfRecord`, `forceCount`, `actor`, `cancellation`, `readiness`,
  `readyToStart`, `review`, `history` and `staleness`. Its body is now a `WorkPackageSummary`
  (`wpId`, `state`, `definition`, `lastEventId`, `lastTransitionAt`); the rows of a work package are on
  the work package history route. It takes the new `missionDirectory` like every per-Mission route.

### Added

- `GET /missions/{missionId}/history` (`getMissionHistory`): the Mission-level rows of the log as
  recorded (an envelope row with an `event_type`, such as `MissionCreated`, `DecisionPointOpened` or
  `WPCreated`, and a retrospective row), in log order (`MissionHistory` of `MissionEventRecord`:
  `eventId`, `eventType`, `at`, `row`). Explicitly recorded Mission-level outcomes and decisions are
  served here as records; nothing is inferred from them. 404 `not_found` (`MissionHistoryNotFound`);
  422 `EVENTS_12_LOG`.
- `GET /missions/{missionId}/work-packages/{wpId}/history` (`getWorkPackageHistory`): the lane rows the
  record keeps for one work package, applied or not, and its operational facts, in `(at, eventId)`
  order, with the anomalies the record reports for it (`WorkPackageHistory`). 404 `not_found`
  (`WorkPackageHistoryRefusal`, response `WorkPackageHistoryNotFound`) for an unknown or ill-formed
  Mission id, an ill-formed work package id or a work package with no lane row and no fact row; 422
  `EVENTS_12_LOG`; 500 with the overview's codes (response `WorkPackageHistoryUnreadable`).
- The schemas `MissionDirectory`, `MissionDirectoryRefusal` and `MissionDroppedEvent`, the parameters
  `MissionDirectory` and `EventsMissionDirectory`, and the response `MissionDirectoryRefused`.
- The schemas `LedgerState`, `StateName` (an open state name: non-empty, no whitespace, no control or
  other non-printable character), `DefinitionReference` (`lifecycleId`, `definitionRef`, `revision`;
  like `StateName` and the fact records' names, its patterns spell whitespace out and anchor the end
  with `(?![\s\S])`, as the producer contract does, so Python and Java validators agree),
  `StateCounts`, `HistoryTransitionRecord` (`kind: transition`, `fromState` null for no state held,
  `definition` required, `reason` redacted as human text, `reviewVerdict`, `policyMetadata`),
  `OperationalFactRecordHead` and the four fact records `AdmissionFactRecord`,
  `ContributionBoundaryFactRecord`, `LandingFactRecord` and `ProgressionOutcomeFactRecord` (the payload
  keeps the row's own member names), `HistoryTransitionAnomaly`, `HistoryFactAnomaly`,
  `HistoryFactReadingAnomaly` and the closed `HistoryAnomalyReason` (`discontinuous`,
  `duplicate_event_id_disagrees`, `lane_event_id_unknown`, `taken_without_lane_event_id`,
  `refused_with_lane_event_id`, `event_id_shared_with_lane_row`, `fact_type_unknown`,
  `value_unknown`), `MissionHistory`, `MissionEventRecord`, `Events12Refusal`, and the stream events
  `TransitionEvent`, `OperationalFactEvent`, `AnnotationEvent` and `MissionLevelEvent`. Enum pin
  `LedgerState`.
- Fact rows are read tolerantly, as the package's reader reads them (`operational_fact.read_fact`, the
  Operator's decision of 24 December 2026): a member the reader does not know is ignored; a row of an
  unknown `fact_type` is not recorded and is reported (`fact_type_unknown`, with the row as written);
  an unknown text in a closed member (`decision`, `result`, a guard's `result`) is reported
  (`value_unknown`, with its `path` and `value`) and the fact is served with it as written. A
  malformed member the reader knows still refuses the log with `ledger_unparseable`.
- The service reads a log as the package does in two more places. An annotation's subtask statuses
  are open names under the state-name form rule (`open_state_name`, #382), not the closed lane
  vocabulary: a log with a subtask status such as `drafted` is read, not refused. A row with no `kind`,
  no Mission-level marker and no `definition` is an Events 12 row whatever else it lacks (the package
  sets it aside on `definition` alone), so its Mission is listed `events_12`, not refused as
  unparseable. And a malformed row refuses the log as unparseable even when an Events 12 row comes
  before it, because `parse_diary` raises on the malformed row before it refuses the Events 12 one.

### Changed

- `HistoryTransitionRecord.reason` states that a forced row with a null or blank `reason` is served
  and folded like any other, never dropped or reported (Operator ruling of 25 December 2026: Events
  records `force` and `reason` as written). The service already behaved so; this is description
  only.
- The `payload` of each fact record has a title, the package's name for its type: `AdmissionPayload`,
  `ContributionBoundaryPayload`, `LandingPayload` and `ProgressionOutcomePayload`
  ([#388](https://github.com/open-kitty/spec-kitty-events/issues/388)). The wire does not change;
  this is description only. A generated client, of any generator (TypeScript included), names these
  types after the titles, so its type names change; the Python client this repository generates
  names its classes after them.

### Provisional

- `TransitionEvent.streamCursor`, `OperationalFactEvent.streamCursor`, `AnnotationEvent.streamCursor`
  and `MissionLevelEvent.streamCursor` are provisional like `StreamCursor` itself (#5528), as
  `streamCursor` was on the two events they replace.

### How the state is reconstructed

The latest recorded state is the read service's one fold (see "One fold and the read contract" above; #436 WP04),
and its golden ledgers are the authority for it. The Python package's reducer, which this section named as the
authority and which `tests/test_read_service_goldens.py` checked the goldens against, retired with the package
(#436 WP05, ADR-0011).

## 1.0.0-SNAPSHOT

Initial entry. This version is not yet released: an unreleased contract version carries the `-SNAPSHOT`
suffix and becomes `1.0.0` in the release commit. Per
[ADR-0003](../../docs/adr/0003-gradle-build-and-service-release-line.md) the release ships as this
module's bundle in `contract-bundles-<ver>.tar.gz` on a `service-v*` release; the standalone
`contract-mission-status-v1.0.0` tag line is retired. `breaking_check.py` resolves baselines only from that retired tag line, so it has no
baseline and reports `NO_BASELINE_INITIAL_VERSION`; no workflow runs it yet (#151).

### Added

- `GET /project`: the project name and the number of Missions listed.
- `GET /missions`: one page of Mission overviews, ordered by `createdAt` descending with
  ties broken by `missionId` ascending, paged with the shared opaque page cursor.
- The vocabularies `StatusLane` (nine values), `LifecycleStatus`, `Topology`,
  `ActorHandle`, `MissionId` and `StreamCursor`.
- `GET /missions/{missionId}`: one Mission in detail, the overview fields plus the five Mission
  phases (`specify`, `plan`, `tasks`, `implement`, `review`, each with a `status` and a `basis`)
  and a summary of each work package.
- `GET /missions/{missionId}/work-packages/{wpId}`: one work package in full, with its authored
  plan, resolved state, review evidence, readiness, status history and, only when
  `includePrompt` is true, the prompt body as `promptMarkdown`.
- The path parameters `missionId` (a ULID, the only identifier accepted) and `wpId`, and the
  query parameter `includePrompt`.
- `GET /events`: the change stream, served as `text/event-stream`, with exactly three event
  names, each with one data schema: `status-transition` (`StatusTransitionEvent`),
  `mission-lifecycle` (`MissionLifecycleEvent`, seven lifecycle types) and `log-truncated`
  (`LogTruncatedEvent`, reasons `size_shrink` and `content_mismatch`, reset cursor). Raw log
  rows are never forwarded. The framing, resume, heartbeat and per-Mission ordering are
  documented as a convention in the operation description.
- `StreamCursorString` (`offset:invariant`, the value of the `streamCursor` query parameter, the
  `Last-Event-ID` header and the SSE `id`), `StreamRefusal` (a `Problem` whose `code` is
  `negative`, `out_of_range`, `misaligned`, `content_mismatch` or `cursor_without_mission`) and
  the query parameters `missionId` and `streamCursor` of `GET /events`.
- `GET /missions/{missionId}/artifacts` (`listArtifacts`): the eligible files of one Mission directory
  as a flat list sorted by path in byte order, at most 1000 entries, with `truncated` set when more
  existed. Each entry (`ArtifactEntry`) names the `path`, the `kind`, the `sizeBytes`, the
  `modifiedAt` and whether the content is `readable`.
- `GET /missions/{missionId}/artifacts/content` (`getArtifactContent`): the decoded and redacted text
  of one artifact (`ArtifactContent`), selected by the required query parameter `path`
  (`ArtifactPath`). Content that is invalid UTF-8, and content that holds a NUL byte, is a 415, not a
  replacement text.
- The two root status records of a Mission directory, `status.events.jsonl` and `status.json`, are
  not artifacts: they are not listed and are answered 404.
- Artifact eligibility denies by default: only a file whose name ends in `.md`, `.json`, `.jsonl`,
  `.yaml`, `.yml`, `.csv` or `.txt`, with no path segment that starts with a dot, and, for a data
  file, whose name is not a credential file name (`credentials.json`, `secrets.yaml`,
  `client_secret_*.json`, `service-account.json`), is an artifact. A `.env`, a key, a certificate
  or any other file is not listed and is answered 404, so the content scan is no longer the only
  guard.
- The schemas `ArtifactPath`, `ArtifactKind` (twelve values, in snake_case: `review_cycle`,
  `work_package_prompt`, `spec`, `plan`, `tasks`, `data_model`, `quickstart`, `analysis_report`,
  `research`, `contract`, `checklist` and `other`), `ArtifactEntry`, `ArtifactListing`,
  `ArtifactContent`, `ArtifactRefusalCode` (seven values) and `ArtifactRefusal`, the parameter
  `ArtifactPath`, and the seven responses `ArtifactPathRefused` (400), `ArtifactNotFound` (404),
  `ArtifactTooLarge` (413), `ArtifactNotText` (415), `ArtifactSecretRefused` (422),
  `ArtifactUnreadable` (500) and `ArtifactListingUnreadable` (500).
- `GET /missions/{missionId}/work-packages/{wpId}/detail` (`getWorkPackageDetail`): the detail of one
  work package (`WorkPackageDetail`): its subtasks and dependencies with titles and status lanes, its
  review cycles, its workspace, the files it owns with their change state, and pointers to its prompt
  file and the Mission's specification. Every array is present and may be empty. A review-cycle file
  the product cannot parse is still a cycle: only its `reviewedAt` and `reviewer` are null, and its
  `verdict`, `feedbackReference` and `artifactPath` follow their own rules. A work package id held
  by two files is served by the first regular, non-symlink file in byte order of the file name, and the
  prompt file is the first qualifying `tasks/WP[0-9]{2,}-*.md` file in byte order.
- The schemas `WorkPackageDetail`, `Subtask`, `DependencyRef`, `ReviewCycle`, `Workspace`, `OwnedFile`,
  `ChangeState` (`changed`, `unchanged`, `unknown`), `ArtifactReferences`, `ArtifactReference`,
  `WorkPackageDetailRefusalCode` (two values) and `WorkPackageDetailRefusal`, and the responses
  `WorkPackageDetailNotFound` (404) and `WorkPackageDetailUnreadable` (500).
- Coverage of the removed dashboard's routes (#5533): the artifact reads cover `/api/artifact/*`,
  `/api/research/*`, `/api/contracts/*`, `/api/checklists/*` and the artifact part of `/api/dossier/*`.
  The dossier overview and the snapshot export are not covered. The route-by-route mapping is the work of
  #5533 and is not recorded here.
- `GET /drift` (`getDriftReport`): where derived state disagrees with its source, for the project or, with
  the optional query parameter `missionId` (`DriftMissionId`), for one Mission. A scan reads and never
  repairs; `scannedAt` is the time of the scan, the 200 carries `Cache-Control: no-store`, and a
  `missionId` that names no Mission is a 404 (`DriftMissionNotFound`) while a scan that cannot read a
  Mission is a 500 (`DriftScanUnreadable`), never a partial report. The stock coordination resolver may
  query remotes; the network caveat and its error cases are stated once, in the operation description of
  `GET /drift`. `findings: []` means the scan ran and found none.
- The schemas `DriftReport`, `DriftFinding`, `LaneComparison`, `DriftKind` (three values:
  `snapshot_disagrees_with_event_log`, `snapshot_or_event_log_missing` and `lane_branch_missing`),
  `DriftSeverity` (`error`, `warning`), `DriftAuthority` (`event_log`, `git`), `DriftSide` (`status_json`,
  `lanes_json`), `DriftRemedy` (`materialize_status`), `DriftRefusalCode` (`mission_not_found`,
  `drift_scan_unreadable`) and `DriftRefusal`, the two responses `DriftMissionNotFound` (404) and
  `DriftScanUnreadable` (500), and the tag `Drift`. The summary of a finding is one of six fixed sentences.
- The report holds at most 1000 findings, sorted by `missionId`, `kind` and `artifactPath` in byte order,
  with `truncated` set when more existed. `missionId` and `artifactPath` of `DriftFinding` are non-null:
  every shipped kind belongs to one Mission and names one file.
- The `info` value of the audit `Severity` is not carried: `DriftSeverity` is `error` and `warning` only.
- A fourth kind, `derived_view_stale`, was considered and is not shipped. A kind ships only with an honest
  rule and a real example. The rule could be written, but no example exists: `.kittify/derived/` is ignored
  by git, untracked and written only on an operator machine, so a fresh clone has none, and the product has
  retired its own check of derived views.
- One read behaviour readers will meet: a manifest that predates `mission_slug` is not evaluated for
  `lane_branch_missing` and no finding is reported for it; the two status files of that Mission are still
  compared.
- `GET /ops/invocations` (`listOpsInvocations`): one page of the Op invocation records of the project,
  newest first (`startedAt` descending, ties by `invocationId` descending), with the optional query
  parameter `profile` (`OpsProfile`) and the shared `PageSize` and `PageCursor`. It never starts an agent
  and never writes. An Op is closed when its own file holds a completion or the closure spine holds a record
  for its id. `totalCount` is the number of served Ops that match the filter and can lag the newest
  records; `skippedCount` is the number of legacy or unreadable records, over the same candidate set and
  independent of the filter. A directory, the closure spine or an Op file that exists but cannot be opened is a 500 (`OpsUnreadable`), never an
  empty page. The operation carries `x-provisional`.
- The schemas `OpsInvocationPage`, `OpsInvocation`, `OpsEvidence`, `OpsModeOfWork` (`task_execution`,
  `advisory`, `mission_step`, `query`), `OpsInvocationStatus` (`open`, `closed`), `OpsOutcome` (`done`,
  `failed`, `abandoned`), `OpsClosedBy` (`agent`, `doctor_sweep`), `OpsEvidenceKind` (`repo_path`, `url`,
  `text`), `OpsRefusalCode` (`ops_unreadable`) and `OpsRefusal`, the response `OpsUnreadable` (500), the
  parameter `OpsProfile` and the tag `Ops`. The record fields `request_text`, `model_id`,
  `governance_context_hash`, `governance_context_available` and `router_confidence` are left out on
  purpose, and the closed schema rejects a payload that carries one.
- One read behaviour readers will meet: Op records with legacy or malformed content are skipped and counted in
  `skippedCount`, never served and never a failure. Evidence that holds a credential is withheld (the
  Op is served with `evidence` null), and other evidence has host paths, e-mail addresses and address
  userinfo removed and is cut to 512 characters.

### Changed

- Pre-release shape change: `MissionOverview` is now composed from the new open piece
  `MissionHead`, which holds every overview field, and is closed with
  `unevaluatedProperties: false`. The set of properties and their definitions are unchanged.
  The reason: `MissionDetail` adds fields to the same head, and a schema closed with
  `additionalProperties: false` cannot be extended by composition. Citation inputs that named
  `MissionOverview.createdAt` and `MissionOverview.missionId` now name `MissionHead`.

- Pre-release shape change: the event stream sends no `id:` line on an unscoped stream (no
  `missionId`) and none on a `log-truncated` event of any stream. An unscoped stream has no usable
  cursor, and the `log-truncated` cursor is the reset position, so a browser's automatic
  `Last-Event-ID` no longer holds a position that is refused or that replays the whole log. The
  cursor stays inside the `log-truncated` data. `StreamCursorString` and the `Last-Event-ID`
  description say so.
- Pre-release shape change: `GET /events` gains a `404` response (the shared `Problem`) for a
  `missionId` that names no Mission, as `getMission` and `getWorkPackage` have. `StreamRefusal`
  now states the status of each `code` as a checkable rule: `negative`, `misaligned` and
  `cursor_without_mission` carry `400`; `out_of_range` and `content_mismatch` carry `409`.
- Pre-release shape change: `GET /missions` gains a `400` response (the shared `Problem`, code
  `invalid_page_cursor`) for a malformed, forged or stale `pageCursor`.
- Pre-release shape change: `StreamCursorString` accepts no leading zeros in the offset (pattern
  `^(0|[1-9][0-9]*):[0-9a-f]{64}$`), so one cursor has one text. `StreamCursor.offset` and
  `LogTruncatedEvent.detectedAtOffset` are `format: int64`, so a generated client does not use a
  32-bit integer for a byte offset.
- Pre-release shape change: `WpId` is `^WP[0-9]{2,}$`, the rule the planning-file reader enforces,
  instead of any identifier-like text.
- Pre-release shape change: `Staleness.reason` is an enum of the two reasons the code sets,
  `planning_artifact_repo_root_shared_workspace` and `live_claim_process`, or null.
- Pre-release shape change: `ReviewOverride` gains the required boolean `complete`, the code's own
  rule (`at`, `actor`, work package id and `reason` all non-empty), and `at` and `reason` become
  nullable. A partial override record, which the code keeps and which still blocks the merge
  gate, is now shown with `complete: false` and its blank members null, so a consumer can see
  that an override exists and that the gate is blocked. Only the release marker (all four fields
  empty) is projected as a null `override`.
- Pre-release shape change: a status-transition row whose `wp_id` does not match `WpId`
  (`^WP[0-9]{2,}$`) is not forwarded as a `status-transition` event; it is dropped, counted and
  reported. `WpId` and `StatusTransitionEvent` state this.
- Redaction is named in every human text field description: a host path is replaced by `[path]`
  and an e-mail address by `[email]`. `promptMarkdown` is stated to be the one text field that is
  not redacted; `includePrompt` is its only guard.
- `mid8` is a non-nullable string, the first eight characters of `missionId`; every example
  carries the `mid8` its `missionId` implies. `friendlyName` documents the slug fallback as a rule
  of this contract. `nextAction` is null for a Mission whose work packages are all canceled, a
  deliberate divergence from the replaced dashboard. `executionMode` documents the stripping of
  one pair of literal quotes. The per-work-package keys `lastTransitionAt`, `forceCount` and
  `lastEventId` cite the work package state of the status snapshot.

- `GET /missions` answers an invalid page cursor with `PageCursorRefusal`: a `Problem` whose
  `code` is `invalid_page_cursor` and whose `status` is 400.
- `StatusTransitionEvent` names the `StatusEvent` fields it leaves out, so projecting one later
  is a visible contract change.

- Pre-release shape change: `Project` gains five required properties: `specKittyVersion`,
  `schemaVersion`, `health` (the new schema `ProjectHealth`: `healthy`, `schema_drift`),
  `currentBranch` and `lastActivityAt`. Each is required and nullable except `health`, so an
  absent key is never a valid answer. The `Project` description now states that the read is
  side-effect-free but not free: its cost grows with the Mission count and its git queries can
  include network probes. The breaking-change tooling reports the four non-provisional additions
  (`specKittyVersion`, `schemaVersion`, `currentBranch`, `lastActivityAt`) as breaking, because
  they add required properties to an existing, closed response; this is the one change of an
  existing response, made before the contract is released, and `health` is provisional.

### Removed

- Nothing. This is the initial version.

### Provisional

- `StreamCursor`, the structured `{offset, invariant}` cursor, is provisional like its text
  form: it exposes the tail reader's byte offset, so its shape is an open decision on #5528.
- `MissionOverview.nextAction` is provisional: its shape is an open decision on #5528.
- `WorkPackage.staleness` is provisional: how staleness is measured, and whether v1 carries
  it, is an open decision on #5528. It is null when it was not computed.
- `StreamCursorString`, the `Last-Event-ID` precedence rule and the HTTP status of each
  `StreamRefusal` code (400 or 409) are provisional: the tail reader has no text form of its
  cursor and no HTTP mapping, so they are open decisions on #5528. The event stream framing and
  heartbeat interval are conventions of this contract and are likewise open.
- `StreamRefusal.code` value `cursor_without_mission` is provisional: it is owned by this
  contract (the tail reader's `ResumeRefused` has no such reason and no HTTP mapping), so it is
  an open decision on #5528.
- The event stream framing (`event:`, `id:`, `data:` lines, which events carry an `id:` line) and the 30 second heartbeat are
  marked `x-provisional` on `GET /events`, and the `Last-Event-ID` precedence rule on the
  `streamCursor` parameter, as open decisions on #5528.
- `StreamCursorString` is a deliberately stricter rule than the code: `validate_resume_cursor`
  accepts an offset without an invariant, the contract requires both. This is provisional and an
  open decision on #5528.
- `ArtifactKind` (the schema, and the `kind` property of `ArtifactEntry` and `ArtifactContent` that
  carries it): the twelve classes and the order of the classifier are a proposal.
- `ArtifactRefusalCode` (the schema) and the `code` of `ArtifactRefusal`: the seven codes and the
  status each takes are a proposal.
- `truncated` of `ArtifactListing`: the cap of 1000 entries may be replaced by paging.
- `redacted` of `ArtifactContent`: the flag and the markers `[path]` and `[email]` are a proposal.
- `reviewCycles` of `WorkPackageDetail` and the schema `ReviewCycle`: the shape of a review cycle and
  the reading of the primary planning surface only are a proposal.
- `workspace` of `WorkPackageDetail` and the schema `Workspace`: the four members are a proposal.
- `WorkPackageDetailRefusalCode` (the schema) and `WorkPackageDetailRefusal` (the schema, with its
  `code`): the two codes and the status each takes are a proposal.
- `kind` of `ArtifactReference`: it carries the provisional `ArtifactKind`.
- `health` of `Project`: the two-value badge and the serving build's range rule are a proposal.
- `DriftKind` (the schema) and the `kind` of `DriftFinding` that carries it (`DriftFinding.kind`): the
  three kinds, the two checks behind `lane_branch_missing` and the decision not to ship `derived_view_stale`
  are a proposal.
- `remedy` of `DriftFinding` and the schema `DriftRemedy`: whether a finding names its repair, and the one
  value `materialize_status`, are a proposal.
- `laneComparison` of `DriftFinding`: the lane rows of a snapshot that disagrees with the event log are a
  proposal.
- `truncated` of `DriftReport` (`DriftReport.truncated`): the cap of 1000 findings may be replaced by paging.
- `DriftRefusalCode` (the schema) and the `code` of `DriftRefusal` (`DriftRefusal.code`): the two codes and
  the status each takes are a proposal.
- `OpsRefusalCode` (the schema) and the `code` of `OpsRefusal` (`OpsRefusal.code`): the one code and the
  status it takes are a proposal.
- Properties whose bare name several schemas share are named here in full: `ArtifactEntry.kind`,
  `ArtifactContent.kind`, `ArtifactReference.kind`, `ArtifactListing.truncated`, `ArtifactRefusal.code`,
  `WorkPackageDetailRefusal.code`, `MissionHead.streamCursor`, `StatusTransitionEvent.streamCursor` and
  `MissionLifecycleEvent.streamCursor` are each provisional, for the reasons given above.
- `evidence` of `OpsInvocation`: the three classes of evidence, the removal of host paths and addresses, the
  withholding of a credential and the cut at 512 characters are a proposal. The credential kinds checked
  are the GitHub classic and fine-grained tokens, the AWS access key id and the private-key header; other
  secret shapes are not detected.
- `totalCount` and `skippedCount` of `OpsInvocationPage`: that the list carries a total which can lag the
  newest records, and that legacy and unreadable records are skipped and counted, are a proposal.
- `/ops/invocations` (`GET /ops/invocations`): the operation carries `x-provisional` because the legacy-record
  rule has no property of its own; the marker is dropped once that rule and `skippedCount` are settled.

### Deferred to the next major version

Three gaps are decided out of this release. Each would add a property to an existing, closed response, which the
breaking-change check treats as breaking once the contract is released, so each waits for the next major version.

- The per-Mission staleness on `MissionOverview`: a new property of an existing, closed response.
- An actor on `WorkPackageSummary`: a new property of an existing, closed response.
- The lane weights behind `weightedPercentage`: new properties of an existing, closed response.
