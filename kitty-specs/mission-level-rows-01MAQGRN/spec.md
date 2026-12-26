# Feature Specification: Mission-level rows through the ledger services (Events 13.0.0)

**Feature Branch**: `issue-402-mission-level-rows`
**Created**: 2026-12-25
**Status**: Draft
**Input**: open-kitty/spec-kitty-events#402, commissioned by the Operator on 25 Dec 2026 through the Root Dispatcher. It is to ship in 13.0.0, together with #411 and #418 (Operator, in Core S1b's session, Decision Moment `01MAQGSNWJHDT4FST18ME3T1TM`).

## Context

**What's missing.** Undertakings without work packages are legitimate, but nothing can record their history through Events today:
- The write service has routes only for work-package rows.
- The edge refuses any row carrying `event_type`.
- Core writes Mission-level rows itself, in two places: `MissionCreated` to `status.events.jsonl`, and the step-progression (`mission_next`) rows to `mission-events.jsonl`.

The Operator ruled that Core will write and read these rows only through the Events clients ("services only", reads included).

**Governing sources.** Wayfinder, read first-hand at `32e8aad`:
- the disposition of #402: `docs/context/architect-disposition-2026-12-25-events-402-undertaking-progression.md`, sections A–F;
- the rulings on the ledger and the write route;
- the rulings on reads and the storage boundary;
- the rulings on persistence and continuity.

The research record is `kitty-ops/research/2026-12-25-402-mission-level-rows-grounding.md`, on branch `issue-402-mission-level-rows-research`.

**Rulings this Mission implements.** All are the Operator's of 25 Dec, given first-hand through AskUserQuestion unless a Wayfinder record is named.

| # | Ruling | Source |
|---|---|---|
| R1 | Events is a simple ledger: ledger checks only, no state logic and no calculated state. Core decides, Charter supplies definitions, Events records. | Wayfinder rulings, ledger and write route |
| R2 | Every row carries `definition`, Mission-level rows included. | same |
| R3 | Mission-level `definition` names the Mission Type definition as frozen at creation, with its fingerprint. On Mission rows, the lifecycle part becomes optional. | same, further answers |
| R4 | A row with no executable definition carries a declared marker (`ungoverned` or `user-defined`) plus an optional free label, which Events never interprets. | #402 session |
| R5 | Continuity is state-valued: Events holds each subject's last destination and compares it with the row's source. The Mission is a subject. | Wayfinder rulings, further answers; disposition B2 and E1 |
| R6 | Extend the existing rows: Core's `mission_next` rows and `MissionCreated` are recovered, not replaced. They gain `mission_id`, `definition` and, where a row moves the Mission's position, its source, destination and triggering event. No new row kinds. | #402 session |
| R7 | The expected-tail check is optional. "validity of transition / ledger tail is done primarily by state, not by ID." | #402 session |
| R8 | Event ids are minted by the service on every route and returned in the ack. This lands in #418. | #402 session |
| R9 | Retries: an optional client idempotency key. A repeat with the same key and body returns the original ack and id, and nothing is appended. | #402 session |
| R10 | Ledgers are addressed by `mission_id`, in storage the service configures. Mission and work-package ledgers are separate files, each with its own lock. This is #418's boundary, and this Mission builds on it. | Wayfinder persistence rulings; #418 |
| R11 | Mission and work-package progression are independent. A Mission's position is never derived from its work packages, and is served as the latest recorded destination, a factual projection. | Disposition A1, A2, B1 and E4 |

**Out of scope:**
- concurrent Mission-level positions (B3);
- exceptional overrides;
- cancellation as a special form (disposition A: Core effects it, and Events records it as an ordinary row);
- archival;
- broader placement;
- #417;
- the WP routes' own changes, owned by #418.


### Scope widened on 26 Dec (#427; Operator, first-hand)

Section 6 of `research/operator-rulings-2026-12-25.md` records the rulings.

