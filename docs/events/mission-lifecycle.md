---
title: Mission Lifecycle Events
description: The durable event families that open, advance, suspend and close a mission and its planning artifacts, plus the run-execution family that drives a mission step by step.
doc_status: active
updated: 2026-12-25T00:00:00Z
type: Integration
kind: Reference
related:
  - events/work-and-status
  - events/review-audit-decisions
---

# Mission Lifecycle Events

The mission-lifecycle families record the coarse-grained shape of a mission:
when it is created and closed, which phase it is in, when it is completed,
cancelled or reopened, and how a single automated run advances through its
steps. They are emitted by the Spec Kitty CLI and runtime as a mission
progresses and are consumed by the SaaS journal and the mission dashboard.
Events records these occurrences; what they mean for the mission's lifecycle is
decided by the applicable definition and its executor, not by this package.

Three modules carry these families. `lifecycle.py` holds the mission-level
events; `project_lifecycle.py` holds the
project-and-artifact events that frame the planning phases and work packages;
`mission_next.py` holds the run-execution family that drives one mission run.

## Mission-level lifecycle — `lifecycle.py`

The mission-level family records a mission's catalog entry and the lifecycle
occurrences its producer reports.

| Event type | Payload model | Meaning |
|---|---|---|
| `MissionCreated` | `MissionCreatedPayload` | A mission is entered in the catalog (optional `actor`, carries who created it). |
| `MissionClosed` | `MissionClosedPayload` | The catalog entry is closed. |
| `MissionStarted` | `MissionStartedPayload` | The mission was started; carries `mission_id`, `mission_type` and the initial phase. |
| `MissionCompleted` | `MissionCompletedPayload` | The mission was recorded as completed. |
| `MissionCancelled` | `MissionCancelledPayload` | The mission was recorded as cancelled, with a reason. |
| `MissionOriginBound` | `MissionOriginBoundPayload` | The mission is bound to its origin (e.g. an upstream reference). |
| `PhaseEntered` | `PhaseEnteredPayload` | The mission entered a named phase. |
| `ReviewRollback` | `ReviewRollbackPayload` | A review sent work back to a target phase. |
| `MissionReopened` | `MissionReopenedPayload` | The mission was re-opened, with a reason and the cleared merge metadata. |
| `FollowUpRecorded` | `FollowUpRecordedPayload` | A follow-up is recorded against the mission. |

The nine mission-level types above make up `MISSION_EVENT_TYPES`
(`MissionOriginBound` is defined as a type but is not a member of that frozenset).

