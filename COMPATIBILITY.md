# Compatibility Guide

**Current release**: `13.0.0`

This is the public compatibility record of Events: the OpenAPI contracts under [`contracts/`](contracts/), the
two services that implement them and the Python clients generated from them. Released sections are ordered newest
first by the release that introduced them.

> The single declaration above is the only place this document states the release. The package it once named
> retired in 13.0.0 (#436), and with it `tests/test_compatibility_doc.py`, which pinned the line to the package's
> `__version__`; the release that carries 13.0.0 (#436 WP07) decides what the line names from then on. Do not
> restate it in prose.

Which contract version a release carries, and what makes a change major, is
[`contracts/versioning-and-compatibility.md`](contracts/versioning-and-compatibility.md): every contract module
carries the release version (full lockstep), and a member added to a served closed form waits for a major.

## `13.0.0` — the full cut: Java services, authoritative OpenAPI contracts, generated clients (breaking)

`13.0.0` is a deliberate architectural break. The Operator ruled on 26 December 2026: "Backwards compatibility is
explicitly not an objective of this reconstruction", and commissioned no transitional package, no compatibility
adapter, no duplicate reducer or writer, no fallback implementation and no migration machinery. History is kept
"without preserving its authority over the contemporary implementation": earlier releases, their artefacts and git
history stay where they are, and the sections below this one describe them. Nothing in those sections binds 13.0.0.

From 13.0.0 the OpenAPI contracts are the single source of truth
([ADR-0011](docs/adr/0011-events-becomes-java-only.md)); their wire rules are
[ADR-0012](docs/adr/0012-events-13-wire-semantics-record-order-and-factual-projections.md). Each contract module's
`CHANGELOG.md` (`contracts/mission-write/`, `contracts/mission-status/`, `contracts/service-launch/`) lists every
change in full; this section lists every break with its reason, so a reader can find why each retired capability
went.

### What to do

| You are | What changes for you |
|---|---|
| **A writer (Core)** | Write through the `mission-write` client at protocol major `2`. Every write carries a `Sent-At` header, and an `Activation-Id` when the project has a Charter activation. Send typed, closed rows; send no `event_id`. Send an `Idempotency-Key` per logical write if a lost answer may be retried. Finish open Missions before upgrading (below). |
| **A reader** | Read through the `mission-status` client. Records come in `event_id` order, in their stored form, unredacted; resume the stream from an `event_id`. Read an open-enum value you do not know as unknown. |
| **An importer of `spec_kitty_events`** | There is no 13.x package. Use the contracts and the generated clients. A ledger written for Events 12 is read with a 12.x release of the package, which stays where it was published. |
| **A launcher** | Take the handshake, the health and the shutdown from the `service-launch` contract and its wheel. Always pass `--storage-dir`, the same to both services: there is no default (#465). Name a dedicated ledger worktree, or another directory outside the checkout the user switches. |
| **A release pinner or vendorer (Core's `service vendor` and pins)** | Pin a `vX.Y.Z[-pre]` tag of the one release line, not a `service-v*` tag: the tag pattern is `v*`. The asset set is in [ADR-0003, Release assets](docs/adr/0003-gradle-build-and-service-release-line.md#release-assets): the natives of both services for `linux-x64`, `linux-arm64` and `windows-x64` only (no `macos-arm64`: a Mac runs the jar), the two jars, `contract-bundles-<ver>.tar.gz`, `contract-tools-<ver>.tar.gz` and the three client wheels, each with its `.sha256`, plus `SHA256SUMS`; the asset names are unchanged apart from the version. There is no `conformance-fixtures-<ver>.tar.gz` (Operator ruling Q-20, "Drop it"). Attestations are signed by `open-kitty/spec-kitty-events/.github/workflows/service-release.yml`. |
| **Anyone holding ledgers** | Do not publish them (below). |

### Retired with the Python package

- **The Python Events domain package (`spec_kitty_events`) is retired; no 13.x wheel and no transitional wheel is
  published.** That covers its Pydantic models and event-type constants, the generated JSON Schemas, the producer
  contract (`registry.json`, `data/`, `composed/`, the read profile), the persistence helpers
  (`persistence.append_event`) and the Python upcaster. *Why:* the contract had two implementations, the package
  and the Java services, held together by parity tests, and they had already diverged unnoticed (the canonical
  key, [#438](https://github.com/open-kitty/spec-kitty-events/issues/438)). The Operator ruled that the Java
  services are the sole implementation and that consumers use clients generated from published contracts, as
  Charter does (ADR-0011, decisions 1 and 2).
- **The packaged conformance gate and its fixtures are retired** (`pytest --pyargs spec_kitty_events.conformance`).
  *Why:* they assured the package's own models, which are gone. The contract tools and the services' tests are the
  assurance now (below).
- **The reducers are retired**: the status diary (`diary.reduce`), the dossier reducer and the other family folds.
  *Why:* the Operator rejected both moving the status fold into Core and replacing it with another consumer-owned
  reducer: the read service serves the factual projections (ADR-0011, decision 3; ADR-0012 D-3).
- **The dossier rows, their models and schemas and `reduce_mission_dossier` are retired.** *Why:* the Operator
  asked whether a legitimate consumer exists; Core's inventory found none (no code in Core reads a dossier row, and
  its emitters have no callers), so the unused functionality goes (FR-044).
- **The Java binding (`java/`), the Python and Java upcasters and the 347-case upcast corpus are retired.** *Why:*
  `java/` held only the Java upcaster, and 13.0.0 reads no Events 12 data (below), so there is nothing to upcast;
  migration machinery was not commissioned.
- **`contracts/lane-vocabulary.md` and `contracts/total-order.md` are retired.** *Why:* a state name is the open
  `StateName` of the contracts, and the services order a ledger by the `event_id` they mint (ADR-0012 D-2); there
  is no closed lane vocabulary and no total order over envelopes left to govern.
- **`docs/api/ledger-write-contract.md` and the archived dossier page `consumer-contract-dossier-v2.4.0.md` are
  removed from the docs** (#365 item 3). *Why:* each documented a part of the retired package
  (`persistence.append_event`, the 2.4.0 dossier contract); this document and git history keep what they recorded.
  The lifecycle-reconciliation page and the services' research pages stay, marked as historical records.

### Checks that no longer run, and what replaces them

These checks ran only against the Python package and are lost deliberately (spec, risk 5); nothing re-implements
them.

- **The total-order cases and the lifecycle replay checks.** *Why:* they tested the package's ordering over
  envelopes and its replay of lifecycle families; the services order by `event_id` and replay no lifecycle.
- **The parity corpora**: the 12.x status-transition parity corpus (#380), the byte-level core-versus-Java parity
  jobs (#389), the canonical-key parity test, the fold differential the write service was held to, and the read
  service's goldens compared with `diary.reduce`. *Why:* there is one implementation, so there is nothing to keep
  in step.
- **Core's refuse-versus-serve detection through parity corpora is given up**
  ([#376](https://github.com/open-kitty/spec-kitty-events/issues/376)). Nothing detects any longer, automatically,
  that Core's Python and the read service disagree on whether the same bytes are refused or served, nor that they
  report the same line. The read service's own failure table (`service/README.md`) defines what it does on input it
  cannot read (Operator ruling of 23 December 2026).
- **The version-amend check** (`scripts/check_version_not_amended.py`, #180), the fromisoformat vectors and the
  citation check (`citation_check.py`). *Why:* each guarded the package's version line, its Python time parsing or
  its citations into the package.
- **Lock interop with Core** (the `lock-interop` job, `service/core-pin.json`). *Why:* the services take their
  ledger's own lock, and Core writes through the service (ADR-0010); no test checks out Core any more.

**What replaces them**, and runs in `./gradlew verifyAll`: the fold's own tests (`LedgerFoldTest`: every
permutation of the lines of each duplicate case gives the same folded ledger); the golden ledgers served over HTTP
(`service/event-log/src/test/resources/ledger-goldens`, `LedgerGoldenTest`: one per fold rule and refusal); the
write journeys over HTTP (`WorkPackageJourneysHttpTest`: a delayed observation, a ledger out of `event_id` order,
two lines only JCS tells apart, the keyed retry, the write cut short); the RFC 8785 vectors on the JVM and in the
native image (`JcsTest`, `WireInImageTest`); the tolerance agreement (`ToleranceAgreementTest`); the Cucumber-JVM
`@jvm` scenarios; and the Python client check (`scripts/ci/python-client/`), which drives both services through
the three published wheels. On the contracts themselves, the contract tools (`contracts/tools/`) run in
`service.yml`, under the required `service-gate` check, in place of the packaged gate.

### The wire and the record

- **Events 12 data is not read.** A ledger line written for Events 12 (a row without `definition`, a flat row) is
  no stored row of 13.0.0, so both services treat its ledger as unparseable; nothing upcasts or migrates it, and
  `EVENTS_12_LOG` goes with the special case. *Why:* the Operator ruled on 25 December 2026, "Require definition, we
  will not support 12.x versions anymore. Clients using that version are welcome to use older versions of the code",
  and the full cut commissions no migration machinery. A 12.x release of the package still reads such a ledger.
- **Record order is the `event_id`, and `at` is only the occurrence time.** Every fold, the write service's
  continuity check included, folds in ascending `event_id`, the order the service received the rows in; `at` is
  never compared with another row's `at` or with the service clock. `at_regressed` and the check that refused an
  `at` more than five minutes ahead of the service clock are removed. *Why:* the rule must not depend on a clock or
  on line position, so the same lines in any order give the same result, and a delayed observation (an earlier
  `at` reported later) is recorded instead of refused (ADR-0012 D-2; Operator, revision 2).
- **A ledger line is the JCS form (RFC 8785) of a stored row**,
  `{event_id, idempotency_key?, sent_at, activation_id?, row}`,
  with `row` the request's row unchanged (`StoredWorkPackageRow`, `StoredMissionRow`). A flat line of 12.x, or of
  an earlier 13.0.0 snapshot, is no row: both services treat such a ledger as unparseable. *Why:* one byte rule
  any language can implement replaces the Python `json.dumps` encoding, its float and escape quirks, and the
  canonical key that normalised rows before comparing them (ADR-0012 D-1). The nested form keeps the writer's row
  apart from what the service mints.
- **Requests are I-JSON (RFC 7493) and every form is closed** except the named open objects
  (`x-open: writer-vocabulary`): `policy_metadata`, `evidence`, `review_result` and `review` on the work-package
  rows; `cleared_merge`, `significance_score`, the items of `actual_participants` and `policy_source` on the
  Mission rows. A duplicate member, a non-finite number, an unpaired surrogate, an undeclared member or a request
  row with an `event_id` is `400 REQUEST_MALFORMED`. *Why:* wire semantics are specified independently of any
  language's quirks (ADR-0011, decision 4); a closed form is what a generated client can type.
- **A large number not written as an integer is refused at write.** A number such as `1e16` or `1.0e16`, whose
  magnitude lies above 2^53−1 and below 1e21, is `400 REQUEST_MALFORMED`, in an open object too. *Why:* its JCS
  form is an integer literal beyond the I-JSON range, which the reader refuses, so accepting it would store a line
  that made every later read and write of the Mission's ledger answer `409`; the reader stays strict I-JSON
  (Operator ruling Q-23, "Refuse at write"; ADR-0012 D-1).
- **A number too small to keep its value is refused at write.** A non-zero number such as `1e-400`, which binary64
  would store as `0`, is `400 REQUEST_MALFORMED`; a zero in any spelling is accepted. *Why:* the stored line must
  hold the value that was sent (landing review of #443).
- **The generated clients are closed on the stored-row forms and refuse a forbidden `null`.** `StoredWorkPackageRow`
  and `StoredMissionRow` refuse an unknown member like every other closed form, and `from_dict` refuses an explicit
  `null` for an optional member that is not nullable (for example `idempotency_key` or `authority`) instead of
  dropping it. *Why:* FR-039; a client that kept or dropped such values would not round-trip the stored line.
- **An `event_id` is a ULID within 128 bits.** `event_id`, `expectedPreviousEventId`, the stream cursor and the
  CloudEvents `id` take the form `^[0-7][0-9A-HJKMNP-TV-Z]{25}$`; a cursor above it is `400 invalid_stream_cursor`,
  and a stored line whose id is above it is unparseable (`409`). *Why:* the service mints ids above the ledger's
  greatest; an id beyond the ULID range would sort above every id it can mint and freeze the Mission's order
  (squad review of #443).
- **One unreadable Mission folder no longer fails the listing.** The listing serves it with `ledger: unreadable` and
  a `mission_dir_unreadable` or `ledger_unreadable` diagnostic, and serves the other Missions; a storage directory
  that cannot be listed still answers `500` (#384, Operator ruling Q-19). *Why:* one fault must not hide every
  other Mission.
- **Host values are accepted and served as sent: nothing is redacted.** The read service's redaction and its
  `leak-patterns.json` are removed, and an actor's `profile_source` is no longer checked against `profile` or a
  closed list. *Why:* the Architect's appendix ruling "host values": Events records and serves what it is given,
  and judges no value for what it is. **Do not publish event ledgers.** A ledger can hold host paths, account
  names and whatever else a writer recorded, and the authority sources it names are identifiable (FR-062, the
  redaction ruling). Treat the storage directory and anything the read service serves as private to the machine
  and the people who run it.
- **Every work-package row carries `kind`**: `WorkPackageRow` is a `oneOf` of `TransitionRow`, `AnnotationRow`
  and `OperationalFactRow` on `kind`. `TransitionUnitRequest` `{transition, annotation?}` replaces
  `TransitionUnit`: a claim is recorded only by its annotation. *Why:* a typed discriminator gives each row form
  its own closed schema and a generated type (FR-001, FR-038).
- **The work-package request bodies lose their envelope.** The bodies were `{wpId, row, context}` (an annotation, a
  fact) and `{wpId, rows, context}` (a transition unit). Now `inner-state-annotations` takes a bare `AnnotationRow`,
  `operational-facts` a bare `OperationalFactRow`, `work-package-transitions` a `TransitionUnitRequest`
  `{transition, annotation?}`, and the batch `{units: [TransitionUnitRequest]}`; a body that still sends `wpId` or
  `context` is `400 REQUEST_MALFORMED`. *Why:* each row names its `wp_id` and its `actor` itself, so `wpId` and
  `context` repeated what the row says, and two places could disagree. `POST .../mission-rows` keeps
  `{rows, context, expectedPreviousEventId?}`: it writes a group of rows, so it needs a body around them anyway, and
  not every Mission row names an actor (the `DecisionPointResolved`, `DecisionPointDeferred`,
  `DecisionPointCanceled` and `FollowUpRecorded` rows carry none), so `context.actor` names who sends the group.
  The status-log repair keeps `context` for the same reason: it carries no row. The context is checked and is not
  stored.
- **One Mission envelope.** `POST /missions/{missionId}/mission-rows` takes `MissionRow`, a `oneOf` of 33 closed
  variants on `event_type`, each `{event_type, mission_id, at, definition, payload}`. The journal, lifecycle and
  decision envelopes (`row_version`, `timestamp`, `aggregate_id`, `aggregate_type`, `schema_version`,
  `project_uuid`, `project_slug`) are refused. `MissionNextInvoked` and `ProjectInitialized` are no variant.
  The three Retrospective rows are Mission rows now (without `lamport`, `wp_id`, `force`, `execution_mode` and
  `schema_version`), `FollowUpRecorded` is a commit or a pull request, never both, and `recorded_at` is gone (below).
  *Why:* one envelope with typed payloads is the simplest shape that gives a generated client a type per row
  (FR-036); `MissionNextInvoked` is retired, and `ProjectInitialized` is a project-level row, not a Mission's.
- **The additions of 27 December are part of the break.** `agent` and `model` beside `actor` on the 13 lifecycle
  rows (Q-8, #261), `guard_outcomes` on `NextStepIssued` and `MissionRunCompleted` (Q-9, #393), `authority` on the
  three step rows (Q-11, #429), and a 33rd variant, `StepTransitionRefused` (Q-13, #393), which records a step
  transition refused because no guard set passes and moves no position. Each is recorded and served as written and
  read by no projection. *Why:* the Operator ruled each "Into 13.0.0" (for the guard outcomes because, under "adds only in
  a major", a later carrier would be a 14.0 change) and ruled the refused transition its own row ("New row
  variant"); a client generated without them refuses them, as any member of a closed form.
- **Absent and `null` differ in a delta.** An annotation's member that is absent is not touched; one that is `null`
  is cleared. The generated clients keep the two apart, sending exactly the keys given. *Why:* a delta that
  releases a claim sends `null`, and a client that dropped it would leave the claim in place (FR-036).
- **Every write carries `Sent-At`**, the client's claim of when it sent the write, stored as `sent_at` on every
  line the write appends and served as sent; `recorded_at` is removed from the four DecisionPoint rows and from
  `FollowUpRecorded`. *Why:* the Operator's ruling Q-5 separates when the fact occurred (`at`), when it was sent,
  allegedly (`sent_at`), and the order it was received (`event_id`); the writer's record time now has one place.
- **A write may carry `Activation-Id`**, the id of the Charter activation the writer's project works under, stored as
  `activation_id` on every line the write appends, in either ledger, and served as sent by both histories and the
  stream (after `13.0.0-rc.1`; #461). It is optional and opaque: Events never resolves it, and a line without it says
  only that its writer named none. *Why:* the Operator requires it for 13.0.0, so that ledgers can be aggregated per
  project; until now only the place a service keeps its files implied one (ADR-0012 D-1 records the decisions).
  - **Core** sends the `activation_id` of the project's `.kittify/charter/charter-service.json` on every write, and
    no header when there is no such file.
  - **Move the clients and both services together.** The stored forms are closed, so a client or service that does not
    know the member refuses a line that carries it. The Mission listing is unchanged. Release candidates are
    development versions: working with `13.0.0-rc.1` clients, services or ledgers is not promised.
- **A state name is at most 64 code points and compared by code point**, with no Unicode normalisation and no
  case folding. *Why:* Operator ruling Q-10 (#386 item 2): two services and a client must agree on when two names
  are the same and on a bound.
- **Every contract pattern ends with `(?![\s\S])`** instead of a bare `$`; the generated clients now refuse a
  value with a trailing line break, as the services did. *Why:* Python's `re` and Java's `Matcher.find` also match a
  bare `$` before a final line break, so the same pattern meant two things (Operator ruling Q-15, #386 item (b)).
- **`AuthorityBasis` is replaced by `AssertedAuthority` and `VerifiedAuthority`**, a verified authority naming its
  `source`. *Why:* a closed form says which members belong to which basis.

### Writing

- **Retries are decided from the ledger, and the acknowledgement is `{eventIds}`.** `Idempotency-Key` stays
  optional. A keyed write whose rows equal those stored under the key appends nothing and answers the first ids; a
  write cut short (a strict prefix stored) has the rest appended once; anything else is
  `422 IDEMPOTENCY_KEY_REUSED`. `DurabilityAck` loses `fsynced`, `appendedLines` and `replayed`. *Why:* one
  consistent acknowledgement, byte-identical for the first answer, a completing answer and a replay, and an
  interrupted keyed write ends with each logical row recorded exactly once (FR-037; ADR-0010 D-4, amended).
  **A retry without a key appends again**: an annotation or a fact is then recorded twice. Send one key per
  logical write, and retry with the same key and the same rows.
- **A key names one logical write.** Reusing a key for a different request is the client's error. If the new request
  is longer and the rows stored under the key are its beginning, the service cannot tell it from a retry of a write
  cut short: it completes it as one, appending the extra rows and answering the earlier ids with the new ones. Any
  other different request under a stored key is `422 IDEMPOTENCY_KEY_REUSED`.
- **"Together or not at all" holds through a keyed retry.** A write that is answered `201` has stored all its rows.
  A write cut short before its answer (the service stopped between the rows of a unit, a batch or a Mission group)
  can leave its first rows stored; only a retry with the same key and the same request completes it. Without a key,
  nothing completes such a write, and a retry appends every row again.
- **No accepted write stores a line its own reader refuses.** A request the reader could not read back once stored
  (too deeply nested, for example, or a large non-integer number, above) is refused and nothing is written, so an
  accepted write never makes the Mission's later reads and writes answer `409`.
- **A conflict is reported, not resolved, and writes continue** (Operator ruling Q-30, "Accept and report"). Two
  lines that share an `event_id` and differ (`duplicate_event_id_disagrees`) fold as neither, so the work
  package's state is folded without them and can fall back to an earlier state (`planned`, if they held its only
  transitions). Writes to that work package stay accepted against that state, and the conflict stays reported in
  every read. *Why:* Events records and serves projections, not judgement; Core or an operator decides what the
  conflict means.
- **Refusals.** The reason is a `reason` member (`stale_from_lane`, `stale_from_step`, `stale_previous_event`),
  not part of the `type`; `WriteRefusalCode` and `WriteRefusalReason` are open enums; `EVENTS_12_LOG` is removed
  and `SERVICE_FAULT` (500) is added for a defect of the service. *Why:* a client routes a code it does not know to
  generic handling instead of failing, and a defect is never answered as a refusal of the request (#440).
- **The status-log repair quarantines every torn tail** of a work-package ledger to `<ledger>.torn`; it no longer
  completes a torn line. *Why:* a row is appended only by a write, which a keyed retry repeats exactly once.
- **The write protocol's major is `2`**; major `1` is refused (`400 PROTOCOL_VERSION_UNSUPPORTED`). *Why:* a
  client of the Events 12 wire must not write to an Events 13 ledger.
- **The Python-parity write path is removed**: the row sanitizer, the Python float and `json.dumps` encoders and
  the canonical key of transitions (FR-027). *Why:* JCS replaces them.

### Reading

- **History serves the stored lines in record order.** A history item is the stored form, typed by the
  `mission-write` row schemas; lines that share an `event_id` and are JCS-equal are one record, and lines that
  share one and differ are served as none, reported by their `event_id` and marked (`conflicts`,
  `missionPositionConflicts`). The history cursor is the last served record's `event_id`; there is a history route
  over all work packages, and the Mission history takes `eventType` and `order`. *Why:* projections must not
  depend on line position, and a conflicting identity must not be resolved by which line comes first (Operator,
  revision 2).
- **No line position (`seq`) is served anywhere.** *Why:* Operator ruling Q-4: the `event_id` answers "in what
  order were the records received?", and a line position would make the same lines in another order a different
  state. An unparseable line has no id, so a read reports only how many the ledger holds.
- **New state and overview shapes.** `WorkPackageState` and a flat `MissionOverview`; `LedgerState` is
  `read | unreadable | unparseable` (`events_12` is gone); the three-handle `Actor`, `reviewVerdict`,
  `Events12Refusal` and the `422` answers, and the `projection_refused` code are removed; the status-ledger rows
  are no longer merged into the Mission history. *Why:* the read routes serve what one fold computes (F0–F14) and
  nothing it does not (FR-010 to FR-021).
- **The event stream sends one `row` event per appended line and resumes from an `event_id`.** The
  `transition`, `annotation`, `operational-fact` and `mission-event` events and the `offset:digest` cursor are gone;
  an `event_id` the ledger does not hold opens the stream with `log-truncated`; an empty ledger's `streamCursor` is
  the all-zero ULID `00000000000000000000000000`, from which the stream delivers every row. *Why:* Operator
  rulings Q-6 ("event_id outward": clients see and send only `event_id`s, and the byte position stays internal) and
  Q-7 ("Zero ULID": a client that read an empty overview and then connects misses no row).
- **A stored fact of an unknown `fact_type` or closed value is served as written and reported** (anomaly F13).
  *Why:* Operator ruling Q-2, "Serve with anomaly": the ledger stays readable. Such a line is outside what a 13.x
  client reads.
- **The read side checks a stored line only for the members its fold reads (a known gap).** A line the fold can
  read but that the contract refuses, such as one with an undeclared member or a `null` where none is allowed (from
  hand-editing, or a leftover `recorded_at`), is served as stored. A strict generated client then
  refuses the whole history page or stream that carries it. The write service never stores such a line;
  hand-editing a ledger is unsupported. *Why:* Operator ruling Q-29, "Document the gap": the read side is not made
  a second write gate, and the gap is stated instead (the read service's failure table, `service/README.md`).

### Contracts, clients and versions

- **The generated clients refuse an unknown member of a closed form and an unknown value of a closed enum, and
  keep an unknown value of an open enum** (`WriteRefusalCode`, `WriteRefusalReason`, `ReadRefusalCode`,
  `FoldAnomalyReason`) as an `UNKNOWN` member that holds the raw value. A discriminator (`kind`, `event_type`,
  `fact_type`) is never open: a new row type is a new variant. *Why:* the clients are strict so that a consumer
  sees a contract change instead of silently losing data (FR-039). **Adds only in a major:** a member added to a
  served closed form waits for a major release unless it goes into a declared open object. This assumes the
  clients and the services are installed at the same version.
- **Every contract module carries the release version** (`13.0.0-rc.N`, then `13.0.0`, at the tag; between tags
  `main` carries the next development version, `<next>-SNAPSHOT`, #452); the per-module `1.0.Z` line is closed. *Why:* Operator ruling "Full lockstep": one number says which
  contracts, services and clients belong together.
- **One release line, `v*`; the `service-v*` line has ended.** A `v*` tag publishes the services, the contract
  bundles and tools and the three client wheels at one version, on GitHub only. No macOS native ships, and the
  `conformance-fixtures` asset is gone, because what it staged retired with the Python package. A pinner moves to a
  `v*` tag (the release-pinner row above). *Why:* the Operator's ruling "One v13.0.0 line" (ADR-0003, amendment of
  2026-12-27; ADR-0004 superseded) and Q-20 ("Drop it"); macOS natives were dropped on 18 December 2026 (ADR-0009).
- **The launcher always names the storage directory (after `13.0.0-rc.1`; #465).** `--storage-dir` is required on
  both services' command line; a start without it exits 2 and creates nothing. Until 13.0.0 the services defaulted
  to `<main working tree>/kitty-events`, where a branch switch in that checkout could take the ledgers away. The
  recommended arrangement is a dedicated ledger worktree that the launching client (Core) keeps open, commits and
  pushes independently. *Why:* Operator ruling of 29 December 2026, superseding "Repository folder for now" (ADR-0010,
  amendment of 2026-12-29). Ledgers already in the old folder are not moved: stop both services, move the folder's
  contents and remove both `<state-dir>/binding.json` before the first start with the new directory, or that start
  exits 3, `STATE_DIR_ROOT_MISMATCH` (ADR-0010 D-7).
- **The launch routes are their own contract, `service-launch`.** `/handshake`, `/health`, `/shutdown`, the
  endpoint file schema and `LAUNCHER.md` move there; the ledger clients lose their `ServiceApi`, and a third wheel,
  `openkitty-events-service-launch-client`, carries it. *Why:* process-launching concerns stay separate from
  ledger communication (ADR-0011, decision 4; FR-035).
- **CloudEvents is a convention of the contract, not a wire format.** The envelope schema and the type registry
  move to `contracts/cloudevents/` (`urn:org.open-kitty:schema:envelope.v2`): one type per stored row form, 36 in
  all, each `dataschema` a `$ref` to the stored-row component. The per-type `data` schemas, the `composed/` rows,
  the read profile, the legacy shapes, the `schemaversion`, `lamportclock` and `nodeid` attributes and the project
  scope are gone. *Why:* no route speaks CloudEvents and nothing upcasts (ADR-0001, amended); `lamportclock` and
  `nodeid` gave meaning to the retired total order, and record order is the ULID `event_id`, carried as `id`
  (Operator ruling Q-17).

### Authored events: the `emission` operational fact (after `13.0.0-rc.1`; #459)

- **A fifth operational fact, `fact_type: emission`,** records an event authored by an `emit` action of a
  work-package lifecycle transition (Charter ADR-0096, `on_transition`). The writer executes the `emit` by recording
  the fact through `POST /missions/{missionId}/operational-facts`; the stored row is the event, and its
  service-minted `event_id` is the event's identity. The payload is closed:
  `{attempt_id, event: {namespace, type}, transition: {from, to, event?}, action_index, definition, authority?}`, beside the
  fact's `mission_id`, `wp_id`, `at` and `actor`, which are the context the event carries. *Why:* an `emit` names
  only an event type, takes no configuration, and its registry declares no payload (Charter ADR-0051 decisions 1
  and 12), so nothing authored is open; `transition`, `action_index` and `definition` name the declaration that
  produced the event, and `actor` and `authority` who acted.
- **It names no transition row.** An action runs after the guards and before the progression is recorded, which is
  recorded only if every action succeeds (Operator ruling), so the emission is recorded first and stands whatever
  follows: a later action failing or the progression refused. A write's `Idempotency-Key`, stored beside the row,
  only de-duplicates retries of that one write (ADR-0010 D-4): it is no correlation and links no write to another.
- **An emission and a progression outcome name their attempt (`attempt_id`, required on both).** An attempt is one
  attempt of one move. Core names it: a ULID per attempt, or the consolidation id for a consolidation's facts. It
  pairs an attempt's emissions with its `progression_outcome`, taken or refused, across a refusal and a retry
  (Operator ruling of 28 December 2026). It is not the Mission-level rows' `run_id`: a Mission run exists only under
  `next`, and moves and consolidations act outside one. This changes `progression_outcome` too: a writer adds
  `attempt_id` to it, and a progression outcome line written under rc.1 without it is still read by the services'
  tolerant line reader but is not of the 13.0.0 form, so a 13.0.0 client refuses it when served. Finish Missions
  written under rc.1 before upgrading, as for every rc.1 ledger. No other row takes it.
- **Events checks the form only.** It never resolves the event type against a registry and never reads the
  definition. A retry is an `Idempotency-Key` retry; without a key, a retry records the event twice.
- **Where it is read.** History and the stream serve it as written, as every fact: CloudEvents type
  `org.open-kitty.wp.fact.recorded.v1`, the authored type in `row.payload.event`. It counts in `factCount` and
  moves no state.
- **Against `13.0.0-rc.1`:** the request form accepts more (an emission) and less (a progression outcome without
  `attempt_id` is refused), and the served forms carry what an rc.1 client does not know, so a client generated
  from rc.1 refuses a history item or stream event holding an emission or a progression outcome recorded under
  13.0.0, which carries `attempt_id`.
  Upgrade the clients and the services together (lockstep), as the contracts require. Against `12.0.0`, the last
  final release, it is part of the `13.0.0` major.
- **Not in this change:** a failure form of `LandingFact`. Core records a failed landing as a refused
  `progression_outcome`.

### Missions in flight

Events builds no migration machinery, and **Core does not seed** (ADR-0010 D-6, amended on 26 December 2026, #439). The
default is to **finish open Missions before upgrading**: a Mission completed under 12.x stays readable with a
12.x release. A consumer that must carry a pre-13 Mission across re-logs it through the generated write client:
the Mission's first move as a `NextStepIssued` from `from_step: null`, and one transition per work package from
`from_lane: null` to the state it is in. That is consumer guidance only, and nothing automates it;
[`contracts/service-launch/LAUNCHER.md`](contracts/service-launch/LAUNCHER.md#missions-in-progress-at-the-upgrade-finish-them-first-core-does-not-seed)
gives the details.

### Retired mechanisms are not moved to Core

Retiring a rule from Events does not move it to Core. The division is: Charter provides authored definitions,
applicable governance and authorisation semantics; Core executes those definitions, evaluates declared guards and
interprets recorded facts against applicable requirements; Events records, persists and serves operational facts
and factual projections (spec C-008; the Operator's revision 2, §1,
[`operator-steer-revision-2.md`](kitty-specs/events-13-full-cut-01MASNQX/research/operator-steer-revision-2.md)).

Events no longer applies, and the contract names none of: an approval lift; hardcoded review-state behaviour,
including clearing a verdict on a forced exit from review; approval bounds and evidence windows; claim sidecars
and special transition rules; cancellation and review-independence assumptions; lane-name keying and `doing`
(FR-015). That does not commission Core to reproduce any of them. Where a guarantee behind one is necessary, it is
realised through definition-driven execution in Charter and Core; a mechanism that only preserved incumbent
methodology is retired.

Core recorded its own outcome (Core S1b-α's guarantee review, 26 December 2026, as spec C-008 relays it). It is
Core's, not a rule of Events: Core retired those mechanisms as incumbent methodology, keeps one invariant of its
own (only content covered by a recorded acceptance lands, read from Events' served history), and keeps two interim
checks, `REVIEW_NOT_INDEPENDENT` and `IMPLEMENTATION_MISSING`, until definitions declare them as guards.

## History: the package's unreleased 13.0.0 changes

The sections from here down to `12.0.0` record what the Python package changed on `main` on its way to 13.0.0,
before the cut retired it. No package release carried them. They are kept as history, and the section above
supersedes them wherever they differ. Where one of them says that Core keeps, owns or takes over a rule Events
dropped (forcing rejections, approval or verdict handling, lifecycle rules), it described Core's code at the time; it
does not commission Core to keep or reproduce that rule (see "Retired mechanisms are not moved to Core" above).

## `13.0.0` — Events records, Core decides: every status row carries `definition`, and Events 12 logs are refused (breaking)

`13.0.0` is a SemVer major under `contracts/versioning-and-compatibility.md`. The envelope
`schema_version` is unchanged (`3.0.0`). Read the first section first: it sets the boundary every
later section of this release is subject to.

### Events 12 logs are refused; `definition` is required and the 12.x paths are removed (breaking reader and accept boundary; spec-kitty-events#396)

Ruled by the Operator on 25 December 2026: "Require definition, we will not support 12.x versions
anymore. Clients using that version are welcome to use older versions of the code. Remove
compatibility to old-style stuff so our codebase stops being held hostage by past mistakes." On
logs that hold 12.x rows, mixed logs included: "Refuse with a clear error".

This is an **intentional break**. It supersedes the original Events 13 brief that 12.x logs reduce
byte-identically, and every statement below, in the #331, #377 and #394 sections, about how
`13.0.0` reads a row without `definition`: no `13.0.0` reader reads one. The records on disk are not
touched, and a `12.x` release of this package still reads them.

**What changed**

- **`definition` is required** on every status-diary lane row and every `WPStatusChanged` payload:
  `StatusTransitionPayload.definition`, `diary.StatusEvent.definition` (keyword-only) and
  `WPState.definition`. `from_lane`/`to_lane` are open state names (`str`) everywhere; `null`
  `from_lane` means no state held. `status_transition_payload.schema.json` requires `definition`
  and has no closed `Lane` branch.
- **How a 12.x log is refused.** A lane row, or a `WPStatusChanged` payload, whose `definition` is
  absent or `null` is an Events 12 row. One such row refuses the whole log:
  - exception `spec_kitty_events.diary.Events12LogError` (a subclass of `DiaryError`, also
    exported as `spec_kitty_events.Events12LogError`);
  - stable code `EVENTS_12_LOG` (`Events12LogError.code`, and the constant
    `spec_kitty_events.EVENTS_12_LOG`). Route on the code, not the message;
  - `row_count`, the number of rows without `definition`, and `event_id`, the smallest of their
    ids, so the error does not depend on row order;
  - message: `EVENTS_12_LOG: this log was written for Events 12: <n> status row(s) carry no
    definition (event_id '<id>'). spec-kitty-events 13 reads only rows that carry definition;
    read this log with a spec-kitty-events 12.x release.`
  - `diary.refuse_events_12_rows(rows)` (new, in `diary.__all__`) raises it for any raw row or
    `StatusEvent` whose `definition` is absent or `null`; the readers above call it.

  Raised by `diary.parse_diary`, `reduce` and `reduce_parsed` (and `StatusEvent.from_dict` for a
  single row), by `status.reduce_status_events` for a `WPStatusChanged` event (other event types
  are not judged). The conformance gate
  (`validate_event`) refuses such a payload with a model violation on `definition` (missing) and
  the schema's `required`; `strict.validate_strict_envelope` maps it, like any model violation,
  to `PAYLOAD_SCHEMA_FAIL` (#421 removes the strict profile in this release).
- **One fold, by record-level continuity.** `diary.reduce`/`reduce_parsed` and
  `reduce_status_events` fold every row the way #377 folded referenced rows: in `(at, event_id)`
  order (`reduce_status_events`: canonical order, Lamport clock first), a row applies when its
  `from_lane` names the state the record holds and is otherwise reported (`discontinuous`), rows
  sharing an `event_id` keep the canonical-minimum row and report each disagreeing one. No
  `force`, seed, rollback or lane-name rule exists.
- **`force` and `reason` are recorded as written** (Operator ruling, 25 December 2026). No reader,
  model, schema or gate refuses or drops a row because it is forced without a `reason`: that rule
  is Core's write policy. `StatusTransitionPayload` no longer requires a `reason` with
  `force=True`, so `reduce_status_events` (which used to report such a payload as a validation
  anomaly) and `diary.reduce` (which applied it) now agree; `validate_event` and
  `strict.validate_strict_envelope` accept it (#421 removes the strict profile in this release).
- **Removed from `spec_kitty_events.diary`:** `IMPLICIT_DEFINITION`; `Lane` and
  `NON_DISPLAY_LANES`; `TERMINAL_SUBTASK_STATUSES` and `is_terminal_subtask` (state logic with no
  user: which subtask status ends work is the methodology's); `StatusEvent.referenced`; and the 12.x fold with every rule in it: the
  split at a work package's first referenced row (the mixed-log bridge) and the continuity-region
  dedup; the `force` exemption from continuity; the reconstruction-seed (`migration:`) lane and
  payload rules; the `planned -> claimed` `policy_metadata` claim slots; the explicit `None`
  verdict on an `in_review` exit; the `approved -> X` ordering lift; first-occurrence dedup; and
  the rule that kept an earlier annotation's claim writes from overriding a later claim (only a
  12.x claim sidecar ever wrote one). `DefinitionRef.definition_ref` is now a `str`.
- **Removed from `spec_kitty_events.status`** (and the top-level package): `ForceMetadata` (an
  unused model that required a `reason` with `force`; removed under the force/reason ruling),
  `TERMINAL_LANES`,
  `NON_DISPLAY_LANES`, `DISPLAY_LANES`, `LANE_ALIASES` (the `doing` alias), `normalize_lane`,
  `is_bootstrap_planned_event`, `StatusTransitionPayload.referenced`, the `approved`/`done`
  evidence rule, and in `reduce_status_events` the `force` exemption, the bootstrap-planned rule
  and the rollback-last ordering of a concurrent group. `Lane` itself stayed here, no longer a payload
  or state type of a status row; #382 (section below) removes its other uses but one, and #380
  removes the enum with that last user (section "the 12.x status-transition parity corpus
  removed", below).
- **Behaviour changes in the snapshot** (`State`), against #377's referenced fold:
  - `summary` counts only the states held, each under its own name. It no longer lists the nine
    incumbent lanes with `0`: an empty log's `summary` is `{}`;
  - a work package that holds only annotations has `lane: null` (it was the sentinel
    `"uninitialized"`) and is not counted;
  - the mission-level markers come from all rows in `(at, event_id)` order.
- **Zeitgeist attrs.** Every `WPStatusChanged` now carries `definition`, so every projection
  carries its three `definition.*` attrs, as #377 already did for a referenced payload (#421
  removes `zeitgeist_attrs` in this release).
- **The conformance class taxonomy** loses `envelope_invalid_unknown_lane` and
  `lane_mapping_legacy` (test-only classes): a state name is no longer judged against `Lane`.
- **This repository's own logs.** 39 of the 40 `kitty-specs/*/status.events.jsonl` files (this
  mission's own included) now raise `Events12LogError`; nothing in the repository reduces them.

**Aligned by #387 (#380), also in `13.0.0`.** The read and write services refuse a log holding a
row without `definition` with the same code, `EVENTS_12_LOG`, and fold by the same continuity rule
(`service/CHANGELOG.md`). The status-transition parity corpus, the 12.x lane-rule leftover that
still shipped with #396, is removed (section "the 12.x status-transition parity corpus removed",
below).

**Fixtures** (conformance manifest):
- Removed: the 12.x status-diary replays (`status-diary-replay-*`: fresh-mission, every-lane,
  concurrent-reject-beats-approve, seed-payload-fold, seed-lane-authority, claim-release-order,
  terminal-lane-holds) and `status-diary-referenced-mixed-log`, each with its `-output`.
- Converted, because they pin no 12.x rule: `status-diary-replay-{out-of-order-duplicates,
  unknown-kinds,skipped-subtask,with-profile-source}` become
  `status-diary-referenced-{...}` under `status_diary/referenced/`, every lane row carrying
  `definition` and a work package's first row starting at `from_lane: null`.
- Changed: the outputs of every referenced replay (the `summary`). The WPStatusChanged events of
  `lifecycle-replay-mission-lifecycle` carry `definition` (#397 retired its reducer output).
- New: `status-diary-refused-events-12-mixed-log` (`status_diary/refused/`, `expected_result`
  `invalid`, no output): the former mixed log, which `reduce` refuses with `EVENTS_12_LOG`.
- `wp-status-changed-force-no-reason` (`events/invalid/`) becomes
  `wp-status-changed-forced-without-reason-valid` (`edge_cases/valid/`, `min_version` `13.0.0`).
- Every remaining `WPStatusChanged` fixture carries `definition`. Removed, because they pinned only
  12.x rules: `wp-status-changed-invalid-lane`, `edge-alias-doing-normalized`, the twelve
  `wp-status-changed-{unforced,forced}-*` and `-approved-rewind-valid` ids that #331 and #394
  made valid, and the class-taxonomy fixtures of the two removed classes and
  `...-from-in-review-legacy-synonym`. `wp-status-changed-unreferenced-open-state-invalid`
  becomes `wp-status-changed-without-definition-invalid`.
- The upcast corpus's `diary` group is regenerated from the referenced replays. Every lane row's
  golden there is a valid `lane.transitioned.v2` row since #382 (section below).
- The package's write-fold differential (`scripts/conformance/generate_fold_differential.py`,
  `tests/test_fold_differential.py`) is removed with the 12.x fold it compared. Its committed
  cases under `service/command-cli/src/test/resources/fold-differential/` and the Java
  `FoldDifferentialTest` are removed with them by #387 (#380).

**Migration**

- **A reader of an Events 12 log** stays on `spec-kitty-events>=12,<13` for that log. No
  conversion is provided; the package does not rewrite history.
- **Core** writes `definition` on every row from `13` on (Core's rebuild, S1b), and must not write
  a row without it: the whole log becomes unreadable to `13`.
- **The Events services** follow the same ruling and refuse with the same code,
  `EVENTS_12_LOG` (#387, #380; see "Aligned by #387" above).
- **Readers of `State`, `WPState`, `ReducedStatus`, `TransitionAnomaly`:** states are open names
  (`str`), `definition` is always present, `summary` holds only the states held, and an
  annotation-only work package has `lane: null`.

### Also in `13.0.0`: the producer contract carries `definition`, open state names and operational facts; the sync-lane mappings and the `doing` alias are removed (breaking contract, API and reader boundary; spec-kitty-events#382)

Ruled by the Operator on 25 December 2026: #382 comes into `13.0.0` and the `v13.0.0` tag waits for
it; `lane.transitioned` carries `definition` and open state names, and strict upcast refuses 12.x
rows with `EVENTS_12_LOG`; the sync-lane mappings, the `lane_mapping` fixtures and the transport
alias `doing` → `in_progress` are retired unless Core consumes them (it does not); and `13.0.0`
drops Events 12 support entirely ("Remove compatibility to old-style stuff so our codebase stops
being held hostage by past mistakes"). Every item below is an **intentional change**, not
preserved compatibility.

**The defect.** In the #377/#396 package a 12.x lane row upcast with `strict=True` mapped to a
`lane.transitioned.v1` row that `validate_cloudevent` accepted, while a `13` row (with `definition`
and an open state name) mapped to one it refused. The contract described only the rows `13` no
longer reads.

**What changed: the producer contract** (`producer_contract/`, `registry_version` `1.1.0` → `2.0.0`)

- **`lane.transitioned.v2` replaces `lane.transitioned.v1`.** Its `data` requires `definition`
  (`lifecycle_id`, `definition_ref`, `revision`: non-empty strings that neither start nor end with
  whitespace) and carries `from_lane` (an open state name or `null`) and `to_lane` (an open state
  name: non-empty, no whitespace). The schema patterns approximate the model's form rules
  (`diary.open_state_name`, `diary.DefinitionRef.from_dict`) and are looser than them: they accept
  some characters the models refuse (for example U+00AD in a state name, unassigned and
  private-use code points), pending #386; since #402 the `definition` pattern is exactly the
  model's rule (`diary.definition_string`). Whitespace is the set `str.isspace` accepts, spelled out
  in the pattern, so the Python and Java bindings agree on every row with a non-ASCII space (no
  `\s`, which Java reads as ASCII only). Every other member is as in `v1`. The type is new because the
  repository's versioning rule makes a `data` change that invalidates previously valid `data` a new
  `.v(N+1)` type (`docs/architecture/cloudevents-envelope.md` section 7, ADR 0001 "Further
  choices"). That rule also keeps the old type beside the new one; by the Operator's ruling above
  ("Remove v1, ship v2", recorded as ADR 0001's amendment of 2026-12-25) `13.0.0` drops it
  instead: `v1` described only rows written for Events 12, which `13.0.0` does not read (#396).
  Rows of `v1` are read with a `12.x` release. `get_entry("lane.transitioned.v1")` raises
  `RegistryError`, and `validate_cloudevent` names a `v1` row `UNREGISTERED_TYPE`. The `data`,
  composed and legacy schema files of `v1` are removed and `v2`'s added.
- **New type `wp.fact.recorded.v1`** for the operational-fact rows of #379 (`kind:
  "operational_fact"`). Lifted: `event_id` → `id`, `at` → `time`, `mission_slug` → `missionslug`,
  `mission_id` → `missionid` (both required on the row), `wp_id` → `subject`, `actor` → `actor`
  (a structured actor whole in `data.actorbinding`). `data` holds `fact_type`, `payload` and, on a
  `progression_outcome` only (and required there), `definition`; `fact_type` selects the payload's
  closed schema. The data schema is derived from the `operational_fact` models by
  `scripts/generate_fact_data_schema.py` (`--check`; a test pins it). It is strict, as the models
  are for producers: an unknown `fact_type`, member or value fails `validate_cloudevent`, although
  `diary.reduce` reads such a row tolerantly (#379).
- **Open names where a closed vocabulary was** (in place, widening): `wp.innerstate.changed.v1`'s
  `delta.subtasks` values and `harness.observed.v1`'s `lane`. The widening is compatible for
  producers (a previously valid `data` stays valid), not for readers: a reader that switches on
  `harness.observed.v1`'s `lane`, or on a subtask status, now gets arbitrary state names (#421
  removes `harness.observed.v1` in this release).
- **The transport alias is removed.** The registry's `transport.lane_aliases` member is gone from
  every entry: a `WPStatusChanged` payload's `from_lane`/`to_lane` are copied into `data` as written,
  so `doing` stays `doing` (it was rewritten to `in_progress`). The repro of the ruling (the
  conformance envelope `wp_status_changed_in_review…009` with `to_lane: "doing"`) now upcasts to
  `to_lane: "doing"`.
- `legacy_row_form_schema` keeps a data schema's `allOf` conditions on the flat legacy line (the
  fact type's `fact_type` → payload rule).

**What changed: the upcaster** (Python `spec_kitty_events.cloudevents` and the Java binding)

- **A lane row without `definition` is not mapped**, in either form: a status-diary lane row, or a
  3.0.0 `WPStatusChanged` transport payload, whose `definition` is absent or `null`. New issue code
  `EVENTS_12_LOG` (`IssueCode.EVENTS_12_LOG`, the same string as `diary.Events12LogError.code`),
  decided before any other member check of the row. `strict=True` raises `UpcastError` with it;
  the permissive default returns the row unchanged (`passthrough`) with it, as for every row it
  cannot map. **Choice recorded:** permissive use keeps the rule it has for every code (a local
  read or merge never loses a row), and nothing is mapped that the target type's schema would
  refuse for want of a member the upcaster would have to invent.
- An operational-fact row maps to `wp.fact.recorded.v1` (it was `UNRECOGNISED_ROW`).
- `diary_row` decodes `lane.transitioned.v2` and `wp.fact.recorded.v1` rows (`DIARY_TYPES` holds the
  three status-diary types).

**What changed: the package API**

- **Removed from `spec_kitty_events.status` and the top-level package:** `SyncLaneV1`,
  `SyncLaneV2`, `CANONICAL_TO_SYNC_V1`, `CANONICAL_TO_SYNC_V2`, `canonical_to_sync_v1`,
  `canonical_to_sync_v2`; the published schemas `sync_lane_v1.schema.json` and
  `sync_lane_v2.schema.json` and their pages.
- **Removed from `spec_kitty_events.conformance`:** `assert_lane_mapping` and the `lane_mapping`
  fixture category (`load_fixtures("lane_mapping")` raises `ValueError`); the fixtures
  `lane-mapping-all-canonical` and `lane-mapping-unknown-lanes`.
- **`HarnessObservationPayload.lane`** is an open state name (`Optional[str]`, the same form rule)
  instead of `Optional[Lane]`; `harness_observation_payload.schema.json` follows (#421 removes
  `harness_observation` in this release).
- **Subtask statuses are open names, recorded as written.** Removed from `spec_kitty_events.diary`:
  `SubtaskStatus`, `SubtaskValue` and `Status` (#396 already removed `TERMINAL_SUBTASK_STATUSES`
  and `is_terminal_subtask`: which subtask status ends work is the lifecycle's, not the ledger's).
  `WPInnerStateDelta.subtasks` is `Mapping[str, str]`; a value must have the form of a state name,
  and the diary no longer rewrites `not_applicable` to `skipped`: the snapshot holds what was
  written, so a consumer that reads subtasks through `diary.reduce_parsed` now sees
  `not_applicable` as written. Core keeps
  `_SUBTASK_NOT_APPLICABLE` as an input alias of its `SKIPPED` (`specify_cli/status/models.py`), so
  Core's handling of it is its own.
- **`Lane`** stayed in `spec_kitty_events.status` here with one user, the coverage target of the
  status-transition parity corpus (`conformance.parity_corpus`); no recordable payload or
  producer-contract schema names it. #380 removes the corpus and the enum with it (section "the
  12.x status-transition parity corpus removed", below).

**Fixtures**

- Producer rows: `lane.transitioned.v1.*` become `lane.transitioned.v2.*` with `definition`;
  removed `invalid/lane_alias_doing` and `invalid/lane_uninitialized` (both names are valid open
  names now); new `valid/lane.transitioned.v2.open_state_names`, `invalid/lane_definition_missing`,
  `invalid/lane_state_name_whitespace`, `legacy_invalid/lane_definition_missing`, and for the fact
  type `valid/wp.fact.recorded.v1{,.progression_outcome}`, six `invalid/wp.fact.recorded.v1.*` and
  `legacy_invalid/wp.fact.recorded.v1.unknown_member`. The total-order fixtures name
  `lane.transitioned.v2` (ordering is unchanged).
- Upcast corpus: every lane row of the `diary` group is now a valid row; the fact rows map (the
  operational-fact replay is read with its own Mission id as context); `edge/transport-doing-alias`
  becomes `edge/transport-doing-is-a-state-name`; new `edge/transport-events-12-payload`,
  `edge/lane-events-12-row`, `edge/lane-events-12-null-definition` (`EVENTS_12_LOG`),
  `edge/lane-open-state-names`, and the non-ASCII-space cases on which the bindings must agree
  (NO-BREAK SPACE and EM SPACE inside a state name and at its edges, at a `definition` string's
  edges and, valid, inside it; a harness `lane` and a subtask status): `edge/lane-state-name-*`,
  `edge/lane-definition-*`, `edge/harness-lane-nbsp`, `edge/innerstate-subtask-status-em-space`
  (#421 removes `edge/harness-lane-nbsp` with `harness.observed.v1` in this release).
- Conformance: `status-diary-referenced-skipped-subtask-output` holds `T003: not_applicable`.

**Migration**

- **Core** consumes none of the removed mappings, fixtures or the transport alias (checked at Core
  `8ac64c4e`; its `doing` alias is its own, `status_lanes.LANE_ALIASES`). Core imports
  `spec_kitty_events.status.Lane` at `src/specify_cli/status_lanes.py:17` (for `PACKAGE_LANES`),
  `src/specify_cli/cli/commands/agent/tasks_transition_core.py:274` (with `validate_transition`,
  already removed by #394) and `tests/integration/test_owned_reopen_feedback.py:19`; S1b replaces
  them with Core's own vocabulary. Core imports none of `SubtaskStatus`, `is_terminal_subtask` or
  `HarnessObservationPayload` (#421 removes it in this release); it reads `State` through
  `diary.reduce_parsed`, so a `not_applicable` subtask now reaches it as written.
- **A reader of producer rows** reads `lane.transitioned.v2`; a `v1` row is not a `13.0.0` row.
- **A consumer of the sync lanes** maps state names itself; no projection is published.
- **A strict ingress** that upcasts and then validates gets `EVENTS_12_LOG` for a 12.x row, before
  validation.

### Also in `13.0.0`: Mission-level rows name their Mission and carry `definition`; the moves record their source and event (breaking contract, API and reader boundary; spec-kitty-events#402)

Ruled by the Operator on 25 December 2026: every row carries `definition`, Mission-level rows
included; a row with no executable definition carries a declared marker; the existing Mission-level
rows are extended, not replaced; and, for their versioning, "Remove v1, ship v2", as for the lane row
(ADR 0001, amendment of 2026-12-25 for #402). `MissionCreated` requires a non-null `mission_id`:
the unresolved-Mission fallback is dropped from its persisted form. Every item below is an
**intentional change**, not preserved compatibility.

**What changed: the package API**

- **New `MissionDefinition`** (`spec_kitty_events.definition_reference`, exported at the top level
  with `MissionDefinitionReference`, `MissionDefinitionMarker` and `MISSION_DEFINITION_MARKERS`):
  exactly one of a reference `{definition_ref, revision, lifecycle_id?}` (the Mission Type as frozen
  at creation, with its fingerprint; the lifecycle is optional here) or a marker
  `{marker: "ungoverned" | "user-defined", label?}`. Both are closed. Form only: each string is
  non-empty, neither starts nor ends with whitespace (`str.isspace`) and holds no C0 or C1 control
  character, DEL, LINE SEPARATOR or PARAGRAPH SEPARATOR; an optional member is absent, not `null`.
  Everything else is stored as written (a NO-BREAK SPACE inside a `label` is valid). Events never
  interprets `definition_ref`, `revision` or `label`.
- **`diary.definition_string`, one rule for every definition string** (the string rule
  `DefinitionRef.from_dict` applied, now shared). It is exactly `DEFINITION_STRING_PATTERN`, so the
  model, the schemas and the Java binding agree. This **widens the lane `definition`** of #382
  (unreleased within `13.0.0`): `str.isprintable` refused, for example, an inner NO-BREAK SPACE,
  U+200B or a BOM that the schemas accepted; the models now accept them too.
- **The six `mission_next` payloads and `MissionCreatedPayload`** require `definition` and a
  non-null `mission_id` (it was optional and nullable). `NextStepIssuedPayload` and
  `MissionRunCompletedPayload` also require `from_step` (the step left; the key is required) and
  `event` (never `null`; Core writes `next` when no declared event applies).
  `NextStepIssuedPayload.step_id` is the step moved to; `MissionRunCompletedPayload` has no to-step.
  Only `NextStepIssuedPayload.from_step` may be `null` (`str | None`), and only on the Mission's
  first move; which move is the first the package does not check (it holds no position), the
  write service's continuity check does. `MissionRunCompletedPayload.from_step` is never `null`
  (`str`): the final move always leaves a step (Operator ruling of 2026-12-26, "from_step required
  on end"), so a Mission cannot end from no step and "ended from X counts as X" always names a step. Every step name (`step_id` on
  `NextStepIssued`, `NextStepAutoCompleted` and `DecisionInputRequested`, and `from_step`) and
  `event` have the form of an open state name (`diary.open_state_name`: no whitespace, no control
  character), so a stray space cannot pass as another step. `mission_id` is a ULID (either case,
  `MISSION_ID_PATTERN`), the rule the upcaster applies when it lifts it. Their published payload
  schemas follow.
- **`reduce_mission_next_events`** is unchanged, and validates each row with these models: a row
  written for Events 12 (no `definition` or `mission_id`) is now an `Invalid … payload` anomaly and
  is not applied. Events 12 journals are read with a `12.x` release.

**What changed: the producer contract** (`producer_contract/`; `registry_version` stays `2.0.0`,
unpublished before this release)

- **`.v2` replaces `.v1`** for `mission.created`, `run.started`, `run.step.issued`,
  `run.step.autocompleted`, `run.decision.requested`, `run.decision.answered` and `run.completed`:
  `data` requires `definition` and a non-null `mission_id`, and `run.step.issued.v2` and
  `run.completed.v2` also `from_step` (present: a string or `null` on `run.step.issued.v2`, a
  string on `run.completed.v2`) and `event` (string). Every step
  name and `event` carry the open-name pattern, and `mission_id` the ULID pattern, so the schema,
  the models and both upcasters refuse the same values. Every other member is as in `v1`.
- **The row names its Mission, and only that Mission.** The seven entries lift `mission_id` to
  `missionid` and keep it in `data` (`lifted[].keep_in_data`, in `lifted` and in
  `transport.lifted`), and require `missionid` (`required_attributes`). So a project-`source` form
  (the project-scoped fallback) is refused for them, and the row's `mission_id` must agree with
  every other mission id the row or its context gives. The `.v1` types, their `data`, composed and legacy schemas and pages are
  removed (`get_entry("run.step.issued.v1")` raises `RegistryError`). Their data schemas are now
  derived from the payload models by `scripts/generate_mission_row_data_schemas.py` (`--check`; a
  test pins them).
- **A keyed row keeps its key.** The Events write service stores a write's `Idempotency-Key` as
  `idempotency_key` in every row it appends, a top-level member beside `event_id` (#418). The seven
  persisted forms (journal and lifecycle envelope) take it as an optional envelope member, never in
  the payload (registry `legacy.data_members`), with the form of `diary.IDEMPOTENCY_KEY_PATTERN`;
  the seven data schemas take it as an optional `data` member, as `lane.transitioned.v2` does, and
  both upcasters carry it into `data` (`UNEXPECTED_MEMBER` when the payload holds one too,
  `INVALID_MEMBER` when it is no text). The payload models do not carry it.
- Events checks form only. No step graph, terminal set or transition legality is stated: a back-edge
  move (`report` → `assess`) is a valid row.

**What changed: the upcaster** (Python `spec_kitty_events.cloudevents` and the Java binding)

- **A Mission-level row without `definition` is not mapped** (`EVENTS_12_LOG`), in the lifecycle and
  run-journal legacy forms and in the 3.0.0 transport envelope, as a lane row is not. Which types
  need it is read from each type's data schema (`definition` required), in both bindings.
- **Payload `mission_id` is a mission id source**, kept in `data`: it must be a ULID
  (`INVALID_ID`), a disagreement with the context or a mission `aggregate_id` is
  `MISSION_ID_CONFLICT`, and a row with no context resolves its Mission from itself (it was
  `MISSION_ID_MISSING` for a run-journal row). A mission aggregate must then be accounted for by
  that Mission: the conformance case `aggregate_prefix_feature.MissionCreated.006`
  (aggregate `feature/123`; numbered `.019`/`.023` before #421 removed the strict fixtures) is
  now `AGGREGATE_UNMAPPABLE` instead of a project-scoped row.

**Fixtures**

- Producer rows: `*.v1.*` of the seven types become `*.v2.*` with the new members; removed
  `valid/mission.created.v1.unresolved_mission`; new `valid/run.step.issued.v2.back_edge_marker_with_label`,
  `valid/run.started.v2.ungoverned_marker`, `valid/mission.created.v2.reference_with_lifecycle`,
  `invalid/run.step.issued.v2.{definition_missing,definition_marker_and_reference,mission_id_null,event_null}`,
  `invalid/run.started.v2.definition_marker_unknown`, `invalid/mission.created.v2.mission_id_null`,
  `invalid/run.completed.v2.from_step_missing`, `invalid/run.completed.v2.from_step_null`,
  `legacy_invalid/run.completed.v2.from_step_null`, `invalid/run.step.issued.v2.from_step_whitespace`,
  `valid/{run.step.issued,mission.created}.v2.with_idempotency_key`,
  `invalid/run.step.issued.v2.idempotency_key_malformed`,
  `legacy_invalid/run.step.issued.v2.{idempotency_key_malformed,idempotency_key_in_payload}`,
  `invalid/mission.created.v2.project_source`, `invalid/run.started.v2.mission_id_not_ulid` and `legacy_invalid/run.step.issued.v2.definition_missing`.
- Upcast corpus: the `cli` and `transport` cases follow the renamed fixtures; new
  `edge/journal-events-12-row` and `edge/lifecycle-events-12-row` (`EVENTS_12_LOG`, rows as Core
  wrote them for Events 12), `edge/journal-mission-from-the-row`, and the `MISSION_ID_CONFLICT`
  cases `edge/journal-mission-id-conflicts-with-context`,
  `edge/lifecycle-mission-id-conflicts-with-aggregate` and
  `edge/transport-mission-id-conflicts-with-aggregate`; and the stored-key cases
  `edge/journal-key-in-envelope-and-payload` (`UNEXPECTED_MEMBER`) and `edge/journal-key-not-text`
  (`INVALID_MEMBER`).
- Conformance: every `MissionCreated` and `mission_next` fixture (payload, envelope and replay)
  carries `definition` and a `mission_id`, and the moves `from_step` and `event`; the
  `MissionCreated` envelopes name the 26-character ULID `01J0000000000000000000MSN1` (they had a
  25-character id), the `MissionCreated` payload fixtures and replay `01KTESTM1SS10N1D0000000000`
  (they had `01KTESTMISSIONID0000000000`, with I and O, which are not Crockford base32), and the
  `mission_next` replay carries the `mission_slug` its aggregate names.

**Migration**

- **Core** writes `definition` (its frozen Mission Type reference, or a marker) and its `mission_id`
  on `MissionCreated` and every `mission_next` row, and `from_step`/`event` on `NextStepIssued` and
  `MissionRunCompleted`. Its current `null` `mission_id` on the progression rows is not accepted.
- **A reader of producer rows** reads the `.v2` types; a `.v1` row is not a `13.0.0` row.
- **Missions in flight at the upgrade** (Operator ruling of 26 December 2026: "both, the default
  being: 'finish your open work before upgrading'. The 'log them again' path being documented, as
  consumer guidance, but not automated"). This applies to every Mission-level row type of this
  release (the 29 of this and the next three entries).
  - **The default: finish open Missions before upgrading.** A Mission whose history was written
    for Events 12 stays readable with a `12.x` release; `13.0.0` refuses its rows (`EVENTS_12_LOG`).
  - **The alternative, as guidance only: log the Mission again.** A consumer that must carry a
    pre-13 Mission across the upgrade writes it anew through the Mission route
    (`POST /missions/{missionId}/mission-rows`): its first move is a `NextStepIssued` with
    `from_step: null` and `step_id` the step the Mission is at, carrying the frozen definition
    reference if the Mission has one, otherwise a `user-defined` marker whose `label` says the
    Mission was re-logged. The pre-13 rows are not copied: the new ledger starts at that move.
  - **Nothing automates either.** Events ships no migration of pre-13 Mission rows, and the
    services do not convert or re-log them.
  - **The three stories together.** A Mission a consumer carries across the upgrade has its work
    packages seeded in its status ledger and its Mission-level rows logged again in its own ledger,
    both by the consumer as guidance only (#418's "Core seeds them" is superseded: Core does not
    seed, Operator ruling of 26 December 2026), and a Mission that is not carried across is closed
    and kept by Core
    ([open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)). The limit:
    logging the Mission-level rows again does not help while the Mission's `status.events.jsonl`
    in the storage still holds Events 12 rows, because its history then answers `EVENTS_12_LOG`
    whatever its own ledger holds.

### Also in `13.0.0`: the ten lifecycle-envelope rows of a Mission's history name their Mission and carry `definition` (breaking contract, API and reader boundary; spec-kitty-events#402, #427)

Ruled by the Operator on 26 December 2026 (scope widening, #427): the Mission route also takes the
rows Core writes to a Mission's history, and every one of them becomes a `.v2` type with a required
`definition` and a ULID `mission_id`, as the seven above did. This entry covers the ten in the
lifecycle envelope; the four `DecisionPoint*` types follow in the next entry. Every item below is an
**intentional change**, not preserved compatibility.

**What changed: the package API**

- **`SpecifyStartedPayload`, `SpecifyCompletedPayload`, `PlanStartedPayload`, `PlanCompletedPayload`,
  `TasksStartedPayload`, `TasksCompletedPayload`, `WPCreatedPayload`, `ReviewerSelfApprovalPayload`,
  `MissionReopenedPayload` and `FollowUpRecordedPayload`** require `definition` (`MissionDefinition`:
  a reference or a declared marker) and `mission_id`, a ULID (`MISSION_ID_PATTERN`). The first eight
  had no `mission_id`; on `MissionReopenedPayload` and `FollowUpRecordedPayload` it was any non-empty
  text and is now a ULID. Form only: none of them moves the Mission position, and no phase order or
  lifecycle legality is stated. `WPCreatedPayload` and `ReviewerSelfApprovalPayload` keep their
  `wp_id` subject. Their published payload schemas follow.

**What changed: the producer contract** (`registry_version` stays `2.0.0`)

- **`.v2` replaces `.v1`** for `mission.specify.started`, `mission.specify.completed`,
  `mission.plan.started`, `mission.plan.completed`, `mission.tasks.started`,
  `mission.tasks.completed`, `wp.created`, `wp.reviewer.selfapproved`, `mission.reopened` and
  `mission.followup.recorded`: `data` requires `definition` and a ULID `mission_id`. Their data
  schemas are derived from the payload models by `scripts/generate_mission_row_data_schemas.py`,
  which keeps what the `.v1` schemas stated beyond the models: the `Started` rows' local-only
  `artifact_path`, and the RFC 3339 pattern on every date-time member (`at`, `created_at`, and
  `wp.reviewer.selfapproved`'s `timestamp`). Every other member is as in `v1`. The `.v1` types, their
  schemas and pages are removed.
- **The row names its Mission.** Each entry lifts `mission_id` to `missionid`, keeps it in `data`
  (`keep_in_data`, also in `transport.lifted`) and requires `missionid`: no project-scoped fallback,
  and a disagreeing context or mission aggregate is `MISSION_ID_CONFLICT`. `wp.created.v2` and
  `wp.reviewer.selfapproved.v2` keep their subject rule (the `aggregate_id`, the work package, is the
  `subject`), beside the Mission's id. A keyed row keeps its key (`legacy.data_members`
  `idempotency_key`), as on the seven.

**What changed: the upcaster** (Python and Java; no code change, both are registry-driven)

- A row of these types without `definition` is not mapped (`EVENTS_12_LOG`); its payload
  `mission_id` is a mission id source, as on the seven.

**Known gap: `mission.followup.recorded.v2`'s conditional members.** The model requires
`commit_sha` when `follow_up_type` is `commit` and `pr_number` when it is `pr` (a
`model_validator`); the data schema derived from it states neither condition, so a stored row
`{"follow_up_type": "commit"}` without `commit_sha` validates against the schema and is accepted by
the write service, though `validate_event` refuses it. JSON Schema can state it (`if`/`then`), but
the write service's persisted-row reader (`MissionRowForm`) does not read `if`/`then` and fails
closed at load on a schema that uses it, so stating it would take the Mission route down. Until that
reader takes conditionals, the condition is the model's only. Closing it is
[#432](https://github.com/open-kitty/spec-kitty-events/issues/432), in its own pull request, which **must
land before the `13.0.0` release**. (#432 also names the RACI snapshot's provenance rules; since the
"Keep optional" ruling the snapshot is an open object, so only this condition remains.)

**Fixtures**

- Producer rows: `*.v1.*` of the ten types become `*.v2.*` with the new members (a Mission-subject
  row's `aggregate_id` is its `mission_id`); new `invalid/<type>.v2.{definition_missing,mission_id_null,mission_id_not_ulid}`
  for each, `invalid/{mission.specify.started,wp.created}.v2.project_source`,
  `valid/mission.reopened.v2.user_defined_marker` and `valid/wp.created.v2.with_idempotency_key`;
  the generic `invalid/data_wrong_type` is a `wp.created.v2` row.
- Upcast corpus: the `cli` and `transport` cases follow the renamed fixtures; new
  `edge/wp-lifecycle-events-12-row` (`EVENTS_12_LOG`), `edge/wp-lifecycle-mission-id-conflicts-with-context`
  (`MISSION_ID_CONFLICT`) and `edge/wp-lifecycle-mission-from-the-row`.
- Conformance: every payload, ledger-append and lifecycle fixture of these types carries
  `definition` and a `mission_id`; `01KTESTMISSIONID0000000000` becomes `01KTESTM1SS10N1D0000000000`.

**Migration**

- **Core** writes `definition` and the Mission's `mission_id` on each of the ten rows, and, on the
  Mission route, the Mission's `mission_id` as the `aggregate_id` of every row but `WPCreated` and
  `ReviewerSelfApproval`, whose `aggregate_id` stays the work package (today Core writes the
  Mission's slug as the `aggregate_id` of the artifact-phase rows).
- **A reader of producer rows** reads the `.v2` types; a `.v1` row of these types is not a `13.0.0`
  row and is read with a `12.x` release.

### Also in `13.0.0`: the four decision-envelope rows of a Mission's history name their Mission and carry `definition`; a deferral and a cancellation are their own rows (breaking contract, API and reader boundary; spec-kitty-events#402, #427, #428)

Ruled by the Operator on 26 December 2026: the decision rows Core writes become `.v2` with a
required `definition` and a ULID `mission_id`, as the seventeen above did (scope widening, #427;
"one `v2`, `v1` removed" for `decision.resolved`); `DecisionPointDeferred` and
`DecisionPointCanceled` are new `.v2` types ("Define new v2 types"), in the shape Core S1b gives
them. The Operator ruled "One form: own rows" and confirmed it first-hand to this repository on
26 December 2026 ("Confirm resolved-only"): a deferral and a cancellation are their own rows, and
`decision.resolved.v2` means resolved only. **One representation per fact.**
`decision.resolved.v2` changes in place, with no `v3`, because the `v2` of #421 (above it in this
release) has never been released: a type is versioned against the last release, and `12.x` had
only `decision.resolved.v1`. The two new types start at `.v2` so that every Mission-level type of
`13.0.0` has one version, `.v2`, the version at which a Mission-level row names its Mission and
carries `definition`; there is no `.v1` of them to read. With these four the Mission route takes
21 Mission-level types; with the eight of the next entry, **29**. Every item below is an
**intentional change**, not preserved compatibility.

**What changed: the package API**

- **`DecisionPointOpenedInterviewPayload` and `DecisionPointResolvedInterviewPayload`** require
  `definition` (`MissionDefinition`) and a ULID `mission_id` (`MISSION_ID_PATTERN`; it was any
  non-empty text). So `validate_event` refuses an interview `DecisionPointOpened` or
  `DecisionPointResolved` payload without them.
- **`DecisionPointResolvedInterviewPayload.terminal_outcome` takes only `resolved`.** The member
  stays, with one value; `deferred` and `canceled` are refused by form, and so is a stored row
  carrying them. The cross-field rules that served those two outcomes are gone; `final_answer` is
  required and non-empty, now as a plain required member (`str`, `min_length=1`), so the data
  schema derived from the model requires it too (it was optional there, a gap a stored row without
  an answer passed).
- **`state_entered_at` and `recorded_at`** of the four interview rows (opened, resolved, deferred,
  canceled) refuse in the model what their data schema refuses: text that is no RFC 3339
  date-time with an offset, a datetime without an offset, or a number. Pydantic alone took a bare
  date, a naive time or epoch seconds.
- **New `DecisionPointDeferredPayload` and `DecisionPointCanceledPayload`** (exported, with
  `DECISION_POINT_DEFERRED` and `DECISION_POINT_CANCELED`; `DECISION_POINT_EVENT_TYPES` has six
  members): one shared payload, closed, of `decision_point_id` (the opened decision, the only
  reference member), `origin_surface`, `mission_id` (ULID), `run_id`, `mission_slug`,
  `mission_type`, `definition`, `rationale` (non-empty), `state_entered_at`, `recorded_at`, and
  `deferred_by` or `canceled_by`. No `deferred_until`, `summary`, `actual_participants`,
  `closure_message`, `terminal_outcome` or `final_answer`. `validate_event` validates both event
  types; their payload schemas are published (`decision_point_deferred_payload`,
  `decision_point_canceled_payload`).
- The ADR-origin variants, `DecisionPointDiscussing` and `DecisionPointOverridden` are not rows
  Core writes to a Mission's history and are unchanged.
- **No decision logic.** Form only: no open-before-resolve ordering, no "resolve once" rule and no
  finality. Core enforces "deferred may be followed by resolved; canceled is final"; Events records
  any sequence.

**What changed: the producer contract** (`registry_version` stays `2.0.0`; 37 registered types)

- **`decision.opened.v2` replaces `decision.opened.v1`**; **`decision.resolved.v2` gains the same
  members** (no `v3`; the narrowing #421 made stays) and its `terminal_outcome` is `const`
  `resolved`; **`decision.deferred.v2` and `decision.canceled.v2` are new** (discriminators
  `DecisionPointDeferred` and `DecisionPointCanceled`, moved out of the registry's `deferred`
  list). Each `data` requires `definition` and a ULID `mission_id`. The four data schemas are
  derived from the payload models by `scripts/generate_mission_row_data_schemas.py`. The `.v1`
  type, its data, composed and legacy schemas and its page are removed.
- **The row names its Mission.** All four lift `mission_id` to `missionid`, keep it in `data` and
  require `missionid`: no project-scoped fallback, and a disagreeing context is
  `MISSION_ID_CONFLICT`. The decision envelope has no aggregate, so the row's own `mission_id` now
  gives the Mission where only the context did. They have no transport form. A keyed row keeps
  its key (`legacy.data_members` `idempotency_key`), as on the seventeen.

**What changed: the upcaster** (Python and Java; no code change, both are registry-driven)

- **The Events 12 refusal for stored decision rows.** A `DecisionPointOpened` or
  `DecisionPointResolved` row without `definition`, which is every decision row Core wrote before
  13.0.0, is not mapped (`EVENTS_12_LOG`). Until this change such a `DecisionPointResolved` row was
  mapped to `decision.resolved.v2`. Core handles it on its side as `MISSION_CLOSED_EVENTS_12`
  (close-and-keep, [open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)).
- A `DecisionPointDeferred` or `DecisionPointCanceled` row is mapped (it passed through unmapped
  before); a stored `DecisionPointResolved` with `terminal_outcome` `deferred` or `canceled` and a
  `definition` is mapped but its `data` is invalid.

**Fixtures**

- Producer rows: `decision.opened.v1.*` become `decision.opened.v2.*`, and every `decision.*` row
  carries `definition`; new valid `decision.{deferred,canceled}.v2` (Core S1b's example rows, with
  `definition` and `mission_id`), `valid/decision.deferred.v2.user_defined_marker` and
  `valid/decision.resolved.v2.ungoverned_marker`; new invalid, per decision type,
  `definition_missing`, `mission_id_null` and `mission_id_not_ulid`, and for the two new types
  `data_missing_required`, `data_unknown_member` and `rationale_empty`, with
  `decision.deferred.v2.deferred_until` and `decision.canceled.v2.terminal_outcome`;
  `invalid/decision.resolved.v2.{project_source,terminal_outcome_deferred,terminal_outcome_canceled}`;
  `legacy_invalid/decision.{resolved,deferred,canceled}.v2.definition_missing`,
  `legacy_invalid/decision.resolved.v2.terminal_outcome_canceled` and the new types'
  `unknown_member`.
- Upcast corpus: the `cli` cases follow; new `edge/decision-events-12-row` and
  `edge/decision-opened-events-12-row` (`EVENTS_12_LOG`),
  `edge/decision-mission-id-conflicts-with-context` and
  `edge/decision-deferred-mission-id-conflicts-with-context` (`MISSION_ID_CONFLICT`),
  `edge/decision-mission-from-the-row` and `edge/decision-resolved-canceled-row` (mapped, invalid).
- Conformance: every interview `DecisionPointOpened` and `DecisionPointResolved` fixture (payload,
  ledger append and replay) carries `definition`, and their non-ULID mission ids (`m-1`,
  `m-interview-004` and the like) become ULIDs (`01J0000000000000000000DM01` and the like); the
  ledger-append `expected_line`s follow. Every interview `DecisionPointResolved` with a `deferred`
  or `canceled` outcome in the replays becomes a `DecisionPointDeferred` or `DecisionPointCanceled`
  row of the same decision; `valid/v1_resolved_interview_{deferred,canceled}.json` become
  `invalid/v2_resolved_interview_{deferred,canceled}.json`, beside new
  `valid/v2_{deferred,canceled}_interview.json`. The other three `v1_resolved_interview_*` fixtures
  are renamed to `v2_resolved_interview_*`, and their ids from `decisionpoint-v1-resolved-interview-*`
  to `decisionpoint-v2-resolved-interview-*` (a consumer that names a fixture by id follows).

**Migration**

- **Core** writes `definition` and the Mission's ULID `mission_id` on each decision row, writes a
  deferral or cancellation as its own row, and writes them through the Mission route, which mints
  `event_id`; it stops minting decision `event_id`s.
- **A reader of producer rows** reads the four `.v2` decision types; a stored decision row without
  `definition`, or a resolved row with another outcome, is read with a `12.x` release.

### Also in `13.0.0`: eight further Mission-scope rows name their Mission and carry `definition` (breaking contract, API and reader boundary; spec-kitty-events#402, #428)

Ruled by the Operator on 26 December 2026 ("Bring into #428"): the eight Mission-scope types still at
`.v1`, `run.significance.evaluated`, `run.decision.timeoutexpired`, `run.decision.denied`,
`mission.started`, `mission.closed`, `mission.completed`, `mission.cancelled` and
`mission.phase.entered`, become `.v2` with a required `definition` and a ULID `mission_id`, as the
21 above did; `.v1` is removed. The Mission route takes all 29. **None of the eight moves the
Mission's position**: only `NextStepIssued` and `MissionRunCompleted` do (the earlier ruling), and
`PhaseEntered`'s `phase_name`/`previous_phase` record a phase, which is not a step. Every item below
is an **intentional change**, not preserved compatibility.

**What changed: the package API**

- **`SignificanceEvaluatedPayload`, `DecisionTimeoutExpiredPayload`, `MissionStartedPayload`,
  `MissionClosedPayload`, `MissionCompletedPayload`, `MissionCancelledPayload` and
  `PhaseEnteredPayload`** require `definition` (`MissionDefinition`) and a ULID `mission_id`
  (`MISSION_ID_PATTERN`). The two decision-significance payloads had no `mission_id`; on
  `MissionClosedPayload` it was optional, on the other four any non-empty text. Their published
  payload schemas follow, and `validate_event` refuses a payload without them.
- **R2 and D6 are withdrawn** (Operator ruling of 26 December 2026, "Keep optional"), so that the
  payloads, the data schemas derived from them and the composed schemas agree with the `.v1` row's
  openness: `RaciRoleBinding.actor_id` is optional and may be null (it was required and non-empty),
  in `actor`, `escalation_targets` and a `ResolvedRaciSnapshot`'s roles, and
  `DecisionTimeoutExpiredPayload.raci_snapshot` is any object (it was a `ResolvedRaciSnapshot`,
  whose provenance rules no longer apply to the payload; the type stays exported). A producer may
  still write `HUMAN_IN_CHARGE_ACTOR_ID` or `UNKNOWN_ACTOR_ID`. Requiring `actor_id` again waits on
  Core setting it (#131, open). The eight conformance fixtures that pinned R2 and the snapshot's
  provenance move from `invalid` to `valid` (`decision_significance/valid/`).
- **New `DecisionAuthorityDeniedPayload`** (exported, with `DECISION_AUTHORITY_DENIED`;
  `validate_event` takes `DecisionAuthorityDenied`; payload schema
  `decision_authority_denied_payload`): the model of `run.decision.denied`, whose members are those
  of its `.v1` data schema (`rationale_linkage` required and nullable; `raci_source` and
  `override_reason` optional), plus `mission_id` and `definition`. It was the one Mission-level row
  with no model; the data schema is derived from it like the others'.
  `DECISION_SIGNIFICANCE_EVENT_TYPES` is unchanged.
- `DecisionTimeoutExpiredPayload.timeout_configured_seconds` is stated as `ge=1` instead of `gt=0`:
  the same integers, as the `minimum` the write service's persisted-row reader checks.

**What changed: the producer contract** (`registry_version` stays `2.0.0`; 37 registered types)

- **`.v2` replaces `.v1`** for the eight. Each lifts `mission_id` to `missionid`, keeps it in `data`
  (`keep_in_data`, also in `transport.lifted` where the type has a transport form), requires
  `missionid` and takes a stored `idempotency_key` (`legacy.data_members`). Their data schemas are
  derived from the payload models by `scripts/generate_mission_row_data_schemas.py`; the `.v1`
  types, their data, composed and legacy schemas and their pages are removed.
- **A persisted form for the five lifecycle rows.** `mission.started`, `mission.closed`,
  `mission.completed`, `mission.cancelled` and `mission.phase.entered` were read from the 3.0.0
  transport envelope only (`legacy: null`). As Mission-level rows they are written to a Mission's
  ledger, so each `.v2` has the lifecycle envelope as its persisted form (`legacy.shape`
  `lifecycle_envelope`, discriminators `MissionStarted`, `MissionClosed`, `MissionCompleted`,
  `MissionCancelled`, `PhaseEntered`), the envelope of `MissionCreated` and the other lifecycle rows
  of `spec_kitty_events.lifecycle`; their transport form maps as before. So 36 types have a
  persisted form (31 before), and only `wp.review.rolledback.v1` is transport-only.
- **As open as `.v1` on the RACI members** (Operator ruling of 26 December 2026, "Keep optional").
  On `run.significance.evaluated.v2` and `run.decision.timeoutexpired.v2`, `actor_id` of every
  RACI binding stays optional and nullable, and `raci_snapshot` stays any object, as in the `.v1`
  row (mirroring Core). On `mission.closed.v2`, `mission_id` is required (it was optional).

**What changed: the upcaster** (Python and Java; no code change, both are registry-driven)

- A row of these types without `definition` is not mapped (`EVENTS_12_LOG`), in the journal, the
  lifecycle and the transport form; its `mission_id` gives its Mission and must agree with the
  context and a mission aggregate (`MISSION_ID_CONFLICT`). A `ReviewRollback` replaces
  `MissionStarted` as the corpus's example of a Mission-scope transport row that lifts nothing.

**Fixtures**

- Producer rows: the eight `*.v1.*` become `*.v2.*` with the new members, the five lifecycle rows
  with a `legacy_row` in the lifecycle envelope in place of their `transport_row`; new, per type,
  `invalid/<type>.v2.{definition_missing,mission_id_null,mission_id_not_ulid}` and
  `legacy_invalid/<type>.v2.definition_missing`, and `legacy_invalid/<type>.v2.unknown_member` for
  the five.
- Upcast corpus: the `cli` and `transport` cases follow; new `edge/significance-events-12-row` and
  `edge/mission-started-events-12-row` (`EVENTS_12_LOG`) and
  `edge/phase-entered-mission-id-conflicts-with-aggregate` (`MISSION_ID_CONFLICT`);
  `edge/transport-other-prefix` is a `ReviewRollback` row and
  `edge/transport-wp-aggregate-mission-type` carries `definition`.
- Conformance: every payload, envelope, lifecycle and replay fixture of these types carries
  `definition` and a ULID `mission_id`; the two `MissionClosed` class-taxonomy envelopes name the
  Mission `01J0000000000000000000MSN1` in their aggregate and payload (their aggregate had a
  25-character id).

**Migration**

- **Core** writes `definition` and the Mission's ULID `mission_id` on each of the eight rows, writes
  them through the Mission route, and writes the five lifecycle rows in the lifecycle envelope with
  the Mission's `mission_id` as `aggregate_id`. A RACI binding with no actor id is written with a
  sentinel, not `null`.
- **A reader of producer rows** reads the `.v2` types; a `.v1` row of these types is read with a
  `12.x` release. Missions in flight: as in "Mission-level rows name their Mission", above.

### Also in `13.0.0`: review rejections need no force; the status fold judges continuity, not lifecycle (spec-kitty#8177, spec-kitty-events#331)

> **Superseded for every Events 12 log by #396 (above).** This section records #331's decisions as
> they were taken within the `13.0.0` line. What it says about how `diary.reduce`,
> `reduce_status_events` or the conformance gate treat a row or payload without `definition` (the
> fold changes, the seed rules, the `force` exemption, the warning, the fixtures named below) is
> not what `13.0.0` does: such a log is refused with `EVENTS_12_LOG`. What carries into the release
> is the principle: no kind of move ranks above another, and continuity is a record rule.


`13.0.0` (spec-kitty#8177, spec-kitty-events#331) is a SemVer major under
`contracts/versioning-and-compatibility.md`: an event `12.0.0` rejected is now accepted, and the
status diary fold reduces some recorded logs differently. The envelope `schema_version` is
unchanged (`3.0.0`), as are the edge table and the `Lane` values. #331 changes no payload field;
spec-kitty-events#377, also in this release, adds the optional `definition` and open state names
under it, and spec-kitty-events#379 adds typed operational facts to the status diary (see their own
sections below).

**Interim arrangement.** Events records outcomes and keeps the record consistent; it does not
decide which Mission transitions are legitimate. The architectural disposition "Operation Event
Horizon" (the Captain, 2026-12-17) points to that allocation, which open-kitty/wayfinder ADR-0008
(proposed; not this repository's ADR-0008) carries: Charter supplies the lifecycle definitions,
Core executes transitions and adjudicates their legality and authority, Events records, and
projections interpret without re-adjudicating. Until ADR-0008 is accepted, wayfinder ADR-0006
(active) stands. `13.0.0` is a bounded interim correction in that direction (operator direction of
2026-12-18; earlier direction relayed by K4::Navigator, 2026-12-17). It reduces Events'
transition-legality role: it removes the fold's ranking of a rejection above an approval and adds
no rule about which moves may happen. The rules it leaves or adds in the fold are stated below:
the force exemption, the seed rules, the lane-named `approved -> X` ordering, and a
verdict-consistency rule that compares lanes only for equality. The transition validation that
was still held here is removed in this release (#394, its own section below).

**What changed**

Breaking, accept boundary widened (`validate_transition`, and through it
`conformance.validate_event("WPStatusChanged", ...)` and `reduce_status_events`; #394, in this
release, then removes `validate_transition` and every lane rule, see
[its section](#also-in-1300-validate_transition-and-the-12x-lane-rules-removed-breaking-api-and-accept-boundary-spec-kitty-events394)):

- `in_progress -> planned` (with a `reason`), `in_review -> planned` and `approved -> planned`
  (each with a `review_ref`) are valid **without** `force`. They are edges of core's lane
  machine; an ordinary review rejection no longer carries the break-glass override.
- `for_review -> planned` is not a core edge and still needs `force=True` with a `reason`.
- Forced events of all four moves stay valid, so recorded logs validate as before.

Breaking, fold boundary (`spec_kitty_events.diary.reduce` / `reduce_parsed`, the reducer core
uses, and both Java ports of it):

- **No kind of move is exempt from `from_lane` continuity.** A transition applies when its
  `from_lane` continues the lane in force; one that does not is dropped as inconsistent with the
  record, whatever its `at`. Of two transitions leaving the same lane, the one folded first in
  `(at, event_id)` order applies. Up to `12.0.0` the fold ranked a review rejection
  (`in_review -> planned | claimed | in_progress`, or a `for_review` exit with a `review_ref`) above
  a forward move: it was exempt from continuity and won equal-`at` races (#69). That ranking is
  lifecycle semantics and is gone. Consequences:
  - a stale rejection arriving after the WP reached `done` or `canceled` no longer reopens it;
  - a rejection racing an approval from the same `in_review` no longer wins by kind: the one folded
    first holds, and the other is dropped;
  - a `for_review` exit with a `review_ref` that does not continue the lane is dropped, as it would
    be without one.
- **A reconstruction seed has no lifecycle authority.** A `migration:` seed restating a rejection no
  longer holds the lane against the real approval that left the same `in_review` (spec-kitty#4941,
  spec-kitty-events#81, `10.4.3`; reversed by operator decision, 2026-12-18). The recorded event
  outranks the best-effort restatement in any order, as it already did for every other seed (#5967, #6061). The seed row stays in the log and
  still fills, per slot, the payload no real event wrote. A losing seed never writes its verdict
  over that of a seed holding the lane by a different move, so the lane and the verdict in force
  come from one recorded exit.
- **A dropped real event is logged.** The `spec_kitty_events.diary` logger emits a `WARNING` naming
  the `event_id`, the WP, the move and the lane in force. `State`'s shape is unchanged. A dropped
  seed is not logged, as losing to the recorded lifecycle is its expected outcome.
- Unchanged: a forced row is never dropped, and a real event may break continuity against a lane
  a seed set (a seed never may). Both exceptions wait on the semantics of exceptional records.

**Outcome to note: a recorded rejection can be dropped after an approval.** This is stated
whatever the operator rules on it; the ruling is pending.
- When a rejection and an approval left the same `in_review` and the approval is folded first, an
  **unforced** rejection no longer continues the lane. It is dropped, and the WP stays `approved`.
  Rework built on it (`planned -> claimed`, ...) drops in turn.
- Core's accept gate reads the folded lane, so it passes.
- A **forced** rejection still applies.
- Recovery needs no `force`. Once every clone reads with `13.0.0`, an unforced
  `approved -> planned` carrying a `review_ref` (valid since this release) continues the
  `approved` lane and re-applies the rejection. This is verified on the fold and the validator;
  core's write path for it is not verified.
- `12.0.0` gave `planned` in both cases.
- Once core writes rejections unforced on `13.0.0`, no rejection carries that exemption.
- Such a log needs two clones forking from one `in_review`. Within one clone core derives
  `from_lane` under its status lock. Core's merge driver turns the fork into a conflict whose text
  says to keep the rejection and redo the other line. The safeguard therefore sits with core's
  write and merge path, which is where wayfinder ADR-0008 (proposed) places it, and no longer in
  the fold. At core `56cfbeab` that safeguard has limits:
  - only the merge-driver path checks for forks (`consolidation/drivers.py`,
    `detect_concurrent_fork`). The stale-lane auto-rebase (`lanes/auto_rebase.py:386`) and the
    bookkeeping projection (`consolidation/bookkeeping_projection.py`) union the logs through
    `merge_event_log_texts` without that check;
  - the driver is defined in each clone's git config, so a clone without it falls back to git's
    own merge;
  - a refusal raises before the driver writes, so the conflicted file holds our side only. A plain
    `git add` and commit then drops the other clone's rejection.

  These are conditions on core's move to `13.0.0`, for core to meet: the fork check on every
  path that unions status logs, and a refusal that leaves both sides visible.
- Core's history holds no such case.

The first draft of this release instead added two lifecycle rules: "only `force` leaves `done` or
`canceled`", and a force condition on the `for_review -> planned` rollback. They were withdrawn
before release, in favour of removing the ranking they compensated for.

Fixtures:
- `wp-status-changed-unforced-{in-review,in-progress,approved}-to-planned-invalid` are replaced by
  `...-valid` ids (same payloads, moved to `edge_cases/valid/`, `min_version` `13.0.0`).
- New replay golden `status-diary-replay-terminal-lane-holds` (and its `-output`): stale rejections
  after `done` and `canceled` are dropped. The upcast corpus now also covers it.
- `status-diary-replay-seed-lane-authority-output` changes for WP04, WP06 and WP07, a rejection seed
  beside a real approval: `in_progress`/`changes_requested` becomes `approved`/`approved`
  (`min_version` `13.0.0`).
- `reduce_status_events` no longer records a `TransitionAnomaly` for the three unforced edges; its
  strict `from_lane` check is unchanged.

**Replay evidence.** The 874 `status.events.jsonl` logs in spec-kitty (core `87a8ee0a`, 4268 work
packages; four fixture logs that `12.0.0` already refuses excluded) reduce to the same state for
every work package under `12.0.0` and `13.0.0`. The new warning fires 20 times across 6 of those
logs, for rows `12.0.0` already dropped silently. The independent review of #331 reproduced the
equivalence on core `09c76ee6` for the first draft, and showed that un-forcing all 663 forced
`{in_progress,in_review,approved} -> planned` rows changes no lane. Of the 56 readable conformance
ledgers of the services (12 more are malformed by design), one reduces differently:
`interleaved/reconstruction-seeds` (a rejection seed beside a real approval).

**Migration**

- **spec-kitty (core).** Core `main` pins `spec-kitty-events>=11.5.0,<12`; core #8319 (open)
  moves it to `>=12.0.0,<13`. Adopting `13.0.0` is core's own change, made deliberately, and
  needs:
  - **Core keeps forcing rejections for now** (the Captain, 2026-12-18): "Retain Core's current
    forcing behaviour for now. This is an interim implementation arrangement, not a ratification
    of the long-term semantics of force." Core's forcing currently follows the package's
    `validate_transition` (`_wire_contract_allows_force_free`), which `13.0.0` removes (#394), so
    core decides its forcing from its own lane machine as part of its move;
  - a pin across the second major (`>=13.0.0,<14`);
  - when the interim arrangement ends, a decision to write the three rejection edges unforced.
    Until then, the tests that assert `emit_force is True` on these edges keep holding only if
    core keeps forcing; otherwise they change too
    (`tests/specify_cli/cli/commands/agent/test_tasks_transition_core.py`,
    `tests/specify_cli/cli/commands/agent/test_tasks_backward_emit.py`);
  - updated docstrings in `tasks_transition_core.py` that justify the forcing by the wire
    contract (#3307);
  - a design decision on a second queued rejection (below).

  Measured impact: the independent review of #331 ran core's status, review, acceptance, migration
  and agent suites against `13.0.0` (via `PYTHONPATH`, core `09c76ee6`). 16 failures come from this
  release:
  - 13 from the unforced rejection edges, among them
    `tests/specify_cli/cli/commands/agent/test_2684_force_provenance.py` (3) and
    `test_move_task_durability.py::test_two_queued_rejections_preserve_each_exact_cycle_and_event`
    (2);
  - 3 from the seed reversal, which pin spec-kitty#4941: `tests/migration/test_verdict_provenance_backfill.py`
    and `tests/status/test_seed_lane_authority_consumer.py`.

  The queued-rejection case is a behaviour change, not only a test pin. Two `move-task` rejections
  of one `in_review` are serialised, so the second becomes `planned -> planned`. On `12.0.0` core
  forces it; on `13.0.0` it is written unforced, core's lane machine refuses it, and the command
  exits 1 with "Illegal transition planned -> planned". Core decides what a second rejection of an
  already-rejected WP should do: force it, skip it as already done, or refuse it with a clearer
  message. These numbers come from the reviewer's delegate; this release does not change core.
  The 13 failures from the unforced edges, and the queued-rejection change, assume core stops
  forcing. While it keeps forcing under the interim arrangement they do not arise; the 3 from the
  seed reversal do.

  Core's forcing exists for the SaaS ingestion endpoint (`spec-kitty-saas`, #3307), which dropped
  `force=False` rows. No server-side SaaS read or ingestion is planned as an open-kitty repository
  (operator, 2026-12-18); others may build one. The remaining readers on `12.x` are older core
  installs, which call the unforced rows invalid. The order in which core installs move to `13.0.0`
  is core's to settle.
- **Conformance consumers:** the three fixture ids above change, and the seed-lane-authority golden
  changes; register the new replay pair.
- **Events services (`service-v*`).** Both Java ports of the fold make the same removal (see
  `docs/changelog/unreleased-service/`): the read service's `StatusReducer` (`service/event-log`)
  and the write service's `TransitionFold` (`service/command-cli`).
  `StatusReducer.PORTED_EVENTS_VERSION` and the conformance manifest move to `13.0.0`, so the
  release gate (`scripts/release/check_service_events_version.py`) accepts a `service-v*` tag cut
  against this package. The write service's transition rules (`LaneMachine`, `Guards`) were
  unchanged by this; they are removed from the service in the same service release (#380,
  "Ledger checks only").

Unaffected: the envelope and its `schema_version` (`3.0.0`), the payload fields, the edge table,
the `Lane` values, `reduce_status_events`' strict `from_lane` check, the Java binding's code, and
every log in which no transition breaks `from_lane` continuity.

**Remaining limitations**

- A forced row is never dropped, so a forced late rejection still reopens a WP. What continuity
  means for an override, and for a `migration:` seed, needs the semantics of those exceptional
  records first; fully strict continuity is not attempted here. Measured on core's logs, it would
  change 50 work packages, through 1505 seed rows and 137 forced rows that do not continue the lane.
- The fold still drops rather than reports: a dropped real event is logged, not surfaced in
  `State`. The warning is a library-logger `WARNING`:
  - core's `--json` mode, which agents use, silences it;
  - in human mode it repeats on every fold, and core folds a log many times per command.
    Measured by the independent review: one human-mode `spec-kitty agent tasks status` on one
    real mission folded 37 times and printed each of its 11 warnings 37 times. All 11 concern rows
    `12.0.0` already dropped silently, so an upgrader sees them for history it cannot change.

  The package adds no suppression: a consumer that wants fewer lines filters the
  `spec_kitty_events.diary` logger, for example by level or by deduplicating on the `event_id`.
  A surfaced inconsistency report is left to the separate undertaking.
- Only the Python fold warns. Both Java folds (`StatusReducer`, `TransitionFold`) drop a row that
  does not continue the lane with no log at all, as they did before `13.0.0`.
- Rows that build on a dropped event fail continuity in turn, each with its own warning in the
  Python fold.
- The fold still orders a real `approved -> X` after its approval by lane name; that is part of
  the retirement undertaking. `validate_transition`, which decided transition legality (edges,
  guards, the review-rejection family), is removed in this release (#394).


### Also in `13.0.0`: open state names with a definition reference (breaking accept boundary; spec-kitty-events#377)

Commissioned by the Operator on 24 December 2026. It follows open-kitty/wayfinder ADR-0008
(proposed): §3, Events records and keeps record-level continuity, and does not adjudicate; §4,
the state vocabulary belongs to the authored lifecycle definition; §5, history is interpreted,
never rewritten; §7, Events does not consult Charter. Core needs it to record a Work Package
lifecycle authored by the Mission Type, such as Crossroads research-inquiry. `12.0.0` refused
such a row (`DiaryError: Invalid lane-transition row: 'open' is not a valid Lane`).

**Superseded in part by #396.** As #377 was written, a *12.x row* (one without `definition`)
was still read, and #377 promised that every golden, fold-differential case, upcast case and
fixture committed before it stayed byte-identical. #396, in this release, withdraws that: a log
holding a row without `definition` is refused (`EVENTS_12_LOG`), and the goldens and fixtures that
only served 12.x are removed. The bullets below describe referenced rows, which is every row
`13.0.0` reads; where they describe 12.x handling, #396 replaces it.

**What changed**

- **A referenced row.** A status-diary lane-transition row, and a `WPStatusChanged` payload, may
  carry `definition: {lifecycle_id, definition_ref, revision}`:
  - `lifecycle_id` is the lifecycle's id; `definition_ref` names the Mission Type definition Core
    recorded at create; `revision` is that definition's fingerprint (Core writes `sha256:<hex>`);
  - all three are opaque, non-empty strings, and Events checks only their form;
  - such a row's `from_lane` and `to_lane` are open state names: any non-empty string without
    whitespace or control characters, kept as written (`str`, not `Lane`);
  - a referenced row's `from_lane` may be `null`, meaning no state held. That is how the first
    referenced row of a Work Package without 12.x history starts.

  Events never checks a name against a lifecycle, and no module of the package imports or
  consults Charter.
- **`definition` on the wire.** #377 requires `definition` on every new row, and Core writes it
  on every row it writes on `13.0.0`. #377 kept reading rows without it under an implicit
  reference; #396 removes that reference (`IMPLICIT_DEFINITION`) and refuses such a log.
- **Record-level continuity only, for referenced rows** (`diary.reduce`/`reduce_parsed`):
  - rows fold in `(at, event_id)` order;
  - a row applies when its `from_lane` names the state the record holds, with `null` standing
    for none. Otherwise it is **not applied, and is reported** in `State.anomalies` as
    `{event_id, wp_id, from_lane, to_lane, lane_in_force, reason: "discontinuous"}`;
  - duplicate `event_id`s whose rows agree are one event. If they disagree, the canonical-minimum
    row is kept, independent of file order, and each other row is reported
    (`reason: "duplicate_event_id_disagrees"`, `lane_in_force: null`). Anomalies are ordered by
    `event_id` and content, never by input order;
  - a referenced row gets no terminal set, no rollback family, no approval-departure lift, no
    seed authority (`migration:` actors) and no `force` exemption. `force_count` is still
    counted;
  - no slot rule keyed on a lane name runs: `planned -> claimed`'s `policy_metadata` sidecar
    writes no claim slot (Core writes claims as `kind: annotation` rows), and an exit from
    `in_review` writes no verdict. A row carrying a `review_result` lands it.
- **Mixed logs.** #377 folded a work package's rows before its first referenced row with the 12.x
  rules and continued from the 12.x lane. #396 removes that bridge: a mixed log is refused.
- **The snapshot.**
  - The per-WP slot of a referenced Work Package carries the state as written, its
    `last_event_id`, `actor` and `last_transition_at`, `force_count`, the runtime slots, and
    the `definition` of the row in force.
  - `summary` counts the work packages per state held, by name; it says nothing about which
    lifecycle a name belongs to. (#377 also listed the nine lanes with `0`; #396 drops them.)
  - The mission-level markers (`mission_slug`, `materialized_at`, `last_event_id`) come from the
    rows in `(at, event_id)` order.
  - `State.to_dict()` emits `anomalies` only when there is one.
- **`WPStatusChanged`** (`status`):
  - `StatusTransitionPayload.definition` (`DefinitionReference`) is added;
  - no transition rule applies to a referenced payload; the model checks its form only. The
    `approved`/`done` evidence rule does not run. `force=True` still needed a `reason` (#396
    removes that rule too). (#377 first
    added `TransitionValidationResult.judged` to say so; #394, in this release, removed
    `validate_transition` and the result type before any release carried them);
  - `reduce_status_events` folds by continuity only, in its own order (Lamport clock first), and
    checks each payload against the state the record holds as it folds. A mismatch is reported as
    a `TransitionAnomaly` even when forced, so of two writes from one state at one clock the one
    folded first holds and the other is reported. A disagreeing duplicate keeps the
    canonical-minimum event and is reported;
  - #377 kept `definition` optional, serialized it only when set and kept the closed `Lane` enum in
    the schema for payloads without it; #396 makes it required and removes that branch.

**Interim record semantics.** Wayfinder leaves the record-level handling of missing
predecessors, duplicates, competing writes and recovery open
([operational history](https://github.com/open-kitty/wayfinder/blob/main/docs/architecture/domain/decisions-and-operational-history.md#legality-and-the-consistency-of-the-record)).
This release takes record-integrity choices that keep the reduction deterministic, without
selecting an operational outcome by lifecycle:
- a discontinuous row is kept in the log and reported, not applied;
- a work package's rows start at `null -> <initial>` (a log with 12.x history is refused, #396);
- a disagreeing duplicate keeps its canonical-minimum row. The minimum is computed per path:
  the diary compares the row, `reduce_status_events` the whole event, so the two can keep
  different rows of one disagreeing duplicate;
- `force` and `migration:` actors carry no exemption;
- `at` is ordered as a string. Writers should use one UTC form: mixed offsets, or `Z` against
  `+00:00`, can misorder rows, and under continuity a misordered row is dropped as an anomaly;
- a continuity break is reported, not raised; a malformed row, or one without `definition`,
  still raises for the whole log.

Core agreed to these (24 December 2026), and carries override authority as provenance of its own
(ADR-0008 §6). They are interim, pending that open item, and are not a ruling on it.

**Why major.** By #377, a row and a payload that `12.0.0` refused are accepted, and the closed
vocabulary is no longer the whole wire vocabulary (`contracts/lane-vocabulary.md`). It also
changes rows `12.0.0` accepted, because `12.0.0`'s `StatusEvent.from_dict` ignores keys it does not
know:
- a row with `definition: {}` or a malformed `definition` is accepted by `12.0.0` and refused by
  `13.0.0` (`DiaryError`);
- a well-formed referenced row that uses only `Lane` names is folded by `12.0.0` with the 12.x
  rules, and by `13.0.0` by continuity. For one Work Package with `genesis -> planned`,
  `planned -> claimed`, then a referenced, forced `in_review -> done`, `12.0.0` gives `done` with
  `force_count` 1, and `13.0.0` gives `claimed` with a `discontinuous` anomaly.

As #377 shipped within the line, a row without `definition` read as it did before; #396 then
refuses such a log, so that compatibility is not part of `13.0.0`.

Fixtures:
- New replay goldens `status-diary-referenced-research-inquiry` and `-anomalies` (each with
  `-output`), under `status_diary/referenced/`. (#377's `-mixed-log` was removed by #396.)
- New `WPStatusChanged` fixtures: `wp-status-changed-referenced-{open-states,first-row}-valid` and
  `wp-status-changed-{unreferenced-open-state,referenced-malformed-definition}-invalid` (#396
  renames the first to `wp-status-changed-without-definition-invalid`).

**Migration**

- **Prerequisite: every reader on `13`** (Operator, 24 December 2026). No log that carries
  referenced rows may be read by a reader below `13.0.0`, or by the current Events read service.
  Core writes referenced rows only once its readers, the Events services included, read with
  `13`. An old reader fails closed on an open state name or a `null` `from_lane`
  (`DiaryError`), and on a `WPStatusChanged` with `definition` (`extra="forbid"`); on a referenced
  row that uses only `Lane` names it reduces differently without saying so (see "Why major").
- **Consumers of `validate_transition`.** It is removed in this release (#394, below). No
  release carried `judged`.
- **Core.**
  - Core writes `definition` on every new transition and stops reading Events' terminal, rollback
    and approval semantics for referenced rows. It moves legality, guards and review/approval
    semantics into coordination over the recorded lifecycle (ADR-0008 §2), and stops assuming the
    nine names.
  - A log that holds 12.x rows is refused by `13` (#396); it is read with a `12.x` release.
  - The pin bump to `13` needs the Operator.
- **Readers of `State`, `WPState`, `TransitionAnomaly`.**
  - `lane`/`current_lane` may be an open state name (`str`), and a diary row's `from_lane` may
    be `None`.
  - Display unknown names as written. `Lane` is no longer a status-row type (#396).

**Not in `13.0.0` as #377 shipped it (closed by #382, section below)**

- **Known gap, closed in `13.0.0` by #382: the CloudEvents producer contract.** `lane.transitioned.v1` data, its composed
  read and legacy schemas, and the upcaster are unchanged, and Core emits no `lane.transitioned.v1`.
  - The published schema of the persisted diary row
    (`composed/legacy/lane.transitioned.v1.legacy.schema.json`) therefore refuses a referenced
    row that `diary.reduce` accepts.
  - The upcaster does **not** refuse one. Like any row member it does not recognise, `upcast`
    maps `definition` and an open name into `data` (outcome `mapped`, no issue, also with
    `strict=True`), and only `validate_cloudevent` refuses the result
    (`'definition' was unexpected`, the closed `to_lane` enum).
  - A reader of upcast rows must validate them before relying on them.
- **The Events services** (`service-v*`) are unchanged (Operator, 24 December 2026: "No ports").
  The read service's row classifier ignores keys it does not know, so `definition` is not seen:
  - a referenced row whose state is not a `Lane` value, or whose `from_lane` is `null`, is an
    unusable row: a request route refuses the ledger, and the stream path skips the row silently
    and stays open (`RowClassifier`, `Resume.isUnparseable`);
  - it folds a referenced row that uses only `Lane` values with the 12.x rules (approval lift,
    seed authority, force exemption), so on such a log it can reduce differently from
    `diary.reduce`, without saying so.

  `StatusReducer.PORTED_EVENTS_VERSION` stays `13.0.0`. As #377 shipped it attested parity for
  rows without `definition`; since #396 the package refuses those rows, and #387 (#380, in the
  same release) brings both services onto that rule (see the #396 section, "Aligned by #387"). The
  services' contracts (`contracts/mission-status`, `contracts/mission-write`) keep the closed
  nine-lane vocabulary. How the services carry referenced rows is service-line work on their own
  contracts, and is not decided here.
  command-cli's `LaneMachine` and guards are not extended (ADR-0008 §8); under the Operator's
  later ruling "Ledger checks only" (25 December 2026, #380) the service runs them on no row.
- Not attempted: lifecycle evaluation, any mapping to the nine lanes, a shared terminal or
  outcome vocabulary, and override representation (ADR-0008 §6).


### Also in `13.0.0`: typed operational facts in the status diary (breaking reader boundary; spec-kitty-events#379)

Ruled in by the Operator on 24 December 2026 ("Operational facts in Events 13"), after Core's
consumer experiment found no typed way to record the facts it produces. Events owns their
structure, record consistency, durable storage and retrieval. It does not adjudicate methodological
legality, reviewer independence, authorisation or lifecycle progression (wayfinder ADR-0008 §3).
The vocabulary is not a software one: a lifecycle with no commits or branches records the same
facts (the Operator's decision of 24 December 2026).

**What changed**

- **A new row kind.** A status-diary row may be `kind: "operational_fact"`. Its models are in
  `spec_kitty_events.operational_fact` (`OperationalFactRow`), and the published schema
  `operational_fact_row.schema.json` is generated from them.
- **Common members:**
  - `event_id` (a ULID);
  - `mission_id`, `mission_slug` and `wp_id` (`wp_id` non-blank, required on every fact in `13.0.0`;
    facts about a whole undertaking are an open question);
  - `at` (RFC 3339 with an offset);
  - `actor`: a non-blank string, or a structured actor of the lane row's two key sets. Unlike on a
    12.x lane row, no other value is coerced to a string, so attribution is kept as written;
  - `fact_type`, and a typed `payload`.
- **The four types:**
  - `admission`: `{decision: admit|exclude, content_revision, basis: {kind, ref?}, lane_event_id?}`.
    `content_revision` is the content the decision is about (a commit, a document version);
    `basis.kind` is Core's opaque name for what the decision rests on;
  - `contribution_boundary`: `{contribution_id}`. Before a work package's first boundary, it is in
    its implicit first contribution;
  - `landing`: `{consolidation_id, content_revision, target, target_revision?, strategy?}`: the
    content one consolidation incorporated, and where;
  - `progression_outcome`, plus a required `definition`:
    `{occurrence, from_state?, transition: {to, event}, result: taken|refused, reason?, guard_outcomes: [{guard, result: pass|fail|indeterminate, blocking?, findings?: [{message, path?, severity?}]}], lane_event_id?}`.
    A taken move names the lane row that carried it in `lane_event_id`; a refused move writes no
    lane row. `from_state` and `transition.to` follow the open-name rule, and `blocking` is a
    strict boolean. A guard outcome has Charter's guard/1 verdict shape (Charter ADR-0054).
- **What a closed value means.** `decision`, `result` and a guard's `result` type what a fact says,
  never whether it should have happened. Core's vocabulary stays open: `occurrence`, `strategy`,
  `basis.kind`, `basis.ref`, a guard's name.
- **Strict for producers, tolerant for readers** (the Operator's decision of 24 December 2026).
  Fact rows deliberately depart from the package's fail-closed reading for unknown members, types
  and values: a consumer joins `State.anomalies` with the facts, and treats a value outside a
  closed set as unknown, never as one it knows.
  - A producer is held to the models and the published schema, which refuse an unknown member,
    `fact_type` or closed value.
  - `diary.reduce` reads tolerantly (`operational_fact.read_fact`):
    - members it does not know are ignored, at the top level and in the payload;
    - an unknown `fact_type` is reported (`fact_type_unknown`, with the row) and not recorded;
    - an unknown closed value is reported (`value_unknown`, with its `path` and `value`), and the
      fact is recorded with the value as written.
  - **What still refuses the whole log** (`DiaryError`): a malformed member the reader knows. That
    covers a common member (`event_id`, `mission_id`, `mission_slug`, `wp_id`, `at`, `actor`,
    `kind`), a missing required payload member, a member of the wrong type (a closed member's value
    counts as unknown only when it is a non-empty string), and a malformed `definition`. A
    structured `actor`'s key sets are closed, as on a lane row, so an unknown actor key refuses the
    log too.
  - **What tolerance costs:** a misspelt or old-name optional member (`target_sha`,
    `lane_event_ld`) is dropped without a report. Producers are held to the schema to prevent
    it; no writer of the pre-rename names exists, because Core writes no fact before #380.
  - The model is the gate, not the schema. The schema agrees with it except for one approximation:
    the open-name and definition-string patterns refuse whitespace and control characters, but not
    every non-printable code point the model refuses (a soft hyphen, an unassigned or tag
    character; #386).
- **The fold** (`diary.reduce`):
  - facts are recorded per work package in `(at, event_id)` order, `at` compared as text as for
    lane rows: not chronological across offsets or fractional seconds, so writers use one UTC
    form. They are recorded in the new
    `State.operational_facts`, emitted only when non-empty. Each fact appears as read: members the
    reader does not know are dropped, an absent or `null` optional member is omitted, and an absent
    `guard_outcomes` is `[]`;
  - rows sharing an `event_id` that agree are one fact. Rows that disagree keep the
    canonical-minimum row, and each other row is reported in `State.anomalies` with its content
    (`{event_id, wp_id, fact_type, reason: "duplicate_event_id_disagrees", row}`);
  - record consistency is reported in `State.anomalies`, never refused:
    - `lane_event_id_unknown`: a `payload.lane_event_id` names no lane row in the log. **Only its
      existence is checked**: not whether the named row is the same work package's, whether the
      fold applied it, or whether it is earlier than the fact;
    - `taken_without_lane_event_id` / `refused_with_lane_event_id`: a progression outcome that
      does not keep to the taken/refused rule above;
    - `event_id_shared_with_lane_row`: a fact whose `event_id` is also a lane row's;
  - facts move no lane, no slot and no snapshot marker. No fact supersedes, validates or
    authorises another: "the newest admission in force" is the reader's own reading of the
    ordered facts. A log of facts alone reduces with `mission_slug: ""`, since the slug is taken
    from a lane row;
  - `reduce_parsed` takes two more optional arguments, `facts` and `fact_anomalies`, and
    `EventStream` gains `facts` and `fact_anomalies`.

**Why major.** A `12.x` reader fails closed on a log that holds a fact row: an unknown `kind` is
refused (`DiaryError: Unknown event kind 'operational_fact'`), so one such row makes the whole log
unreadable to it. **Reader prerequisite:** a producer writes a fact, as it writes a referenced lane
row, only once every reader of that log reads it. That means this package and the Events services
(`service-v*`, #380). The services released before #380 refuse such a log on a request route, and
their change stream skips the row without saying so (`Resume.isUnparseable` / `ChangeFeed`) and
stays open. The Operator decided that no `v13.0.0` tag is cut before #380 has landed, and Core has
said it will write no fact before both are released.

**Not in `13.0.0`**
- **A CloudEvents type** came with #382 (section below): `wp.fact.recorded.v1`; the upcaster no
  longer passes a fact row through with `UNRECOGNISED_ROW`.
- **No `override` fact type.** It waits on the Operator's ruling.

Fixtures: the replay golden `status-diary-referenced-operational-facts` (and its `-output`).

### Also in `13.0.0`: `validate_transition` and the 12.x lane rules removed (breaking API and accept boundary; spec-kitty-events#394)

Ruled by the Operator on 25 December 2026: Events is a ledger and keeps no state logic; lifecycle
legality belongs to Core and the Charter-defined lifecycles (open-kitty/wayfinder ADR-0008,
proposed). On this function: "The SaaS system is gone and will not be maintained any longer. We
will not provide backwards compatibility for an endeavour that has been shut down." There is
therefore no deprecation period and no alias. `diary.reduce` stays, as the reconstruction of the
record.

> #396, later in this release, removes what this section still kept for payloads without
> `definition` (the closed `Lane` vocabulary, the evidence rule, the `force` exemption, the
> bootstrap-planned rule, the rollback-last ordering, the lane constants) and refuses such
> payloads; the notes marked "(#396)" below say where.

**What changed**

- **Removed from the Python package** (`spec_kitty_events.status`, and the top-level re-exports):
  - `validate_transition` (also `spec_kitty_events.validate_transition`);
  - `TransitionValidationResult` (also `spec_kitty_events.TransitionValidationResult`), with its
    `judged` member, which #377 added earlier in this release;
  - the private rule tables and helpers behind them: `_ALLOWED_TRANSITIONS` (the unforced edge
    graph, mirroring core's lane machine at `512567ee` plus `None -> planned`),
    `_REVIEW_REJECTION_FAMILY`, `_REVIEW_REF_GATED_REWINDS` and `_is_review_rejection_pair`.
    They were never public, but core imports `_ALLOWED_TRANSITIONS` (below).

  With them go every rule they applied to a 12.x payload: the unforced edge check, the
  terminal-lane exit check, the review-rejection family guard (`for_review -> planned` needs
  `force`), the `review_ref` guard on rewinds, and the `reason` guard on `in_progress -> planned`.
- **The conformance gate checks form only.** `conformance.validate_event(payload,
  "WPStatusChanged")` no longer runs a transition step after the model. It produces no
  `ModelViolation(field="transition", violation_type="transition_rule")` any more, and no
  message carrying the routing substrings `force=True`, `review-rejection`, `requires review_ref`,
  `requires reason` or `is not allowed`. The registry of such steps (`_SEMANTIC_VALIDATORS`,
  private) had no other entry and is gone. What the gate still checks, unchanged:
  - the model: `extra="forbid"`; the closed `Lane` vocabulary (aliases included) on a payload
    without `definition`, open state names with one; `force=True` needs a non-empty `reason`
    (#396: no longer); a
    payload without `definition` into `approved` or `done` needs `evidence`. (#396: `definition`
    is required, so only open state names and the `reason` rule remain);
  - the JSON Schema (`status_transition_payload.schema.json`, unchanged by #394; #396 requires
    `definition`).

  Every other event type validates exactly as before; core's strict check of a `MissionCreated`
  payload (`validate_event(payload, "MissionCreated", strict=True)`) is among them.
- **The strict profile no longer reports legality.** `strict.validate_strict_envelope` built its
  step 10 on `validate_event` and mapped each `transition_rule` violation to an `UNKNOWN_LANE`
  error. With no such violations that mapping is removed, so an envelope carrying a well-formed
  `WPStatusChanged` the 12.x rules refused is now accepted: an unforced `for_review -> planned`
  (the `wp-status-changed-unforced-for-review-to-planned-valid` payload) returned two
  `UNKNOWN_LANE` errors in `12.x` and returns none now. Every remaining model violation still maps
  to `PAYLOAD_SCHEMA_FAIL`. (#396: with open state names, no `WPStatusChanged` state is outside a
  vocabulary, so the strict profile reports no `UNKNOWN_LANE` for one; a payload without
  `definition` is a `PAYLOAD_SCHEMA_FAIL`.) (#421 removes the strict profile in this release.)
- **Accept boundary widened.** Every well-formed `WPStatusChanged` payload is valid, whatever the
  move: for example an unforced `for_review -> planned`, `for_review -> done` or
  `done -> in_progress`, and a rewind to `in_progress` without a `review_ref`, forced or not.
- **`reduce_status_events` folds without judging.** It keeps what folds the record: the
  canonical ordering, dedup, the `from_lane` continuity check (a forced 12.x record may skip it,
  as before), the bootstrap-planned rule (a seed only initializes), the rollback-last ordering of
  a concurrent group, and the referenced-payload continuity of #377. (#396 removes the force
  exemption, the bootstrap rule and the rollback ordering, and refuses 12.x payloads.) It no longer calls the
  removed rules, so a record whose `from_lane` continues the state held applies even where 12.x
  refused the move; 12.x kept the previous lane and recorded a `TransitionAnomaly` naming the
  violation. (`reduce_lifecycle_events`, which delegated its work-package events to it, is
  retired by #397 in this release.)
- **Kept:** `TransitionError` and `validation_errors.transition_error_to_validation_error`. The
  package raises `TransitionError` nowhere; it stays for a producer that reports its own refusal
  in that shape. `TERMINAL_LANES` and the other lane constants stayed as vocabulary here; #396
  removes them.

**Unchanged by #394:** `diary.reduce`/`reduce_parsed` and every status-diary replay golden
(#396 then removes the 12.x fold and its goldens); the envelope and its `schema_version`
(`3.0.0`); every payload field and every generated schema;
the producer contract; the `Lane` values; the Java binding (it never ported the rules). The
services' write authority (`service/command-cli` `LaneMachine` and guards) is service-line work,
not changed by this package change; #380 removes it on the service line (`service/CHANGELOG.md`).

**Fixtures** (conformance manifest):
- Renamed `-invalid` to `-valid` and moved to `edge_cases/valid/` (payload unchanged,
  `min_version` `13.0.0`): `wp-status-changed-unforced-for-review-to-planned-valid` and
  `wp-status-changed-forced-approved-to-in-progress-missing-review-ref-valid`. They pin that the
  gate passes a well-formed record the 12.x rules refused.
- Removed, because only the removed rules refused them:
  `wp-status-changed-unforced-for-review-to-in-progress-with-review-ref-invalid`,
  `wp-status-changed-unforced-for-review-to-done-invalid`, and
  `wp-status-changed-{unforced,forced}-{for-review,in-review}-to-in-progress-missing-review-ref-invalid`
  and `wp-status-changed-unforced-approved-to-in-progress-missing-review-ref-invalid`.
- The executable scenarios `PR-EVENTS-STATUS-TRANSITION-004` to `-006`, which pinned
  `validate_transition`'s edge graph against the status-transition parity corpus, are retired.
  The corpus, with `-001` to `-003` and `-007`, is removed too, in
  [its own section](#also-in-1300-the-12x-status-transition-parity-corpus-removed-breaking-packaged-conformance-data-spec-kitty-events380).

**Why major, without deprecation.** Public names are removed, and the conformance gate accepts
payloads `12.0.0` refused. The one consumer that relied on the package judging legality was the
SaaS ingestion path, which is shut down (Operator ruling above).

**Migration**

- **spec-kitty (core).** Core already enforces its own lane machine
  (`specify_cli.status.transitions.validate_transition`, which is core's, not this package's).
  At core `8ac64c4e` the package's names are imported at:
  - `src/specify_cli/cli/commands/agent/tasks_transition_core.py:273`:
    `from spec_kitty_events import validate_transition as _wire_validate` (the
    `_wire_contract_allows_force_free` check);
  - tests: `tests/specify_cli/cli/commands/agent/test_issue_3307_cli_emits_contract_invalid_unforced_rollback.py:37`,
    `tests/integration/test_owned_reopen_feedback.py:19`,
    `tests/status/test_forced_rewind_requires_review_ref.py:655` and `:808`.

  Core reports a further import of `_ALLOWED_TRANSITIONS` in `lifecycle_definition.py` on a later
  revision. Core drops these when it moves to `13`. Its use of `conformance.validate_event` for
  `MissionCreated` keeps working.
- **Conformance consumers:** drop the seven removed fixture ids and re-register the two renamed
  ones. A consumer that routed on `transition_rule` violations, or on their message substrings,
  must judge legality itself.
- **Readers of `ReducedStatus`:** a continuous record the 12.x rules refused now sets the lane;
  no `TransitionAnomaly` reports it. The later rows change too: rows that continue from the newly
  applied lane, which 12.x reported as a `from_lane` mismatch because it still held the previous
  lane, now apply. For example, after an unforced `for_review -> planned` and then
  `planned -> claimed -> in_progress`, 12.x ended in `for_review` with three anomalies (the
  refused move and two `from_lane` mismatches); 13.0.0 ends in `in_progress` with none. Conversely,
  a row that continues from the lane 12.x held is now discontinuous and is reported.
- **Callers of `strict.validate_strict_envelope`:** an `UNKNOWN_LANE` error no longer means a
  refused move. Judge legality in the producer (core), not at the journal gate. (#421 removes the
  strict profile in this release.)

### Also in `13.0.0`: the domain reducers reduced to factual reconstruction (breaking API and fold boundary; spec-kitty-events#397)

Ruled by the Operator on 25 December 2026: "Events is a simple ledger" covers every reducer in
13.0.0. A deterministic reconstruction of recorded history stays; a rule that decides one
business operation supersedes another, or that judges legality, belongs to the applicable
definition and its executor. Each reducer was checked for a consumer first, in this repository
and in core at `8ac64c4e` only (see "Consumer search" below). A reducer with no consumer found
there is retired; one with a consumer keeps a factual view. These are intentional behaviour
changes, not preserved compatibility. "No consumer" below always means "none found in this
repository or core": the ruling covers every reducer, so a consumer elsewhere moves to its own
fold rather than keeping the package's.

**What changed**

- **`lifecycle`: reducer retired.** Removed `reduce_lifecycle_events`, `ReducedMissionState`,
  `LifecycleAnomaly`, `MissionStatus` and `TERMINAL_MISSION_STATUSES` (module and top-level
  package). With them go the derived `mission_status`, dropping events after `completed` or
  `cancelled`, flagging a `MissionReopened` or `FollowUpRecorded` recorded before completion,
  cancel-beats-reopen within a concurrent group, first-`MissionStarted`-wins, and the delegation
  of `WPStatusChanged` rows to `reduce_status_events`. None found in this repository or core at `8ac64c4e`; the tracker, the SaaS and Charter were not checked (see "Consumer search"): core imports the payload
  models and constants only (`MissionCreatedPayload`, `MissionReopenedPayload`,
  `FollowUpRecordedPayload`, `MISSION_REOPENED`, `FOLLOW_UP_RECORDED`, ...); the services do not
  read the package. Every payload model, constant and schema is unchanged (#421 removes
  `MissionOriginBound` in this release).
- **`connector`: reducer retired.** Removed `reduce_connector_events`, `ReducedConnectorState`,
  `ConnectorAnomaly` and `UserConnectionStatus`, with the private `_ALLOWED_TRANSITIONS`,
  `_EVENT_TO_STATE`, `_EVENT_TO_PAYLOAD` and `_USER_LEVEL_EVENT_TYPES`. None found in this repository or core at `8ac64c4e`; the tracker, the SaaS and Charter were not checked (see "Consumer search"). This
  repository's own planning names consumers outside it that were not checked: spec-kitty-tracker
  importing `reduce_connector_events`
  (`kitty-specs/012-wp04-events-connector-sync-contracts/tasks/WP02-conformance-replay-compatibility.md:153`)
  and the SaaS reading the `UserConnectionStatus` roster
  (`kitty-specs/013-per-user-identity-connector-events/spec.md:30,64`). `ConnectorState` stays: it is the vocabulary of the recorded
  `ConnectorReconnectedPayload.previous_state` (#421 removes the whole `connector` module, `ConnectorState` included, in this release). The generated schema
  `user_connection_status.schema.json` and its schema page are removed.
- **`decisionpoint`: reducers retired.** Removed `reduce_decision_point_events`,
  `reduce_decision_point_records`, `ReducedDecisionPointState`, `DecisionPointAnomaly`,
  `DecisionPointFoldError`, `DecisionPointState` and `DECISION_POINT_TERMINAL_REOPEN`, with the
  private `_ALLOWED_TRANSITIONS`, `_EVENT_TO_STATE`, `_EVENT_TO_PAYLOAD`,
  `_AUTHORITY_REQUIRED_STATES` and the terminal-planning helpers. With them go the state machine,
  the mission-owner authority policy and the LLM policy (`authority_policy_violation`,
  `llm_policy_violation`), `event_after_terminal` after `overridden`, the deferred-to-resolved
  reopen and `unfoldable_terminal_combination`. That was a second decision executor carrying
  authorisation semantics. None found in this repository or core at `8ac64c4e`; the tracker, the SaaS and Charter were not checked (see "Consumer search"). Core keeps its own fold
  (`specify_cli.decisions.index_fold`), but it imports `DECISION_POINT_TERMINAL_REOPEN` as the
  authority for its reopen rule (Migration, below). The payload models, their validators and the
  discriminated unions are unchanged.
- **`mission_audit`: reducer retired.** Removed `reduce_mission_audit_events`,
  `ReducedMissionAuditState`, `MissionAuditAnomaly`, `PendingDecision`, `AuditStatus` and
  `TERMINAL_AUDIT_STATUSES`. With them go `event_after_terminal` after a completed or failed audit,
  `event_before_requested`, and clearing every pending decision on a terminal event. None found in this repository or core at `8ac64c4e`; the tracker, the SaaS and Charter were not checked (see "Consumer search").
  The payload models and `AuditVerdict`, `AuditSeverity` and `AuditArtifactRef` are unchanged.
- **`collaboration`: reducer retired.** Removed `reduce_collaboration_events`,
  `ReducedCollaborationState`, `CollaborationAnomaly`, `WarningEntry`, `DecisionEntry`,
  `CommentEntry` and `UnknownParticipantError` (module and top-level package). With them goes a
  presence lifecycle: events from a departed or non-rostered participant dropped (or raised in
  strict mode), a duplicate invite or join and a leave without a roster entry refused, and an
  acknowledgement of an unknown warning or a completion without its start treated as an integrity
  error. None found in this repository or core at `8ac64c4e`; the tracker, the SaaS and Charter were not checked (see "Consumer search"); core imports nothing from `collaboration`. This repository's planning names
  the SaaS as a reader of the collaboration roster
  (`kitty-specs/006-mission-collaboration-soft-coordination-contracts/spec.md:16`), not checked. The
  constants, payload models and identity models (`ParticipantIdentity`, `FocusTarget`, ...) are
  unchanged.
- **`glossary`: reducer retired.** Removed `reduce_glossary_events`, `ReducedGlossaryState`,
  `GlossaryAnomaly` and `ClarificationRecord` (module and top-level package), with the private
  `_CLARIFICATION_BURST_CAP`. Beside factual views (latest scope, strictness, sense and checkpoint
  per key, ordered histories) it applied glossary policy: at most three active clarifications per
  semantic check (later requests dropped), a request naming an unrecorded semantic check dropped,
  anomalies for a sense update on an unactivated scope or an unobserved term, a strict mode (the
  default) that raised on any of them, and a `medium` strictness that no event recorded.
  None found in this repository or core at `8ac64c4e`; the tracker, the SaaS and Charter were not checked (see "Consumer search"); core imports nothing from `glossary` (its glossary writes go through
  `persistence.append_event`). The payloads, value objects and enums are unchanged.
- **`dossier`: the derived `parity_status` removed.** `MissionDossierState.parity_status` and the
  `ParityStatusT` alias are gone. The verdict was calculated, not recorded: `drifted` once any
  `MissionDossierParityDriftDetected` was recorded, even before a later snapshot; `clean` with a
  snapshot and no drift; `unknown` otherwise. The state keeps the recorded facts it already held,
  `latest_snapshot` and the ordered `drift_history`, and the rest of the fold is unchanged
  (namespace correlation, `superseded` from the recorded `supersedes`, recorded missing-artifact
  anomalies). `SnapshotSummary.algorithm` is now as recorded: `None` when the snapshot carries
  none, where 12.x substituted `"sha256"`. The packaged golden
  `dossier/replay/canonical_output_snapshot.json` loses its `parity_status` key. None found in this repository or core at `8ac64c4e`; the tracker, the SaaS and Charter were not checked (see "Consumer search"); core
  does not import `reduce_mission_dossier`.
- **`project_lifecycle` docstring.** The module no longer states producer ordering as MUST rules
  of Events (`ProjectInitialized` first, `WPCreated` before status, and so on). Events never
  enforced them; the docstring now describes the usual producer order as recorded, not judged.
- **`merge.state_machine_merge` removed, with `ConflictResolution`.** It picked the winner of
  concurrent events by a caller-supplied state priority ("higher wins"): a supersession rule.
  Nothing in the package called it, and core does not call it; `ConflictResolution` was only its
  return type. Other repositories were not checked (see "Consumer search"). The module `spec_kitty_events.merge` is gone. The factual helpers stay:
  `is_concurrent` and `total_order_key` (`conflict`), and the CRDT set and counter merges
  (`merge_gset`, `merge_counter`). `dossier`'s `superseded` flag stays too: it follows the
  recorded `supersedes` field, not a rule.
- **`mission_next`: kept as a factual view.** Core's
  `tests/next/test_next_replay_parity_integration.py` folds the canonical mission-next replay
  stream through `reduce_mission_next_events`, so it stays, with these changes:
  - removed `TERMINAL_RUN_STATUSES`; `MissionRunStatus` (`running`, `completed`) now names the
    latest recorded `MissionRunStarted` or `MissionRunCompleted`, not a terminal state;
  - no event is refused after a completion: 12.x reported `Event after terminal state` or
    `Duplicate completion (terminal idempotency)` and dropped it; 13.0.0 applies it;
  - no event is refused before `MissionRunStarted` (12.x: `Event before MissionRunStarted`,
    dropped);
  - a second `MissionRunStarted` of the same run applies, and `mission_type` follows it (12.x:
    `Duplicate MissionRunStarted (first one wins)`, dropped);
  - `run_id` is the run of the first recorded `MissionRunStarted` with a valid payload, as in
    12.x; with no start recorded, the run of the first event with a valid payload (12.x had no
    `run_id` then and dropped every event as `Event before MissionRunStarted`). Any event naming
    another run is reported as `run_id mismatch` and not applied, a second run's
    `MissionRunStarted` included (12.x reported it as a duplicate start).

  Kept: canonical ordering and dedup by `event_id`, the invalid-payload anomaly, the reserved
  `NextStepPlanned` skip, completed-steps and decision bookkeeping, and the duplicate
  `decision_id` request anomaly (a keyed duplicate in the record).

**Unchanged:** every payload model, field and generated payload schema; the envelope and its
`schema_version`; every replay stream in the conformance fixtures (the events stay as recorded
events, so the upcast corpus is unchanged); the producer contract; the Java binding and the
services (neither ported these reducers or the merge). `reduce_status_events` and `diary.reduce` are #394's and
#396's.

**Fixtures and scenarios:**
- Removed the 23 retired reducer goldens from the manifest (`reducer_output` entries for the
  connector, DecisionPoint, mission audit, lifecycle and harness-observation streams) and their
  files, plus nine unlisted DecisionPoint `*_output.json` copies. The `replay_stream` entries stay;
  the conformance tests now check that each line validates (#421 removes the connector,
  harness-observation and widened-decision streams in this release). The notes of the streams that
  described a fold say so.
- No conformance fixture exercised the collaboration or glossary reducer or the merge; their
  own tests (unit, property, the collaboration benchmark, `tests/test_glossary_reducer.py`, and
  the reducer scenarios of `tests/test_glossary_conformance.py`) are removed. The glossary
  payload fixtures still validate.
- Retired the packaged runner `conformance/test_lifecycle_reducer_replay.py` and the BDD area
  `tests/scenarios/replay/` (`PR-EVENTS-REPLAY-001` to `-003`, python binding only), with
  `tests/fixtures/decisionpoint_golden/` and `scripts/generate_v1_golden_fixtures.py`.

**Consumer search.** Run at core `8ac64c4e` and in this repository, excluding `.venv`, `build/`
and `kitty-specs/`, for each removed name (`reduce_lifecycle_events`, `ReducedMissionState`,
`MissionStatus`, `TERMINAL_MISSION_STATUSES`, `LifecycleAnomaly`, `reduce_connector_events`,
`ReducedConnectorState`, `ConnectorAnomaly`, `UserConnectionStatus`, the DecisionPoint, mission
audit, collaboration and glossary names above, `state_machine_merge`, `ConflictResolution`,
`parity_status`, `TERMINAL_RUN_STATUSES`, `MissionRunStatus`, `reduce_mission_next_events`):

```bash
grep -rnwE '<name>|<name>|...' --include=*.py --include=*.java --include=*.kt \
  src tests scripts java service contracts   # this repository
grep -rnwE '<name>|<name>|...' --include=*.py src tests scripts   # core
grep -rnE 'spec_kitty_events(\.| import ).*(lifecycle|connector|decisionpoint|mission_next|mission_audit|collaboration|glossary|merge|dossier)' \
  --include=*.py src tests scripts   # core: every module import
```

Each core hit was read to tell an import from a same-named core symbol (core has its own
`MissionStatus`). The sites found are listed under Migration. To repeat the check for another
consumer, run the same searches in its checkout.

**Not verified.** spec-kitty-tracker, the SaaS (shut down per the Operator's ruling of the same
day, but its code was not read) and Charter were not searched. This repository's planning names
two of them as consumers: the tracker (`reduce_connector_events`) and the SaaS
(`UserConnectionStatus`, the collaboration roster); see the bullets above.

**Why major.** Public names are removed and `reduce_mission_next_events` folds differently.

**Migration**

- **spec-kitty (core), at `8ac64c4e`.**
  - `src/specify_cli/decisions/index_fold.py:49-53,91-93` imports
    `DECISION_POINT_TERMINAL_REOPEN` as the single authority for its deferred-to-resolved reopen
    rule (used by `is_allowed_terminal_reopen`, which `decisions/service.py:167-178` and
    `consolidation/drivers.py:105,1508-1510` call). Core owns that rule now: it defines the
    `(deferred, resolved)` pair itself, or takes it from the applicable definition. Its test
    `tests/specify_cli/decisions/test_index_fold_duplicate_open.py:25,148-154`, which asserts the
    CLI keeps no local copy, changes with it.
  - `tests/next/test_next_replay_parity_integration.py:6` (`reduce_mission_next_events`,
    `MissionRunStatus`) keeps working: the canonical stream folds to the same `run_id`,
    `run_status == COMPLETED`, steps, decisions, `event_count` and no anomaly.
  - `tests/contract/spec_kitty_events_consumer/test_consumer_contract.py:46` pins
    `ConflictResolution` as a top-level symbol; no core source uses it. The entry goes when core
    moves to 13.
  - Nothing else in core imports a name #397 removes. #421 removes, in this release, two names
    core does reach: `zeitgeist_attrs.ZEITGEIST_ATTRS_MAX_BYTES` (`src/specify_cli/status/lifecycle_events.py:620`,
    outside a `try`) and, in its consumer-contract test, `strict.validate_strict_envelope`. Core's
    `<13` pin protects it until its 13.0.0 adoption (WP15) drops both.
- **Any other reader** that needs a mission's, a decision's or an audit's state folds the
  recorded events under the rules of the definition that applies (#421 removes the connector
  events in this release).

### Also in `13.0.0`: the 12.x status-transition parity corpus removed (breaking packaged conformance data; spec-kitty-events#380)

Ruled by the Operator on 25 December 2026 ("Ledger checks only"; "Require definition, we will not
support 12.x versions anymore"). The corpus's 266 cases pinned Core's 12.x lane machine over
Events 12 logs. Nothing reads them any more: the package no longer judges legality (#394, above),
and the events write service checks record form and continuity only and refuses Events 12 logs.

**What changed**

- **Removed from the package:** `conformance/status_transition_parity/` (the cases,
  `case.schema.json`, `unreachable.json` and its README), the loader module
  `spec_kitty_events.conformance.parity_corpus` (`load_parity_cases`, `load_unreachable`,
  `load_partial_unreachable`, `coverage`, `ParityCoverage`, `WRITE_REFUSAL_CODES`, `REASON_URNS`
  and `LEGAL_EDGES`, the 12.x lane edge set), and the packaged
  runner `conformance/test_status_transition_parity.py`, which `pytest --pyargs
  spec_kitty_events.conformance` collected.
- **Removed from the repository:** the executable scenarios `PR-EVENTS-STATUS-TRANSITION-001` to
  `-003` and `-007`, and `scripts/conformance/generate_transition_parity.py`.
- **`Lane` removed** (`spec_kitty_events.Lane`, `spec_kitty_events.status.Lane`), with its
  generated schema `schemas/lane.schema.json` and that schema's page. The corpus was its last
  user (#396 and #382, above); the package now carries no closed lane vocabulary
  (`contracts/lane-vocabulary.md`).

**Unchanged:** every other conformance fixture, the `status_append` family and its runner, the
`status_diary` goldens and `diary.reduce`.

**Migration.** A consumer that imported `parity_corpus` or read the corpus files drops that use.
There is no replacement: Events no longer pins transition legality, which is Core's. A consumer
that imported `Lane` defines the names it needs itself or takes them from the applicable
lifecycle definition. Core at `8ac64c4e` imports `status.Lane` (`status_lanes.py:17`,
`tasks_transition_core.py:274` and one test, per #382's consumer search); its rebuild onto 13
(S1b) replaces those imports.

### Also in `13.0.0`: an optional `idempotency_key` row member; service-minted ids (additive; spec-kitty-events#418)

- **A new optional data member, `idempotency_key`.** A lane-transition, annotation or
  operational-fact row may carry it: the key a client sent with the write that produced the row,
  which the Events write service stores in every row of that write, so that a retry is recognised
  from the ledger alone. It is 1 to 128 of `A-Z a-z 0-9 . _ : -` (`diary.IDEMPOTENCY_KEY_PATTERN`,
  matched with `fullmatch`), absent when the client sent none, never null. In the producer contract
  it is a member of `data` of `lane.transitioned.v2`, `wp.innerstate.changed.v1` and
  `wp.fact.recorded.v1`, not a CloudEvents extension attribute.
- **Strict validators need a build that includes #418.** `OperationalFactRow`, the published
  `operational_fact_row.schema.json` and the producer contract's closed `data` schemas accept the
  member only from #418 on; an earlier strict validator refuses a row the write service stored under
  a key. They refuse a malformed key and an explicit null.
- **The key does not change the fold.** `diary.reduce` and `parse_diary` reduce a keyed row exactly as
  the same row without the key.
- **A malformed key reads as no key.** The tolerant readers (`StatusEvent.from_dict`,
  `InnerStateChanged.from_dict`, `operational_fact.read_fact` and so `parse_diary`) read a key that
  is not text of the published form (a number, null, empty, with a space, longer than 128
  characters) as no key, and the rest of the row and the ledger read.
- **Ids are minted by the write service.** From #418 the service mints every row's `event_id` (a ULID,
  increasing in append order under the ledger lock, not in `at` order); a client no longer sends one.
  The row format is unchanged: `event_id` is still a ULID, and a reader orders rows by
  `(at, event_id)` as before.

### Also in `13.0.0`: the hosted-product modules, their orphan event types and the strict profile removed (breaking API, accept and packaged-data boundary; spec-kitty-events#421)

The hosted SaaS product, its per-team Zeitgeist relay and Team Kitty are discontinued (Operator: "The
SaaS system is gone and will not be maintained any longer"). This release removes what served only
them, with no compatibility layer. The Operator ruled on 2026-12-26 that the collaboration, widening
and connector contracts go too ("Yes, all go"); that the seven event types whose only producer was
Core's removed sync emitter go; that `decision.resolved.v1` is replaced by a single
`decision.resolved.v2`; and that the strict journal profile goes, its loss accepted and documented
below ("Accept and document"). No replacement gate is added.

**Consumer search.** Core `src/` at `05e5bdcb` imports one removed name,
`zeitgeist_attrs.ZEITGEIST_ATTRS_MAX_BYTES` (`src/specify_cli/status/lifecycle_events.py:620`,
outside a `try`), and Core's consumer-contract test imports `strict.validate_strict_envelope`
(`tests/contract/spec_kitty_events_consumer/test_consumer_contract.py:138`). Core retires the
actor-email bound and drops the test in its 13.0.0 adoption; its `<13` pin protects it until then.
Core `src/` neither imports nor emits any of the seven orphan types (its one `ErrorLogged` mention,
`tasks_finalize.py:614-620`, calls an emitter that no longer exists). spec-kitty-tracker was not
checked (the repository answered 403); this repository's planning names it as an importer of the
connector reducer that #397 already removed. Charter was not checked.

**Removed modules and names** (module and top-level package):
- `zeitgeist_attrs` (`ZEITGEIST_ATTRS_MAX_BYTES`, `ZEITGEIST_ATTRS_MAX_KEYS`,
  `ZEITGEIST_ATTR_KEY_MAX_CHARS`, `VOLATILE_EVENT_TYPES`, `VolatileMoment`, `to_zeitgeist_attrs`,
  `from_zeitgeist_attrs`), `coordination_message`, `ops_invocation`, `harness_observation`,
  `work_observation`, `work_replay`, `connector` (including `ConnectorState`, `HealthStatus`,
  `ReconnectStrategy` and the `User*Connected` types), `collaboration` (the 14 multiplayer event
  types, `AuthPrincipalBinding`, `ParticipantExternalRefs`, `FocusTarget`, the `cli_to_saas` link
  types) and `build_lifecycle`.
- `WP_ASSIGNED`, `HISTORY_ADDED`, `ERROR_LOGGED`, `DEPENDENCY_RESOLVED` and their payload models
  (`project_lifecycle`); `MISSION_ORIGIN_BOUND` and `MissionOriginBoundPayload` (`lifecycle`).
- From `decision_moment`/`decisionpoint`: `DECISION_POINT_WIDENED`, `DecisionPointWidenedPayload`,
  `WideningChannel`, `TeamspaceRef`, `DefaultChannelRef`, `ThreadRef`, `ClosureMessageRef`,
  `WideningProjection` and `SummarySource.SLACK_EXTRACTION`. `ParticipantIdentity` moves to
  `decision_moment` (still exported at the top level) and models only `participant_id`,
  `participant_type` and `display_name`; `session_id` and `external_refs` are not modelled: a
  stored participant carrying them still reads (they are ignored) and re-dumping it drops them.
  Nothing refuses them, on read or on write.
- `strict`: `validate_strict_envelope`, `STRICT_PROFILE_ID`, `STRICT_ENVELOPE_KEYS`,
  `STRICT_EVENT_TYPES`, `STRICT_TIMESTAMP_RULES`, `FORBIDDEN_LEGACY_AGGREGATE_NAMES`, `SupportRow`,
  `SUPPORT_MATRIX`, `support_matrix_digest` and the packaged `support_matrix.json`.
- `ValidationErrorCode.UNKNOWN_EVENT_TYPE`, `UNSUPPORTED_SCHEMA_VERSION` and
  `FORBIDDEN_AGGREGATE_NAME`, which only the strict profile emitted. `PAYLOAD_SCHEMA_FAIL` stays in
  the enum but has no emitter in the package any more (the strict profile was its only one); the
  `envelope_invalid_payload_schema` class fixtures keep it as their class label, which the in-repo
  class verdict assigns.

**Changed membership.** `DECISION_POINT_EVENT_TYPES` loses `DecisionPointWidened` (four members at
#421; six in `13.0.0`, with #428's `DecisionPointDeferred` and `DecisionPointCanceled`);
`WP_LIFECYCLE_EVENT_TYPES` is `{WPCreated, ReviewerSelfApproval}` (it loses `WPAssigned`,
`HistoryAdded`, `ErrorLogged` and `DependencyResolved`), and `CANONICAL_LIFECYCLE_EVENT_TYPES`
with it.

**Removed event types.** `validate_event` raises `ValueError` ("Unknown event type") for
`HarnessObservation`, `WorkObservation`, `CoordinationMessage`, `OpsInvocationStarted`,
`OpsInvocationCompleted`, the connector and user-connection types, the 14 collaboration types,
`DecisionPointWidened`, `WPAssigned`, `HistoryAdded`, `ErrorLogged`, `DependencyResolved`,
`MissionOriginBound`, `BuildRegistered` and `BuildHeartbeat`. Their JSON Schemas and schema pages
are removed (the docs' collaboration family goes), and `persistence.append_event` refuses them as
unregistered. The producer registry drops `harness.observed.v1` and `work.observed.v1` and replaces
`decision.resolved.v1` with `v2` (35 types at #421; 37 in `13.0.0`, with #428's
`decision.deferred.v2` and `decision.canceled.v2`).

**Reading old rows.** A stored row of a removed type is read as written: the upcaster passes it
through unmapped (`UNREGISTERED_TYPE`; strict use raises it) and the status-diary reader and the
Events services skip it as a non-lane row. It is no longer validated.

**`decision.resolved.v1` is removed and replaced by `decision.resolved.v2`** (Operator ruling,
2026-12-26: one `v2` in 13.0.0, `v1` removed). `v2` narrows the interview resolution:
`closure_message` is `null` only, `summary.source` no longer takes `slack_extraction`, and a
participant models only `participant_id`, `participant_type` and `display_name`: `session_id` and
`external_refs` are not modelled, so they are ignored on read and dropped on re-dump, not refused.
`DecisionPointResolvedInterviewPayload` changes the same way, so `validate_event` refuses a stored
payload with a Slack closure message or a `slack_extraction` summary. Core's own writer never
produced either: it always wrote `summary: null`, `actual_participants: []`,
`closed_locally_while_widened: false` and `closure_message: null`. `closed_locally_while_widened`
stays a boolean because Core still writes it.

What a stored decision row meets depends on its form. Core wrote decision rows in the legacy form
(`{event_id, at, event_type: "DecisionPointResolved", payload}`), without `definition`; at #421 the
upcaster mapped such a row to `decision.resolved.v2`, and in `13.0.0` it refuses it (below). A row
already in CloudEvents form with `type`
`org.open-kitty.decision.resolved.v1` is not refused by the upcaster, which passes it through as
`ALREADY_CLOUDEVENT`, but `validate_cloudevent` reports it `UNREGISTERED_TYPE`. With #428 (#402, in
this release: "the four decision-envelope rows", above) the same `v2` gains a required `definition`
and a ULID `mission_id`, and stored legacy `DecisionPointResolved` rows without `definition` (what
Core wrote) are refused under the Events 12 refusal (`EVENTS_12_LOG`), so such a row is no longer
mapped to `v2`. This package records no migration of those rows; Core's handling is close-and-keep for
pre-S1b Missions ([open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)),
and Core's 13.0.0 adoption is expected to write `v2` only, through the service.

**Packaged data.** `load_fixtures` no longer accepts the categories `collaboration`, `connector`,
`harness_observation`, `zeitgeist_attrs` and `work_observation` (it raises `ValueError`); the wheel
no longer ships their fixtures (78 of them `zeitgeist_attrs` codec documents), the
`class_taxonomy/envelope_strict_journal/` and `cutover_boundary/rejected_by_strict_profile/`
fixtures, or the decision-widening and orphan-type fixtures. The upcast corpus is regenerated (310
cases): the cases that used `HarnessObservation`/`WorkObservation` as carriers now use
`ProjectInitialized` and `MissionReopened`, and because conformance case names carry a running
index, 117 case files are renamed (with their `case` member) and 45 removed, against the corpus
before this change. Scenario promises `PR-EVENTS-ENVELOPE-007` and
`PR-EVENTS-COMPATIBILITY-002` are retired.

**What the strict profile enforced, and what holds now.** No check below is enforced by any
package API any longer; for each, what still holds:
- *Naive timestamps.* The profile refused an envelope `timestamp` without an offset. Now: the
  upcaster refuses a non-RFC 3339 time with `INVALID_TIME` when it maps a row; `Event` itself
  accepts a naive `datetime`.
- *Legacy aggregate prefixes and event names* (`feature/`, `feature_catalog/`; `FeatureCreated`,
  `FeatureClosed`). This reverses the earlier re-homing of the prefix rule. Now: nothing refuses
  the prefix (the upcaster maps any prefix to `subject`); a legacy event name is unregistered, so
  the upcaster passes it through (`UNREGISTERED_TYPE`) and `persistence.append_event` refuses it.
  Legacy *keys* are still found by `forbidden_keys.find_forbidden_keys`.
- *The closed envelope key set.* Now: the upcaster refuses an unknown transport-envelope member
  (`UNEXPECTED_MEMBER`); `Event` ignores unknown keys.
- *All 14 envelope keys present* (`STRICT_ENVELOPE_KEYS`, nullable ones as an explicit `null`,
  defaulted ones such as `schema_version` and `data_tier` written out). Now: `Event` fills defaults
  and accepts an absent nullable, and so does the upcaster; a row missing one of the members that
  mark a transport envelope (such as `build_id`) is not recognised as one (`UNRECOGNISED_ROW`).
- *The 26-type allowlist* (`STRICT_EVENT_TYPES`). Now: every type `validate_event` registers
  passes; there is no narrower admitted set.
- *The `3.0.0` pin.* Producers keep emitting `schema_version="3.0.0"`; the upcaster maps only a
  `3.0.0` transport envelope (`UNSUPPORTED_SCHEMA_VERSION`). `validate_event` does not check it.
- *Unknown event types.* Still refused on write (`persistence.append_event`) and by
  `validate_event` (`ValueError`).

The standing sections "Canonical On-Wire Policy" through "Quick Reference" (except "Cross-Repo
Release Gates") and "Local-CLI compatibility vs TeamSpace ingress validity (5.0.0)" below describe
the strict profile and the TeamSpace ingress; they are kept as history.

**Migration.**
- **Core** drops `ZEITGEIST_ATTRS_MAX_BYTES` and its `strict`/`ConflictResolution` consumer checks
  when it adopts 13.0.0. Its three breaks from this change (the `ZEITGEIST_ATTRS_MAX_BYTES` import,
  `strict` in its consumer-contract test, and its stored legacy decision rows) are tracked in
  [open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581); for the
  legacy decision rows, Core's handling is close-and-keep for pre-S1b Missions.
- **Any other caller** of a removed name has no replacement in this package. A caller that wants
  a fail-closed envelope gate composes it from `validate_event`, `find_forbidden_keys` and the
  upcaster's strict use.

## `12.0.0` — event identifiers move to `org.open-kitty` (breaking, no alias)

`12.0.0` (spec-kitty-events#334; operator decision 2026-12-15) is a SemVer major. The
`spec-kitty.ai` domain is gone and the project moved to the Open Kitty organisation, so the two
domain-derived identifiers of the CloudEvents contract move to `org.open-kitty`. The envelope
`schema_version` is unchanged (`3.0.0`). The release also ships `11.5.1` (#298), which was set on
`main` but never tagged: read the `11.5.1` section below as well if you move from `11.5.0`.

### What changed

Breaking:

- **Event `type`s.** Every registered CloudEvents `type` `ai.spec-kitty.<name>.v<N>` is now
  `org.open-kitty.<name>.v<N>`, and the registry's `type_prefix` is `org.open-kitty`.
- **The `dataschema` base.** `urn:ai.spec-kitty:schema:` is now `urn:org.open-kitty:schema:`, in
  the registry, the composed row schemas and the `type`/`dataschema` patterns of the write and
  read envelope profiles (`envelope.schema.json`, `envelope.read.schema.json`).
- **No alias.** The decoder and validators refuse an event carrying an `ai.spec-kitty.*` type:
  `validate_cloudevent` reports `UNREGISTERED_TYPE`, and the Java binding's `Contract.entry`
  finds no entry. The bare envelope profiles reject the old `type` and `dataschema` by pattern.
- **The legacy `3.0.0` upcast** now produces `org.open-kitty.*` types and
  `urn:org.open-kitty:schema:` URNs; its input lines carry no prefix, so they upcast unchanged.

Unchanged: the payload (`data`) contracts and their field names, the event names and versions
after the prefix, the envelope `schema_version`, the legacy `3.0.0` row format that core's local
ledgers hold, and the Java package names.

### Why major

The `type` and `dataschema` values are the contract's identity: a consumer routes and validates
by them. Every producer and every consumer of the CloudEvents profile moves its accept/reject
boundary, and an event that `11.5.0` accepted is refused by `12.0.0`. The operator chose a clean
swap for this release, with no read-time alias or upcaster for the old values.

### Migration

- **Producers** emit `org.open-kitty.<name>.v<N>` and `urn:org.open-kitty:schema:<name>.v<N>` in
  the same release as their move to `12.0.0`.
- **Consumers** pinned below `12` (core pins `spec-kitty-events>=11.5.0,<12`) are not moved by
  this release; moving the pin is a deliberate change, made together with the producers it reads.
- **Stored CloudEvents** carrying the old identifiers fail closed under `12.0.0`. Rewrite each
  stored event's `type` and `dataschema` prefix before reading it with this version. Core's local
  ledgers hold legacy `3.0.0` rows without a prefix and need no rewrite.
- **Validators of the bare envelope profiles** take the new files from this release.

### Unaffected

Code that reads core's legacy `3.0.0` ledger rows through `diary.reduce`, `status.reduce` or the
upcaster's input side; the payload models and their schemas; and the services, whose assets
carry no event identifiers (`service-v0.1.0-rc.4` is consistent with this release).

## `11.5.1` — `diary.reduce` reads only contract-typed `wp_id`, `release_runtime_claim` and scalars (patch by operator ruling)

`11.5.1` (spec-kitty-events#298; operator rulings 2026-11-29 and 2026-12-01) is a **patch**
release. `diary.reduce` (and `parse_diary`, `StatusEvent.from_dict`,
`InnerStateChanged.from_dict`) now refuses, with `DiaryError` or `ValueError`, rows the Events
contract does not type:

- a `wp_id` that is not a string, on a transition or an annotation (a number, boolean,
  `null`, list or object). `11.5.0` keyed a transition by the raw value and an annotation
  by `str(wp_id)`;
- a `delta.release_runtime_claim` that is not a boolean (`1`, `"yes"`, `0`, `""`).
  `11.5.0` read it with `bool()`. `true` releases the claim; `false` and `null` (read as
  absent) do not;
- a JSON float in a transition's `event_id`, `wp_id` or `at`, or an annotation's `wp_id` or
  `at`.

No conformant row reduces differently, so the operator ruled it a patch. A writer that emits
such rows breaks the contract and fixes its writer. A log that already holds such a row, which
`11.5.0` read, now fails as a whole with `DiaryError`: repair the row (write `wp_id` as a string
and `release_runtime_claim` as a boolean) before upgrading. The folds read `false` as no
release, although the `wp.innerstate.changed.v1` schema narrows the field to `const: true`. The write service's fold
(`command-cli`) refuses the same rows, so the two read identical logs.

## `11.5.0` — `validate_transition` and `reduce_status_events` follow core's edge graph (minor by ruling D4; breaking accept/reject boundary)

`11.5.0` (spec-kitty-events#237; #231 item 4.6; maintainer ruling D4) is a **minor** release.
`validate_transition()` and, through it, `reduce_status_events()` now admit exactly the
unforced edges of core's lane machine (`src/specify_cli/status/wp_state.py` at spec-kitty
`512567eee71e31bb39f580c4f7acf8b865e9d1b2`) plus the package's own initial edge
`None -> planned`. Force semantics and the guard checks (`review_ref`, `reason`, evidence,
the review-rejection family) are unchanged; `force=True` still bypasses the edge check.

Unforced edges removed from the package (each is now reported as
`Transition X -> Y is not allowed` and, in a log, recorded as a `TransitionAnomaly`):

- `for_review -> approved`
- `for_review -> done`
- `for_review -> in_progress`
- `for_review -> planned`
- `in_review -> for_review`
- `genesis -> blocked`
- `blocked -> blocked`

Blocked and canceled are now explicit per-state edges, as in core. Producers must force the
removed moves with a non-empty `reason`, and with a `review_ref` where required
(`for_review -> in_progress`), as core does; or route through `in_review` for approval and
completion. The write service is the write authority; the package mirrors it.

Three packaged conformance fixtures changed to stay core-valid:

- `wp-status-changed-unforced-for-review-to-in-progress-with-review-ref-valid` and
  `lifecycle-wp-status-changed-summary-done-valid` keep their ids and stay valid, but the
  events are now forced (with a reason).
- `zeitgeist_attrs/valid/wp_status_changed_done_drops_evidence.json` (manifest id
  `wp_status_changed_done_drops_evidence`) is rerouted: `payload.from_lane` and
  `expected_attrs.from_lane` change from `for_review` to `in_review`; same id, still valid
  and unforced. Zeitgeist consumers' golden `expected_attrs` change with it.
- The unforced forms of the first two are registered as invalid, `min_version` `11.5.0`:
  `wp-status-changed-unforced-for-review-to-in-progress-with-review-ref-invalid` and
  `wp-status-changed-unforced-for-review-to-done-invalid`.

Also additive: `spec_kitty_events.status_log` exports the encoder refusal classes
`IntegerTooLarge`, `NonStringKey` and `UnsupportedValue` (subclasses of `StatusRowRefused`).

**Release classification.** Minor by ruling D4, although the unforced edge set narrows.
This is a **breaking accept/reject boundary**: envelopes that `11.4.0` accepted (for
example an unforced `for_review -> done`) are now rejected. It is a recorded exception to
`contracts/versioning-and-compatibility.md` (which classifies "previously-accepted envelope
rejected" as breaking), approved by the maintainer (ruling D4, 2026-11-09) and the operator
(DM-01M758AR, "Full D4"). Reason: the package mirrors core's write authority, and core
requires `force` on these edges (cf. core #6514). It supersedes the `10.5.2` "consumers MUST
NOT require force" guarantee for `for_review -> in_progress`. The changelog fragment is filed
under `Breaking`; precedent: `8.2.1` shipped a breaking entry without a major.

**Consumer impact beyond writers.**

- `spec_kitty_events.conformance.validate_event("WPStatusChanged", ...)` runs
  `validate_transition` and now rejects these unforced moves.
- `reduce_lifecycle_events` delegates to `reduce_status_events` and is affected too.
- Historical append-only logs that hold these unforced moves (they exist in real mission
  logs) now reduce differently in `reduce_status_events`: the event becomes a
  `TransitionAnomaly` and the WP stays in its earlier lane. `diary.reduce` /
  `spec_kitty_events.status.reduce` (the reducer core uses) applies no edge check and is
  unchanged, so the two package reducers can now disagree on such history. `force=True`
  applies to new events only; existing history cannot be rewritten.
- Whether spec-kitty-saas ingress validates `WPStatusChanged` with `validate_event` or reduces
  with `reduce_status_events` is not verifiable from this repo. Consumers must pin `11.5.0`
  deliberately, and the central CLI-SaaS contract
  (`spec-kitty-saas/contracts/cli-saas-current-api.yaml`) must record the narrowed
  acceptance (follow-up: #258).
- Encoder (`spec_kitty_events.status_log`): oversized integers now raise `IntegerTooLarge`
  instead of `NonFiniteNumber`; `NonStringKey` is a deliberate narrowing (core's
  `serialize_event_line` coerces `int`/`float`/`bool`/`None` keys through `json.dumps` and
  writes the row, as the `11.4.0` encoder did; unreachable from `json.loads`); and on 3.11+
  the session-duration bytes for some malformed timestamps change (the 3.11 `fromisoformat`
  port is used everywhere, core-exact).

### Also in 11.5.0: the optional `profile_source` key on the structured status actor (additive)

`diary.decode_actor`, which every status read goes through (`parse_diary`, `reduce`,
`reduce_parsed`, `materialize`, `StatusEvent` / `InnerStateChanged` `from_dict`), accepts
the structured actor `{role, profile, tool, model}` as before, **or** those four keys plus
`profile_source` (spec-kitty-events#263; core open-kitty/spec-kitty#6721, #6400).
`profile_source` says where `profile` came from: one of `invocation`, `flag`,
`agent_string`, `wp_frontmatter`, or `null`, and it is `null` exactly when `profile` is
`null`. The rule is core's `specify_cli.status.models.decode_actor`. Everything else stays
fail-closed: an unknown key, an unknown source, a non-string source, a source without a
profile and a `null` source with a profile raise `ValueError` (a `DiaryError` in a
reduction). The decoded 5-key dict keeps all five keys; the reduced snapshot still records
the actor's `tool` (else `role`), so a 5-key row reduces exactly like its 4-key form.

The producer contract follows: the `actorbinding` member of `lane.transitioned.v1` and
`wp.innerstate.changed.v1`, and the registry's lifted `actor` `legacy_schema` of both
types, gain the optional `profile_source` member with the same vocabulary and the same
null rule (`dependentSchemas`); the composed write, read and legacy schemas are
regenerated. The Python and Java CloudEvents validators read these files, so both
bindings accept an upcast 5-key row. The `dataschema` URNs and `registry_version` (`1.1.0`)
are unchanged: the member is optional and a 4-key binding is valid as before.
`StatusTransitionPayload.actor` stays an open `Union[str, Dict]` (its description now names
the fifth key); tightening it would refuse dict actors it accepts today.

New fixtures: the producer rows `rows/valid/lane.transitioned.v1.profile_source.json` and
`rows/valid/wp.innerstate.changed.v1.profile_source.json`;
`rows/invalid/lane.transitioned.v1.profile_source_unknown.json` (`enum`),
`…profile_source_without_profile.json` and `…profile_source_null_with_profile.json`
(`anyOf`); `rows/invalid/wp.innerstate.changed.v1.profile_source_without_profile.json`
(`anyOf`); `rows/legacy_invalid/lane.transitioned.v1.profile_source_unknown.json`; the
status-diary replay golden `status-diary-replay-with-profile-source` (and `-output`),
`min_version` `11.5.0`; and eleven upcast corpus cases (`edge/structured-actor-profile-source*`,
`cli/lane.transitioned.v1.profile_source`, `cli/wp.innerstate.changed.v1.profile_source`, `diary/status_diary_with_profile_source.00[1-6]`).
No existing fixture or corpus case changes. The packaged gate
`spec_kitty_events.conformance.test_status_actor` pins that the decoder and the
`actorbinding` and legacy actor schemas give the same verdict on every structured actor in those fixtures.

**Release classification.** Additive: every actor `11.4.0` accepted is still accepted with
the same result; only actors it refused are now accepted. It is a **forward-compatibility
boundary for logs**, though: a reader on `11.4.0` or earlier (or on an older copy of the
producer-contract schemas) refuses a 5-key row and fails the whole reduction. Committed
status logs are shared across clones, so a writer must not emit `profile_source` until
every reader of those logs is on `11.5.0`; core does this with an explicit
`spec-kitty-events` floor bump in #6721 rather than a capability probe. The events-domain
services (`service-v*`) mirror core's decoder at `service/core-pin.json` and keep their
own gate (`command-cli` refuses to write the 5-key actor, `event-log` reads only the
4-key one); they move on their own line.

### Also in 11.5.0: a `ledger_append` refusal over an existing ledger (additive)

New fixture: `ledger_append/invalid/invalid_payload_existing_ledger.json` (manifest id
`ledger-append-invalid-payload-existing-ledger`, `min_version` `11.5.0`, the release that adds it;
the behaviour it pins has held since `append_event` shipped in `10.8.0`). It appends the
`invalid_payload` input over the well-formed ledger `{"prior": 1}\n` and pins
`LedgerValidationError` with the ledger left byte-identical (#279). Until now every validation
refusal started from an absent file, so a binding that opened, truncated or rewrote the ledger
before validating passed them all. The packaged runner `test_ledger_append` also checks each
document's keys against the fixture README and that every `LedgerTornTailError` document carries
a torn ledger (#280).

**Release classification.** Additive: no validator, schema or accept/reject boundary moves, and
the Python reference already behaves this way. A second binding that writes before it validates
now fails the new document; that is the contract it was already held to.

### Also in 11.5.0: a later claim owns the claim triple over any earlier annotation (behavioural fix)

`diary.reduce_parsed` folds annotations after every transition. Since spec-kitty#7794 (#299),
an earlier `release_runtime_claim` has not cleared the slots a later real `planned -> claimed`
wrote. Since #297, no earlier annotation of any kind overrides them, and the rule covers
every claim-triple write (`agent`, `shell_pid`, `shell_pid_created_at`).

The order is `(at, event_id)`. On an equal `at` only a string transition id is compared, and
any other id orders before the annotation. When a real (non-seed) transition after the
annotation wrote any slot of the triple, the annotation's own triple replants are skipped,
and that later claim owns the triple. Example: `{agent: stale}` at t4, then a claim by codex
with pid 222 at t5. This reduced to `agent=stale, shell_pid=222` and now reduces to
`agent=codex, shell_pid=222`.

Unchanged:
- An annotation ordered after the claim.
- An annotation with no later claim.
- Every slot outside the triple.
- Seed restatements, which never take ownership.

A slot that a partial later claim did not write keeps the value the transitions left (#316).

New and changed fixtures:
- The `status-diary-replay-claim-release-order` replay and its golden output gain WP03, an
  agent replant before a later claim (`codex`/444).
- Upcast cases `status_diary_claim_release_order.008` and `.009`.
- The service's fold-differential corpus now also compares claim slots. It is not packaged.

**Release classification.** This is a fix with no schema, envelope or accept/reject change.
The reduced claim triple changes only for logs where an annotation's claim-triple write is
ordered before a later claim. The old result paired one claimant's agent with another's pid.
Core's tested flows write no such log (#313), though the shape is reachable through
`move-task --agent/--shell-pid` and the runtime-state backfill.

**Second bindings.** A reducer binding must order every annotation's claim-triple writes
against the claim writes, as `_later_claim_writes` and `_apply_annotation_delta` do. The
write service's `AnnotationFold` is the Java reference. Such a binding must pass the updated
replay golden.

### Adopting 11.5.0

- **Writers and replayers of status events:** audit moves out of `for_review` other than
  `-> in_review`, `-> blocked` and `-> canceled`, and `genesis -> blocked`/`blocked -> blocked`;
  send them with `force=True` and a reason, or fix the lane path.
- **Status readers (core, SaaS, tools that reduce `status.events.jsonl`):** take `11.5.0`
  before any writer emits `profile_source`; a reader that inspects the actor dict must
  allow the fifth key. **Writers:** emit `profile_source` only once every reader of the log
  has `11.5.0` as its floor, and never a source without a profile.
- **Conformance consumers:** refresh the three fixtures above (including the Zeitgeist golden `expected_attrs`) and register the two new invalid
  ones; the Java binding has no transition validator and is unaffected beyond its version.
  Also register the #263 fixtures listed above (seven producer rows, the
  `status-diary-replay-with-profile-source` pair and the eleven upcast corpus cases); the Java
  binding runs the corpus cases. A `ledger_append` binding registers
  `ledger-append-invalid-payload-existing-ledger` (#279).
- **Status readers that inspect `agent` / `shell_pid`:** a claim-triple annotation ordered before
  a later claim no longer shows through it (#7794, #297). Refresh the
  `status-diary-replay-claim-release-order` pair and the two new upcast cases.

## `11.4.0` — the events-side write core: status-row encoding and status-transition parity (minor)

**Never tagged.** `11.4.0` was set on `main` but never tagged or published; its changes first
ship in a release as `11.5.0`, together with the `11.5.0` entry above (#196). A consumer that
pinned a `main` SHA at `11.4.0` under the programme's SHA pins already has them. The
`min_version` `11.4.0` fixtures are unchanged.

`11.4.0` (spec-kitty-events#160, #161 and #155, the events-side write core) is a
**minor** release, and it is **additive**: no existing model, envelope, schema, fixture or
reducer changes its accept or reject boundary. Every envelope that was accepted before is
still accepted and every one that was rejected is still rejected. The on-wire envelope
schema stays `3.0.0`, `validate_strict_envelope` still requires it, and the
`status.py` and `diary.py` modules are unchanged since `11.3.0`, so the status diary's
order and folding are unchanged.

What is new:

- **`spec_kitty_events.status_log`**, the public Python reference for one
  `status.events.jsonl` row: `sanitize_status_row()` (recursive PII removal, then session
  timestamps replaced by their integer-second duration) and `encode_status_row()` (the
  sanitized row as core-compatible ASCII JSON plus one LF). Two protocol rules deliberately
  diverge from core: a non-finite number is refused instead of being written as
  `NaN`/`Infinity`, and mixed naive/aware session times are refused with a named error
  instead of leaking core's `TypeError`. The refusals are `StatusRowRefused`,
  `NonFiniteNumber` and `SessionTimesNotSubtractable`.
- **Interpreter-independent session-timestamp parsing.** `status_log` parses
  session timestamps with CPython 3.11's exact `datetime.fromisoformat` grammar on
  every supported interpreter. Python 3.11+ calls `fromisoformat` after the shared
  shape normaliser, exactly as before; Python 3.10 (the declared floor) uses an
  internal port of that grammar whose oracle is the same CPython 3.11 vector set as
  the Java `PyIsoDateTime` binding
  (`service/domain-model/src/test/resources/pyisodatetime/vectors.json`). On 3.10,
  basic-format dates (`20260101`), ISO week dates (`2026-W01-1`), hour-only (`+05`)
  and second/fraction offsets, reduced precision, comma fractions and any
  single-character date/time separator now yield the same `session_duration_s` that
  core's 3.11 interpreter writes, so the encoded bytes no longer depend on the
  interpreter version.
- **The `status_append` conformance family**
  (`conformance/fixtures/status_append/`, 20 valid and 5 invalid cases): each document pairs
  an input row with the exact line the writer must produce, or with the refusal it must
  raise and the core behaviour the protocol deliberately diverges from.
  `scripts/conformance/generate_status_append.py` generates the lines from the pinned core
  commit and `--check`s the committed cases without writing.
- **The status-transition parity corpus**
  (`conformance/status_transition_parity/`, 266 cases): language-neutral `(prior log,
  tasks files, request) -> outcome` documents for the lane authority (`domain`), the edge
  write bodies (`edge`) and replay, fold, persistence and acknowledgement over HTTP
  (`service`). `oracle: core` documents are generated by running core at pinned
  `512567eee71e31bb39f580c4f7acf8b865e9d1b2`; the hand-written documents are
  `oracle: protocol`. `unreachable.json` records the guard reasons no wire request can
  reach. `scripts/conformance/generate_transition_parity.py` regenerates the corpus and
  `--check`s it, and `service.yml`'s `write-core-parity` job runs that drift check.
  A unit may carry the optional `implementationEvidencePresent` (boolean or null), and the
  packaged `case.schema.json` is closed (`additionalProperties: false`) on the unit, so a
  consumer that validates against its own copy of the schema from an earlier release rejects
  the five cases that use the key: refresh that copy from this release. `unreachable.json` no
  longer carries a `partial` entry for `implementation_evidence_required`; the `partial`
  object may be empty or absent.
  Eight `wp-window-*` cases (`oracle: protocol`, #229) carry `policy_metadata.wp_window`, the
  window-opening record of core's `status-event-wp-window` contract: they pin that the write
  service appends the value as sent and never refuses on it, and that a retry whose value differs
  conflicts on its event id. They use only fields the case
  schema already allows; the package's event schemas keep `policy_metadata` an open object.

**Release classification.** Minor, because everything is additive: a new public module, a
new fixture family and a new corpus. Nothing is removed, renamed or retyped, so no consumer
of the existing event contracts needs a code change.

### Adopting 11.4.0

- **spec-kitty (core):** nothing is required for the event contracts. Widen the pin to
  `11.4.0` within the existing `<12` range when the write core's service is adopted; core
  keeps writing `status.events.jsonl` itself until then.
- **The write service and other writers of `status.events.jsonl`:** produce rows with
  `encode_status_row()` (or an equivalent port), and check them against the `status_append`
  family; the Java encoder in `service/command-cli` is held to the same bytes. On Python
  3.10 the encoder accepts core's 3.11 session-timestamp grammar, so rows written there
  carry the same `session_duration_s` as rows written on 3.11 and later. The
  status-transition parity corpus is the language-neutral acceptance set for the lane
  authority and its edge and service layers.
- **Java binding consumers:** the package version tracks the binding through
  `checkVersionMatchesPyproject`; rebuild `java/` against the version you pin. No binding
  contract changed.
- **Read-only consumers of envelopes and reducers:** nothing changes; the envelope profile,
  the strict schema version and the reduced shapes are the same as `11.3.0`.

## `11.3.0` — CloudEvents envelope profiles, the full type registry, the legacy-row upcaster and a Java binding (minor)

`11.3.0` (spec-kitty-events#92, step 2 of the Mission Write API, open-kitty/spec-kitty#6117)
is a **minor** release. It completes the non-normative CloudEvents contract that `10.5.0`
started. Every existing 3.0.0 envelope, payload and fixture that was accepted before is
still accepted, and every one that was rejected is still rejected. The on-wire envelope
schema stays `3.0.0`, `validate_strict_envelope` still requires it, producers keep
emitting it, and the status-diary reducer's order and folding are unchanged. ADR 0001 is
now Accepted with every question decided (2026-10-27).

What is new:

- **The full type registry.** Every type in `STRICT_EVENT_TYPES` (26) now has exactly one
  entry with a `transport` mapping from the 3.0.0 envelope. Eight types have no CLI legacy
  form and are new: `mission.started.v1`, `mission.completed.v1`, `mission.cancelled.v1`,
  `mission.closed.v1`, `mission.phase.entered.v1`, `wp.review.rolledback.v1`,
  `harness.observed.v1` and `work.observed.v1`. Their `data` schemas are pinned to the
  payload models. The lane type lifts its repeated members and publishes the `doing` to
  `in_progress` mapping. The registry now has 36 entries, and its `INTERIM` markers are
  lifted.
- **Two envelope profiles.** `envelope.schema.json` is the write profile: a ULID `id`, with
  `lamportclock` and `nodeid` required. The new `envelope.read.schema.json` is the read
  profile. It accepts clockless rows and legacy UUID ids, and it declares the 3.0.0
  envelope's remaining fields as extensions (`buildid`, `causationid`, `correlationid`,
  `projectuuid`, `projectslug`, `datatier`). `row_schema(type, profile=...)` and the
  committed `composed/read/` schemas compose the read profile.
- **`spec_kitty_events.cloudevents`.** It provides:
  - `upcast()` and `upcast_line()`, which read a legacy row as a CloudEvent. The supported
    forms are the 3.0.0 envelope, the diary lane and annotation rows, and the CLI
    lifecycle, decision, journal and retrospective rows.
  - `canonical_bytes()`.
  - `validate_cloudevent()`, a non-normative validator beside `validate_strict_envelope`.
  - `diary_row()`, the lane and annotation decode.

  The upcaster is deterministic, invents nothing and never rewrites a row. In permissive
  use, an unmappable row passes through with a named issue; in strict use, it raises
  `UpcastError`. The row-level contract is in `docs/architecture/cloudevents-envelope.md`,
  section 9.
- **The upcast corpus** (`producer_contract/fixtures/upcast/`). It holds 363 legacy lines,
  each with its context, expected outcome, issue codes and golden canonical CloudEvent. The
  packaged gate runs it, including equal reduced state for every status-diary replay
  fixture.
- **A Java binding** (`java/`, Java 25, not published). It reads the same registry, schemas
  and corpus in place and reproduces every golden byte for byte. `make test-java` runs it
  as part of `make test-full`.

**What moves inside the non-normative contract.** `10.5.0` allowed this contract to change
in a minor release. Three things change:

- The `dataschema` base is now `urn:ai.spec-kitty:schema:`, replacing the placeholder
  `https://schemas.example.invalid/spec-kitty/`. This changes every `dataschema`, every data
  schema `$id`, and the write profile's `dataschema` pattern.
- The lane data schema gains an optional `summary` member, which the 3.0.0 `WPStatusChanged`
  payload carries.
- `legacy_row_form_schema()` raises `RegistryError` for a type with no CLI legacy form.

This package knows of no released producer that writes the placeholder base. `10.5.0` required
producers to keep emission gated until each consumer validates, and no `4.0.0` row is
accepted on a live path. That is why the change is minor. A producer that does write the
placeholder base must switch to the URN.

`registry.json` moves from `registry_version` `1.0.0` to `1.1.0`. It gains `envelope_schemas`,
a `transport` block on every entry and the `transport_envelope` shape, and an entry's `legacy`
may now be `null`. A registry reader that assumed `legacy` is always an object must handle
`null`.

**Java binding note.** It uses Jackson 3 (`tools.jackson`), because json-schema-validator
3.x is built on it; the plan named Jackson 2.

**Release classification.** This is a minor release because the new types, schemas,
functions and corpus are additive, and only non-normative artifacts change. The major
release is the ADR 0001 Phase 4b cutover (`12.0.0`, in which strict accepts `4.0.0` beside
`3.0.0`). It is a separate change, and the later retirement of `3.0.0` is another major
(ADR question 3b).

### Adopting 11.3.0

- **spec-kitty (core):** bump the lock to `11.3.0` within the existing `<12` range (cf.
  open-kitty/spec-kitty#6602). No code change is needed until core adopts the shared
  reader. The core merge-driver change (ADR 0001, "Compatibility") still has to ship before
  any writer emits CloudEvents.
- **spec-kitty-saas:** nothing changes, because ingress still validates `3.0.0`.
- **Java consumers (Mission Status Read API, the write core):** build `java/` from source,
  and run its corpus test against the package version you pin.
- **Producers writing CloudEvents rows:** validate against `composed/rows/` (the write
  profile) and use the URN `dataschema`.

## `11.2.1` — one schema-version source, gate and build invalid fixtures (patch)

`11.2.1` changes no accept or reject boundary. `strict._REQUIRED_SCHEMA_VERSION` now reads
`lifecycle.SCHEMA_VERSION` (same value), and `GatePassed`, `BuildRegistered` and
`BuildHeartbeat` gain invalid conformance fixtures that pin behaviour the models already had.

### Adopting 11.2.1

- Nothing to change. Widen the pin to `spec-kitty-events>=11.2.1,<12` to run the new fixtures.

## `11.2.0` — decision-timeout producer row and RACI actor-id sentinels (minor)

`11.2.0` is additive. It adds one producer-row kind, `run.decision.timeoutexpired.v1`, and
exports two RACI actor-id sentinel constants; no existing accept boundary moves. The envelope
`schema_version` stays `3.0.0`, and the payload model `DecisionTimeoutExpired` is unchanged.

### What changed

- New producer-row registry entry, `data` schema, composed row and legacy schemas, and row
  fixtures for `ai.spec-kitty.run.decision.timeoutexpired.v1` (legacy discriminator
  `DecisionTimeoutExpired`).
- The row accepts what core's `TimeoutExpiredPayload` writes, so it is wider than the package
  payload in two places: `actor_id` may be null or absent (in `actor` and in each
  `escalation_targets` item), and `raci_snapshot` is any object. Both are pinned by a test;
  converging `actor_id` is #131, gated on core always setting it (open-kitty/spec-kitty#6445).
- New constants `HUMAN_IN_CHARGE_ACTOR_ID = "human-in-charge"` and
  `UNKNOWN_ACTOR_ID = "UNKNOWN"` (module `decision_significance`, re-exported from the package),
  with valid fixtures `significance_evaluated_sentinel_actor` and
  `decision_timeout_expired_sentinel_actors` (`min_version` `11.2.0`).

### Mapping rule for producers

R2 still refuses a null, empty or absent `actor_id`. A producer that resolves a RACI binding
with no `actor_id` maps it before emitting (operator ruling 2026-10-19):

- an inferred `human` binding gets `HUMAN_IN_CHARGE_ACTOR_ID` (the built-in `human-in-charge`
  agent profile, the human operator);
- any binding that cannot reasonably be attributed to the human operator (`llm` or `service`
  with no id) gets `UNKNOWN_ACTOR_ID`.

The sentinels are conventions, not validation: any other non-empty `actor_id` stays valid.

### Adopting 11.2.0

- Widen the pin to `spec-kitty-events>=11.2.0,<12`. Nothing else is needed unless you
  validate producer rows of this kind or import the sentinels.
- Producers writing the timeout row validate against
  `producer_contract/composed/rows/run.decision.timeoutexpired.v1.row.schema.json`.

## `11.1.0` — decision-significance events and lifecycle conformance breadth (minor)

`11.1.0` is additive. It adds two event types and fixtures; no existing accept boundary
moves, following the `6.1.0` new-event-type precedent. The envelope `schema_version` stays
`3.0.0`. `STRICT_EVENT_TYPES`, `MISSION_NEXT_EVENT_TYPES` and the support matrix are unchanged.

### What changed

- New event types `SignificanceEvaluated` and `DecisionTimeoutExpired`, with the models
  `RaciRoleBinding` and `ResolvedRaciSnapshot` (module `decision_significance`).
- New fixture categories `decision_significance` and `lifecycle` (valid, invalid, replay),
  with `min_version` `11.1.0` on the new decision fixtures.
- Test and fixture coverage: lifecycle invalid fixtures, a lifecycle replay golden, and
  `WPStatusChanged` lane and `summary` breadth (#62).
- The lifecycle replay golden pins existing reducer behaviour: an unknown event type is counted in `event_count` and changes no state.

### Adopting 11.1.0

- Widen the pin to `spec-kitty-events>=11.1.0,<12`. Nothing else is needed if you do not use the new types.
- Import the new types from `spec_kitty_events.decision_significance`.
- Every `RaciRoleBinding` needs a non-empty `actor_id`: the top-level `actor` and the nested bindings in `raci_snapshot` and `escalation_targets`. Null, absent or empty is refused (operator ruling; narrower than core's `RACIRoleBinding`, which allows None, e.g. inferred RACI defaults).
- `raci_snapshot` is typed as `ResolvedRaciSnapshot`, so a dict that is not a resolved RACI binding is refused (core types it `dict[str, Any]`).
- Consumers of the producer row `run.significance.evaluated.v1` see no change.
- The new types are not in `STRICT_EVENT_TYPES`, so `validate_strict_envelope` still rejects them as unknown (same as `ReviewerSelfApproval`).

### Deliberate difference from the producer row and core (R2)

The package requires a non-empty `actor_id` on `RaciRoleBinding`. Core's `RACIRoleBinding`
and the `run.significance.evaluated.v1` producer row both allow a null or absent `actor_id`.
A payload that core emits with a null `actor_id` is refused by this package. The producer row
is unchanged. A core follow-up must make core always set `actor_id` before adopting these models.

## `11.0.0` — decision reopen, core-shaped glossary contracts, optional envelope clock (breaking)

`11.0.0` is a SemVer major. It reconciles the package with what core actually writes
into its local ledgers (open-kitty/spec-kitty-events#120). The envelope `schema_version`
is unchanged (`3.0.0`); the wire envelope did not move, only what the package accepts and
how it folds. Fixtures added or rewritten for this release carry `min_version` `11.0.0`.

### What changed

Breaking:

- **Glossary payloads adopt core's emitted shapes.** All seven existing glossary payload
  models were renamed, retyped or reshaped. Old field names are not accepted beside the
  new ones (no aliases). See the field map below.
- **`SemanticConflictEntry` is removed** and `semantic_conflict_entry.schema.json` is
  deleted. `GlossaryFinding` (with `GlossaryConflictType`, `SenseRef`) replaces it.
  `ReducedGlossaryState` is re-keyed: term candidates by `term`, senses by
  `(scope, term_surface)`, clarifications correlated by `conflict_id`; the old
  conflict list is replaced by `semantic_checks` and `generation_blocks`.
- **`LOCAL_ONLY_EVENT_TYPES` is removed** from the package root and `__all__`, as 10.8.0
  announced. `from spec_kitty_events import LOCAL_ONLY_EVENT_TYPES` now raises `ImportError`.
- **`Event.lamport_clock` is optional** (`Optional[int]`, default `None`, `>= 0` when
  present), and `schemas/event.schema.json` no longer lists it as required. Code that
  reads `event.lamport_clock` as an `int` must handle `None`.
- **The DecisionPoint reducer allows the reopen deferred -> resolved** (an `invalid_transition`
  before). A reduced state now always carries `reopened_from_deferred` (a bool).

Additive:

- `StepCheckpointed` is registered (payload `StepCheckpointedPayload`, committed schema,
  conformance maps, member of `GLOSSARY_EVENT_TYPES`). The package now has one more event type.
- `spec_kitty_events.ordering.canonical_order_key` and `node_order_key`: one deterministic
  key `(1 if clocked else 0, clock or 0, timestamp, event_id)` for mixed clocked and
  unclocked streams. Every in-package ordering site uses it.
- `reduce_decision_point_records(records, *, strict=True)`, `DECISION_POINT_TERMINAL_REOPEN`
  (`{(deferred, resolved)}`) and `DecisionPointFoldError`: a read-side fold over the ledger
  records `append_event` writes.
- New anomaly kind `unfoldable_terminal_combination`.
- New packaged fixtures: core-shaped glossary records, `StepCheckpointed`, DecisionPoint reopen
  streams, `ordering/`, unclocked envelopes and `ledger_append` cases for full
  DecisionPoint envelopes and glossary records.
- Packaging fix: conformance fixtures that earlier wheels omitted (`ordering/`,
  `timestamp_semantics/`, `dossier/replay/canonical_output_snapshot.json`,
  `zeitgeist_attrs/README.md`) are now shipped, and `tests/test_wheel_contents.py` guards it.

### Why major

The glossary renames and type changes flip the accept/reject boundary for every glossary
producer and reader. The `lamport_clock` change widens the envelope contract. The reopen
changes what a previously-`invalid_transition` stream reduces to. The removal of
`LOCAL_ONLY_EVENT_TYPES` breaks every importer. No committed replay behaviour changed:
existing reducer goldens differ only by the added `reopened_from_deferred: false` key.

### Unaffected

Consumers that never touch glossary events, `lamport_clock` as a required int, the
reopen path or `LOCAL_ONLY_EVENT_TYPES`; the envelope wire format (`schema_version`
`3.0.0`); the strict profile, which still requires `lamport_clock`; every non-glossary
payload contract; and `GlossaryStrictnessSet`, which is unchanged.

### Unclocked envelopes

An envelope with `lamport_clock = None` is valid for local ledgers. It orders before all
clocked envelopes, by `(timestamp, event_id)`, matching ADR 0001's total order
(`total_order.order_key`, `contracts/total-order.md`), where every clockless row sorts
first. It is never concurrent with another envelope
and always forms a singleton group. It is **not** valid for the durable journal or
TeamSpace ingress: `validate_strict_envelope` still requires `lamport_clock`, and the
clock-required surfaces (`work_replay`, `WorkObservation`, `HarnessObservation`) refuse an
unclocked envelope with a clear error. `merge` raises on unclocked input. The exported
`status_event_sort_key` now returns the 4-tuple
`(1 if clocked else 0, lamport_clock or 0, utc_timestamp_iso, event_id)`, where the time part is the instant in UTC, instead of a 3-tuple.
`project_uuid` stays required.

### Decision reopen

One Resolved(deferred) plus one Resolved(resolved) for a decision fold to RESOLVED in
either file order, using the resolved event's answer and time. The reduced state sets
`reopened_from_deferred = True` and emits no anomaly. An Overridden is legal only after
the effective resolve. Any other multi-Resolved set (two deferred, deferred plus
canceled, three Resolved) reports `unfoldable_terminal_combination` for each extra, and
the first Resolved by the canonical key stands. An Overridden before the effective resolve
reports `invalid_transition`.
`reduce_decision_point_records` raises `DecisionPointFoldError` on the latter under
`strict=True`.

### Migration

**Producer (including core).**
- Write the full `Event` envelope for DecisionPoint events. `lamport_clock` may be omitted
  for local ledgers; keep it for the journal and TeamSpace.
- Build glossary records in the new shapes (field map below).
- Import glossary names from the flat `spec_kitty_events.glossary` module (there is no
  `glossary.events` submodule), using the `*Payload` names.
- Drop any `LOCAL_ONLY_EVENT_TYPES` import. Raise the pin to `>=11,<12`.

**Reader / projector.**
- Treat `lamport_clock` as optional; order with `canonical_order_key`. Update any code that
  unpacks `status_event_sort_key`, which now returns 4 elements.
- Do not pass unclocked envelopes to `merge` or `work_replay`.
- Read `ReducedGlossaryState` through its new keys:
  - `term_candidates[term]`
  - `term_senses[(scope, term_surface)]`
  - `checkpoints[step_id]`
- Read `ClarificationRecord.conflict_id`; its `semantic_check_event_id` may be `None`.
- Fold ledger records with `reduce_decision_point_records`. Accept `reopened_from_deferred`
  and the new anomaly kind.

**Binding author.** Implement the ordering key and the unclocked rules, then run the new
`ordering`, `decisionpoint` reopen, `glossary` and `ledger_append` fixtures.

### Glossary field map (old 10.8.0 -> new 11.0.0)

| Model | Old -> new |
|---|---|
| `GlossaryScopeActivatedPayload` | remove `scope_type`; add `run_id` |
| `TermCandidateObservedPayload` | `term_surface` -> `term`; `step_id` -> `source_step`; `actor` -> `actor_id`; remove `scope_id`, `step_metadata`; add `extraction_method`, `context`, `run_id` |
| `SemanticCheckEvaluatedPayload` | `conflicts` -> `findings` (`GlossaryFinding`); `severity` -> `overall_severity`; recommended action `pass` -> `proceed`; remove `scope_id`, `step_metadata`; add `run_id`, `blocked` |
| `GenerationBlockedBySemanticConflictPayload` | remove `conflict_event_ids`, `blocking_strictness`, `step_metadata`; add `conflicts` (`GlossaryFinding`), `strictness_mode`, `effective_strictness`, `run_id` |
| `GlossaryClarificationRequestedPayload` | remove `scope_id`, `actor`; add `run_id`, `conflict_id`; `semantic_check_event_id` is optional but never empty |
| `GlossaryClarificationResolvedPayload` | remove `mission_id`, `clarification_event_id`, `selected_meaning`; add `conflict_id`, `term_surface`, `selected_sense` (`SenseRef`), `resolution_mode`, `provenance`; `actor` is now an object (`actor_id`, `actor_type`, `display_name`) |
| `GlossarySenseUpdatedPayload` | remove `mission_id`, `scope_id`, `before_sense`, `after_sense`, `reason`; add `scope`, `new_sense`, `update_type`, `provenance`; `actor` is now an object |
| `StepCheckpointedPayload` | new: `mission_id`, `run_id`, `step_id`, `strictness`, `scope_refs`, `input_hash`, `cursor`, `retry_token` |
| `GlossaryStrictnessSetPayload` | unchanged |

The envelope `schema_version` is unchanged (`3.0.0`).

## `10.8.0` — local-ledger write contract; `LOCAL_ONLY_EVENT_TYPES` deprecated

`10.8.0` is a SemVer minor, additive. A new module, `spec_kitty_events.persistence`,
exports `append_event(event, path)`, the reference write path for a local JSONL ledger,
along with `build_record`, `serialize_record` and the `LedgerAppendError` /
`LedgerValidationError` / `LedgerTornTailError` refusals.
- It accepts a canonical `Event`, a flat dict carrying `event_type`, or a registered
  payload model.
- It validates fail-closed (`strict=True`) and refuses unknown types.
- It appends `json.dumps(record, sort_keys=True, ensure_ascii=True, allow_nan=False) + "\n"`
  with one `O_APPEND` write. For JSON-native records these bytes are identical to
  core's local fallback append.
- The new `ledger_append` conformance fixtures (min_version `10.8.0`) pin those bytes,
  so every binding is held to the same lines.

`LOCAL_ONLY_EVENT_TYPES` was **deprecated** in 10.8.0 and is removed in `11.0.0`. It stayed
exported, empty and silent (no runtime warning) through 10.x. `MissionReopened`,
`FollowUpRecorded` and `GlossarySenseUpdated` are canonical. The envelope
`schema_version` is unchanged. No existing export, schema or fixture changed, and
consumers that do not import `persistence` are unaffected.

**Core adoption:** core's guard also imports `spec_kitty_events.glossary.events`, which this
package does not provide, so core's `EVENTS_AVAILABLE` stays `False`. Core keeps its local
fallback until it drops or rewrites that import. The fallback's line bytes already equal
`append_event`'s for JSON-native records, and core's existing call shape `(event, path)` is
unchanged. This follow-up belongs to core.
(ledger-write-contract-seam; open-kitty/spec-kitty-events#118)

## `10.7.0` — mission-lifecycle event schema + fixture reconciliation

`10.7.0` is a SemVer minor, additive. Three mission-lifecycle events core emits now
have committed JSON Schemas and conformance fixtures: `MissionReopened` and
`FollowUpRecorded` (previously model-layer-only — no schema, no fixtures) are now
schema-backed, and a new `ReviewerSelfApproval` payload is modelled in the lifecycle
layer (`project_lifecycle`), mirroring the committed `producer_contract` row. No existing
event type, model, schema, or fixture changed; the package adds nothing it imports from
`spec-kitty`/`-saas`/`-tracker`/`-runtime`. Consumers on `10.6.0` are unaffected; the new
contracts gate from `10.7.0`. (mission-lifecycle-reconciliation; open-kitty/spec-kitty-events#119)

## `10.6.0` — subtask status vocabulary with terminal `skipped`

`10.6.0` is a SemVer minor, additive. `WPInnerStateDelta.subtasks` is now typed
`Mapping[str, SubtaskStatus]`, where `SubtaskStatus` is the active `Lane` values plus
`skipped` (the vocabulary the `wp.innerstate.changed.v1` schema already declared).
Readers that previously raised on a `skipped` subtask now parse and re-serialize it.
`not_applicable` is an input alias normalized to `skipped` at parse and never emitted.
`Status` now aliases `SubtaskStatus` (it aliased `Lane`); every previous value still
parses. `is_terminal_subtask()` treats `done` and `skipped` as terminal. The on-wire
envelope version stays `3.0.0`; no schema file changed.

## `10.5.3` — packaged total-order contract copy re-synced

`10.5.3` (spec-kitty-events#110) is a packaging patch. The total-order contract
shipped inside the wheel (`spec_kitty_events/producer_contract/total-order.md`) is a
byte-for-byte copy of the canonical `contracts/total-order.md`; a documentation fold
(#108) updated the canonical file's ADR-0001 back-reference to "Accepted" but not the
packaged copy, so the two drifted. This release re-syncs the copy. No validator,
schema, fixture or behaviour change; the envelope schema stays `3.0.0`.

## `10.5.2` — review-ref-gated rewinds documented in the status contract

> Partly superseded by `11.5.0`: `for_review -> in_progress` is no longer force-exempt and
> now needs `force=True` (with a reason and a `review_ref`). `in_review -> in_progress` and
> `approved -> in_progress` are unchanged.

`10.5.2` (spec-kitty-events#48) is a documentation and contract-clarification patch.
The `-> in_progress` rewinds from `for_review`, `in_review` and `approved` form a
second family, separate from the review-rejection family (`* -> planned`). They are
force-exempt: `force` is neither required nor needed, and consumers MUST NOT require
it. They are gated on a non-empty `review_ref`, which is required whether or not the
event is forced. A missing or blank `review_ref` yields a violation containing
`requires review_ref`. Forcing a rewind skips the status diary's `from_lane`
continuity check, so a stale forced `approved -> in_progress` could reopen a WP that
is already `done`; keeping the edges unforced keeps that check in force.

No validator change and no reducer behaviour change; the envelope schema stays
`3.0.0`. Nine conformance fixtures pin the family. The `10.5.1`, `10.4.x` and `#69`
rulings, `force`, and the Lamport `reduce_status_events` path are unchanged.

## `10.5.1` — status-diary reducer: a real departure from `approved` outranks a clock-ahead approval

`10.5.1` (spec-kitty-events#101, for open-kitty/spec-kitty#4941) is a patch-level
behaviour change to `spec_kitty_events.diary.reduce` / `reduce_parsed`. The
snapshot shape and the envelope schema `3.0.0` are unchanged; only lane and
verdict values on certain clock-skewed logs differ. When a WP's real
`approved -> …` departure (a reviewer's `approved -> in_progress` rejection, or
an `approved -> done`) carried an earlier `at` than the `in_review -> approved`
approval it left — a reviewer whose clock ran ahead, or a teammate's approval row
arriving through `git pull` and the status-log union merge driver, which also
orders by `at` — the reducer sorted the departure before its own approval. At
that position the WP was still `in_review`, so arm-(ii) `from_lane` continuity
dropped the departure as causally stale and the stale-looking approval won: a
rejection recorded after an approval was silently lost and the WP stayed
`approved`. Now a non-seed departure from `approved` has its **sort** `at` lifted
to the `at` of the approval it followed (`_order_transitions` /
`_approved_departure_sort_at`), pairing each WP's departures to its approvals in
`(at, event_id)` order, so the departure sorts after its approval and arm (ii)
applies it. The stored `at` is never changed.

This generalises the `10.4.6` (spec-kitty-events#87) equal-`at` tie-break to the
later-`at` case; the equal-`at` behaviour and the un-skewed case are unchanged
(the lift is a no-op whenever no approval is later than its departure). The
`10.4.5` (spec-kitty#6061), `10.4.4` (spec-kitty#6058), `10.4.3`
bare-sibling (spec-kitty-events#81) and `#69` `from_lane`-continuity rulings,
real-against-real arbitration, `force`, seedless logs and the Lamport
`reduce_status_events` path are all unchanged. Consumers whose logs contain a
departure from `approved` recorded under clock skew may need to re-materialize
snapshots to pick up the corrected lanes.

## `10.5.0` — producer row schemas, the producer registry and the total order

`10.5.0` (spec-kitty-events#92, step 2 of the Mission Write API; open-kitty/spec-kitty#6185
needs it) is a **minor**, additive release. No existing contract changes: every envelope,
payload and fixture that was accepted before is accepted now, and every one that was
rejected is rejected. The on-wire envelope schema `3.0.0` is unchanged, and
`validate_strict_envelope` still requires it. Nothing here is a reducer change.

What is new:

- **`spec_kitty_events.producer_contract`**: a registry of the 27 row kinds the Spec Kitty
  producer emits (`ai.spec-kitty.<name>.v1`), one self-contained JSON Schema (2020-12) per
  kind for the CloudEvents `data` member, a minimal envelope schema for rows the producer
  writes, and loaders. `row_schema()` composes the schema of a whole CloudEvents line of one
  type; `legacy_row_form_schema()` composes the schema of the persisted legacy line from the
  same data schema and the registry's lifted members, so no schema is authored twice.
- **Producer conformance fixtures** under `producer_contract/fixtures/rows/`: valid
  CloudEvents lines with their legacy rows, invalid lines that each pin the path and keyword
  they must fail on, and invalid legacy lines.
- **`spec_kitty_events.total_order`** and `contracts/total-order.md`: the total order over
  rows in CloudEvents form (Lamport clock, then time, then id, then source; clockless rows
  first), a reference implementation, and thirteen fixtures (the nine worked examples of
  #6185 and four edge cases).
- Packaged tests, so `pytest --pyargs spec_kitty_events.conformance` runs both fixture sets.

What this release does not do, and #92 keeps: the envelope validator and the upcaster for
legacy rows, the legacy fixture corpus, the full type registry, a Java binding, the reducer
sort-key switch, and the `3.0.0` to `4.0.0` envelope cutover with its major release.

**Status: non-normative.** The schemas, the registry and the order are published ahead of
the cutover release of ADR 0001 (Accepted 2026-10-15; the cutover is not yet released). No consumer or producer gates on them:
`schemaversion` `4.0.0` is the CloudEvents form and the strict profile does not accept it.
Per the versioning contract a new event type is additive, and a minor version does not
make an unknown type safe for every consumer: a producer must keep emission of these types
gated until each intended consumer can validate it.

**Interim choices, awaiting maintainer confirmation.** They come from the spec-kitty
operator for #6185: the type prefix `ai.spec-kitty`; ordering option C with `source` as the
final tie-break; ULID-only ids for new events; snake_case `data` members; `actor` and
`executionmode` as extension attributes; `.vN` new-type versioning; the type names and
lifted members; and a placeholder `dataschema` base URI
(`https://schemas.example.invalid/spec-kitty/`) kept in one registry field until a domain
the project controls is named. The prefix and the base are part of every type string and
`dataschema`, so changing either after emission is breaking.

**Between this release and the cutover** the schemas, the registry and the order are
non-normative and may change in a minor release, announced in `CHANGELOG.md`; only the
cutover release fixes them. Consumers should pin the exact version they validated against.

**Roles.** Producers: nothing changes until you choose to emit; the schemas are the
contract to write against. Consumers: nothing changes; the `3.0.0` and diary readers and
the reducer are untouched. Local-CLI compatibility is not weakened.

## `10.4.6` — status-diary reducer: an equal-`at` `approved -> done` settles its approval

`10.4.6` (spec-kitty-events#87) is a patch-level behaviour change to
`spec_kitty_events.diary.reduce` / `reduce_parsed`. The snapshot shape and the
envelope schema `3.0.0` are unchanged; only lane and verdict values on certain
migrated logs differ. When a WP's real `in_review -> approved` and its
`approved -> done` shared the same `at` and the `done` sorted before the
approval by `event_id`, the reducer dropped the `done` (arm-(ii) continuity saw
it leave `approved` while the WP was still `in_review`) and did not count it as
building upon the approval, so the approval was judged bare and a later
rollback-shaped `migration:` seed reopened the WP. Now a real `approved -> …`
sorts after its same-`at`, same-WP approval (`_order_transitions`), so arm (ii)
continuity applies the `done` and the WP's final setter is the `done` event
rather than a bare approval; the later rollback-shaped seed then has no
bare-sibling approval to contest — the WP stays `done`/`approved`. The sort
tie-break is the whole fix; `_is_bare_sibling` is unchanged (it still returns
`False` for a non-approval setter like the `done`).

Ordering changes only when a same-WP, same-`at` real approval exists; the
`10.4.5` (spec-kitty#6061), `10.4.4` (spec-kitty#6058) and `10.4.3`
bare-sibling (spec-kitty-events#81) rulings, real-against-real arbitration,
`force`, seedless logs and the Lamport `reduce_status_events` path are
unchanged. Consumers with non-terminal migrated missions whose approval/done
pairs share a timestamp may need to re-materialize snapshots to pick up the
corrected lanes.

## `10.4.5` — status-diary reducer: a rollback-shaped seed never takes a lane against the real lifecycle

`10.4.5` (open-kitty/spec-kitty#6061) is a patch-level behaviour change to
`spec_kitty_events.diary.reduce` / `reduce_parsed`. The snapshot shape and the
envelope schema `3.0.0` are unchanged; only lane, actor and verdict values on
migrated logs differ. A rollback-shaped `migration:` seed (a restatement of a
rejection, e.g. `in_review -> in_progress` with a `changes_requested` verdict)
used to take the lane through the rollback exemption whatever the WP's real
lifecycle, reopening a `done` WP or overriding a later compatibility repair.
Now:

- **R1, arriving.** A rollback seed applies only when its `from_lane` continues
  the lane in force. Exceptions: its bare sibling approval (a non-rollback
  `-> approved` from the same lane that no real event left `approved` after),
  an earlier rollback seed in force, and `force`. A rollback seed that loses is
  a continuity loser, so its payload still folds (`10.4.4`), also at an equal
  `at`.
- **R2, setter.** An applied rollback seed yields the lane to a real event, as a
  forward seed does, except to its bare sibling approval. The WP is no longer
  stranded at the seed's lane by a later real claim or `done`.
- **R3.** A seed never uses the forward-seed-setter exemption.
- Equal `at` follows from R1 and R2: the outcome no longer depends on which
  `event_id` sorts first. Real-against-real arbitration, `force` and logs with
  no seeds are unchanged, as are the `10.4.3` bare-sibling ruling and the
  `10.4.4` seed-owns-its-verdict ruling.

Verdict change in the losing-seed pair: a rejection seed that loses, then an
approval seed that loses (a synthetic case: the 079 setup followed by a later
approval seed; no mission in the spec-kitty corpus has it, and the real 079
keeps `changes_requested`), now records `approved` (the later
cycle's verdict folds); `10.4.4` recorded `changes_requested` because the
rejection seed had taken the lane and owned the verdict.

Consumers with non-terminal migrated missions may need to re-materialize their
snapshots to pick up the corrected lanes. New golden replay
`status-diary-replay-seed-lane-authority`.

## `10.4.4` — status-diary reducer: a reconstruction seed that loses the lane contest still folds its unwritten payload

`10.4.4` (open-kitty/spec-kitty#6058) is a patch-level behaviour change to
`spec_kitty_events.diary.reduce` / `reduce_parsed`. The snapshot shape is
unchanged; only slot values on migrated logs differ. A `migration:`
reconstruction seed whose `from_lane` does not continue the lane in force used
to be dropped whole, losing the claim attribution (`agent`, `shell_pid`,
`shell_pid_created_at`) and the backfilled `review_result` the migration was
minted to preserve. Now:

- A seed dropped by the `from_lane` continuity rule folds each claim slot that
  no real event has written, using the same acceptance as an applied
  `planned -> claimed` (`shell_pid` and `shell_pid_created_at` when not `None`,
  `agent` when non-empty), and folds its `review_result` when no real event has
  written one (a real verdict, or the explicit `None` of a verdict-less
  `in_review` exit, counts as written).
- A real event's value always stands for its slot, whichever side of the seed it
  sorts. A real write of `shell_pid` voids a seed-supplied
  `shell_pid_created_at`, so a live pid is never paired with a legacy baseline.
- A seed that loses a same-timestamp contest to a rollback folds nothing, and a
  losing seed never changes `lane`, `actor`, `last_event_id`,
  `last_transition_at` or `force_count`.
- Real events in a log with no seeds are unchanged from `10.4.2`. A seed that is
  applied behaves as in `10.4.2` too, with one exception (I3): a real `shell_pid`
  write voids a seed-supplied `shell_pid_created_at`, whether the seed was applied
  or folded, so a later real claim carrying a pid but no baseline no longer keeps
  the seed's baseline.
- Two seeds sharing an `event_id` with different content resolve by content (the
  canonical-minimum row) rather than by file order. Real events keep
  first-occurrence deduplication.

Out of scope at `10.4.4`: a rollback-shaped seed such as
`in_review -> in_progress` still applied through the rollback exemption. Closed
in `10.4.5` (open-kitty/spec-kitty#6061).

## `10.4.3` — status-diary reducer: a backfilled rejection is never overwritten by a bare concurrent approval

`10.4.3` (open-kitty/spec-kitty#4941) closes the remaining `approval after
rejection` sibling of the `10.4.0` (#69) / `10.4.1` (#5967) reducer fixes
(`spec_kitty_events.diary.reduce` / `reduce_parsed`). `10.4.1` added a seed
exemption so a reconstruction seed (`migration:` actor) as current setter does
not reject a WP's later real lifecycle. That exemption was unconditional: it
also lifted arm (ii)'s `from_lane`-continuity drop when the seed was itself a
committed **rejection**. The hazard: a backfilled rejection cycle leaves the WP
in `in_progress` (the rejection branched off `in_review`), then a bare
`in_review -> approved` approval carrying **no rework** between it and the
rejection branches off that same `in_review` state. It is causally concurrent
with the rejection, not a rework following it, yet the seed exemption let it
win — the WP resolved to `approved` with verdict `approved` when it should have
stayed in the reclaimed lane with verdict `changes_requested`. The fix narrows
the seed exemption: it lifts the drop only for a seed that is a forward
restatement, never for a seed that is a rollback/rejection. A seed restating a
rejection keeps the rejection's authority (arm (ii) still drops the concurrent
approval, regardless of its wall-clock `at`); only a non-rejection seed (e.g.
`planned -> claimed`) still yields to the real lifecycle. The `10.4.1` #5967
cases are unaffected — their seeds are not rollbacks and their real setters (a
cancel, a rework claim) are not seeds. Like its predecessors this corrects a
**defect** in the `reduce()`/`reduce_parsed()` consumer role — a rejected WP
silently resurfacing as `approved` was never a contracted outcome — so it is a
bug fix, not a promised-behavior change. The envelope contract is untouched (no
wire shape, required field, or forbidden-key change), so the on-wire schema
version stays `3.0.0`; the patch bump conservatively flags the corrected
reducer output for consumers that pin conformance goldens. Exemptions are
otherwise unchanged: a rollback event is authoritative and always applies, and
`force=True` is the deliberate break-glass override.

## `10.4.1` — status-diary reducer: `from_lane` continuity now holds for every current setter, not only a rollback

`10.4.1` (open-kitty/spec-kitty#5967) completes the `10.4.0` (#69)
`status.events.jsonl` reducer fix (`spec_kitty_events.diary.reduce` /
`reduce_parsed`). `10.4.0` dropped a causally-stale forward transition (whose
`from_lane` did not match the lane in force) **only while the current lane had
been set by a review rollback**. Two further split-brain shapes escaped that
narrow gate because the current setter was itself a forward transition: a
lead's pushed `in_progress -> canceled` overwritten by a teammate's stale
`in_progress -> for_review` (current setter = the cancel), and a reviewer's
pushed `in_review -> planned` rejection the implementer had already reclaimed
(`planned -> claimed -> in_progress`) overwritten by a second reviewer's stale
`in_review -> approved` (current setter = the rework claim). In both the stale
event's `from_lane` does not match the lane in force, so arm (ii) of
`_should_apply_event` now enforces `from_lane` continuity for **all**
non-rollback setters rather than special-casing a rollback setter. This is a
strict superset of the `10.4.0` rule: every verdict it produced is preserved,
and the delta is exactly the newly-dropped stale non-rollback-setter cases.
The change also shifts the tie-break for any two divergent transitions that
fork from a common base lane toward causal continuity (the first-sorted fork
wins, a concurrent later-`at` fork off the same base is dropped), consistent
with the module's Lamport/causal direction and still fully deterministic under
the total `(at, event_id)` sort. Like `10.4.0` this corrects a **defect** in
the `reduce()`/`reduce_parsed()` consumer role — a pushed cancel or rejection
silently reverting was never a contracted outcome — so it is a bug fix, not a
promised-behavior change. The envelope contract is untouched (no wire shape,
required field, or forbidden-key change), so the on-wire schema version stays
`3.0.0`; the patch bump conservatively flags the corrected reducer output for
consumers that pin conformance goldens. Exemptions are unchanged: a rollback
event is authoritative and always applies, and `force=True` is the deliberate
break-glass override.

## `10.4.0` — status-diary reducer: a causally-concurrent rejection is never overwritten by a later approval

`10.4.0` (open-kitty/spec-kitty-events#69) fixes the `status.events.jsonl`
reducer's (`spec_kitty_events.diary.reduce`) rollback-precedence
arbitration. Before this release, a reviewer's `in_review -> planned`
rejection could be silently overwritten by a stale `in_review -> approved`
approval that carried a later wall-clock `at` -- the arbitration only
compared timestamps that were EXACTLY equal, so any later-`at` forward
transition won unconditionally regardless of which branch it causally
followed. Two defects, both closed: (1) `_is_rollback_event` recognized only
`-> in_progress` as a rollback target, missing the canonical
`move-task --to planned` rejection shape; (2) the precedence check never
fired for a later (non-equal) timestamp. The fix adds a from-lane-continuity
rule: a forward transition never overwrites an already-applied rollback
unless its `from_lane` matches the lane the rollback left the WP in --
i.e. it must have causally followed the rollback, not branched off the same
prior `in_review` state. A genuine rework chain after a rejection (e.g.
`planned -> claimed -> ... -> approved`, each step's `from_lane` matching the
prior `to_lane`) is unaffected and still reaches `approved`. This corrects a
**defect** in the `reduce()`/`reduce_parsed()` consumer role: a rejected WP
silently reverting to `approved` was never an intended, contracted outcome a
consumer could rely on, so restoring the correct precedence is a bug fix, not
a change to a promised behavior. The envelope contract is untouched (no wire
shape, required field, or forbidden-key change), so the on-wire schema version
stays `3.0.0` per
[`contracts/versioning-and-compatibility.md`](contracts/versioning-and-compatibility.md);
the package minor bump conservatively flags the corrected reducer output for
consumers that pin conformance goldens. Every downstream consumer of the
reducer (the CLI's `status.reducer`, the SaaS repo dossier) inherits the
corrected precedence automatically; the new packaged conformance fixture
pair `status-diary-replay-concurrent-reject-beats-approve[-output]` pins the
corrected outcome for consumers that verify against the conformance suite.

## `10.3.0` — bounded cross-mission coordination messages (new volatile family)

`10.3.0` (open-kitty/spec-kitty-events#54) adds one volatile event type,
`CoordinationMessage`, to the `zeitgeist_attrs` vocabulary: the bounded
cross-mission message contract an earlier design spike demonstrated, over
the existing relay transport. Additive for every existing consumer: no
existing event type, payload field, or frame shape changes, and consumers
that do not know the new type treat it exactly as they treat any
`UnknownVolatileEventTypeError` today. Consumers that pin the volatile
vocabulary by name (SaaS attr-key validation, Slack rendering) must adopt
this version (or later) before any producer sends the type — the same
rollout order rule as `10.2.0`'s `summary` attr. `contract_version` rides
as an explicit attr and both codec directions reject an unknown version
with a named error, so a future revision of this payload shape can never
be silently misinterpreted. `sender_agent_id` is an untrusted
logical-agent label; the authenticated principal stays server-derived and
`FORBIDDEN_COORDINATION_KEYS` fails closed on any payload that claims it.
Payload contract only — no runtime send tool exists or is advertised
(spec-kitty#4269 is the future producer). `10.3.0` rather than an
in-place `10.2.0` amendment because `scripts/check_version_not_amended.py`
spends a version once it has been declared on main, adopted or not.

## `10.2.0` — dedicated inline `summary` attr for `WPStatusChanged`

`10.2.0` (open-kitty/spec-kitty#4327, events#60) gives a WP transition's
moment a bounded, human-readable gist: `StatusTransitionPayload` gains an
optional `summary` field — a producer-supplied one-line gist of the
transition — and `WPStatusChanged` joins `SUMMARY_SOURCE_EVENT_TYPES`, so
its zeitgeist projection carries the bounded derived `summary` attr (the
same pattern the `*Completed` and Ops invocation kinds already use).
Additive in both directions: old producers omit the field and old frames
still decode (the attr key is optional on decode, like every derived
summary; the payload field is optional, `extra="forbid"` unchanged). The
raw `summary` field is `UNBROADCAST_FIELDS`-local alongside `reason`, so
no frame shape that was accepted or rejected before changes behavior.
Producers (the CLI) MUST validate the gist at creation (one printable
line, at most 240 UTF-8 bytes) and keep `review_ref` a pointer; the codec
still bounds the derived attr independently of whatever the producer
validated. SaaS consumers that reject unknown attr keys must adopt this
version (or later) before the CLI sends the field. `10.2.0` rather than an in-place `10.1.0`
amendment because `scripts/check_version_not_amended.py` spends a version
once it has been declared on main, adopted or not.

## `10.1.0` — durable live-work contracts land before producer enablement

`10.1.0` adds the `WorkObservation` event type (25 durable kinds,
`contracts/durable-work-observation.md`) — an additive change: every
existing event contract keeps its accept/reject boundary. Tool/test
actions carry a typed lifecycle `state` (started/running/result/cancelled;
outcome and counts only at `result`), file actions carry a typed
`operation` (read/edit/create/delete/rename, with rename
`destination_path` and a repository-relative path grammar accepting spaces
and Unicode), mission binding is conditional on semantic kind (required
for the six lifecycle kinds only), and an `agent_profile` combines with a
`factory_attempt` — all within the still-unreleased 10.1.0 contract, so no
adopted version is amended. Producers MUST
capability-gate `WorkObservation` emission until each intended consumer
(SaaS durable ingestion, Zeitgeist relay fan-out, SaaS projections) can
validate it; the `10.1.0` `min_consumer_package` on the 25 new
support-matrix rows is that floor. Consumers that pin
`declared_dependency_contracts` by digest must re-pin against the new
`support_matrix.json` deliberately, not silently.

## `10.0.6` — contract-version table synchronization is pinned

`10.0.6` keeps the contract-version event registration and known-version
mapping in sync, and clarifies that both projection directions reject an
unknown Ops Invocation contract version.

## `10.0.5` — contributor metadata and release hygiene

`10.0.5` contains no compatibility-boundary changes. It retires the "known gap"
framing for the encode-side control-character rejection now that
the encode-side check has shipped, recording that behavior once as a
dated `8.2.1` entry, and carries the repository formatting the version-amendment
guard requires. Consumers need no action.

## `10.0.4` — timezone guard cleanup (non-breaking)

This patch release changes no contract, wire encoding, or wire decoding. The
timestamp shape check already requires a UTC offset, so the previously
separate timezone-awareness branch in `from_zeitgeist_attrs` was unreachable;
it is removed without changing any accepted or rejected timestamp.

## `10.0.3` — MissionCreated conformance floor correction (non-breaking)

This patch release changes packaged documentation and conformance metadata
only; it changes no Python runtime behavior, event payloads, wire encoding, or
wire decoding. The `mission_created_mission_id_present` fixture now declares
its true capability floor, `8.2.0`, because that release is the first released
codec whose derived `summary` attribute reproduces the fixture's complete
`expected_attrs` shape. The compatibility narrative above now distinguishes
that floor from `mission_id` itself, which `MissionCreated` has decoded since
`8.0.0`.

## `10.0.0` — mixed ISO-8601 `occurred_at` spellings rejected (breaking)

`from_zeitgeist_attrs` now rejects an `occurred_at` value that combines
ISO-8601's basic date with its extended time, or its extended date with its
basic time (for example, `20260825T09:00:00Z` or `2026-08-25T090000Z`).
ISO-8601 requires one spelling across the date and time. The check is a
positive calendar-date shape match, so it also rejects reduced-precision
mixed spellings, arbitrary single-character separators that Python 3.11+
`fromisoformat` accepts, and week-date mixes.

The accepted spellings are:

- extended: `YYYY-MM-DD[T ]HH:MM[:SS]`
- basic: `YYYYMMDD[T ]HH[MM[SS]]`

Both spellings may carry a decimal fraction and `Z`, `±HH:MM[:SS]`, or
`±HHMM[SS]`.
Decode reshapes only its private parsing candidate, so accepted wire bytes —
including a valid basic timestamp — remain unchanged in the returned attrs.
Python 3.11+ previously accepted the malformed examples above while Python
3.10 rejected them; Python 3.10 also rejected valid basic timestamps. This
release makes both outcomes consistent across supported Python versions.

This is a consumer-visible narrowing and widening of the attrs decode
boundary, so it is a major package bump. Producers that emit
`datetime.isoformat()` or otherwise keep one spelling across the date and
time are unaffected. Producers carrying mixed spellings must emit one of the
forms above consistently.
Seconds-precision UTC offsets — including those rendered by a historical
`zoneinfo` timestamp's `datetime.isoformat()` — remain accepted in both the
colon-separated and basic spellings.
No envelope schema, event type, payload model, or attrs key changes in this
release.

## `9.1.6` — no contract change (typing + public packaging)

`9.1.6` is the first release published to public PyPI from the converged
`Priivacy-ai/spec-kitty-events` line. It contains no behavior or contract
change relative to `9.1.5`: strict-typing fixes in `zeitgeist_attrs`
summary helpers (same attribute reads via `getattr`) and the packaged
conformance test, plus packaging metadata (project URLs, README license
section).

## `9.1.5` — decoded detail refs follow canonical event IDs

`9.1.5` fixes a follow-up to the `9.1.2` decode guard. A wire frame whose
`event_id` and derived `detail_ref` use the same noncanonical spelling was
accepted, but the decoded `VolatileMoment` kept the canonicalized
`event_id` beside the raw `detail_ref`. Decode now rewrites that derived
`detail_ref` to the canonical `event_id` spelling as well, keeping the
decoded attrs self-consistent. Canonical frames are unaffected.

## `9.1.4` — missing Ops Invocation `detail_ref` rejection is pinned

`9.1.4` adds a packaged conformance fixture for an inbound
`OpsInvocationStarted` frame that omits the required derived `detail_ref`
attr. Decode already rejected that frame, so no runtime behavior changes;
the fixture prevents a future refactor from silently dropping the
requirement.

## `9.1.3` — encode rejects unknown Ops Invocation contract versions

`9.1.3` tightens `to_zeitgeist_attrs` for every contract-versioned event
type. Before encoding, it checks the payload's `contract_version` against
the same `KNOWN_CONTRACT_VERSIONS_BY_EVENT_TYPE` table used by
`from_zeitgeist_attrs`. A producer that mis-stamps version `1` payloads with
an unknown version now fails locally with `UnknownContractVersionError`
rather than emitting a frame this same package version discards on decode.
Known-version frames are unaffected.

## `9.1.2` — derived `detail_ref` attrs must resolve to their own moment

`9.1.2` tightens `from_zeitgeist_attrs` for the Ops Invocation event types.
Their `detail_ref` attr is mechanically derived as
`"<event_type>:<event_id>"`, so decode now rejects a wire frame whose
`detail_ref` points at another event or uses an unrelated value. Frames
produced by this package are unaffected; only malformed inbound frames that
previously decoded are rejected.

## `9.1.1` — timestamp parsing normalized across supported Python versions

`9.1.1` is a parser bug fix, not a new event family or payload field. The
strict envelope validator, retrospective timestamp validation, and packaged
timestamp conformance helper now normalize supported ISO-8601 spellings
before calling `datetime.fromisoformat`, so Python 3.10 accepts the same
fractional-second precision, basic format, reduced precision, and numeric
offset spellings that Python 3.11+ already accepted. No producer or consumer
migration is required.

## `9.0.2` — mixed-case doubled `Z` UTC designators are rejected

`9.0.2` tightens timestamp validation at three normalization sites:
`strict.validate_strict_envelope`, the retrospective payload validators, and
the packaged conformance timestamp helper. A malformed value ending in `zZ`
is now rejected instead of being normalized to a lowercase-`z` form that some
supported Python interpreters accept. Producers already sending one valid UTC
designator are unaffected.

## `9.0.1` — `zeitgeist_ref_for` rejects control characters in the derived ref

`9.0.1` tightens the producer-side reject boundary for volatile moments.
`zeitgeist_ref_for` now applies the same `str.isprintable()` check as attrs
values to its derived `ref`, so a control or formatting character in a ref
source such as `mission_slug`, `mission_id`, `run_id`, or
`decision_point_id` raises `ZeitgeistAttrsControlCharacterError` instead of
reaching the relay. Producers with printable refs are unaffected; producers
that previously relied on non-printable ref values must clean or reject those
values before calling the codec.

## `9.0.0` — `mission_id` widened onto `WPStatusChanged`/`MissionCreated`/`MissionClosed` for cross-family join (breaking)

`9.0.0` is a **breaking accept/decode-boundary change**, not additive,
despite the Pydantic-model diff itself being a new optional field.
`PhaseEnteredPayload` has always used `mission_id` (required) as its
`REF_FIELD_BY_EVENT_TYPE` frame ref, while the other three mission-scoped
volatile families — `WPStatusChangedPayload` (`StatusTransitionPayload`),
`MissionCreatedPayload`, and `MissionClosedPayload` — use `mission_slug` as
their ref. Until this release, `StatusTransitionPayload` and
`MissionClosedPayload` did not declare `mission_id` at all, so
`from_zeitgeist_attrs`'s closed, schema-derived key vocabulary
(`_schema_keys_for_model`) never admitted it for either family: an attrs
frame carrying `mission_id` for a `WPStatusChanged` or `MissionClosed`
moment raised `ZeitgeistAttrsError` on decode. A consumer therefore had no
shared key to join one of their moments against a `PhaseEntered` moment for
the same mission aggregate — and, symmetrically, no way to receive one
without it being rejected.

This release adds an optional `mission_id` field (default `None`) to
`StatusTransitionPayload` and `MissionClosedPayload`; when a producer
populates it, `mission_id` rides alongside `mission_slug` in the encoded
`to_zeitgeist_attrs` projection for all three families. This is Option 2: `REF_FIELD_BY_EVENT_TYPE` itself is unchanged —
`PhaseEntered`'s ref stays `mission_id` and the other three keep
`mission_slug` as their ref — only the attrs widen.

**Why this is major, not minor.** Per
[`contracts/versioning-and-compatibility.md`](contracts/versioning-and-compatibility.md),
"any change to an existing event contract that makes a previously-rejected
envelope accepted" is major. A producer that starts populating `mission_id`
on `WPStatusChanged`/`MissionClosed` moves those two families' encoded
attrs from a shape every `<9.0.0` decode rejected to one every `>=9.0.0`
decode accepts — the accept/reject boundary moved, which is exactly the
"new capability that widens an existing family's contract" case the
`6.1.0` new-event-type precedent does *not* cover (a whole new event type
is additive because no existing contract's boundary moves; this is the
opposite: an existing family's own boundary moves). `MissionCreatedPayload`
is excluded from this classification — it already declared `mission_id`,
and `mission_id` has been in `MissionCreated`'s schema-derived key set
since `8.0.0`, so `MissionCreated`'s decode boundary already admitted the
key from that release onward. The broadcast key vocabulary
itself changed at `8.1.0` (the prose fields `friendly_name`/`purpose_tldr`/
`purpose_context` were dropped) and `8.2.0` (the derived `summary` attr was
added, via `_schema_keys_for_model`, which did not exist before `8.2.0`).
This bump changes nothing about `MissionCreated`'s compatibility story; the
only new artifact for that family here is the
`mission_created_mission_id_present` conformance fixture
(`min_version: 8.2.0` — the fixture pins the derived `summary` attr, which
no released codec reproduces before `8.2.0`, even though `mission_id`
itself was decodable since `8.0.0`), which exercises a capability that
already shipped rather than a new one.

**Producers that omit `mission_id` are unaffected**: the field stays
optional and is omitted from attrs when absent, so a producer that never
populates it is wire-compatible with every `<9.0.0` consumer, exactly as
before. The breaking surface is scoped entirely to producers that *do*
populate the field.

**Required migration.**

- Consumers (`spec-kitty-saas`, `spec-kitty`, any other reader of
  `WPStatusChanged`/`MissionClosed` zeitgeist attrs) must bump their
  `spec-kitty-events` pin to `>=9.0.0` before a producer in their path
  starts populating `mission_id` on these two families.
- Producers MUST capability-gate the rollout exactly like the `6.0.0`
  `genesis`-lane precedent (see
  [`contracts/lane-vocabulary.md`](contracts/lane-vocabulary.md)'s
  "Versioning" section): do not populate `mission_id` on
  `WPStatusChanged`/`MissionClosed` for a given broadcast until every
  consumer that will read it is known to be on `>=9.0.0`. Populating it
  while any live consumer is still pinned `<9.0.0` causes that consumer's
  `from_zeitgeist_attrs` call to raise on decode, silently dropping the
  moment.
- The originating issue closes with this artifact set; two MINOR
  documentation/conformance-coverage follow-ups the squad also filed
  against the originating PR are tracked separately.

## `8.2.1` — forbidden attrs rejected in every dot segment (breaking boundary shipped without a major bump)

A pull request widened `_forbidden_key_hits` on both `to_zeitgeist_attrs` encode and
`from_zeitgeist_attrs` decode. The old predicate rejected an exact forbidden
key and a forbidden trailing segment, but missed the same name in a prefix or
middle segment. Consequently `token.sub`, `url.href`, `team.name`, and
`a.token.b` previously passed; starting at implementation commit `d18a67a`
(merge commit `1e21a29`) each is rejected because at least one dot-separated
segment belongs to `FORBIDDEN_ATTR_KEYS`.

This is a **breaking reject-boundary widening**, not an additive validation
improvement. `contracts/versioning-and-compatibility.md` explicitly classifies
"adding to the forbidden-key set, or widening where it is enforced" as major:
a producer or consumer can move from accepting an identical attrs frame to
raising the existing forbidden-key error solely by updating this package.
The behavior is intentional and security-motivated; forbidden names include
`token`, `authorization`, `bearer`, `password`, `url`, and team/deployment
identifiers that must not leak into broadcast attrs.

**Historical version boundary.** The package declared `8.2.1` at `1e21a29`.
That version number had already been used at earlier trees, so `8.2.1` alone
cannot identify whether this rule is present: exact git pins before `1e21a29`
lack it, while pins at or after that merge contain it. The later `9.0.0`
release records a separate `mission_id` accept-boundary widening; it does not
retroactively make PR #139 a correctly-versioned 9.0.0 change. This section
documents the shipped boundary rather than rewriting package history.

**Required migration.** Before moving a consumer or producer pin across
`1e21a29`, inspect every emitted and stored zeitgeist attrs key. Rename or
remove a key when any dot-separated segment matches `FORBIDDEN_ATTR_KEYS`;
do not bypass or weaken the guard. Consumers already pinned to current
`9.0.0` have this rejection behavior.

## `8.2.1` — `to_zeitgeist_attrs` rejects control characters on encode, matching decode

`from_zeitgeist_attrs` rejects an attrs value carrying a non-printable
character on decode (`str.isprintable()`,
later widened). `to_zeitgeist_attrs` now runs the same check on
encode: a producer
whose `actor`/`review_ref`/id field carries a control character now fails
closed at encode time with `ZeitgeistAttrsControlCharacterError`, instead
of successfully broadcasting a value that a consumer's decode would later
reject, silently dropping the moment. Both directions share one predicate
and raise the same typed error.

## `8.0.0` — Sync, legacy-envelope, and cutover surfaces deleted

`8.0.0` deletes three modules whose only consumer was the offline
CLI→SaaS sync/replay story that the programme retired:

- `spec_kitty_events.sync` (Sync lifecycle contracts + reducer) — had no
  production consumers.
- `spec_kitty_events.legacy` (`legacy_envelope_v1` normalizer).
- `spec_kitty_events.cutover` (`CUTOVER_ARTIFACT` and helpers).

Consumer-visible consequence beyond the missing imports: `validate_event()`
no longer applies the envelope-level cutover gate. An envelope with a
missing or non-canonical `schema_version`, or one carrying forbidden legacy
keys/names at envelope level, can now pass `validate_event` when its payload
shape validates. Fail-closed envelope validation still exists as the opt-in
strict profile — `validate_strict_envelope()` enforces
`schema_version == "3.0.0"`, the recursive forbidden-key walk
(`forbidden_keys.find_forbidden_keys`), the full envelope key set, and the
forbidden legacy aggregate-name prefixes (`strict.FORBIDDEN_LEGACY_AGGREGATE_NAMES`,
re-homed from the deleted artifact per issue #10).
Producers and ingress paths that relied on `validate_event` for the gate
must switch to the strict profile.

> **Historical (13.0.0, #421).** The strict profile, `STRICT_EVENT_TYPES` and
> `strict.FORBIDDEN_LEGACY_AGGREGATE_NAMES` named in this section and in the recipe below were
> removed in 13.0.0; the recipe's aggregate-prefix check has no package constant any more (the
> prefixes were `feature` and `feature_catalog`).

That switch is a single call only for the event types
`spec_kitty_events.strict.STRICT_EVENT_TYPES` admits (the fixed
lifecycle/WP/project/harness allowlist) — `validate_strict_envelope()`
rejects every other event type with `UNKNOWN_EVENT_TYPE` regardless of
whether the envelope is otherwise well-formed. Callers whose event type is
outside that allowlist must reproduce the removed gate's checks directly
instead: `forbidden_keys.validate_no_forbidden_keys(record,
forbidden=FORBIDDEN_LEGACY_KEYS) is None` for the recursive legacy-key walk
(callers needing every error rather than just the first can use
`list(forbidden_keys.find_forbidden_keys(record,
forbidden=FORBIDDEN_LEGACY_KEYS))` instead), an
explicit `record.get("schema_version") == "3.0.0"` check for the envelope
signal, `(not isinstance(aggregate_id := record.get("aggregate_id"), str)) or
aggregate_id.split("/", 1)[0] not in strict.FORBIDDEN_LEGACY_AGGREGATE_NAMES`
for the forbidden legacy aggregate-name prefix, and
`record.get("event_type") not in {"FeatureCreated",
"FeatureClosed"}` for the forbidden legacy event names (see `## Forbidden
Legacy Surfaces` below for that list's source). The `isinstance` guard on
the aggregate-name check matters: a wire record can carry `aggregate_id:
null` or another non-string, and `strict.py`'s own gate
(`isinstance(aggregate_id, str)`) treats that as not-forbidden rather than
raising, so a recipe that instead does `record.get("aggregate_id",
"").split(...)` raises `AttributeError` on exactly that input instead of
reproducing the gate. Unlike the other three checks, no package constant
survives for the legacy event names — they were deleted outright in
`8.0.0` and not re-homed — so this document is the only place a caller
outside the strict profile can find them.

Migration: pin `>=8.0.0`; delete or re-home any import of the three
modules. There are no aliases. See `CHANGELOG.md` (`### Breaking`) for the
full removed-name list.

## `7.0.0` — Strict journal profile + HarnessObservation

`7.0.0` publishes `spec_kitty_events.strict.validate_strict_envelope`: an
opt-in, deterministic, structured validator over the existing envelope and
lifecycle/WP contracts (`Event` itself is unchanged and stays lenient — see
`### Breaking` below for what *is* newly rejected by the strict profile).
It also publishes `spec_kitty_events.harness_observation`: a new, volatile
`HarnessObservation` event family with exactly six payload IDs
(`harness.presence.v1`, `harness.lane_signal.v1`, `harness.focus_started.v1`,
`harness.focus_heartbeat.v1`, `harness.focus_paused.v1`,
`harness.focus_ended.v1`). Observations are never reduced into mission/WP
state and carry no time/TTL/user/team field.

The machine-readable **support matrix** —
`spec_kitty_events.strict.SUPPORT_MATRIX` / the published
`support_matrix.json` package-data copy, generated by `schemas/generate.py`
and drift-checked alongside every other schema — is the authority for
"which payload IDs / event types this package supports": 14 journal rows,
16 volatile rows (the Ephemeral Team Status vocabulary — `WPStatusChanged`,
`MissionCreated`, `MissionClosed`, `PhaseEntered`, the six `mission_next`
mission-run types — plus 6 observation rows, one per `ObservationKind`,
each with its payload ID). See the `[8.0.0]` CHANGELOG section for the
E2 durability promotion and the `zeitgeist_attrs` codecs.
`spec_kitty_events.strict.support_matrix_digest()` is what downstream
candidates pin in `declared_dependency_contracts` (see
`tests/test_support_matrix.py` for the pinned row/payload-ID counts; the
row contents are not restated here per the anti-restatement rule below).

Skew story (6.x ↔ 7.0):

- a 6.x consumer calling `validate_event(payload, "HarnessObservation")`
  raises `ValueError("Unknown event type: ...")` — fail closed, unchanged
  API shape;
- a 6.x consumer given a 7.0 `MissionStarted` payload that carries the new
  optional `mission_slug` field still accepts it (the 6.x model is lenient)
  — benign forward-compat;
- a 7.0 consumer rejects a `MissionStarted` payload carrying an unknown
  extra field with `PAYLOAD_SCHEMA_FAIL` (new in `7.0.0`; the four-field
  shape with no `mission_slug` remains valid, since the field is optional).

Local-appender canonicalization debt (out of scope for this release):
every envelope written today by
`spec-kitty/src/specify_cli/status/lifecycle_events.py`'s `_build_envelope`
(`.kittify/canonical-events.jsonl`, `status.events.jsonl`) fails the strict
profile on multiple counts (`schema_version="5.0.0"`, an extra
`aggregate_type` key, several missing envelope keys) and its
`ReviewerSelfApproval` rows additionally have no events model. This
package does not rewrite those rows; local-CLI permissive reading of them
is unweakened. Canonicalizing the appender is out of scope for this
release (tracked for the journal-writer work that consumes this contract).

## Canonical On-Wire Policy

> **Historical (13.0.0, #421).** This section describes the strict journal profile and the hosted ingress it gated, both removed in 13.0.0; see that release's #421 section for what is still enforced.

Note: the **envelope schema on the wire** is at version `3.0.0`, which is not
the package version declared at the top of this document. The two are
intentionally distinct (see the bump-rationale section below).

- Signal field: `schema_version`
- Signal location: event envelope
- Required value: `3.0.0`

Since `8.0.0` removed the cutover artifact, this gate is enforced by the
strict profile (`validate_strict_envelope`) and by the recursive
forbidden-key walker (`spec_kitty_events.forbidden_keys`), not by
`validate_event`. Live ingestion paths fail closed when any of the
following are true:

- the envelope is missing `schema_version`
- `schema_version` does not equal `3.0.0`
- the envelope or nested payload contains forbidden legacy keys (recursive walk)
- `aggregate_id` uses a forbidden legacy aggregate name (`feature`,
  `feature_catalog`) — rejected with `FORBIDDEN_AGGREGATE_NAME`

## Forbidden Legacy Surfaces

> **Historical (13.0.0, #421).** This section describes the strict journal profile and the hosted ingress it gated, both removed in 13.0.0; see that release's #421 section for what is still enforced.

Legacy mission-domain surfaces rejected on live paths (as of `8.0.0`, by
the strict profile / forbidden-key walker rather than `validate_event`):

- keys: `feature_slug`, `feature_number`, `mission_key`, `legacy_aggregate_id`
  — rejected at any depth by `forbidden_keys.find_forbidden_keys`.
- event names: `FeatureCreated`, `FeatureClosed` — not members of
  `STRICT_EVENT_TYPES`, so the strict profile rejects them.
- aggregate name prefixes: `feature`, `feature_catalog` — the dedicated
  prefix check shipped with the cutover artifact and left `validate_event`
  with it in `8.0.0`; it was deliberately **re-homed onto the strict
  profile** (`strict.FORBIDDEN_LEGACY_AGGREGATE_NAMES`, error code
  `FORBIDDEN_AGGREGATE_NAME`) rather than dropped, so a live path that
  validates strictly still fails closed on `aggregate_id="feature/WP01"`
  (issue #10). `validate_event` stays lenient; offline rewrite jobs should
  still convert such ids.

## Canonical Mission And Build Taxonomy

Public mission-domain payloads use:

- `mission_slug`: canonical mission instance identifier
- `mission_number`: canonical numeric mission identifier
- `mission_type`: canonical workflow/template identifier

Event envelopes distinguish build and node identity explicitly:

- `build_id`: emitting build identifier
- `node_id`: emitting node identifier within that build

## Rollout Policy

> **Historical (13.0.0, #421).** This section describes the strict journal profile and the hosted ingress it gated, both removed in 13.0.0; see that release's #421 section for what is still enforced.

There are no runtime compatibility bridges in live ingestion.

- New producers must emit canonical envelopes (`schema_version="3.0.0"`) from day one.
- Consumers must reject legacy mission-domain envelopes on live paths.
- Historical `2.x` or pre-cutover data may only be read by offline migration or rewrite jobs.
- Offline rewrite workflows must convert historical data into canonical `schema_version="3.0.0"` form before re-ingestion.

## Cross-Repo Release Gates

`spec-kitty-events` should only be treated as released when all of the following are true:

1. `spec-kitty-events` package metadata matches the version declared at the top of this document.
2. Committed JSON Schemas are regenerated and drift-free.
3. Conformance fixtures and replay goldens pass with artifact-driven validation.
4. `spec-kitty` is updated to consume canonical mission/build terminology and fail-closed validation outcomes.

## Consumer Guidance

> **Historical (13.0.0, #421).** This section describes the strict journal profile and the hosted ingress it gated, both removed in 13.0.0; see that release's #421 section for what is still enforced.

If you operate a producer:

- emit `schema_version="3.0.0"` (see the note above)
- emit `build_id`
- emit canonical mission-domain fields only

If you operate a consumer:

- validate the envelope signal before processing payload content
- reject forbidden legacy mission-domain fields and names
- treat pre-cutover data as migration input, not live traffic

## Quick Reference

> **Historical (13.0.0, #421).** This section describes the strict journal profile and the hosted ingress it gated, both removed in 13.0.0; see that release's #421 section for what is still enforced.

Accepted live envelope:

```json
{
  "event_type": "WPStatusChanged",
  "aggregate_id": "mission/WP01",
  "schema_version": "3.0.0",
  "build_id": "build-2026-04-05",
  "node_id": "runner-01",
  "payload": {
    "mission_slug": "mission-001",
    "wp_id": "WP01",
    "from_lane": "planned",
    "to_lane": "claimed",
    "actor": "ci-bot",
    "execution_mode": "worktree"
  }
}
```

Rejected live envelope examples:

- envelope without `schema_version`
- envelope with `schema_version="2.9.0"`
- payload containing `feature_slug`
- envelope with `event_type="FeatureCreated"`
- envelope with `aggregate_id="feature/123"`

## Versioning

The on-wire envelope schema is `3.0.0`; the package version is declared at the
top of this document. Together they publish the canonical mission/build contract
and the recursive forbidden-key gate.

The full policy — what requires a major bump, what artifacts a bump must update,
and the one lockstep version every contract module carries — lives in
[`contracts/versioning-and-compatibility.md`](contracts/versioning-and-compatibility.md).

- `2.x` additive compatibility language no longer applies.
- Future breaking contract changes require a new major **package** release; whether they also bump the envelope schema version depends on whether they change the wire format. Neither the `5.0.0` nor the `6.0.0` package release bumped the wire-format envelope version — both changed contract behaviour with the existing `3.0.0` envelope shape.

### Post-mission lifecycle events (6.1.0)

The `6.1.0` release is **additive and wire-compatible**. It adds the
`MissionReopened` and `FollowUpRecorded` contracts, the
`MissionStatus.REOPENED` enum member (actionable, not terminal), and their
handling in `reduce_lifecycle_events`. The envelope shape is unchanged, but
consumers that validate or switch on exact event types must be upgraded before
they receive either new type. Producers must capability-gate emission until
each intended consumer recognizes it. Consumers that never receive the new
types are unaffected.

Producers emitting post-mission lifecycle facts need `>=6.1.0`.

### Genesis lane (6.0.0)

The `6.0.0` package release adds the `genesis` canonical lane (a non-display,
pre-finalize origin state; see `CHANGELOG.md`). Like `5.0.0`, this is a major
**package** bump that intentionally does **not** bump the wire-format envelope
version — it widens the set of accepted `Lane` values (`from_lane="genesis"` on
`WPStatusChanged`) while keeping the existing `3.0.0` envelope shape. Consumers
on `<6.0.0` will fail-closed (reject) a `from_lane="genesis"` payload; producers
must therefore gate genesis fan-out on the installed package's lane capability
until every consumer is on `>=6.0.0`.

Display consumers must not derive board columns, summary chips, progress rows,
or lane filters from every `Lane` member. Use `DISPLAY_LANES` for ordered
display/summary surfaces and `NON_DISPLAY_LANES` for explicit exclusions;
`Lane.GENESIS` is canonical for validation/replay but is not displayable.

## Local-CLI compatibility vs TeamSpace ingress validity (5.0.0)

> **Historical (13.0.0, #421).** This section describes the strict journal profile and the hosted ingress it gated, both removed in 13.0.0; see that release's #421 section for what is still enforced.

The `5.0.0` major release sharpens a distinction that has always been implicit in
`spec-kitty-events`: there are two distinct validity domains, and a row that is
acceptable in one is not necessarily acceptable in the other. This section is the
authoritative explanation. Consumers and producers must read it before assuming
that "valid" is a single global property.

### The two validity domains

- **Local-CLI compatibility.** The `spec-kitty` CLI continues to read historical
  `status.events.jsonl` rows on local disk for users' own bookkeeping —
  reconstructing a mission's history, rendering local dashboards, replaying
  status, computing diff summaries, etc. The CLI's local reader is deliberately
  permissive: it tolerates pre-cutover envelope shapes (including legacy keys
  such as `feature_slug`, `mission_key`, raw rows missing `schema_version`, and
  pre-canonical lane vocabularies) so that users do not lose access to their own
  historical data after this bump. Local compatibility is **not** weakened by
  the `5.0.0` release.

- **TeamSpace ingress validity.** Only canonical envelopes pass TeamSpace
  ingress. The ingress path runs the full fail-closed contract gate from
  `4.0.0` plus the additions landed in this mission (canonical lane vocabulary
  including `in_review`, reconciled `MissionCreated`/`WPStatusChanged`/
  `MissionClosed` payloads, and the recursive forbidden-key validator that
  rejects legacy keys at any depth, including inside array elements). A row
  that the local CLI happily reads off disk will be rejected at TeamSpace
  ingress unless it has been canonicalized first.

### Concrete examples

A historical row that is **valid for the local CLI** but **invalid for
TeamSpace ingress** (legacy `feature_slug` key, missing `schema_version`):

```json
{"event_type":"FeatureCreated","aggregate_id":"feature/123","payload":{"feature_slug":"my-feature","feature_number":7}}
```

A canonical envelope that is **valid for both** the local CLI and TeamSpace
ingress (canonical mission-domain fields, canonical lane vocabulary including
`in_review`, `schema_version="3.0.0"`, no forbidden legacy keys at any depth):

```json
{"event_type":"WPStatusChanged","aggregate_id":"mission/WP01","schema_version":"3.0.0","build_id":"build-2026-05-01","node_id":"runner-01","payload":{"mission_slug":"mission-001","wp_id":"WP01","from_lane":"claimed","to_lane":"in_review","actor":"implementer-ivan","execution_mode":"worktree"}}
```

> **Package version vs envelope schema version (read this carefully).**
> The **package version** is the value in `pyproject.toml` and
> `__version__`, declared once at the top of this document. The
> **envelope schema version on the wire** is **`3.0.0`** — the default
> for `Event.schema_version` (and the value the strict profile requires).
> They are not the same number and they do not move together. The major
> package bump from `4.x` to `5.0.0` reflected contract behaviour changes
> (`in_review` canonical, payload reconciliation, recursive forbidden-key
> validator), NOT a wire-format envelope-version bump; `6.0.0`, `7.0.0`,
> and `8.0.0` likewise. Producers must continue to emit
> `schema_version="3.0.0"` on the envelope regardless of the package
> major; the strict profile rejects anything else.

### The documented bridge

The bridge between these two domains is the **CLI canonicalizer** that ships in
`spec-kitty` Tranche B. The canonicalizer reads historical `status.events.jsonl`
rows and produces canonical envelopes (`schema_version="3.0.0"`, accepted by
the strict profile) suitable for ingress. Producers that need to
forward historical data into TeamSpace MUST run it through the canonicalizer
first; ingress will not accept raw historical rows. Consumers that read locally
MUST NOT assume their local-disk rows have already been canonicalized.

### Cross-references

- [`contracts/lane-vocabulary.md`](contracts/lane-vocabulary.md) — the canonical lane vocabulary and the major-bump rule that governs changing it.
- [`contracts/versioning-and-compatibility.md`](contracts/versioning-and-compatibility.md) — what requires a major bump and which artifacts a bump must update.
- [`kitty-specs/teamspace-event-contract-foundation-01KQHDE4/contracts/payload-reconciliation.md`](kitty-specs/teamspace-event-contract-foundation-01KQHDE4/contracts/payload-reconciliation.md) — the reconciliation log for `MissionCreated`, `WPStatusChanged`, and `MissionClosed` payloads.

### Bump rationale (per R-03)

The `5.0.0` package bump is a genuine major bump under semantic versioning.
The envelope schema version on the wire stays at `3.0.0`; only the *package*
moves to `5.0.0`. Per
research item R-03 (schema version bump semantic), each of the following is a
behavior change for at least one role and therefore each independently
justifies a major:

1. **Lane vocabulary widens.** `in_review` is now a canonical lane (FR-001,
   FR-002). Consumers that previously rejected `in_review` as unknown now
   accept it; consumers that switch on exact lane-set membership are
   behaviorally affected.
2. **Payload reconciliation.** `MissionCreatedPayload`,
   `WPStatusChangedPayload`, and `MissionClosedPayload` are now the single
   source of truth (FR-003, FR-004). CLI emission and library models have been
   reconciled; pre-bump producers of disagreeing shapes are now invalid.
3. **Recursive forbidden-key validator.** Legacy keys (`feature_slug`,
   `feature_number`, `mission_key`, plus the audit-derived expansion) are now
   rejected at any depth, including inside array elements (FR-005). Envelopes
   that previously slipped through with a deeply nested legacy key are now
   rejected.

These three changes compound: any one of them is a contract change for at
least one role, and together they require a major bump rather than a minor or
patch.

## Decision Moment V1 (4.0.0)

### Scope

- **Breaking for DecisionPoint.** The `DecisionPoint*` event family (excluding `DecisionPointOverridden`) now carries `origin_surface` and supports discriminated-union payloads. `DecisionPointResolved` (interview variant) requires `terminal_outcome`.
- **Compatible for DecisionInput.** `DecisionInputRequested` and `DecisionInputAnswered` payloads are unchanged. 3.x consumers continue to validate.

### Producer migration

| Producer                | 3.x action                         | 4.0.0 action                                                   |
|-------------------------|------------------------------------|----------------------------------------------------------------|
| ADR DecisionPoint       | Emit 3.x payload                   | Add `origin_surface: "adr"` to every payload                    |
| Interview DecisionPoint | (n/a — didn't exist)               | Use `origin_surface: "planning_interview"` + V1 fields          |
| DecisionInput* events   | Emit as-is                         | No change                                                       |

### Consumer migration

| Consumer                              | 3.x action                                       | 4.0.0 action                                                                 |
|---------------------------------------|--------------------------------------------------|------------------------------------------------------------------------------|
| DecisionPoint replay / reducer        | Reduce 3.x ADR payloads                          | Reduce ADR + V1 interview events via the single reducer (discriminated by `origin_surface`) |
| DecisionInput* consumers              | Consume as-is                                    | No change                                                                    |
| Slack orchestrator                    | (n/a)                                            | Subscribe to `DecisionPointWidened`; post closure message on `DecisionPointResolved` |
| Teamspace projection                  | (n/a)                                            | Project V1 fields from `DecisionPointResolved` interview variant             |

### Terminal outcome / write-back rules

- `DecisionInputAnswered` is emitted ONLY when `DecisionPointResolved.terminal_outcome == "resolved"` AND `final_answer` is populated. Deferred and canceled outcomes do NOT emit a `DecisionInputAnswered` (no answer exists).
- `DecisionPointResolved.closed_locally_while_widened=true` is legal only when a prior `DecisionPointWidened` exists for the same `decision_point_id`. Reducers raise an anomaly (`kind="invalid_transition"`) and project the field as `false` if the precondition is not met.

### No grace period

4.x validators fail closed on missing `terminal_outcome` or missing `origin_surface`. There is no temporary permissive path. Downstream consumers must migrate deliberately against this contract boundary.
