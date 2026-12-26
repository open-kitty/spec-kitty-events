# Implementation Plan: Mission-level rows through the ledger services (Events 13.0.0)

**Branch**: `issue-402-mission-level-rows` | **Date**: 2026-12-25 | **Spec**: [spec.md](./spec.md)
**Input**: open-kitty/spec-kitty-events#402

## Summary

- **What a Mission-level row is.** It is one of Core's existing rows, recovered and extended rather than replaced:
  - `MissionCreated`, in the lifecycle envelope;
  - the `mission_next` rows, in the journal envelope, which already defines a write-time `event_id` stamp.
- **What every row carries.** A non-null `mission_id` and a `definition`. The `definition` is either a frozen-definition reference or a declared marker (`ungoverned`, `user-defined`) with an optional label.
- **Moves.** `NextStepIssued` gains `from_step` and `event`; its existing `step_id` is the to-step. `MissionRunCompleted` gains `from_step` and `event`, with no to-step.
- **The route.** One write route appends these rows to the Mission's own ledger.
- **Continuity.** Mission continuity is by state: the last recorded position must equal the row's `from_step`. It goes through the single per-subject continuity point that #418 leaves.
- **The read side.** It serves the Mission's history, plus a factual position: `at` (step X) or `ended` (from X), with the row that set it.
- **What comes from #418.** Ids, idempotency, addressing, storage and the lock.

## Technical Context

- **Language/Version.** Package: Python ≥3.10, with pydantic 2. Services: Java (JDK 25 helper), Gradle `verifyAll` and Spring.
- **Testing.**
  - Package: pytest and the packaged conformance gate.
  - Services: JUnit and Cucumber-JVM `@jvm` scenarios.
  - Python–Java fixture agreement.
- **Storage.** Owned by #418: `<storage>/<mission_id>/`. This plan adds the Mission ledger file beside the WP ledger, with its own lock (#418 keeps room for it).
- **Constraints.** These are spec C-001 to C-003 and NFR-001 to NFR-003:
  - no reading of Core's layout;
  - no Charter dependency;
  - no state logic: the "ended" flag in the position comes from the row type, as written, and is not computed from a graph.
- **Dependency.** #418, still unpushed when this plan was written. The work packages that touch services start from #418's head. The package-only work packages can start from `main`.

## Settled design inputs

Each input below is agreed first-hand with its source. The S1b messages are cross-session messages from 25 Dec.