**No reducer (13.0.0).** Up to 12.x, `reduce_lifecycle_events` folded these
events into a `ReducedMissionState` with a derived `MissionStatus`
(`active`, `completed`, `cancelled`, `reopened`): it dropped events after a
terminal status, flagged a re-open or follow-up recorded before completion, and
let a cancellation beat a concurrent re-open. Those are lifecycle legality and
supersession rules, which belong to the applicable definition and its executor.
No consumer found in this repository or core at `8ac64c4e` folded missions through it, so 13.0.0 retired it with
`MissionStatus`, `TERMINAL_MISSION_STATUSES`, `LifecycleAnomaly` and
`ReducedMissionState` (#397). Work-package state is read through
[`reduce_status_events`](/events/work-and-status/).

**Durability.** These events are journaled. A
subset — `MissionCreated`, `MissionClosed` and `PhaseEntered` — is also
projected onto the volatile Zeitgeist relay (`VOLATILE_EVENT_TYPES` in
`zeitgeist_attrs.py`) as live mission moments.

## Project and artifact lifecycle — `project_lifecycle.py`

This family frames project initialization, the three planning-phase artifacts,
and work-package bookkeeping. It defines payloads and three grouped frozensets;
it has no reducer of its own.

| Event type | Payload model | Meaning |
|---|---|---|
| `ProjectInitialized` | `ProjectInitializedPayload` | A project is initialized. |
| `SpecifyStarted` / `SpecifyCompleted` | `SpecifyStartedPayload` / `SpecifyCompletedPayload` | The specify artifact phase opens / closes. |
| `PlanStarted` / `PlanCompleted` | `PlanStartedPayload` / `PlanCompletedPayload` | The plan artifact phase opens / closes. |
| `TasksStarted` / `TasksCompleted` | `TasksStartedPayload` / `TasksCompletedPayload` | The tasks artifact phase opens / closes. |
| `WPCreated` | `WPCreatedPayload` | A work package is created. |
| `WPAssigned` | `WPAssignedPayload` | A work package is assigned. |
| `HistoryAdded` | `HistoryAddedPayload` | A history entry is added to a work package. |
| `ErrorLogged` | `ErrorLoggedPayload` | An error is logged against a work package. |
| `DependencyResolved` | `DependencyResolvedPayload` | A work-package dependency is resolved. |

The groupings are `PROJECT_LIFECYCLE_EVENT_TYPES` (`ProjectInitialized`),
`ARTIFACT_LIFECYCLE_EVENT_TYPES` (the six Specify/Plan/Tasks types) and
`WP_LIFECYCLE_EVENT_TYPES` (the five WP types); their union is
`CANONICAL_LIFECYCLE_EVENT_TYPES`. The artifact phases are enumerated by
`ArtifactPhase` (`specify`, `plan`, `tasks`).

**Durability.** Journaled. The six artifact-phase start/complete types are also
projected onto the volatile relay (`VOLATILE_EVENT_TYPES`).

## Mission run execution — `mission_next.py`

This family drives a single automated mission run: the sequence of steps a
runtime issues, auto-completes, and the decision inputs it blocks on.

| Event type | Payload model | Meaning |
|---|---|---|
| `MissionRunStarted` | `MissionRunStartedPayload` | A run begins; sets `run_id`, `mission_type` and the `RuntimeActorIdentity`. |
| `NextStepIssued` | `NextStepIssuedPayload` | A step is issued and becomes the current step. |
| `NextStepAutoCompleted` | `NextStepAutoCompletedPayload` | A step is auto-completed; appended to `completed_steps` once. |
| `DecisionInputRequested` | `DecisionInputRequestedPayload` | The run requests a decision input, keyed by `decision_id`. |
| `DecisionInputAnswered` | `DecisionInputAnsweredPayload` | A requested decision is answered. |
| `MissionRunCompleted` | `MissionRunCompletedPayload` | The run was recorded as completed. |

`MISSION_NEXT_EVENT_TYPES` also contains `NextStepPlanned` (constant
`NEXT_STEP_PLANNED`, string `"NextStepPlanned"`), which is **reserved**: its
payload contract is deferred until the runtime emits it, so no payload model is
defined. The run status vocabulary is `MissionRunStatus` (`running`,
`completed`): it names the latest recorded `MissionRunStarted` or
`MissionRunCompleted`. Since 13.0.0 no status is terminal and
`TERMINAL_RUN_STATUSES` is gone (#397).

**Reducer.** `reduce_mission_next_events` folds run events into a frozen
`ReducedMissionRunState` — `run_id`, `mission_type`, `run_status`,
`current_step_id`, the ordered `completed_steps`, the `pending_decisions` and
`answered_decisions` maps (keyed by `decision_id`), `anomalies`, `event_count`
and `last_processed_event_id`. It is a factual view of the run's record:
`run_id` is the run of the first event with a valid payload, `run_status`
follows the latest run-lifecycle event, and `current_step_id` is the latest
issued step until its auto-completion is recorded. Anomalies are record-level
only: a payload that does not validate, an event naming another run
(`run_id mismatch`), and a second request for a `decision_id` already pending.
Since 13.0.0 (#397) the reducer no longer refuses events after a completion
(`Event after terminal state`, `Duplicate completion`), before a start
(`Event before MissionRunStarted`), or a second start of the same run
(`Duplicate MissionRunStarted`): they are applied in order.

**Durability.** Journaled; `reduce_mission_next_events` gives the factual run view. Every mission-run
type (`MissionRunStarted`, `NextStepIssued`, `NextStepAutoCompleted`,
`DecisionInputRequested`, `DecisionInputAnswered`, `MissionRunCompleted`) is
also projected onto the volatile relay as a live run moment.

## See also

- [Work and status events](/events/work-and-status/) — the `WPStatusChanged`
  family and its reducer.
- [Review, audit and decision events](/events/review-audit-decisions/) — the
  decision-point family that mission-run decision inputs relate to.
- [The Python package](/api/python-package/) — how to import these models,
  validate an event and call a reducer.
- [Ordering and reduction](/architecture/ordering-and-reduction/) — how a
  reducer orders and deduplicates events before folding.

<!-- BEGIN GENERATED: schemas -->
## Schemas

- [Schema: decision_input_answered_payload](/events/mission-lifecycle/decision_input_answered_payload/) — Payload for DecisionInputAnswered event.
- [Schema: decision_input_requested_payload](/events/mission-lifecycle/decision_input_requested_payload/) — Payload for DecisionInputRequested event.
- [Schema: follow_up_recorded_payload](/events/mission-lifecycle/follow_up_recorded_payload/) — Typed payload for ``FollowUpRecorded`` events.
- [Schema: mission_cancelled_payload](/events/mission-lifecycle/mission_cancelled_payload/) — Typed payload for MissionCancelled events.
- [Schema: mission_closed_payload](/events/mission-lifecycle/mission_closed_payload/) — Typed payload for MissionClosed catalog events.
- [Schema: mission_completed_payload](/events/mission-lifecycle/mission_completed_payload/) — Typed payload for MissionCompleted events.
- [Schema: mission_created_payload](/events/mission-lifecycle/mission_created_payload/) — Typed payload for MissionCreated catalog events.
- [Schema: mission_reopened_payload](/events/mission-lifecycle/mission_reopened_payload/) — Typed payload for ``MissionReopened`` events.
- [Schema: mission_run_completed_payload](/events/mission-lifecycle/mission_run_completed_payload/) — Payload for MissionRunCompleted event.
- [Schema: mission_run_started_payload](/events/mission-lifecycle/mission_run_started_payload/) — Payload for MissionRunStarted event.
- [Schema: mission_started_payload](/events/mission-lifecycle/mission_started_payload/) — Typed payload for MissionStarted events.
- [Schema: next_step_auto_completed_payload](/events/mission-lifecycle/next_step_auto_completed_payload/) — Payload for NextStepAutoCompleted event.
- [Schema: next_step_issued_payload](/events/mission-lifecycle/next_step_issued_payload/) — Payload for NextStepIssued event.
- [Schema: phase_entered_payload](/events/mission-lifecycle/phase_entered_payload/) — Typed payload for PhaseEntered events.
- [Schema: plan_completed_payload](/events/mission-lifecycle/plan_completed_payload/) — Plan phase completed for a mission.
- [Schema: plan_started_payload](/events/mission-lifecycle/plan_started_payload/) — Plan phase started for a mission.
- [Schema: project_initialized_payload](/events/mission-lifecycle/project_initialized_payload/) — Typed payload for ``ProjectInitialized`` events.
- [Schema: review_rollback_payload](/events/mission-lifecycle/review_rollback_payload/) — Typed payload for ReviewRollback events.
- [Schema: reviewer_self_approval_payload](/events/mission-lifecycle/reviewer_self_approval_payload/) — Typed payload for ``ReviewerSelfApproval`` events.
- [Schema: specify_completed_payload](/events/mission-lifecycle/specify_completed_payload/) — Specify phase completed for a mission.
- [Schema: specify_started_payload](/events/mission-lifecycle/specify_started_payload/) — Specify phase started for a mission.
- [Schema: tasks_completed_payload](/events/mission-lifecycle/tasks_completed_payload/) — Tasks phase completed for a mission.
- [Schema: tasks_started_payload](/events/mission-lifecycle/tasks_started_payload/) — Tasks phase started for a mission.
- [Schema: wp_created_payload](/events/mission-lifecycle/wp_created_payload/) — Typed payload for ``WPCreated`` events.
<!-- END GENERATED: schemas -->
