---
title: Review, Audit and Decision Events
description: The families that record decision points, mission audits, retrospectives, mission-dossier artifact parity and CI gate outcomes — the review and governance surface of a mission.
doc_status: active
updated: 2026-12-26T00:00:00Z
type: Integration
kind: Reference
related:
  - events/mission-lifecycle
  - events/work-and-status
---

# Review, Audit and Decision Events

These families record the review and governance surface of a mission: the
decision points a mission opens and resolves, the audits it runs, the
retrospective it captures, the parity of its dossier artifacts, and the CI
gates that pass or fail on its pull requests. They are emitted by the Spec
Kitty CLI and runtime and consumed by the mission dashboard, the audit journal
and the dossier parity checker.

## Decision points — `decisionpoint.py`

A decision point is a question a mission opens, discusses, and resolves (or has
overridden). Shared value objects
live in `decision_moment.py`. Decision Moment V1 was introduced in spec-kitty-events
4.0.0; its envelope `schema_version` is `3.0.0`.

| Event type | Payload model | Meaning |
|---|---|---|
| `DecisionPointOpened` | `DecisionPointOpenedAdrPayload` / `DecisionPointOpenedInterviewPayload` | A decision point opens (variant by `origin_surface`). |
| `DecisionPointDiscussing` | `DecisionPointDiscussingAdrPayload` / `DecisionPointDiscussingInterviewPayload` | The decision enters discussion. |
| `DecisionPointResolved` | `DecisionPointResolvedAdrPayload` / `DecisionPointResolvedInterviewPayload` | The decision is resolved. |
| `DecisionPointOverridden` | `DecisionPointOverriddenPayload` | The decision is overridden. |

The four types make up `DECISION_POINT_EVENT_TYPES`. `DecisionAuthorityRole`
names the role a recorded actor held (`mission_owner`, `advisory`, `informed`).
The opened/discussing/resolved payloads are discriminated unions over
`origin_surface` (ADR vs planning interview). Shared models from
`decision_moment.py` include `OriginSurface`, `OriginFlow`, `TerminalOutcome`,
`SummaryBlock` and `ParticipantIdentity`.