| Input | Settled as | Source |
|---|---|---|
| The step-moving row | `NextStepIssued`: `from_step` (null only on the Mission's first move ever), `step_id` as the to-step, and `event` (never null; Core writes `next` as given) | S1b, 21:45 |
| The final move | `MissionRunCompleted`: `from_step`, `event`, no to-step | S1b |
| Rows outside continuity | `MissionCreated`, `MissionRunStarted`, `DecisionInputRequested`, `DecisionInputAnswered`, `NextStepAutoCompleted` (Core's `MissionNextInvoked` is not an Events type; open item) | S1b |
| Subject | The Mission, not the run. A second run does not reset the position: Core sends the recorded position as `from_step` (disposition C3) | S1b, 21:46 |
| After the end | The position is "ended, from X". Continuity treats it as still at X, with no reserved values. The read side distinguishes "ended" from "at" | S1b, option (a) |
| Mission `definition` | `{definition_ref, revision: "sha256:<digest>", lifecycle_id?}`, or `{marker: "ungoverned"\|"user-defined", label?}` | Operator R3 and R4; S1b |
| Expected tail | Optional `expectedPreviousEventId` on the request. Core will not send it | Operator R7; S1b |
| Ids and retries | Service-minted ids and an optional idempotency key, both from #418 | Operator R8 and R9 |

## Charter Check

This change touches envelopes, payload fields, schemas and conformance fixtures, so the charter's deliberate compatibility review is mandatory and is carried out on the PR. It sits within the 13.0.0 major:
- a COMPATIBILITY.md entry;
- `Breaking` fragments on both lines;
- regenerated schemas;
- valid and invalid fixtures.

The review is proportionate to that risk: a profile-loaded squad, including an opposed lens, runs before the PR leaves draft.

## Design

### Package (`spec_kitty_events`)

- **`mission_next`.** The payloads gain:
  - `NextStepIssuedPayload.from_step: str | None` and `.event: str`;
  - `MissionRunCompletedPayload.from_step: str | None` and `.event: str`;
  - `definition: MissionDefinition` on every `mission_next` payload.
  
  `mission_id` becomes required on the Mission-ledger form, while the existing reducer keeps reading pre-13 journals as it does. The compatibility review decides whether that is one model with a strict variant or a separate persisted-row schema; the default is the persisted-row schema, leaving the in-memory model lenient.
- **`MissionDefinition`** (new, in `definition_reference.py`). A tagged union:
  - a reference `{definition_ref, revision, lifecycle_id?}`;
  - a marker `{marker ∈ {ungoverned, user-defined}, label?}`.
  
  The checks are on form only: non-empty strings, no surrounding whitespace, and exactly one form.
- **`MissionCreated`** (lifecycle payload). It gains `definition`.
- **Producer-contract registry.** The journal and lifecycle entries for these types gain the new members. Schemas are regenerated.
- **Fixtures.** Valid ones cover:
  - a reference;
  - a marker with a label;
  - a marker without a label;
  - a first move;
  - a back-edge;
  - an end.
  
  Invalid ones cover:
  - a missing `definition`;
  - a marker plus a reference;
  - an unknown marker;
  - a null `mission_id`;
  - a null `event` on a move.
- **Diary and read classification.** A Mission-ledger row is still a non-lane row. `diary._is_non_lane_row` is unchanged; it already accepts any `event_type`.

### Write service (`command-cli`, contract `mission-write`)

- **Route.** `POST /missions/{missionId}/mission-rows`, which takes `{rows: [row…], context: {actor}, expectedPreviousEventId?, idempotencyKey?}`. The final key names follow #418's request shape.
  - `rows` is a batch, as the WP batch route is: Core writes one advance as an ordered group (`DecisionInputAnswered`, `NextStepAutoCompleted`, `NextStepIssued`).
  - The batch is all-or-nothing.
  - The ack returns the minted ids in order.
- **Edge.**
  - The row form is checked against the persisted-row schema, minus `event_id`, which the service stamps.
  - `event_type` must be one of the recovered Mission-level types. This list is the contract's set of row forms; it encodes no lifecycle.
  - `mission_id` must equal the path.
  - A WP row is refused on this route. Conversely, the WP routes keep refusing `event_type` rows (`StatusRowShape.nonLaneMarker`).
- **Continuity.**
  - The Mission is a subject in the per-subject fold, through #418's single continuity point.
  - Held position: the last move's `step_id`. On `MissionRunCompleted`, its `from_step` is kept with an `ended` flag.
  - A move's `from_step` must equal the held position. `null` is accepted only when nothing is held.
  - A mismatch is refused with `409 stale_from_step`, and the response names the held position.
  - Within a batch, each move is checked against the position the batch's earlier moves leave.
- **Tail check.** If `expectedPreviousEventId` is present and is not the Mission ledger's last id, the request is refused with `409`.
- **The rest comes from #418:** lock, append, fsync, read-back, repair, acks, `EVENTS_12_LOG`, the timestamp gate (`timestamp` on these envelopes), ids and idempotency.

### Read service (`mission-status`)

- **`GET /missions/{id}/history`.** Serves the Mission ledger's rows as recorded, in ledger order, plus any Mission-level rows still in the WP ledger, which is only the case in 12.x and older logs, refused by `EVENTS_12_LOG`.
- **`GET /missions/{id}`.** Gains `missionPosition`:
  - shape: `{state: "at" | "ended", step, event, eventId, at}` or `null`;
  - taken from the last position-moving row, as written;
  - no fold of any other kind.
- **`GET /events`.** Emits Mission-ledger rows as `mission-event`, ordered across the two ledgers by #418's feed cursor.

## Work packages (draft; finalised by `tasks`)

| WP | Scope | Base | Depends on |
|---|---|---|---|
| WP01 | Package: `MissionDefinition`; the `mission_next` and `MissionCreated` extensions; registry; schemas; fixtures; conformance | `main` | — |
| WP02 | Write service: the Mission route, edge, Mission-subject continuity, tail check, contract `mission-write` | #418 head | WP01, #418 |
| WP03 | Read service: history from the Mission ledger, `missionPosition`, feed; contract `mission-status` | #418 head | WP01, #418 |
| WP04 | Demonstration (SC-001 and SC-002): an unfamiliar WP-less Mission Type through the services; a fresh checkout against the same storage; a concurrent advance refused. Also the changelog fragments and COMPATIBILITY.md | — | WP02, WP03 |

## Open items

1. **#418's request and ack shape**, the idempotency key name and the feed cursor across ledgers. Adopted when #418 is pushed.
2. **`mission_id` required.** Whether it is required in the package model or only in the persisted-row schema; settled by the compatibility review (default above).
3. **The `event_type` set on the route.** It is the recovered types listed in the Settled inputs table. Adding a type later is a contract change.