- **The Mission route also accepts 14 further types**, the ones Core writes to a Mission's history. The list is from Core main `05e5bdcb`, `AUTHORITATIVE_NON_LANE_EVENT_TYPES`:
  - the decision envelope: `DecisionPointOpened`, `DecisionPointResolved`, `DecisionPointDeferred`, `DecisionPointCanceled`;
  - the lifecycle envelope: `SpecifyStarted`, `SpecifyCompleted`, `PlanStarted`, `PlanCompleted`, `TasksStarted`, `TasksCompleted`, `WPCreated`, `ReviewerSelfApproval`, `MissionReopened`, `FollowUpRecorded`.
- **New type versions.** Each becomes a `.v2` type with a required `definition` (FR-002) and a ULID `mission_id`. v1 is removed in 13.0.0.
- **Checks.** Form checks only: no decision or lifecycle logic. None of the 14 moves the Mission's position.
- **Where they are stored.** All are written to `mission.events.jsonl`. The status ledger holds work-package rows only.
- **Not part of this widening:**
  - `InnerStateChanged` (#418's annotation route);
  - `DecisionPointWidened` (retired by #426);
  - `MissionNextInvoked` (retired by Core).

### Scope widened again on 26 Dec (#428; Operator, first-hand)

- **Eight further Mission-scope types** ("Bring into #428"): `run.significance.evaluated`, `run.decision.timeoutexpired`, `run.decision.denied`, `mission.started`, `mission.closed`, `mission.completed`, `mission.cancelled` and `mission.phase.entered` become `.v2` with a required `definition` and a ULID `mission_id`; v1 is removed. The Mission route takes 29 types. None of the eight moves the Mission's position.
- **Resolved only, confirmed** ("Confirm resolved-only"): `decision.resolved.v2` is resolved only; a deferral and a cancellation are their own rows.
- **Missions in flight at the upgrade:** "both, the default being: 'finish your open work before upgrading'. The 'log them again' path being documented, as consumer guidance, but not automated."

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Core records a Mission without work packages (Priority: P1)

Core creates a Mission whose Mission Type has no work packages, and advances it step by step to its end. It writes every row through the write client, and reads the history and position back through the read client.

**Acceptance Scenarios**:

1. **Given** a `mission_id` unknown to the service, **When** Core writes `MissionCreated` with `definition`, **Then**:
   - the service creates the Mission's ledger;
   - it appends the row;
   - it acknowledges with a service-minted `event_id`.
2. **Given** the created Mission, **When** Core writes `MissionRunStarted`, then for each step `NextStepIssued` (with from-step, to-step and event), `DecisionInputRequested`, `DecisionInputAnswered` and `NextStepAutoCompleted`, and finally `MissionRunCompleted`, **Then** every row is appended in order and acknowledged.
3. **Given** that history, **When** the read client asks for the Mission's history, **Then** every row is returned as recorded, in ledger order.
4. **Given** that history, **When** the read client asks for the Mission's position, **Then** it gets the latest recorded destination, with no status, next action or legality.
5. **Given** a fresh checkout configured against the same storage, **When** the read client asks for the position, **Then** it is the same position.

### User Story 2 - A stale step move is refused (Priority: P1)

Two performers advance the same Mission concurrently.

**Acceptance Scenarios**:

1. **Given** a Mission whose recorded position is `assess`, **When** a row moves it from `assess` to `report`, **Then** the row is appended.
2. **Given** that row, **When** a second row also moves the Mission from `assess`, **Then**:
   - it is refused with `409 stale_from_step`;
   - the response does not name the recorded position: the refusal detail is fixed text, deliberately, because a refusal never echoes row content (the services' leak-scan rule), so the client re-reads `missionPosition` from the read service and decides again;
   - nothing is appended.
3. **Given** a row that moves the Mission backward, as its authored definition allows (`report` to `assess`, disposition D4), **Then** it is appended: Events applies no graph.
4. **Given** a row that names an expected previous `event_id` that is not the ledger's tail, **Then** it is refused with `409`. **Given** a row that names no expected id, **Then** the tail is not checked.

### User Story 3 - Rows with and without an executable definition (Priority: P1)

**Acceptance Scenarios**:

1. **Given** a row whose `definition` names a frozen Mission Type (`definition_ref`, `revision: "sha256:<digest>"`), **Then** it is accepted, with no `lifecycle_id` required.
2. **Given** a row whose `definition` carries the marker `ungoverned` or `user-defined`, with or without a free label, **Then** it is accepted, and the label is stored as written.
3. **Given** a row with no `definition`, or a marker outside the declared set, or a `definition` mixing a marker with a reference, **Then** it is refused with `400 REQUEST_MALFORMED`.
4. **Given** a later row under a different definition, **Then** it is recorded as written. Events does not reinterpret earlier rows (disposition D2), and it decides nothing about whether the change was authorised.

### User Story 4 - Mission and work-package progression stay independent (Priority: P2)

**Acceptance Scenarios**:

1. **Given** a Mission with work packages, **When** WP rows and Mission rows are written, **Then**:
   - each is appended to its own ledger, under its own lock;
   - neither ledger's continuity reads the other.
2. **Given** all WPs in a terminal state, **Then** the Mission's position is unchanged until a Mission row moves it.

### User Story 5 - Retries are safe (Priority: P2)

**Acceptance Scenarios**:

1. **Given** a write with idempotency key K that was acknowledged, **When** the same request is sent again with K, **Then**:
   - the original ack and `event_id` are returned;
   - nothing is appended.
2. **Given** a second request with K but a different body, **Then** it is refused with `422 IDEMPOTENCY_KEY_REUSED` (#418's code). A key is scoped to one ledger: the same key on the work-package route and on the Mission route names two different writes.
3. **Given** a request without a key, **Then** it is appended as a new row. The state check still guards step moves.

### Edge Cases

- **After the end:** an ended position ("ended, from X") still counts as X for the next move's from-step, with no reserved value: ruled semantics (Operator, 25 and 26 December 2026; option (a), agreed with Core S1b).
- **First step move:** the Mission holds no position. The row's from-step must be `null`, and a named from-step is refused as stale. A `null` from-step on a Mission that holds a position is refused too.
- **Rows that don't move the position** (`MissionRunStarted`, `DecisionInput*`, `NextStepAutoCompleted`, `MissionRunCompleted`, `MissionCreated`): form, identity, `definition` and the timestamp gate apply. Continuity does not.
- **`mission_id`:** missing, `null`, or different from the path → refused. Core's current null `mission_id` on progression rows is not mirrored.
- **Kinds:** a work-package row on the Mission route, or a Mission row on a WP route → refused.
- **12.x logs:** an `EVENTS_12_LOG` Mission is refused for writes and reads alike, as today.
- **Torn tail:** a partial last line counts as not yet written (Wayfinder reads ruling).

## Requirements *(mandatory)*

### Functional Requirements

| ID | Requirement | Status | Delivery | No-op passable? |
|---|---|---|---|---|
| FR-001 | The package recovers the existing Mission-level row shapes (`MissionCreated`, and the `mission_next` rows `MissionRunStarted`, `NextStepIssued`, `NextStepAutoCompleted`, `DecisionInputRequested`, `DecisionInputAnswered`, and `MissionRunCompleted`). It extends them with a required `mission_id`, a required `definition` (FR-002), and, on rows that move the Mission's position, from-step, to-step and the triggering event. No new row kind is added. | Proposed | [build] | no |
| FR-002 | Mission-level `definition` is exactly one of two forms: a reference (`definition_ref`, `revision`, optional `lifecycle_id`), or a declared marker (`ungoverned` or `user-defined`) with an optional free label. Events checks the form only. | Proposed | [build] | no |
| FR-003 | The write service offers one Mission-level route under `/missions/{missionId}/`, addressed as #418 addresses ledgers. It accepts the FR-001 rows and appends them to the Mission's own ledger. | Proposed | [build] | no |
| FR-004 | Mission continuity: the service holds the Mission's last recorded to-step, and refuses a position-moving row whose from-step differs, with `409 stale_from_step`. The Mission is one more subject in the single place that holds per-subject continuity; the work-package logic is not duplicated. *As built:* the "single place" is realised as two classes, `MissionContinuity` for the Mission and `WriteFold` for work packages, in the write service's one continuity package (`domain.authority`). The Mission's position rule (which row moves it, and where to) is stated once, in `MissionPosition` (`domain-model`), which `MissionContinuity` and the read service's `missionPosition` share; `WriteFold` keeps the work packages' rule and is not duplicated. An ended position still counts as the step it ended from: this is ruled semantics (Operator, 25 and 26 December 2026; option (a), agreed with Core S1b), not an implementation choice. | Proposed | [build] | no |
| FR-005 | Optional expected-tail precondition: a request may name the expected previous `event_id`, and a mismatch is refused with `409`. | Proposed | [build] | no |
| FR-006 | `event_id`s are minted by the service and returned in the ack (#418). An optional idempotency key makes a retry return the original ack. This Mission uses #418's mechanism and does not build its own. | Proposed | [build, on #418] | no |
| FR-007 | The read service serves a Mission's history from its Mission ledger as recorded, and its position as the latest recorded to-step, with the event and row that set it. It derives no status, next action, legality or completion, and reads no work-package state for it. | Proposed | [build] | no |
| FR-008 | **Deferred to #425** (26 Dec). Carrying Mission-ledger rows on the scoped change feed `GET /events` needs a cross-ledger cursor. No consumer needs it: Core S1b reads through the history routes and `GET /missions/{id}`. | Deferred | [follow-up #425] | n/a |
| FR-009 | The contracts (`mission-write`, `mission-status`), the package schemas, the producer-contract registry and the conformance fixtures, valid and invalid, cover FR-001 to FR-007. Python and Java agree on every fixture. | Proposed | [build] | no |
| FR-010 | Changelog fragments go to both lines: package (`unreleased/402-…`) and service (`unreleased-service/402-…`). | Proposed | [build] | no |

### Non-Functional Requirements

| ID | Requirement |
|---|---|
| NFR-001 | **Compatibility review.** The deliberate compatibility review that the charter requires for changes to envelopes, payload fields and conformance fixtures is carried out and recorded in the PR. |
| NFR-002 | **No layout reading.** No new code reads Core's layout (`kitty-specs/`, `meta.json`, `.worktrees/`, git). |
| NFR-003 | **No Charter dependency.** No new code imports or calls Charter. |

### Constraints

| ID | Constraint |
|---|---|
| C-001 | Builds on #418's addressing, storage, lock, id minting and idempotency. #402 lands after #418. |
| C-002 | Ships in 13.0.0. No release is made by this Mission (the release is the Operator's). |
| C-003 | Core's field names for from-step, to-step and the event are agreed with Core S1b before the contracts are frozen. |

## Success Criteria *(mandatory)*

- **SC-001** — An unfamiliar Mission Type without work packages is recorded from creation to its last step, and read back, entirely through the services. A fresh checkout against the same storage reads the same history and position. This is S6's demonstration, run here at service level.
- **SC-002** — A concurrent second advance from the same step is refused, and the ledger is unchanged.
- **SC-003** — The packaged conformance gate passes, and Python and Java agree on every new fixture.

## Open items (not blocking the spec)

- **`MissionNextInvoked`: resolved, out of scope.** Core S1b (25 Dec): nothing in Core reads it, and its content is already carried by the progression rows. WP15 retires it. The route does not accept it.
- **Client-side ordering data:** the route validates the recovered row forms (journal and lifecycle envelopes). It does not validate the CloudEvents `write` profile, so clients send no `lamportclock` or `nodeid`. Ordering and ids are the service's.

- **Field names:** the exact names for from-step, to-step and the event on `NextStepIssued`, and how `MissionRunCompleted` records the final move (C-003). These go to the plan, agreed with Core S1b.
- **Request and ack shape:** these depend on #418, which has no branch on origin yet.
