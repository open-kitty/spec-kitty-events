# Feature Specification: Events 13.0.0, the full cut to Java services

**Mission**: `events-13-full-cut-01MASNQX` (id `01MASNQX8HTZ3HNM7NVWRRWZ2J`)
**Issue**: open-kitty/spec-kitty-events#436
**Mission branch**: `kitty/mission-events-13-full-cut-01MASNQX` (target `main`)
**Created**: 2026-12-26
**Status**: Draft
**Input**: the Operator's full-cut ruling of 26 December 2026 (`research/operator-ruling-full-cut.md`, verbatim), which binds this whole specification, and the Operator's revision-2 corrections of the same day (`research/operator-steer-revision-2.md`, verbatim), which this text carries out.

## Context

### Purpose

Events 13.0.0 makes the Java services the sole Events implementation, the published OpenAPI contracts the authoritative interfaces, and generated clients the way consumers reach Events. It retires the Python Events domain package. The end state is **Core actually consuming the services**, "not an architectural declaration accompanying another release of the incumbent implementation" (ruling §5).

### What "full cut" means

- **One implementation.** Every rule the contracts state (row forms, wire semantics, the fold, the projections) is implemented once, in Java. No second implementation is kept in step by parity tests (ADR-0011, Context; #438 is the drift that parity missed).
- **One source of truth.** The contracts under `contracts/` are written by hand and are authoritative. No schema is generated from Pydantic models, and nothing in the contracts points into `src/spec_kitty_events/`.
- **No compatibility architecture.** "Backwards compatibility is explicitly not an objective of this reconstruction" (ruling §4). Breaking changes are documented honestly; earlier releases and git history preserve the old system "without preserving its authority".
- **Projections, not judgement.** Events records, persists and retrieves operational facts and serves factual projections of them: recorded current state, claims, recorded reviews, annotations and progression history. It never decides methodology, whether a review is required, legality, or whether evidence satisfies an undertaking (ruling §2; Wayfinder record below).
- **Retiring a rule from Events does not move it to Core.** Charter provides authored definitions, applicable governance and authorisation semantics; Core executes those definitions, evaluates declared guards and interprets recorded facts against applicable requirements; Events records, persists and serves operational facts and factual projections. A guarantee behind a mechanism Events retires is kept only if it is necessary, and then through definition-driven execution in Charter and Core; a mechanism that merely preserves incumbent methodology is retired (C-008).
- **Preserve necessary guarantees, not historical implementations.** Each contract rule below states the guarantee it keeps.
- **Quality is not traded for speed.** "Reduce unnecessary scope, not engineering quality. … We are prepared to accept breaking changes. We are not prepared to accept broken software." (ruling, Clarification.)

### Governing sources

| Source | Where | Standing |
|---|---|---|
| The Operator's full-cut ruling | `research/operator-ruling-full-cut.md` | Binds the spec. |
| The Operator's revision-2 corrections (26 Dec) | `research/operator-steer-revision-2.md` | Binds the spec; carried out in the body (see "Revision 2 changelog"). Where it differs from the proposal or its Appendix (in particular the Q1 "Core interprets" framing of Core's walks), it wins. |
| The Operator's rulings of 26 Dec on the open questions and after the opposed review | `research/interface-proposal.md`, Appendix | Supersede the proposal's body where they differ. Where the Appendix itself records a later ruling, the later one wins: record order is **`event_id`** ("By event_id"), not `seq` (Q2/Q7); the upcasters and `java/` **go** (CloudEvents ruling), although Q3/Q4/Q6 kept them. |
| WP01's findings (26 Dec) | `research/spike-findings.md` | Evidence that settles the generator, stored-row, retry, tolerance, validator, JCS and native choices; carried out in the body (see "WP01 outcomes and the rulings of 26 Dec"). |
| The Operator's rulings of 26 Dec after WP01 (first-hand, relayed by the coordinator) | this spec, FR-037 and FR-039 | `Idempotency-Key` stays optional ("Keep it optional"); generated clients stay strict and additions to closed forms wait for a major ("Adds only in a major"). |
| The reviewed interface design, revision 2 | `research/interface-proposal.md` (§n below) | Historical design research, superseded in part by the revision-2 corrections. Where this spec restates a rule (stored rows, F1/F2, paging, time, idempotency, tolerance, claims), the spec wins. |
| The work packages, order, risks and governance | `research/mission-plan.md` (revision 2) | The plan phase builds on it. |
| Core's demonstrated needs | `research/core-projection-needs.md`, `research/core-events-consumption-map.md` | The consumer evidence for every requirement. |
| ADR-0011 | `docs/adr/0011-events-becomes-java-only.md` | Accepted; its open points are closed by this Mission. |
| Wayfinder record "Events 13.0.0 as a full architectural cut" | `docs/context/architect-ruling-2026-12-26-events-full-cut.md` at wayfinder `612f2bf` (wayfinder#169) | Architect's direction, including "Projections, not judgement". |
| Core S1b-α's answers, relayed by the coordinator on 26 Dec | this spec, "Dependencies on Core S1b-α" | Settle the two Core items the proposal left open. |

### Issues this Mission closes or folds in

#436 (this Mission), #438 (canonical key), #440 (defects are not refusals), and the contract and service side of #429 (authority record) and #432 (`FollowUpRecorded`). It uses #434 (read launcher) unchanged.

## Scope

**In scope**
- The three ledger contracts (`mission-write`, `mission-status`, new `service-launch`) and the CloudEvents convention, all under `contracts/`, re-specified language-neutrally and typed.
- The Java services and `domain-model` implementing them: one fold, one line reader, schema validation, a JCS writer.
- Retiring the Python Events domain package, the upcasters, `java/`, and the machinery listed in FR-040–FR-046.
- Governance amendments (charter, ADR-0001, -0002, -0003, -0004, -0010, -0011, new ADR-0012), each in the change that retires what it governs.
- Documentation of every break (`COMPATIBILITY.md`, guides) and draft Wayfinder notes.
- The single `v13.0.0` release line, through rcs, with Core integrating an rc.

**Out of scope**
- Core's own changes (S1b-α owns them; listed under Dependencies as coordination, not prescription).
- New feature work on the kept enablers (FR-030–FR-032).
- The Mission ledger in the change feed (#425, unchanged).
- The two release settings acts (C-006), which the Operator performs.
- Everything under "Non-goals".

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Core writes and reads a work package through generated clients (P1)

1. **Given** a running write service, **When** Core sends a transition unit (`kind: transition`) and a claim annotation in one unit, **Then** both are appended as JCS lines with service-minted `event_id`s and acknowledged. The claim is recorded only by the annotation (FR-038).
2. **Given** that the acknowledgement was lost, **When** Core retries the same request with the same `Idempotency-Key`, **Then** it receives the same acknowledgement with the same `event_id`s, and nothing is appended twice (FR-037). Without a key, the retry would append again: the key is optional, and sending one per logical write is the caller's choice.
3. **Given** that ledger, **When** Core reads `WorkPackageState`, **Then** it gets `state`, `lastTransition` (full actor, `reason`, `reasonSource`, `authority`), `forceCount`, `reviewResult` with provenance, the slots including `implementer`, `subtasks`, `review`, `factCount` and `anomalyCount`.
4. **When** Core reads the work package's history, **Then** every record is served typed and unredacted in its stored form, in `event_id` order, paged by a cursor naming the last served record's `event_id` (FR-021, Q-4).

### User Story 2 - Stale writes are refused with named codes; delayed observations are accepted (P1)

1. **Given** a work package holding `in_progress`, **When** a transition from `planned` arrives, **Then** `409 TRANSITION_REJECTED`, reason `stale_from_lane`; nothing is appended.
2. **When** a continuous transition's `at` is earlier, as an instant, than the last applied transition's (a delayed observation), **Then** it is accepted and appended; it folds in `event_id` order, and its `at` is served as the occurrence time the writer asserted (FR-026).
3. **Given** a ledger with a complete unparseable line, **Then** a write answers `409 LEDGER_UNPARSEABLE` and a read answers `409 ledger_unparseable`.
4. **Given** a programming defect during a fold, **Then** the answer is `500 SERVICE_FAULT` on a write and `500` on a read, never `409`.

### User Story 3 - Mission-level history for Core's own folds (P1)

1. **Given** a Mission's rows (lifecycle, decision, `mission_next`, Retrospective), **When** Core reads `/missions/{id}/history?eventType=…&order=desc&limit=1`, **Then** it gets the latest matching history item (the `StoredMissionRow`), its `row` typed by its `event_type` variant.
2. Events serves the ordered rows and no decision index, replayed run state or other interpretation of them; what Core derives from them is Core's, under C-008.

### User Story 4 - A ledger survives git rewrites (P2)

1. **Given** a ledger whose lines were reordered by a merge, pull or reset, **Then** the projections are unchanged, because the record order is `event_id` and no rule depends on line position (FR-016).
2. **Given** two JCS-equal lines with one `event_id`, **Then** the row folds once and history serves both lines.
3. **Given** two lines with one `event_id` that are not JCS-equal (a conflicting identity), **Then** neither is chosen by its position: the conflict is reported `duplicate_event_id_disagrees` by its `event_id`, the affected projection marks it, history serves neither as a record, and the projection is the same whichever line comes first (FR-016, Q-4).
4. **Given** lines sharing an `event_id` that fall either side of a page boundary, **When** Core pages through history, **Then** it receives every line exactly once (FR-021).

### User Story 5 - Core integrates an rc (P1)

1. **Given** `v13.0.0-rc.N` on GitHub, **When** Core 4.0 pins its client wheels and runs its suite against the rc services, **Then** Core no longer imports `spec_kitty_events`, and the rc either becomes `v13.0.0` or yields fixes in a further rc.

### Edge Cases

- A line valid as JSON but not in JCS form (hand-edited) is read, not refused.
- A torn last line counts as not yet written; `status-log-repairs` quarantines it (§3.7).
- A work package with only annotations or facts has `state: null`.
- A row whose `at` is earlier than rows already recorded (a delayed observation) is accepted; `at` never orders records and is never compared with the service clock (FR-026).
- A conflicting duplicate `event_id` (hand edit, divergent merge) is reported and marked, never resolved by line position (FR-016).
- A retry of a keyed write whose response was lost, or which was interrupted, never appends a logical row twice (FR-037).
- A retry of a write sent without `Idempotency-Key` appends its rows again: the key is optional, and the caller chooses (FR-037).
- A fact with an unknown `fact_type` or closed value is refused on write (both are closed, FR-029). In a stored line (a hand edit, or a writer of another major) the read service reports it once and never fails on it (F13); history serves it as written, reported as the F13 anomaly. Such a line is outside what 13.x clients read, and a strict client fails only on the page that contains it (Operator ruling Q-2, 26 Dec).
- An Events 12 row is an unparseable line; there is no `EVENTS_12_LOG` path.
- A Mission without a ledger: the write service still creates the ledger on a first write (ADR-0010 D-4, #418); Core refuses such Missions itself (`MISSION_LEDGER_NOT_FOUND`, ADR-0010 D-6 as reworded).

## Requirements *(mandatory)*

The "Source" column traces each requirement to a consumer need (Core inventory, `core-projection-needs.md` §n) or a ruling. "R" is the full-cut ruling; "App." the proposal's Appendix.

### Functional Requirements

**Typed write forms** (`contracts/mission-write`, 13.0.0; proposal §3)

| ID | Requirement | Source |
|---|---|---|
| FR-001 | Every object Events defines is closed: an undeclared member is refused by `additionalProperties: false` (not `unevaluatedProperties`, which the generated Python client cannot read; WP01 §3). Only the named open objects (`x-open: writer-vocabulary`, §3.0) hold a writer's vocabulary, and their members are stored and served as sent. | R §3; Core needs §2 |
| FR-002 | Every work-package row carries `kind` (`transition`, `annotation`, `operational_fact`) and is a discriminated `oneOf` on it. `TransitionRow` gains `reason_source` and `authority` (#429: `AuthorityRecord {kind, basis: asserted\|verified, source}`, `source` a URI iff `verified`); `Actor` is a handle string or a closed `ActorRecord`; `policy_metadata` is open and `WpWindow` leaves the contract; `mission_slug`/`feature_slug` are removed. | §3.2, §3.6; Core needs §1(a), §2 |
| FR-003 | `AnnotationDelta`: an absent member means no change, `null` clears the slot; it gains `implementer`; `shell_pid` is an integer; `tracker_refs`, `tracker_refs_replace` and `release_runtime_claim` are retired. A claim is the claim triple sent in an annotation; a release sends them as `null`. **An annotation row also carries the optional `policy_metadata` (an open object, the writer's vocabulary, untyped by Events, as on transitions) and the optional `authority` record (FR-038's neighbour; #429's `{kind, basis, source}`).** Both are recorded and served as written in history and project into no slot; continuity is not checked on annotations, so a terminal WP can be annotated. Core records its canceled-superseded attestation this way (Operator ruling in Core's session, 26 Dec: "Keep as an authorised annotation"). | §3.2; Core needs §1(a); Core S1b-α request, 26 Dec |
| FR-004 | Mission-level rows use one envelope discriminated on `event_type` over **33 variants** (29 kept types including the 10 with no writer, plus `RetrospectiveCaptured`, `RetrospectiveCaptureFailed`, `RetrospectiveSkipped`, and `StepTransitionRefused`, added by Q-13). The set of types is fixed. The shape is settled by WP01 (§1): a 33-way `oneOf` one level deep (32 at WP01; Q-13 adds one), each variant stating `event_type` as `{type: string, const: <type>}` (C-009); no simpler shape keeps typed payloads. Payloads are hand-written from the 29 legacy `payload` members; envelope members `aggregate_*`, `project_*`, `schema_version`, `row_version` are removed. Position checks (`stale_from_step`) are unchanged. | §3.4; App. Q3/Q4/Q6; Core needs §1(c), §2 |
| FR-005 | `FollowUpRecorded`'s payload is a discriminated `oneOf` on the follow-up kind (`commit` requires `commit_sha`, `pr` requires `pr_number`) (#432). | §3.4 |
| FR-006 | **One authoritative contract for request and stored rows.** Each row's definition exists once, as its request form. The stored form **nests** it unchanged: `StoredWorkPackageRow = {event_id, idempotency_key?, sent_at, row: WorkPackageRow}` and `StoredMissionRow = {event_id, idempotency_key?, sent_at, row: MissionRow}`, both closed, where `event_id` is service-minted, `idempotency_key` is the request's `Idempotency-Key` header, present only when one was sent, and `sent_at` is the request's required `Sent-At` header, the client's claim of when it sent the write (Q-5). A request row that carries `event_id` (or `idempotency_key`) is refused by the closed request form. The ledger line is the JCS form of the stored row (FR-024): `{"event_id":…,"idempotency_key":…,"row":{…},"sent_at":…}`. Settled by WP01 (§3), which rejected the alternatives: an `allOf` extending the closed request `oneOf` (refuses every stored row in networknt and in the client), `unevaluatedProperties: false` over open bodies (the Python client cannot read it), one flat schema with `readOnly` members (validators do not enforce `readOnly`, and the client drops them: lossy), and per-variant stored copies (a second copy of every definition). The services validate, and the clients generate, both forms from the one definition (SC-010). | §3.4, §2; Operator rev. 2; WP01 §3 |
| FR-007 | The write service validates requests against the bundled contract schemas (JSON Schema 2020-12) and reads no schema from the Python package tree; `MissionRowForm` and `domain-model` stop reading `producer_contract/`. | §7.5; R §3 |
| FR-008 | Write checks are the ledger's own only: form, identity (`mission_id` = path, `wp_id` = unit), and continuity of `from_lane` against the state held in `event_id` order. No write check compares a row's `at` with other rows' or with the service clock (FR-026). | §3.3; R §2; Operator rev. 2 |
| FR-009 | `status-log-repairs` is re-specified without Python rules: torn tail = last byte not `\n`; under the ledger lock, quarantine the bytes after the last `\n` to `<ledger>.torn`, truncate, fsync, ack; a complete unparseable line is left alone; the lock wait is the 10 s write bound. | §3.7 |

**Read projections and the F-rules** (`contracts/mission-status`, 13.0.0; proposal §4)

| ID | Requirement | Source |
|---|---|---|
| FR-010 | One fold (`LedgerFold` in `domain-model`) implements F0–F14 as §4.1 states them, with F1 and F2 as FR-020 and FR-016 restate them, and serves both the write service's continuity check and every read projection. No fold rule depends on line position, so the projections are the same for any order of the same lines. `WriteFold`, `StatusReducer`, `ReferencedFold`, `EventOrdering`, `CanonicalKey` and the `Py*` classes are deleted. | §4.1; R §2 ("relocation … rejected"); ADR-0011 Consequences |
| FR-011 | F12 is tightened: a fact's `lane_event_id` must name an **earlier** transition of the same work package in record order (ADR-0010 D-6), else `lane_event_id_unknown`. | §4.1 F12 |
| FR-012 | `GET /missions/{id}/work-packages/{wpId}` serves `WorkPackageState` (§4.4), which covers every Core snapshot field in the §4.4 mapping table. | Core needs §0, §1(a) |
| FR-013 | `GET /missions/{id}` serves `MissionOverview` (F14: `stateCounts`, `wpTotal`, `transitionCount` as defined in F14, `lastTransition`, `streamCursor`, `conflicts`, `missionPosition`, and for an unparseable ledger the count of its unparseable lines, `unparseableLines` and `missionLedgerUnparseableLines`, in place of a line position, Q-4) with `workPackages[]`. | §4.4; Core needs §0 |
| FR-014 | `GET /missions` and `GET /events` are kept and re-specified (§4.5): `ledger: unparseable` replaces `ledger: events_12`; `/events` serves each line as the stored work-package row (FR-006) plus `missionId`, `{missionId, event_id, idempotency_key?, sent_at, row: WorkPackageRow}`, unredacted; the SSE `id`, `Last-Event-ID` and the overview's `streamCursor` are the `event_id`, the all-zero ULID resumes an empty ledger from the start, and an `event_id` the ledger does not hold opens with `log-truncated` (Q-4, Q-6, Q-7). | §4.5; 25 Dec ruling "leave them for now" |
| FR-015 | Events serves none of §4.6's judgements (cleared verdicts, cancellation classification, readiness, legality, approval bound, windows, decision index, replayed run position beyond `missionPosition`, "is it done"). No Events rule names a state, a row type's meaning, an actor prefix or a value of Core's vocabulary; none of the rules Core retired (C-008: lane-name keying, `doing`, `in_review`-keyed approval or verdict clearing, an approval lift, a claim sidecar) appears in the contract. Retiring these from Events assigns none of them to Core: whether a guarantee behind one is needed, and where it is realised, is governed by C-008. | R §2; Wayfinder "Projections, not judgement"; Operator rev. 2 §1 |
| FR-016 | **Duplicate identities** (restates F2). Lines that share an `event_id` and are JCS-equal (FR-025) are one row: it folds once. Lines that share an `event_id` but are not JCS-equal are a **conflicting identity**: no line is chosen by its position, none of them folds, the fold reports `duplicate_event_id_disagrees` naming the `event_id` (Q-4), and the affected projection (the work package's `WorkPackageState`, and through it `MissionOverview`; `missionPosition` for the Mission ledger) carries an explicit conflict marker listing the conflicting `event_id`s. History serves JCS-equal duplicates as one record and a conflicting identity as none (FR-021, Q-4). The write service's continuity sees the same fold. | Operator rev. 2 §2; §4.1 F2 |

**History in `event_id` order**

| ID | Requirement | Source |
|---|---|---|
| FR-020 | The record order is ascending `event_id` (F1): the authoritative recording order, minted by the service in append order (ADR-0010 D-4). `at` is the occurrence time the writer asserts and does not order records (FR-026). No line position is served: history pages, the cursor, the stream's resume point and anomaly reports use `event_id` alone (Q-4, which removed `seq`). | App. "By event_id"; §4.1; Operator rev. 2 |
| FR-021 | Work-package history (`/work-packages/{wpId}/history` and the all-work-packages route with `wpId` filter) serves every record as a history item: the stored form of FR-006, `{event_id, idempotency_key?, sent_at, row: WorkPackageRow}`, with no further wrapper, typed and unredacted, in `event_id` order, with the page's F2/F3/F12/F13 anomalies; JCS-equal duplicates are one record and a conflicting identity is none (FR-016). Pages continue from an opaque cursor that names the last served record's `event_id`, so every record is retrieved exactly once (SC-011; Q-4). | §4.2; App. Q2; Core needs §1(b), §4; Operator rev. 2 |
| FR-022 | Mission history (`/missions/{id}/history`) serves history items `{event_id, idempotency_key?, sent_at, row: MissionRow}` (`StoredMissionRow`, as FR-021) in record order (`event_id`), with repeatable `eventType` and `order=asc\|desc`, paged by FR-021's `event_id` cursor in either direction (Q-4); FR-016 applies to the Mission ledger; status-ledger rows are no longer merged in. | §4.3; Core needs §1(c); Operator rev. 2 |

**Wire rules** (proposal §2)

| ID | Requirement | Source |
|---|---|---|
| FR-023 | JSON is RFC 8259 / I-JSON (RFC 7493): duplicate member names, unpaired surrogates and non-finite numbers are refused (`400 REQUEST_MALFORMED` in a request; an unparseable line in a ledger). The strict Jackson tree refuses duplicates (`STRICT_DUPLICATE_DETECTION`), non-finite numbers and trailing tokens, but accepts an unpaired-surrogate escape (`"\ud800"`), so the parser and the line reader check for unpaired surrogates explicitly (WP01 §5). Every `integer` member declares `minimum`/`maximum` of ±(2^53−1) in the contract: JCS formats numbers as binary64, so a larger value would be rounded in the stored line (`9007199254740993` becomes `9007199254740992`). | §2; R §3; WP01 §5 |
| FR-024 | The service writes every ledger line, the stored row of FR-006, in JCS form (RFC 8785) plus `\n`; clients never have to send JCS. On read, a line is parsed then canonicalised; a valid non-JCS line is read, not refused. **JCS is an in-repo writer over the strict Jackson 3 tree** (settled by WP01 §5): members sorted by `String.compareTo` (UTF-16 code units), only `"`, `\` and control characters escaped, numbers in ES6 shortest form through `io.github.erdtman:java-json-canonicalization:1.1`'s `NumberToJSON`, with the in-repo formatter as the fallback (carrying the `Double.MIN_VALUE` fix: `5e-324`, not `4.9e-324`). It passes the RFC 8785 vectors and agrees with ES6 `Number::toString` on 200,000 binary64 values, on the JVM and in the native image. | §2; WP01 §5 |
| FR-025 | **Stored-row equality** is byte equality of the JCS form of the whole stored row `{event_id, idempotency_key?, row}` (FR-006), `event_id` and `idempotency_key` included (settles #438). It decides duplicates (FR-016). It is not the test for a retried request, which compares only the nested `row`s (FR-037). | §2; #438; Operator rev. 2 |
| FR-026 | **`at` is occurrence time.** It is the time the writer asserts the recorded occurrence happened: `YYYY-MM-DDTHH:MM:SS[.f{1,9}]+00:00`, range-checked, compared as an instant wherever it is compared. It is not the recording order (FR-020). No row is refused because its `at` is earlier than recorded rows' (a delayed observation is legitimate and accepted) or because of the service clock: the former `at_regressed` refusal and the five-minute clock-ahead check are dropped, as no demonstrated guarantee requires them (WP03 confirms this and brings any such guarantee back as a question). `event_id` matches `^[0-9A-HJKMNP-TV-Z]{26}$` exactly. | §2; Operator rev. 2 |
| FR-027 | Host and developer values are never stripped, redacted or refused for what they are, at any depth; closed forms refuse undeclared members whatever their name; the service computes no `session_duration_s`. No route redacts; `domain/redaction/*`, `LeakClasses`, `Projector` and `StatusRowSanitizer` are deleted. The docs warn: do not publish ledgers. | §2; App. host values, Q2 |
| FR-028 | Nullability uses `type: [X, 'null']`; no `oneOf` with `{type: 'null'}`. | §2 |

**Refusal codes and named enums** (proposal §3.5)

| ID | Requirement | Source |
|---|---|---|
| FR-029 | `WriteRefusalCode` and `WriteRefusalReason` are named, open enums (`x-enum-open: true`) with the §3.5 members: `EVENTS_12_LOG` removed, `SERVICE_FAULT` (500, a defect) added, no `at_regressed` reason; the reason is a `reason` member, not part of the `type` URN; `instance` stays a JSON pointer; `title`/`detail` are not contract. The read refusal codes and `FoldAnomalyReason` are open named enums too. Each is open for a stated reason (FR-039): a client routes a refusal code it does not know to generic handling, and a reader shows an anomaly reason it does not know. **Closed** (WP01 §6): `OperationalFactType`, which is a discriminator value (FR-032), so an unknown value has no variant to land in, as for `kind` and `event_type`; the fact payloads' values (`decision`, `result`, guard `result`) and `AuthorityBasis`, for which no reason to keep them open was found. | §3.5; #440; Operator rev. 2; WP01 §6 |
| FR-030 | F0: one line reader in `domain-model` returns a sealed result (row or `Unparseable(reason)`); `OperationalFactReader.Unreadable` becomes a result, not an exception. Any other exception is a defect (FR-029's `SERVICE_FAULT`). | §3.3 items 5–6; #439, #440 |
| FR-036 | **A maintainable generated client that meets actual consumer needs.** The generated Python clients give Core typed reads and writes of every row form, the named enums, absent versus `null` in deltas, and unknown values only where FR-039 allows them (kept, not rejected). `DurabilityAck.fsynced` is removed. The generator settings are those WP01 settled (§8, client E: every kept shape round-trips as identical JCS bytes): (1) the `REMOVE_ANYOF_ONEOF_AND_KEEP_PROPERTIES_ONLY` normalizer is removed and the stock enum check kept (its deletion deleted); (2) a `model_enum.mustache` override adds `_missing_` for `x-enum-open` enums, returning an `UNKNOWN` pseudo-member that keeps the raw value; (3) `model_generic.mustache`'s `from_dict` passes only the keys present in the input, so absent stays absent and `null` stays `null`; (4) the model view hoists titled enums and titled `oneOf`s (including inside `allOf` parts) as well as titled objects, and derives each `discriminator` and its `mapping` from the variants' `const` (C-009); (5) `useOneOfDiscriminatorLookup=true`; (6) `disallowAdditionalPropertiesIfNotPresent=true`, so the client refuses an unknown member of a closed form instead of silently dropping it (FR-039); (7) no `enumUnknownDefaultCase` (`_missing_` supersedes it). Any Spring models are generated from the same model view; the services keep validating raw JSON with the schema validator and map rows by hand. The interface was simplified where a simpler shape serves the consumer (the stored-row composition, the `fact_type` payload selection); the 33-variant Mission envelope was kept because no simpler shape gives typed payloads. No per-family Python fallback is needed. | §7; R §1 ("generated clients"); Operator rev. 2 §3; WP01 §1, §4, §8 |

**Idempotent retry, claims and tolerant reading** (Operator revision 2)

| ID | Requirement | Source |
|---|---|---|
| FR-037 | **Retried requests.** Equivalence of a retried request is distinct from equality of stored rows (FR-025). **`Idempotency-Key` stays optional** (Operator ruling, 26 Dec, first-hand: "Keep it optional"). A write without a key is never recognised as a retry: retried after a lost response, it appends its rows again. That is the caller's choice, and the contract says so. A keyed write is recognised **from the ledger alone**, with no side table: the rows stored under the key, in order, have their `row` members (FR-006) compared as JCS with the rows the request makes; service-minted members never take part. **Equal:** nothing is appended, and the answer carries the first ids. **A strict prefix** (a write cut short, e.g. the service stopped between a unit's rows): only the missing rows are appended, once, ids are minted for them alone, and the answer carries all the ids. **Otherwise:** `422 IDEMPOTENCY_KEY_REUSED`, nothing appended. An all-or-nothing append alone is not enough, because a torn second line is repaired away while the first stays (WP01 §7). The acknowledgement carries **no `replayed` flag** or other per-answer member (`DurabilityAck.replayed` and the batch status rule derived from it go): the first answer, a completing answer and a replay are byte-identical, `{event_ids}`, which is the "one consistent acknowledgement". So a keyed write that was interrupted (response lost, or the service stopped mid-write) and retried with the same key and request ends with each of its logical rows recorded exactly once; once a retry is answered, no unit is left partly recorded. A completed unit need not be contiguous: a write landing between the cut and the retry sorts before the completed row in `event_id` order, which leaves the projection unaffected (the row carries the unit's `at`). The work-package and Mission write routes both meet this (SC-012). ADR-0010 D-4 is amended in WP03 (T069) with this text: "A keyed write is recognised from the ledger. Request equivalence compares the stored `row`s under the key with the request's rows as JCS; service-minted members never take part. Equal: no append, the first ids. Prefix: the remainder is appended once. Otherwise: 422." | ADR-0010 D-4; Operator rev. 2 §2; Operator 26 Dec (key optional); WP01 §7 |
| FR-038 | **A claim is recorded in exactly one place.** The claim members (FR-003's claim triple and `implementer`) are recorded only by an annotation. The contract defines no claim member on a transition, and no fold rule reads a claim from a transition, including from its open `policy_metadata`: the projection's claim slots come from annotations alone (F7). A transition and its claim are sent as one unit (US1): `TransitionUnitRequest = {transition: TransitionRow, annotation?: AnnotationDelta}`, closed; the service writes the transition row, then an annotation row carrying the transition's `mission_id`, `wp_id`, `at` and `actor` (WP01 §7). `TransitionRow` has no claim member; claim-like words inside its `policy_metadata` are the writer's vocabulary, recorded and never read as a claim, and `policy_metadata` carries no `propertyNames` restriction. A transition sidecar and an annotation therefore cannot disagree, and RC9's contradictory claim behaviour cannot arise. Exercised under normal execution, interruption and retry (SC-014). | Operator rev. 2 §3; §3.2 Claims |
| FR-039 | **Tolerant reading is deliberate and agreed.** The supported unknown values are exactly: the values of the open enums of FR-029 (the write and read refusal codes and reasons, `FoldAnomalyReason`), and the members of the named open objects of FR-001 (`policy_metadata`, `evidence`, `review_result`, `review`, `policy_source`, `cleared_merge`, `significance_score`, `actual_participants` items, as WP01 §6 lists them). For each, the OpenAPI contract marks it (`x-enum-open: true`, `x-open: writer-vocabulary`) and states why it is open; the Java services accept, store or serve it as the contract says; the generated clients keep it (`_missing_`, FR-036). A discriminator value (`kind`, `event_type`, `fact_type`) is never open: a new row or fact type is a new variant. **Write and read sides differ for open enums:** the write side refuses an unknown value (the strict schema is the write gate), while the read side (WP04) must not refuse an open-enum value that a newer writer stored: networknt enforces `enum` and does not know `x-enum-open`, so stored lines are not validated with `enum` checks at open locations (or the validator relaxes `enum` where `x-enum-open` is set). Everywhere else contract, services and clients alike refuse an unknown value or member; the clients refuse an unknown member of a closed form (`disallowAdditionalPropertiesIfNotPresent=true`) rather than drop it. No other tolerance is added (SC-013). **Adds only in a major** (Operator ruling, 26 Dec, first-hand): because generated clients stay strict, a member added to a served closed form is a breaking change and waits for a major release, unless it goes into a declared open object. (By the same client behaviour, a value added to a closed enum breaks older clients too, unless the enum is open.) This assumes Core installs the generated clients and the services at the same version (lockstep 13.x, FR-052); Core's `>=13,<14` pin does not by itself make an older client safe against a newer service's additions. | Operator rev. 2 §2; §3.5; WP01 §6; Operator 26 Dec (adds only in a major) |

**CloudEvents as a convention** (proposal §6)

| ID | Requirement | Source |
|---|---|---|
| FR-031 | `contracts/cloudevents/` holds the ADR-0001 envelope schema and a hand-written type registry of **36** entries (3 work-package kinds, 33 Mission variants); each entry's `dataschema` `$ref`s its OpenAPI `Stored*Row` component. No route speaks CloudEvents. A Gradle and contract-tool check proves every `$ref` resolves and every stored form has exactly one type. The registry moves when the package copy is deleted, so `main` never holds two. | App. CloudEvents ruling; §6 |

**Kept enablers** (ruled kept with no current consumer; no new feature work)

| ID | Requirement | Source |
|---|---|---|
| FR-032 | **Operational facts:** the third row kind, its route, hand-written closed payloads, F11–F13. `OperationalFactRow.payload` is `OperationalFactPayload`, a nested discriminated `oneOf` of `AdmissionFact`, `ContributionBoundaryFact`, `LandingFact` and `ProgressionOutcomeFact`, each stating `fact_type: {type: string, const: …}` (C-009) beside its own members (settled by WP01 §2; `if`/`then` was dropped because the client enforces nothing under it). `definition` moves into `ProgressionOutcomeFact` as a required member, so the schema itself states that `progression_outcome` requires it (WP01's recommendation, recorded here; it leaves the row). | App. Q3/Q4/Q6; §3.2; WP01 §2 |
| FR-033 | **The 10 Mission-level types with no Core writer** (`DecisionPointDeferred`, `DecisionPointCanceled` and the 8 Mission-scope types of §3.4) are typed variants of FR-004. | App. Q3/Q4/Q6; §3.4 |
| FR-034 | **The CloudEvents registry** of FR-031. | App. CloudEvents ruling |

**Launch kept separate** (proposal §5)

| ID | Requirement | Source |
|---|---|---|
| FR-035 | New contract module `contracts/service-launch/` holds `/handshake`, `/health`, `/shutdown` for both services, the `endpoint.json` schema and one `LAUNCHER.md`; the ledger contracts carry ledger routes only; it ships the `openkitty-events-service-launch-client` wheel. #434 is used unchanged and lands before this work. A custom launch client tested against the module is permitted. | R §3 ("process-launching … separate"); §5; #434 |

**Retirements** (each with its governing rule amended in the same change, C-002)

| ID | Requirement | Source |
|---|---|---|
| FR-040 | The Python Events domain package is retired: its models, `schemas/`, `generate.py`, `producer_contract/` (`data/`, `composed/`, `envelope.read.schema.json` and fixtures), the conformance package and its gate, `diary.py`, the package tests and Python pytest-bdd scenarios, and the schema generators (`scripts/generate_{fact_data,mission_row_data}_schema*.py`, `scripts/conformance/`, `scripts/release/check_service_events_version.py`). Incidental Python development tooling and a tooling-only `pyproject.toml` remain. No transitional wheel is published. | R §1; ADR-0011 D2 |
| FR-041 | The Python and Java upcasters, the unpublished `java/` binding, the 347-case upcast corpus and its generator are retired. | App. CloudEvents ruling |
| FR-042 | Lock-interop is retired: the `service.yml` job and its `detect` step, `service/core-pin.json`, `PythonPeer`, `LockInteropSpikeTest`. `LedgerLockProcessTest` and `LedgerLockPeer` are kept. `service-gate` stays green under the same name. | App. "Retire it" |
| FR-043 | Redaction and the sanitizer are retired (FR-027). | App. Q2, host values |
| FR-044 | Dossier rows, their models, schemas and `reduce_mission_dossier` are retired: no consumer exists. | R §3; Core needs §3 |
| FR-045 | `ProjectInitialized` is not a variant: it is a project-level row with no Mission route (Core S1b's decision). | §3.4, §8 |
| FR-046 | Also retired: `contracts/lane-vocabulary.md`, `contracts/total-order.md` and the `total_order` fixtures; `x-source`/`x-derived` entries pointing into the package and `citation_check.py`; `EVENTS_12_LOG`, `Events12Refusal`, `MissionDroppedEvent.events-12`, `ledger: events_12`; `reviewVerdict` and the three-handle read `Actor`; `StatusReducer.PORTED_EVENTS_VERSION`; parity tests (`status_transition_parity`, `CanonicalKeyParityTest` and siblings, the fold-differential corpus). | §8; R §3 ("parity assertions") |
| FR-047 | **`MissionNextInvoked` is retired; settled.** The Operator ruled "Retire it" first-hand in S1b-α's session on 26 Dec (Core DM `01MASGC2E0CR4T75DPBNMESCCK`); Core's readers go in S1b WP15 T090. There is no 33rd variant, and the route refuses it as an unknown `event_type`. This supersedes proposal §3.4 and §9 item 7. | Core S1b-α answer |

**Release** (proposal Appendix Q5; plan WP07)

| ID | Requirement | Source |
|---|---|---|
| FR-050 | One `v13.0.0` line: a `v*` tag publishes, on GitHub only (never PyPI), the services as Linux and Windows native images (linux-x64, linux-arm64, windows-x64) and the JVM jar, the three contract bundles and the three client wheels, each with sha256 and provenance, all at the release version. `service-release.yml` owns `v*`; `publish-release.yml` is deleted; the `service-v*` line ends. | App. Q5; plan WP05, WP07 |
| FR-051 | **No macOS native build and no macOS CI** for v13.0.0. A Mac runs the JVM jar, which is not qualified there; the release notes say so. Nothing in the cut reintroduces macOS natives or macOS CI legs. | Operator, 26 Dec, relayed: "we aren't keeping the MacOS native build in CI. it goes, same as we did for charter."; ADR-0009; #407 |
| FR-052 | Full-lockstep contract versions: every contract module's `info.version` is exactly the release version (`13.0.0-SNAPSHOT` on `main`, then `13.0.0-rc.N`, then `13.0.0`); `contracts/versioning-and-compatibility.md`, `breaking_check` and `release_check` state and enforce that rule. The write protocol header's major version becomes `2`. `versioning-and-compatibility.md` also states FR-039's **adds only in a major** rule (Operator, 26 Dec): within 13.x no member is added to a served closed form (only to a declared open object), because the generated clients refuse unknown members; it rests on Core installing clients and services at the same version, and `breaking_check` reports such an addition as breaking. | App. "Full lockstep"; §3.1 |
| FR-053 | Release order: `v13.0.0-rc.1`, Core S1b-α integrates, further rcs if needed, then `v13.0.0`. Tags are the Operator's act. `scripts/changelog.py collect` folds both fragment folders into one 13.0.0 section, nothing hand-edited. | App. Q5; plan WP07; CLAUDE.md |

**Documentation**

| ID | Requirement | Source |
|---|---|---|
| FR-060 | `COMPATIBILITY.md` and the changelog fragments list every 13.0.0 break honestly (at least: `event_id` record order, JCS lines, host values served as sent, no redaction, one Mission envelope, `kind` on every row, absent/`null` deltas, nested stored rows and history items, `replayed` removed from the acknowledgement, generated clients refusing unknown members of closed forms, Events 12 and upcaster retirement, Python-only checks no longer run). During WP03a–WP05 the package README carries a banner that the package no longer describes the service wire. | R §4 ("document … honestly"); plan WP03a, WP06 |
| FR-061 | Missions in flight: **Core does not seed.** Re-logging a pre-13 Mission is consumer guidance only, done with the generated client (ADR-0010 D-6 as reworded by #439); the default is to finish open Missions before upgrading. Events builds no migration machinery. | ADR-0010 amendment of 2026-12-26; R §4 |
| FR-062 | Draft Wayfinder notes, written to Wayfinder's practice, for its lander: "one contract, two bindings", ADR-0008's record order and projections, CloudEvents as a convention. | R §5; ADR-0011 open points |

### Non-Functional Requirements

| ID | Requirement |
|---|---|
| NFR-001 | **Every slice leaves the tree working.** The cut is one PR (C-004); after each WP's commits, the required checks `acceptance`, `service-gate` and `docs-build` pass under unchanged names, `./gradlew verifyAll` passes, and both services run. Nothing is moved only to be deleted later. |
| NFR-002 | **The existing performance gates hold.** The read service's NFR-001 (overview over ≥ 500 Missions) and NFR-004 (connections and appends) budgets in `PerfBudgets.java` keep passing on the JVM and native legs, with the one fold and the new projections; a ceiling changes only by a new measurement (ADR 2026-10-05-2). |
| NFR-003 | **Native images build.** Both services build as GraalVM native images on linux-x64, linux-arm64 and windows-x64 and pass their native smoke tests, with JSON Schema validation and the JCS writer inside the image. Settled by WP01 §5 (linux-x64, outside Spring): the validator is networknt `json-schema-validator` **3.0.8**, the version already pinned in `gradle/libs.versions.toml`, Draft 2020-12, format assertions on, each titled schema compiled from the inlined bundle; its jar ships its own native configuration. The native build's GraalVM reachability **`metadataRepository` stays enabled**, because `format: date-time` (the `ethlo` parser's `leap_second_dates.csv`) fails without it. Validator, Jackson 3 and JCS add **about 19 MB** to a plain image (14.4 MB to 33.3 MB); JVM and native results are byte-identical. The size and start-up deltas inside the Spring images are measured in WP03. |
| NFR-004 | **No compatibility machinery.** No transitional package, adapter, duplicate reducer or writer, fallback reader, upcaster, parity test, Events 12 reader or migration path is added or kept. |
| NFR-005 | **Compatibility review.** Every contract change (WP03a, WP03b, WP04, and the CloudEvents move) gets the charter's deliberate compatibility review, recorded in its PR; it documents each break, it does not prevent breaks. An adversarial squad with an opposed lens is recommended for WP03a, WP03b and WP04. |
| NFR-006 | **One representation of each rule.** Each row form exists once (the OpenAPI component), serving both its request and stored form (FR-006); the registry, the services' validation and the clients reference or generate from it. |

### Constraints

| ID | Constraint |
|---|---|
| C-001 | The Operator's full-cut ruling binds this Mission; the Appendix rulings supersede the proposal's body. |
| C-002 | The charter, ADR-0001, ADR-0004 and the required checks (including the packaged conformance gate) stay in force until each is amended **in the change that retires what it governs** (ADR-0011, Consequences). The plan assigns the amendments: ADR-0002 D4 and charter Package Boundary/Services test-only coupling in WP02; charter Language Bindings bullets 1 and 4, new ADR-0012, ADR-0010 D-4/D-8 in WP03a; ADR-0010 D-8 "no redaction" in WP04; charter bindings, Package Boundary, Policy Summary, ADR-0001 (amended), ADR-0004 package line, ADR-0011 status in WP05; ADR-0004 and ADR-0003's `service-v*` part superseded, charter Services and Deployment Constraints in WP07. Each amendment cites wayfinder `612f2bf` and the Appendix ruling it carries out. |
| C-003 | The required check names `acceptance`, `service-gate`, `docs-build` do not change. |
| C-004 | **The cut lands as one PR** (Operator ruling, 2026-12-26, first-hand: "One PR, the stated rule is dumb and needs to go"). One branch from `main` and one PR to `main` carries every WP. It closes #436, #438 and #440, plus the remainder of #429 and #432. The PR is built and reviewed WP by WP, and every WP's commits leave `main`-equivalent state working (NFR-001). The one-issue-one-PR rule itself is removed by PR #441. Implementers never merge. Changes are recorded as changelog fragments only, never in a hand-edited `[Unreleased]`. |
| C-005 | Releases go to GitHub only, never PyPI. No Events release depends on a Core release, and Core depends only on published Events artefacts; no dependency is circular. |
| C-006 | **The Operator applies personally** the tag ruleset protecting `v*` and then, once it is in place, the move of the release environment's tag policy from `service-v*` to `v*`, before the first `v13` tag, and deletes the unused `pypi` and `testpypi` environments (Q-28). The Mission neither prepares nor applies them. |
| C-007 | **No macOS.** No macOS native image and no macOS CI job or leg in any WP (FR-051), as for Charter. |
| C-009 | **Contract-authoring style** (settled by WP01 §1; every contract WP follows it): each variant of a `oneOf` states its tag once, as `{type: string, const: <value>}` (without `type: string` the generator types the tag `Any` and every parse matches several variants); the contract carries **no `discriminator` keyword** (`contract_resolver.py` refuses it), and the Python model view derives each `discriminator` and `mapping` from the `const`s, so the `const` is the single representation of the tag; patterns use **no `\p{…}` classes** (Python's `re` has none), and write character classes as explicit ranges, e.g. `^[^\s\u0000-\u001f\u007f-\u009f]+(?![\s\S])` for "no whitespace or control characters". |
| C-008 | Core's internals are Core's: requirements on Core below are coordination items, not prescriptions. **Core is not commissioned to reproduce the methodology Events retires** (Operator, revision 2, which rejects the earlier framing "leave every lane-keyed rule with Core"). The division is: Charter provides authored definitions, applicable governance and authorisation semantics; Core executes those definitions, evaluates declared guards and interprets recorded facts against applicable requirements; Events records, persists and serves operational facts and factual projections. For each incumbent mechanism (approval lifts; hardcoded review-state behaviour, including clearing a verdict on a forced exit from review; approval bounds and evidence windows; claim sidecars and special transition rules; cancellation and review-independence assumptions; and the proposal's other Core walks, such as implementer of record), the legitimate guarantee is established first. A guarantee that is needed is realised through definition-driven execution in Charter and Core; a mechanism that merely preserves incumbent methodology is retired. Nothing is ported mechanically into Core. This is coordinated with Core through the Dispatcher, who relays it to Core S1b-α as the Operator instructed; it is not an Events requirement on Core. **Core's settled outcome** (S1b-α's guarantee review, with the Operator's rulings first-hand in Core's session on 26 Dec; relayed by the coordinator): Core retired as incumbent methodology the approval lift, `in_review→done` as approval, the forced-exit verdict clear (Core compares the verdict's `eventId` against the cycle start), the rewind sentinel, the hollow-review warning, lane-name keying, #7794, the claim sidecar, the #6093 seed rule, `doing`, `ALLOWED_TRANSITIONS`, #7578 stamp stripping, the #5721 heuristics (replaced by #429's recorded authority) and canceled-content and line attribution. Core keeps one invariant, its own: only content covered by a recorded acceptance lands, keyed on the authored accepting transition and the execution grant, read from Events' served history. Core's interim checks `REVIEW_NOT_INDEPENDENT` and `IMPLEMENTATION_MISSING` stay until definitions declare them as guards (Charter #897, Open Packs #531); force bridges guards only on declared edges. For Events this needs nothing new in the interface: Core reads a review cycle's full actors from history and writes `lane_head` on every transition, and **none of the retired rules may appear in the Events contract** (FR-015). Row-set guards (proposal §9 item 10) and the choice of launch client (item 16) are **owned by Core**. Core S1b-α answered on 26 Dec (Core re-plan, DM 01MASP5FVGR4QYDJE07CQVRAE1):
- **Item 10.** Core retires its row-set guards: the status-log-loss guards, the commit-door check, the status-log merge driver and the landing union. A Core migration removes its merge-driver registration. `commit_introducing_status_event` uses the claim transition's `lane_head`. The git hazards of the storage folder stay Events' under ADR-0010 D-7: Core does not read the storage, and it no longer detects a ledger line lost through git.
- **Item 16.** Core keeps its hand-written stdlib launch client, tested against `contracts/service-launch`. The ledger is read and written through the generated clients.
- **409 `LEDGER_UNPARSEABLE`.** Core maps it to its own refusal, `STATUS_LEDGER_UNPARSEABLE`, whose remedy is repair by hand or the `status-log-repairs` route. |

## Dependencies on Core S1b-α

Core's adoption is the end state and the real critical path (plan, Risk 6).

| Item | State |
|---|---|
| **Methodology is not ported to Core** (C-008) | **Settled by Core.** The Operator's revision-2 clarification was relayed to Core S1b-α, which completed its guarantee review: the incumbent mechanisms are retired, one Core invariant is kept (only content covered by a recorded acceptance lands, read from Events' history), and two interim checks remain until Charter #897 and Open Packs #531 declare them as guards. Nothing new is needed in the Events interface; Core reads a review cycle's full actors from history and writes `lane_head` on every transition. None of the retired rules may appear in the Events contract (FR-015). |
| Claims as annotations, `null` release; `lane_head` on every transition; `implementer` at claim time; `kind` on every row | Accepted by S1b-α (proposal §9 items 1–4). Claims are recorded only in annotations (FR-038). |
| Stop sending `mission_slug`; `shell_pid` as an integer; drop `tracker_refs`, `release_runtime_claim`; move Retrospective rows to the Mission route, dropping `lamport` and the `retrospective.*` block; keep `profile_source` invariants Core-side; read history in `event_id` order with the `event_id` cursor (FR-021, Q-4); interpret the decision and `mission_next` rows of §4.3 as Core's own definitions require; delete `dossier/events.py`; wire `status-log-repairs` into Core's doctor | Coordination items (proposal §9) |
| **`MissionNextInvoked`'s readers** | **Settled: retired** (FR-047). Core removes its readers in S1b WP15 T090. |
| **`session_*` fields at a row's top level** | **Settled: no Core writer sends them.** `session_started_at`/`session_ended_at` appear only in Core's sanitizer on the direct-write path S1b removes. The closed forms refuse them, and nothing moves into `policy_metadata`. This supersedes proposal §2's host-values note and §9 item 8. |
| Missions in flight | Settled: Core does not seed (FR-061). |
| Row-set guards; launch client | Settled by Core as owner (C-008): the guards are retired, and the launch client is hand-written and tested against `contracts/service-launch`. |
| Retries | Core retries a write whose response was lost with the same `Idempotency-Key` and the same request (FR-037). The key stays optional in the contract (Operator, 26 Dec). **Recommendation to the Core owner, not an Events rule:** Core's generated-client usage sends a key on every logical write, so that a lost response can be retried without a second append. |
| Versions | Core installs the generated clients and the services at the same version (lockstep 13.x). FR-039's "adds only in a major" rule rests on it: the clients refuse unknown members of closed responses. |
| Integration | S1b-α may generate development clients from a pinned `main` commit before WP07; it moves writes, reads and launcher onto the rc wheels at `v13.0.0-rc.N`; Core 4.0 pins `openkitty-events-*-client>=13,<14`. |
| Release pinning and vendoring | **Changes for Core; to be told to S1b-α before `v13.0.0-rc.1` is tagged.** The release tag is `vX.Y.Z[-pre]` (`v*`); there is no `service-v*` tag any more, so a pin or vendor tool that accepts only `service-v*` tags (Core's `service_pin.py` tag pattern, `services/vendor.py`) must take `v*` (FR-050, ADR-0003 amendment of 2026-12-27). The asset set is ADR-0003's table: there is no `conformance-fixtures-<ver>.tar.gz` (Q-20: Core drops it from its vendoring and retires the two conformance tests that read it) and no `macos-arm64` native (a Mac runs the jar; a pin that names a macOS native must resolve it to the jar). |
| Wire changes of 27 Dec | **Changes for Core's writer and reader**, as the contracts state them: every write carries the required `Sent-At` header, stored as `sent_at` (Q-5); `recorded_at` is removed from the four DecisionPoint rows and `FollowUpRecorded` (Q-5); no `seq` is served anywhere, and history pages and anomalies use `event_id` alone (Q-4); the stream resumes from an `event_id`, and an empty work-package ledger's `streamCursor` is the all-zero ULID, which the stream accepts (Q-6, Q-7); Core may write the new Mission row `StepTransitionRefused` when it refuses a step transition (Q-13); a number not written as an integer whose magnitude lies above 2^53−1 and below 1e21 is refused at write with `400 REQUEST_MALFORMED` (Q-23). |

## Success Criteria *(mandatory)*

- **SC-001 (the end state).** Core 4.0 runs on generated clients from a `v13.0.0-rc.N`: its `src/` imports no `spec_kitty_events`, and its writes, reads and launcher go through the services. Further rcs absorb Core's findings; then `v13.0.0` is tagged.
- **SC-002.** `src/spec_kitty_events/`, `java/` and every artefact in FR-040–FR-046 are absent from `main`; no contract file references the package tree.
- **SC-003.** Each Core snapshot field in proposal §4.4's mapping is served by `WorkPackageState` or `MissionOverview`, and each is pinned by a WP04 golden ledger (the golden list in plan WP04) with expected state, overview and history page.
- **SC-004.** The User Story 2 outcomes are observed against running services: `stale_from_lane`; a delayed observation (a continuous transition whose `at` is earlier than the last applied transition's) accepted and folded in `event_id` order; `409 LEDGER_UNPARSEABLE`/`ledger_unparseable` on both sides; `500 SERVICE_FAULT` for an injected defect. No refusal reason `at_regressed` exists in the contract.
- **SC-005.** The JCS writer passes the RFC 8785 test vectors on the JVM and in the native images; the CloudEvents registry check passes with 36 entries.
- **SC-006.** `client_smoke` and `scripts/ci/python-client/check.sh` exercise an unknown open-enum code and a `null` clear against a running service, and pass.
- **SC-007.** Every WP PR leaves the required checks green and `./gradlew verifyAll` passing (NFR-001); the NFR-001/NFR-004 perf gates pass on the release build.
- **SC-008.** The `v13.0.0` release carries natives for linux-x64, linux-arm64 and windows-x64, the jar, three bundles and three wheels, all versioned 13.0.0, and no macOS artefact.
- **SC-009.** `COMPATIBILITY.md` lists every break of FR-060, and a reader can find each retired capability's reason.
- **SC-010 (one contract, both forms).** For every row family, from the one definition: a valid request validates and is accepted; a request carrying `event_id` is refused; the stored row as served (the nested `{event_id, idempotency_key?, row}` of FR-006, with and without `idempotency_key`) validates against the stored form in the services and parses and re-serialises unchanged in the generated client. No second, hand-copied stored schema exists.
- **SC-011 (paging and duplicates).** (a) Ledgers holding duplicate and conflicting `event_id`s, paged to the end in work-package and Mission history (`asc` and `desc`), return every record exactly once (Q-4: JCS-equal duplicates as one record, a conflicting identity as none). (b) A ledger with JCS-equal duplicates and one with a conflicting identity, each served from at least two permutations of its lines, give the same `WorkPackageState`, `MissionOverview` and `missionPosition` in every permutation; the conflict is reported and marked (FR-016).
- **SC-012 (lost response and retry).** Against a running write service, through the generated client: a write whose acknowledgement is dropped is retried with the same `Idempotency-Key` and receives the same acknowledgement with the same `event_id`s; the ledger and history hold each row once; the same key with a different request answers `422 IDEMPOTENCY_KEY_REUSED`. Exercised on the work-package and the Mission route.
- **SC-013 (tolerance agreement).** For each open enum and open object of FR-039, a check shows that the contract marks it open with its reason, the Java services accept or serve an unknown value or member there, and the generated client keeps it; for a closed form, all three refuse an unknown member. One check per location, not per value.
- **SC-014 (transition plus claim).** A transition-plus-claim unit is exercised against running services under normal execution, under interruption (the response lost, and the service stopped between the unit's rows), and under retry with the same key. Each ends with the transition and its claim annotation recorded exactly once and the same `WorkPackageState` as normal execution; at no point does the projection show a claim from anywhere but an annotation (FR-038).

## Risks

From `research/mission-plan.md`, "Risks"; mitigations there.

1. Python client generation of the discriminated `oneOf`s (32 + 3 + fact payloads) and of the stored-row composition; settled by WP01 (FR-006, FR-036, C-009), with the residual risk that a construction outside client E's tested set fails.
2. Template fragility (`_missing_`, absent/`null`) across generator upgrades.
3. JCS and schema validation in native images.
4. Git rewrites of the default storage (covered by `event_id` order, FR-016's position-independent duplicates, `LogTruncated`, full-position paging; D-7's standing rule remains).
5. Python-only checks (total order, lifecycle replay, parity corpora) are lost deliberately; WP04 goldens cover the rules Core relies on.
6. Core's adoption is the real critical path (~116 fold call sites, ~90 test files, launcher, writer changes); interface frozen at WP04 except fixes.
7. The WP03a–WP05 window, when the unreleased package on `main` does not describe the wire.
8. The kept enablers have no consumer; their goldens and the registry check keep them honest.
9. Review load: three mandatory compatibility reviews.
10. An interrupted keyed write may leave part of a unit durable before the retry (FR-037, SC-014); the retry completes it from the ledger (WP01 §7's prefix rule), and WP03 implements it against the running service and amends ADR-0010 D-4. An unkeyed write has no such protection (the key is optional).

## Non-goals

Per the ruling's "not commissioned" list (§4) and its closing lines:
- transitional domain packages or wheels, including any 12.x/13 bridging wheel or deferral to 14.0.0;
- legacy compatibility adapters, Events 12 readers, upcasters;
- duplicate reducers or writers, including moving the fold into Core;
- porting the methodology Events retires into Core (C-008);
- fallback implementations;
- historical data migration machinery (including Core-side seeding);
- continued maintenance of superseded contracts merely because they existed;
- an additional compatibility design or release qualification programme;
- new feature work on the kept enablers;
- macOS natives or macOS CI.

## Revision 2 changelog

The Operator's corrections of 26 Dec (`research/operator-steer-revision-2.md`, verbatim) are carried out in the body above; no section overrides another.

| Id | Correction | Realised in |
|---|---|---|
| R2-1 | Core is not commissioned to reproduce Events' retired methodology; guarantees first, definition-driven execution in Charter and Core, else retire. Core's settled outcome is recorded. | Context ("Retiring a rule from Events does not move it to Core"); US3.2; FR-015; C-008 (with Core's settled outcome); Dependencies (first row); Non-goals; WP06 T079 |
| R2-2 | Stored-row composition: no `allOf` over a closed request schema; one authoritative contract; both forms exercised. | FR-001, FR-006, NFR-006, SC-010; WP01 T063; WP03 T067; WP08 T072 |
| R2-3 | Paging and duplicate identities: full-position cursor; identical duplicates fold once; conflicting identities treated explicitly; projections independent of line order. | US1.4, US4; Edge Cases; FR-010, FR-016, FR-021, FR-022; SC-011; WP04 T075, T076 |
| R2-4 | Occurrence time versus recording order; `at_regressed` and the clock-ahead check dropped; delayed observations accepted. | US2.2; Edge Cases; FR-008, FR-020, FR-026, FR-029; SC-004; WP03 T068 |
| R2-5 | Stored-row equality versus retried-request equivalence; the lost-response-and-retry journey. | US1.2; FR-025, FR-037; SC-012; Risk 10; WP01 T064; WP03 T069; WP08 T073 |
| R2-6 | OpenAPI, Java and generated clients agree on supported unknown values; deliberate tolerance only. | FR-029, FR-036, FR-039; SC-013; WP01 T065; WP03 T070; WP04 T077; WP08 T074 |
| R2-7 | WP01's objective: a maintainable generated client meeting actual consumer needs; simplify where appropriate. | FR-004, FR-036; Risk 1; WP01 objective and T066 |
| R2-8 | Transition plus claim under normal execution, interruption and retry; a claim recorded in one place. | US1.1; FR-038; SC-014; WP01 T064; WP03 T071; WP04 T078 |

## WP01 outcomes and the rulings of 26 Dec (revision 3)

WP01's findings (`research/spike-findings.md`) and two first-hand Operator rulings are carried out in the body above; no section overrides another.

| Id | Outcome or ruling | Realised in |
|---|---|---|
| R3-1 | Stored rows nest the request row: `{event_id, idempotency_key?, row}`, closed; `allOf`, `unevaluatedProperties`, `readOnly` and per-variant copies rejected; history items are the stored form plus `seq`. (Superseded in part: the stored form gains `sent_at`, Q-5, and history items carry no `seq`, Q-4.) | FR-001, FR-006, FR-014, FR-021, FR-022, FR-024, FR-025; SC-010; WP03 T016, T067, T020; WP04 T036, T037, T038; WP08 T026, T027, T072 |
| R3-2 | Schema style: tag as `{type: string, const: X}`; no `discriminator` keyword (derived in the model view); no `\p{…}` classes. | C-009; FR-004; WP03 T015, T016; WP08 T026 |
| R3-3 | `fact_type`: a nested discriminated `oneOf` inside `payload`; `definition` moves into `ProgressionOutcomeFact`. | FR-032; WP03 T016 |
| R3-4 | Generator settings (client E). | FR-036; WP03 T018 |
| R3-5 | Open lists: `OperationalFactType` removed (a discriminator value); fact values and `AuthorityBasis` closed; the read side does not refuse a stored open-enum value. | FR-029, FR-039; Edge Cases; WP03 T017, T070; WP04 T077 |
| R3-6 | Operator, 26 Dec: "Adds only in a major". Clients stay strict; a member added to a served closed form waits for a major unless it goes into a declared open object; lockstep 13.x install assumed. | FR-039, FR-052; Dependencies (Versions); WP02 T009; WP03 T018, T070 |
| R3-7 | Operator, 26 Dec: `Idempotency-Key` stays optional. Unkeyed retries append again (caller's choice; a key per logical write recommended to the Core owner); keyed retries decided from the ledger by the JCS `row` comparison (equal, prefix, otherwise 422); no `replayed` in the acknowledgement; ADR-0010 D-4 text. | US1.2; Edge Cases; FR-037; Dependencies (Retries); Risk 10; WP03 T069, T023; WP08 T073 |
| R3-8 | Transition plus claim: `TransitionUnitRequest {transition, annotation?}`; no claim member on the transition; the fold reads claims from annotations only. | FR-038; WP03 T071; WP04 T078 |
| R3-9 | Validator and JCS: networknt 3.0.8; `metadataRepository` on; about +19 MB; in-repo JCS writer with erdtman `NumberToJSON` and the fixed in-repo fallback; explicit unpaired-surrogate check; `integer` bounds. | FR-023, FR-024, NFR-003; WP03 T014, T019 |

## Operator questions

- **Q-1 (C-004)**: settled. The Operator ruled one PR for the cut; see C-004.
- **Q-2: settled.** The Operator ruled on 26 Dec, first-hand: "Serve with anomaly". History serves a stored fact line with an unknown `fact_type` or value as written and reports it as the F13 anomaly. The ledger stays readable. The docs state that such a line is outside what 13.x clients read.
- **Q-3 (`record_path`, WP08): settled.** The Operator ruled on 27 Dec, first-hand: "Keep, unguard". Core's Retrospective rows keep the member `record_path` as Core sends it (FR-027). `record_path` is dropped from the leak scan's names and from the `forbidden-property-name` lint; the other local-path names stay guarded.
- **Q-4 (`seq`, WP04): settled.** The Operator ruled on 27 Dec, first-hand: drop `seq` from the contract everywhere. The service-minted ULID `event_id` answers "in what order were the records received?". History pages, the cursor, the event stream's resume point and anomaly reports use `event_id` alone. Duplicate lines that share an `event_id` are served as one record, and conflicting ones are reported by that `event_id`. An unparseable line has no id, so reads report only how many the ledger holds ("Count only"); writes still answer 409 `LEDGER_UNPARSEABLE`. FR-010 holds with no exception: the same lines in any order give an identical state.
- **Q-5 (send time, WP04): settled.** The Operator ruled on 27 Dec, first-hand, after the architect's advice: each write request carries one required client-authored send time, "when was this event sent? allegedly". It is distinct from `at` (when the fact occurred) and from `event_id` (receipt order, minted by the service). It is stored in the line envelope as `{event_id, idempotency_key?, sent_at, row}`. It is not part of the retry comparison: under a key, lines already stored keep the first attempt's `sent_at`, and lines appended to complete a prefix carry the retry's own. Events serves it as sent and never compares it with its own clock or with `at`, and no projection uses it. The writer-record times `recorded_at` on the four DecisionPoint rows and on FollowUpRecorded are folded into it and removed from those rows. `created_at` on the WP and Mission created rows keeps its own meaning.
- **Q-6 (stream resume, WP04): settled.** The Operator ruled on 27 Dec, first-hand: "event_id outward". Clients see and send only `event_id` on the event stream: it is the SSE `id`, the `Last-Event-ID` a client resumes from, and the overview's `streamCursor`. A resume delivers the rows appended after the line holding that `event_id`. An `event_id` the ledger does not hold gets the `log-truncated` reset. The byte offset stays an internal detail of the read service and is never served.
- **Q-7 (empty-ledger resume, WP04): settled.** The Operator ruled on 27 Dec, first-hand: "Zero ULID". For a work-package ledger with no row, the overview serves `streamCursor` as the all-zero ULID `00000000000000000000000000`. The stream accepts it as "resume after nothing", so a client that read an empty overview and then connects misses no row. The service never mints that id, it never belongs to a row, and it stays a valid `EventId`.
- **Q-8 (#261): settled.** The Operator ruled on 27 Dec, first-hand: "Into 13.0.0". The 12 Mission lifecycle rows gain optional `agent` and `model` beside `actor` (WP09).
- **Q-9 (#393): settled.** "Into 13.0.0". The Mission-level step rows carry guard outcomes, reusing `GuardOutcome` (WP09). This supersedes the 24 Dec "after 13.0.0", because the 26 Dec rule "adds only in a major" makes a later carrier a 14.0 change.
- **Q-10 (#386 item 2): settled.** "Decide in 13.0.0". `StateName` gains a `maxLength` and states that names compare by code points, with no normalisation (WP09). #386 closes on #443.
- **Q-11 (#429, step rows): settled.** "Into 13.0.0". The optional `authority` record goes on NextStepIssued, NextStepAutoCompleted and MissionRunCompleted, stored and served as written (WP09). Core S1b-α confirmed Core 4.0 writes it. #429 closes in full on #443.
- **Q-12 (contract and release tooling): settled.** "Accept all". WP07 takes #314 (the changelog release-check and the contract lockstep check in the release workflow), the runner part of #151 (`breaking_check` on contract PRs, with its baseline from the latest `v*` tag) and #403 (`breaking_check` prints every finding). The rest of #151 stays open. #180 closes on #443 as obsolete, and WP05 deletes the version-amend check, its test and its Makefile line.
- **Q-13 (#393, refused step transitions): settled.** The Operator ruled on 27 Dec, first-hand: "New row variant". A new Mission-level row `StepTransitionRefused` `{run_id, from_step, event, actor, guard_outcomes (required, non-empty), authority?}` records a step transition refused because no guard set passes. It moves no position. Core may write it when it refuses; Events stores and serves it as written. The Mission row oneOf grows to 33 variants.
- **Q-14 (WP09 choices): settled.** "Accept both". `agent` and `model` sit on the 13 lifecycle rows whose payload has an `actor` (MissionCreated and MissionClosed included). `guard_outcomes` sits on NextStepIssued and MissionRunCompleted, the rows that record the transition taken, and not on NextStepAutoCompleted.
- **Q-15 (#386 item (b)): settled.** "Fix in WP09". Every contract pattern ends with the `(?![\s\S])` anchor guard instead of a bare `$`, so no engine accepts a trailing newline. #386 closes in full on #443.
- **Q-16 (SC-002 and released history): settled.** The Operator ruled on 27 Dec, first-hand: "Leave history". Released changelog sections stay as written; SC-002's grep excludes released changelog history (`service/CHANGELOG.md`'s `[service-v0.1.0-rc.3]` names the package in three lines).
- **Q-17 (CloudEvents ordering attributes): settled.** "Drop them". `lamportclock` and `nodeid` leave the envelope convention (envelope.v2); record order is the ULID `event_id`, carried as `id`.
- **Q-18 (#443 issue dispositions): settled.** The Operator ruled on 27 Dec, first-hand: #43 closes as completed (the typed `AnnotationDelta` binding members serve it; no named type is planned); #132 and #264 close as not planned, citing the cut; #165 closes on #443 for the Events half, and Core's switch is tracked in Core; #300 closes on #443 (`event_id` order), and #72 keeps the design question.
- **Q-19 (#384): settled.** "Fix". One unreadable Mission directory must not fail the whole listing: it is listed as `unreadable` and the other Missions are served (WP06 or WP07 carries the fix; T090). #384 then closes on #443.
- **Q-20 (the `conformance-fixtures` asset): settled.** The Operator ruled on 27 Dec, first-hand: "Drop it". 13.0.0 ships no fixtures asset. Core drops it from its vendoring and retires the two conformance tests that read it, in line with the parity checks given up (#376); Core consumes the generated clients.
- **Q-21 (`contract-compatibility`): settled.** "Keep advisory". The job runs `breaking_check` and `release_check` on contract PRs and reports; `service-gate` does not need it.
- **Q-22 (latest release): settled.** "Keep it". A final `v*` release is marked latest; a prerelease never is.
- **Q-23 (large non-integer numbers, squad review): settled.** The Operator ruled on 27 Dec, first-hand: "Refuse at write". A non-integer number whose magnitude lies above 2^53−1 and below 1e21 is refused with 400 at the write edge, so no accepted write can store a line its own reader refuses. The reader stays strict I-JSON.
- **Q-24 (source citations): settled.** "Drop rule and filler". The lint rule that every contract property cite a source is removed, with the filler citations (`issue-matrix.json` `rows.#436` and the wrong `inputs: [row]` for header-borne or minted members). `x-derived` prose stays only where it states a real rule (a Java class, an ADR, a spec FR or a ruling).
- **Q-25 (pending changelog fragments): settled.** "Prune and rewrite". In #443, fragments whose change the cut removes are deleted, and those that describe an intermediate state are rewritten, so the 13.0.0 notes describe what ships; git history keeps the originals. No fragment says Core owns or keeps a retired rule (C-008).
- **Q-26 (`service-launch` wheel): settled.** "Keep shipping"; review at 14.0 if still unused.
- **Q-27 (`breaking_check` in the rc phase): settled.** "Final tags only". Only final `vX.Y.Z` tags (major ≥ 13) serve as a baseline; before 13.0.0 is final every module reports its initial line.
- **Q-28 (PyPI environments): settled.** The Operator deletes the `pypi` and `testpypi` environments; the release-protection expectations drop them, and #443's settings list names the deletion.
- **Q-29 (read-side validation, landing review): settled.** The Operator ruled on 27 Dec, first-hand: "Document the gap". The read side checks a stored line only for the members its fold reads. A line the fold can read but that the contract refuses (an undeclared member, a forbidden `null`, for example from hand-editing or a leftover `recorded_at`) is served as stored, and a strict generated client may refuse the history page or stream that carries it. Hand-editing a ledger is unsupported. No code change; `COMPATIBILITY.md` and the read service's failure table state the gap.
- **Q-30 (open `duplicate_event_id_disagrees` conflicts, landing review): settled.** The Operator ruled on 27 Dec, first-hand (AskUserQuestion in the implementer's session): "Accept and report". Writes to a work package with an open conflict stay accepted, against the state folded without the conflicting lines. The conflict stays a visible anomaly in every read; Events does not decide which line is right, and Core or an operator decides what it means ("Projections, not judgement").