13.0.0 (#421) retired `DecisionPointWidened` and its Slack widening models
(`WideningChannel`, `TeamspaceRef`, `DefaultChannelRef`, `ThreadRef`,
`ClosureMessageRef`, `WideningProjection`) with the hosted product that widened a
decision to a Slack thread, and replaced the producer type `decision.resolved.v1` with
`decision.resolved.v2`: an interview `DecisionPointResolved` keeps
`closed_locally_while_widened` and `closure_message`, which Core still writes as `false` and
`null`, but `closure_message` is `null` only, `summary.source` no longer takes
`slack_extraction` and a participant carries no `session_id` or `external_refs`. An old
`DecisionPointWidened` row is read as written and not validated.

**No reducer (13.0.0).** Up to 12.x, `reduce_decision_point_events` and the
ledger fold `reduce_decision_point_records` folded these events into a
`ReducedDecisionPointState` through a state machine (`DecisionPointState`,
`_ALLOWED_TRANSITIONS`), a mission-owner authority policy and an LLM policy,
refused events after `overridden`, and chose which of several
`DecisionPointResolved` events stands (`DECISION_POINT_TERMINAL_REOPEN`, the
deferred-to-resolved reopen, and `unfoldable_terminal_combination`). That is a
second decision executor carrying authorisation semantics, which belong to the
applicable definition and its executor. No consumer found in this repository or core at `8ac64c4e` folded decisions through
it, so 13.0.0 retired the reducers with `DecisionPointState`,
`DecisionPointAnomaly`, `ReducedDecisionPointState`, `DecisionPointFoldError`
and `DECISION_POINT_TERMINAL_REOPEN` (#397). The payloads still validate every
recorded event, `persistence.append_event` still writes the ledger, and a
consumer that needs a decision's state folds it under its own rules.

**Durability.** Journaled.

## Decision significance — `decision_significance.py`

Added in 11.1.0. `SignificanceEvaluated` mirrors the event core persists. `DecisionTimeoutExpired` mirrors core's
`TimeoutExpiredPayload` model under a name this package chose, because core does not yet persist a timeout event.
Since 11.2.0 the timeout has a producer row, cross-anchored to this payload: `run.decision.timeoutexpired.v1`
until 12.x, `run.decision.timeoutexpired.v2` since 13.0.0, a Mission-level row whose data schema is derived from it.
See [Lifecycle reconciliation](/architecture/lifecycle-reconciliation/). Both sit beside `mission_next` and use a new
RACI actor model rather than `RuntimeActorIdentity`.

| Event type | Payload model | Meaning |
|---|---|---|
| `SignificanceEvaluated` | `SignificanceEvaluatedPayload` | A decision's significance score and effective band (`low`, `medium`, `high`) were evaluated. |
| `DecisionTimeoutExpired` | `DecisionTimeoutExpiredPayload` | A decision at band `medium` or `high` timed out; carries `timeout_configured_seconds`, `escalation_targets` and the RACI snapshot. |

`RaciRoleBinding` (`actor_type` of `human`, `llm` or `service`, plus `actor_id`) and
`ResolvedRaciSnapshot` are the shared value objects. As in core, `actor_id` is optional and may be
null (from 11.1.0 to 12.x the package required it non-empty), and the timeout's `raci_snapshot` is
any object (Operator ruling of 26 December 2026, "Keep optional"). There is no reducer.

## Mission audit — `mission_audit.py`

The mission-audit family records one audit run from request to terminal
verdict.

| Event type | Payload model | Meaning |
|---|---|---|
| `MissionAuditRequested` | `MissionAuditRequestedPayload` | An audit is requested. |
| `MissionAuditStarted` | `MissionAuditStartedPayload` | The audit run starts. |
| `MissionAuditDecisionRequested` | `MissionAuditDecisionRequestedPayload` | The audit requests a decision. |
| `MissionAuditCompleted` | `MissionAuditCompletedPayload` | The audit completes with a verdict. |
| `MissionAuditFailed` | `MissionAuditFailedPayload` | The audit fails (error code/message). |

The five types make up `MISSION_AUDIT_EVENT_TYPES`
(`AUDIT_SCHEMA_VERSION` `2.5.0`). The vocabularies are `AuditVerdict` (`pass`,
`pass_with_warnings`, `fail`, `blocked_decision_required`) and `AuditSeverity`
(`info`, `warning`, `error`, `critical`).

**No reducer (13.0.0).** Up to 12.x, `reduce_mission_audit_events` folded these
events into a `ReducedMissionAuditState` with a derived `AuditStatus`: it
treated `completed` and `failed` as terminal (`TERMINAL_AUDIT_STATUSES`),
reported later events as `event_after_terminal` and dropped them, and cleared
every pending decision on a terminal event. Those are audit lifecycle rules,
not record facts. No consumer found in this repository or core at `8ac64c4e` folded audits through it, so 13.0.0 retired it
with `AuditStatus`, `TERMINAL_AUDIT_STATUSES`, `PendingDecision`,
`MissionAuditAnomaly` and `ReducedMissionAuditState` (#397).

**Durability.** Journaled.

## Retrospectives — `retrospective.py`

The retrospective family has two shapes: two terminal `PascalCase` event types
and a dot-named lifecycle/proposal vocabulary (`RETROSPECTIVE_SCHEMA_VERSION`
`4.1.0`). It defines payloads only; it has no reducer.

| Event type | Payload model | Meaning |
|---|---|---|
| `RetrospectiveCompleted` | `RetrospectiveCompletedPayload` | Terminal: the retrospective is captured. |
| `RetrospectiveSkipped` | `RetrospectiveSkippedPayload` | Terminal: the retrospective is skipped. |
| `retrospective.requested` | `RetrospectiveRequestedPayload` | A retrospective is requested. |
| `retrospective.started` | `RetrospectiveStartedPayload` | A retrospective run starts. |
| `retrospective.completed` | `RetrospectiveLifecycleCompletedPayload` | The run completes. |
| `retrospective.skipped` | `RetrospectiveLifecycleSkippedPayload` | The run is skipped. |
| `retrospective.failed` | `RetrospectiveFailedPayload` | The run fails. |
| `retrospective.proposal.generated` | `RetrospectiveProposalGeneratedPayload` | A proposal is generated. |
| `retrospective.proposal.applied` | `RetrospectiveProposalAppliedPayload` | A proposal is applied. |
| `retrospective.proposal.rejected` | `RetrospectiveProposalRejectedPayload` | A proposal is rejected. |

The eight dot-named strings are `RETROSPECTIVE_EVENT_NAMES`; the full set,
including the two terminal `PascalCase` types, is `RETROSPECTIVE_EVENT_TYPES`.

**Durability.** Journaled. The dot-named lifecycle rows use the non-lane
`type` envelope shape and pass through the status diary unchanged.

## Mission dossier — `dossier.py`

The dossier family records artifact parity for a mission dossier: which
artifacts are indexed, which are missing, the computed snapshot, and any drift
between snapshots.

| Event type | Payload model | Meaning |
|---|---|---|
| `MissionDossierArtifactIndexed` | `MissionDossierArtifactIndexedPayload` | An artifact is indexed into the dossier. |
| `MissionDossierArtifactMissing` | `MissionDossierArtifactMissingPayload` | An expected artifact is not found. |
| `MissionDossierSnapshotComputed` | `MissionDossierSnapshotComputedPayload` | A deterministic snapshot of dossier state is computed. |
| `MissionDossierParityDriftDetected` | `MissionDossierParityDriftDetectedPayload` | A parity drift between snapshots is detected. |

The four types make up `DOSSIER_EVENT_TYPES`. Events are namespaced by a
`LocalNamespaceTuple`; `reduce_mission_dossier` filters to
`DOSSIER_EVENT_TYPES` and folds into a `MissionDossierState` (artifact entries,
recorded missing-artifact anomalies, the latest snapshot as recorded, the ordered
drift records), raising `NamespaceMixedStreamError` if events from more than one
namespace are mixed. Since 13.0.0 the state carries no derived `parity_status`
verdict (#397): up to 12.x it read `drifted` once any drift was recorded, even
before a later snapshot, `clean` with a snapshot and no drift, and `unknown`
otherwise. A reader that needs a verdict draws it from the snapshot and the drift
history. The snapshot's `algorithm` is `None` when none was recorded (12.x
substituted `"sha256"`).

**Durability.** Journaled and reduced into durable dossier state.

## CI gates — `gates.py`

The gate family records CI check-run outcomes as pass/fail observability
events.

| Event type | Payload model | Meaning |
|---|---|---|
| `GatePassed` | `GatePassedPayload` | A CI gate concluded `success`. |
| `GateFailed` | `GateFailedPayload` | A CI gate concluded `failure`, `timed_out`, `cancelled` or `action_required`. |

Both payloads extend `GatePayloadBase` (gate name, type, raw conclusion,
provider, check-run id/url, delivery id, optional PR number).
`map_check_run_conclusion` maps a raw GitHub conclusion to `"GatePassed"`,
`"GateFailed"` or `None` (for the ignored `neutral`, `skipped`, `stale`), and
raises `UnknownConclusionError` on an unknown value. There is no reducer.

**Durability.** Journaled observability rows; keyed by the webhook `delivery_id`
for idempotency.

## See also

- [Mission lifecycle events](/events/mission-lifecycle/) — the mission-level
  status these reviews act on.
- [Work and status events](/events/work-and-status/) — the lane transitions a
  review rollback drives.
- [The Python package](/api/python-package/) — how to import, validate and
  reduce these events.
- [Ordering and reduction](/architecture/ordering-and-reduction/) — how each
  reducer orders and deduplicates its events.

<!-- BEGIN GENERATED: schemas -->
## Schemas

- [Schema: decision_authority_denied_payload](/events/review-audit-decisions/decision_authority_denied_payload/) — An actor was denied authority over a decision (``run.decision.denied.v2``).
- [Schema: decision_point_canceled_payload](/events/review-audit-decisions/decision_point_canceled_payload/) — A decision was canceled (``decision.canceled.v2``, 13.0.0, #428).
- [Schema: decision_point_deferred_payload](/events/review-audit-decisions/decision_point_deferred_payload/) — A decision was deferred (``decision.deferred.v2``, 13.0.0, #428).
- [Schema: decision_point_discussing_payload](/events/review-audit-decisions/decision_point_discussing_payload/) — Payload schema for `DecisionPointDiscussing` events.
- [Schema: decision_point_opened_payload](/events/review-audit-decisions/decision_point_opened_payload/) — Payload schema for `DecisionPointOpened` events.
- [Schema: decision_point_overridden_payload](/events/review-audit-decisions/decision_point_overridden_payload/) — Payload for DecisionPointOverridden events.
- [Schema: decision_point_resolved_payload](/events/review-audit-decisions/decision_point_resolved_payload/) — Payload schema for `DecisionPointResolved` events.
- [Schema: decision_timeout_expired_payload](/events/review-audit-decisions/decision_timeout_expired_payload/) — A decision exceeded its configured timeout window.
- [Schema: gate_failed_payload](/events/review-audit-decisions/gate_failed_payload/) — Payload for a CI gate that concluded with a failure condition.
- [Schema: gate_passed_payload](/events/review-audit-decisions/gate_passed_payload/) — Payload for a CI gate that concluded successfully.
- [Schema: mission_audit_completed_payload](/events/review-audit-decisions/mission_audit_completed_payload/) — Payload for MissionAuditCompleted events (FR-006).
- [Schema: mission_audit_decision_requested_payload](/events/review-audit-decisions/mission_audit_decision_requested_payload/) — Payload for MissionAuditDecisionRequested events (FR-005).
- [Schema: mission_audit_failed_payload](/events/review-audit-decisions/mission_audit_failed_payload/) — Payload for MissionAuditFailed events (FR-007).
- [Schema: mission_audit_requested_payload](/events/review-audit-decisions/mission_audit_requested_payload/) — Payload for MissionAuditRequested events (FR-003).
- [Schema: mission_audit_started_payload](/events/review-audit-decisions/mission_audit_started_payload/) — Payload for MissionAuditStarted events (FR-004).
- [Schema: mission_dossier_artifact_indexed_payload](/events/review-audit-decisions/mission_dossier_artifact_indexed_payload/) — Payload for MissionDossierArtifactIndexed events.
- [Schema: mission_dossier_artifact_missing_payload](/events/review-audit-decisions/mission_dossier_artifact_missing_payload/) — Payload for MissionDossierArtifactMissing events.
- [Schema: mission_dossier_parity_drift_detected_payload](/events/review-audit-decisions/mission_dossier_parity_drift_detected_payload/) — Payload for MissionDossierParityDriftDetected events.
- [Schema: mission_dossier_snapshot_computed_payload](/events/review-audit-decisions/mission_dossier_snapshot_computed_payload/) — Payload for MissionDossierSnapshotComputed events.
- [Schema: retrospective_completed_payload](/events/review-audit-decisions/retrospective_completed_payload/) — Payload for RetrospectiveCompleted events.
- [Schema: retrospective_failed_payload](/events/review-audit-decisions/retrospective_failed_payload/) — Payload for ``retrospective.failed`` events.
- [Schema: retrospective_lifecycle_completed_payload](/events/review-audit-decisions/retrospective_lifecycle_completed_payload/) — Payload for ``retrospective.completed`` events.
- [Schema: retrospective_lifecycle_skipped_payload](/events/review-audit-decisions/retrospective_lifecycle_skipped_payload/) — Payload for ``retrospective.skipped`` events.
- [Schema: retrospective_proposal_applied_payload](/events/review-audit-decisions/retrospective_proposal_applied_payload/) — Payload for ``retrospective.proposal.applied`` events.
- [Schema: retrospective_proposal_generated_payload](/events/review-audit-decisions/retrospective_proposal_generated_payload/) — Payload for ``retrospective.proposal.generated`` events.
- [Schema: retrospective_proposal_rejected_payload](/events/review-audit-decisions/retrospective_proposal_rejected_payload/) — Payload for ``retrospective.proposal.rejected`` events.
- [Schema: retrospective_requested_payload](/events/review-audit-decisions/retrospective_requested_payload/) — Payload for ``retrospective.requested`` events.
- [Schema: retrospective_skipped_payload](/events/review-audit-decisions/retrospective_skipped_payload/) — Payload for RetrospectiveSkipped events.
- [Schema: retrospective_started_payload](/events/review-audit-decisions/retrospective_started_payload/) — Payload for ``retrospective.started`` events.
- [Schema: significance_evaluated_payload](/events/review-audit-decisions/significance_evaluated_payload/) — A decision's significance was scored and routed.
<!-- END GENERATED: schemas -->
