"""Public package exports for the Spec Kitty event vocabulary.

This release publishes:

- canonical mission taxonomy: ``mission_slug``, ``mission_number``, ``mission_type``
- canonical catalog events: ``MissionCreated`` and ``MissionClosed``
- explicit envelope identity split: ``build_id`` versus ``node_id``
- Decision Moment V1: discriminated-union DecisionPoint payloads,
  interview-origin fields, terminal outcome rules, and shared V1 models
- canonical ``in_review`` lane handling and reconciled mission payloads.
- The status-diary reducer (``spec_kitty_events.diary``, re-exported as
  ``spec_kitty_events.status.reduce``): the shared
  ``status.events.jsonl`` -> kanban-state fold.
- Status-row reference codec (``spec_kitty_events.status_log``,
  spec-kitty-events#160, #161, #155): ``sanitize_status_row`` and
  ``encode_status_row``, the byte-exact encoding of one ``status.events.jsonl``
  row, with its refusal classes. Reached explicitly as the module, like
  ``total_order`` and ``producer_contract``, and deliberately not re-exported here.
- Producer row-schema contract (``spec_kitty_events.producer_contract``,
  spec-kitty-events#92): the authoring registry and the composed/legacy JSON
  Schemas for producer-written event rows (``load_registry``,
  ``registered_types``, ``get_entry``, ``data_schema``, ``envelope_schema``,
  ``row_schema``, ``legacy_row_form_schema``, ``RegistryError``). A
  non-normative producer-side authoring contract, reached explicitly as the
  sub-package — deliberately not re-exported here.
- Total order over CloudEvents rows (``spec_kitty_events.total_order``,
  spec-kitty-events#92): the reference implementation (``order_rows``,
  ``order_key``) of the deterministic global order defined in
  ``contracts/total-order.md``. Distinct from the legacy
  ``conflict.total_order_key`` ``(lamportclock, event_id)`` over the ``Event``
  model; the new order keys CloudEvents-form row dicts and supersedes it for
  rows in that form.

The offline sync/cutover surfaces (``spec_kitty_events.sync``, ``legacy``,
``cutover``) were removed in ``8.0.0``; envelope-level fail-closed gating now
lives in ``spec_kitty_events.strict.validate_strict_envelope``. The hosted-product
modules (``zeitgeist_attrs``, ``coordination_message``, ``ops_invocation``,
``harness_observation``, ``work_observation``, ``work_replay``, ``connector`` and
``collaboration``) were removed in ``13.0.0`` (#421).
"""

__version__ = "13.0.0"

# Core data models
from spec_kitty_events.models import (
    Event,
    ErrorEntry,
    SpecKittyEventsError,
    StorageError,
    ValidationError,
    CyclicDependencyError,
    normalize_event_id,
)

# Storage abstractions
from spec_kitty_events.storage import (
    EventStore,
    ClockStorage,
    ErrorStorage,
    InMemoryEventStore,
    InMemoryClockStorage,
    InMemoryErrorStorage,
)

# Lamport clock
from spec_kitty_events.clock import LamportClock

# Conflict detection
from spec_kitty_events.conflict import (
    is_concurrent,
    total_order_key,
)

# Topological sorting
from spec_kitty_events.topology import topological_sort

# CRDT merge functions
from spec_kitty_events.crdt import (
    merge_gset,
    merge_counter,
)

# Error logging
from spec_kitty_events.error_log import ErrorLog

# Gate observability contracts
from spec_kitty_events.gates import (
    GatePayloadBase,
    GatePassedPayload,
    GateFailedPayload,
    UnknownConclusionError,
    map_check_run_conclusion,
)

# Lifecycle event contracts
from spec_kitty_events.lifecycle import (
    SCHEMA_VERSION,
    MISSION_CREATED,
    MISSION_CLOSED,
    MISSION_STARTED,
    MISSION_COMPLETED,
    MISSION_CANCELLED,
    MISSION_ORIGIN_BOUND,
    MISSION_REOPENED,
    FOLLOW_UP_RECORDED,
    PHASE_ENTERED,
    REVIEW_ROLLBACK,
    MISSION_EVENT_TYPES,
    MissionCreatedPayload,
    MissionClosedPayload,
    MissionStartedPayload,
    MissionCompletedPayload,
    MissionCancelledPayload,
    MissionOriginBoundPayload,
    MissionReopenedPayload,
    FollowUpRecordedPayload,
    PhaseEnteredPayload,
    ReviewRollbackPayload,
)

# Canonical project / artifact / WP lifecycle event contracts
from spec_kitty_events.project_lifecycle import (
    PROJECT_INITIALIZED,
    SPECIFY_STARTED,
    SPECIFY_COMPLETED,
    PLAN_STARTED,
    PLAN_COMPLETED,
    TASKS_STARTED,
    TASKS_COMPLETED,
    WP_CREATED,
    WP_ASSIGNED,
    HISTORY_ADDED,
    ERROR_LOGGED,
    DEPENDENCY_RESOLVED,
    REVIEWER_SELF_APPROVAL,
    PROJECT_LIFECYCLE_EVENT_TYPES,
    ARTIFACT_LIFECYCLE_EVENT_TYPES,
    WP_LIFECYCLE_EVENT_TYPES,
    CANONICAL_LIFECYCLE_EVENT_TYPES,
    ArtifactPhase,
    ProjectInitializedPayload,
    SpecifyStartedPayload,
    SpecifyCompletedPayload,
    PlanStartedPayload,
    PlanCompletedPayload,
    TasksStartedPayload,
    TasksCompletedPayload,
    WPCreatedPayload,
    WPAssignedPayload,
    HistoryAddedPayload,
    ErrorLoggedPayload,
    DependencyResolvedPayload,
    ReviewerSelfApprovalPayload,
)

# Build-aggregate event contracts (shipped by mission
# canonical-producer-contracts-legacy-envelope-01KS7JM3).
from spec_kitty_events.build_lifecycle import (
    BUILD_REGISTERED,
    BUILD_HEARTBEAT,
    BUILD_LIFECYCLE_EVENT_TYPES,
    BuildRegisteredPayload,
    BuildHeartbeatPayload,
)

# Strict journal profile (F1-T1, 7.0.0): a deterministic, structured
# envelope validator layered over the existing lenient Event/lifecycle
# contracts. Opt-in for producers and readers; Event itself stays lenient
# (decision 3).
from spec_kitty_events.strict import (
    STRICT_PROFILE_ID,
    STRICT_ENVELOPE_KEYS,
    STRICT_EVENT_TYPES,
    STRICT_TIMESTAMP_RULES,
    validate_strict_envelope,
    SupportRow,
    SUPPORT_MATRIX,
    support_matrix_digest,
)

# Status state model contracts
from spec_kitty_events.definition_reference import DefinitionReference
from spec_kitty_events.diary import EVENTS_12_LOG, Events12LogError
from spec_kitty_events.status import (
    ExecutionMode,
    RepoEvidence,
    VerificationEntry,
    ReviewVerdict,
    DoneEvidence,
    StatusTransitionPayload,
    TransitionError,
    WP_STATUS_CHANGED,
    status_event_sort_key,
    dedup_events,
    reduce_status_events,
    WPState,
    TransitionAnomaly,
    ReducedStatus,
)

# Glossary semantic integrity contracts
from spec_kitty_events.glossary import (
    GLOSSARY_SCOPE_ACTIVATED,
    TERM_CANDIDATE_OBSERVED,
    SEMANTIC_CHECK_EVALUATED,
    GLOSSARY_CLARIFICATION_REQUESTED,
    GLOSSARY_CLARIFICATION_RESOLVED,
    GLOSSARY_SENSE_UPDATED,
    GENERATION_BLOCKED_BY_SEMANTIC_CONFLICT,
    GLOSSARY_STRICTNESS_SET,
    GLOSSARY_EVENT_TYPES,
    STEP_CHECKPOINTED,
    GlossaryActor,
    GlossaryActorType,
    GlossaryConflictType,
    GlossaryFinding,
    GlossaryNewSense,
    GlossaryProvenance,
    GlossaryRecommendedAction,
    GlossaryResolutionMode,
    GlossaryScope,
    GlossarySenseStatus,
    GlossarySeverity,
    GlossaryStrictness,
    GlossaryTermSurface,
    GlossaryUpdateType,
    ScopeRef,
    SenseRef,
    StepCheckpointedPayload,
    GlossaryScopeActivatedPayload,
    TermCandidateObservedPayload,
    SemanticCheckEvaluatedPayload,
    GlossaryClarificationRequestedPayload,
    GlossaryClarificationResolvedPayload,
    GlossarySenseUpdatedPayload,
    GenerationBlockedBySemanticConflictPayload,
    GlossaryStrictnessSetPayload,
)

# Mission-next runtime contracts
from spec_kitty_events.mission_next import (
    MISSION_RUN_STARTED,
    NEXT_STEP_PLANNED,
    NEXT_STEP_ISSUED,
    NEXT_STEP_AUTO_COMPLETED,
    DECISION_INPUT_REQUESTED,
    DECISION_INPUT_ANSWERED,
    MISSION_RUN_COMPLETED,
    MISSION_NEXT_EVENT_TYPES,
    MissionRunStatus,
    RuntimeActorIdentity,
    MissionRunStartedPayload,
    NextStepIssuedPayload,
    NextStepAutoCompletedPayload,
    DecisionInputRequestedPayload,
    DecisionInputAnsweredPayload,
    MissionRunCompletedPayload,
    MissionNextAnomaly,
    ReducedMissionRunState,
    reduce_mission_next_events,
)

# Decision-significance (RACI) event contracts
from spec_kitty_events.decision_significance import (
    SIGNIFICANCE_EVALUATED,
    DECISION_TIMEOUT_EXPIRED,
    DECISION_SIGNIFICANCE_EVENT_TYPES,
    HUMAN_IN_CHARGE_ACTOR_ID,
    UNKNOWN_ACTOR_ID,
    RaciRoleBinding,
    ResolvedRaciSnapshot,
    SignificanceEvaluatedPayload,
    DecisionTimeoutExpiredPayload,
)

# Analytics event contracts
from spec_kitty_events.analytics import (
    TOKEN_USAGE_RECORDED,
    DIFF_SUMMARY_RECORDED,
    ANALYTICS_EVENT_TYPES,
    TokenUsageRecordedPayload,
    DiffSummaryRecordedPayload,
)

# Dossier event contracts (v2.4.0)
from spec_kitty_events.dossier import (
    MISSION_DOSSIER_ARTIFACT_INDEXED,
    MISSION_DOSSIER_ARTIFACT_MISSING,
    MISSION_DOSSIER_SNAPSHOT_COMPUTED,
    MISSION_DOSSIER_PARITY_DRIFT_DETECTED,
    DOSSIER_EVENT_TYPES,
    NamespaceMixedStreamError,
    LocalNamespaceTuple,
    ArtifactIdentity,
    ContentHashRef,
    ProvenanceRef,
    MissionDossierArtifactIndexedPayload,
    MissionDossierArtifactMissingPayload,
    MissionDossierSnapshotComputedPayload,
    MissionDossierParityDriftDetectedPayload,
    ArtifactEntry,
    AnomalyEntry,
    SnapshotSummary,
    DriftRecord,
    MissionDossierState,
    reduce_mission_dossier,
)

# Mission Audit Lifecycle Contracts (2.5.0)
from spec_kitty_events.mission_audit import (
    AUDIT_SCHEMA_VERSION as AUDIT_SCHEMA_VERSION,
    MISSION_AUDIT_REQUESTED as MISSION_AUDIT_REQUESTED,
    MISSION_AUDIT_STARTED as MISSION_AUDIT_STARTED,
    MISSION_AUDIT_DECISION_REQUESTED as MISSION_AUDIT_DECISION_REQUESTED,
    MISSION_AUDIT_COMPLETED as MISSION_AUDIT_COMPLETED,
    MISSION_AUDIT_FAILED as MISSION_AUDIT_FAILED,
    MISSION_AUDIT_EVENT_TYPES as MISSION_AUDIT_EVENT_TYPES,
    AuditVerdict as AuditVerdict,
    AuditSeverity as AuditSeverity,
    AuditArtifactRef as AuditArtifactRef,
    MissionAuditRequestedPayload as MissionAuditRequestedPayload,
    MissionAuditStartedPayload as MissionAuditStartedPayload,
    MissionAuditDecisionRequestedPayload as MissionAuditDecisionRequestedPayload,
    MissionAuditCompletedPayload as MissionAuditCompletedPayload,
    MissionAuditFailedPayload as MissionAuditFailedPayload,
)

# DecisionPoint Lifecycle Contracts (4.0.0 / V1)
from spec_kitty_events.decisionpoint import (
    DECISIONPOINT_SCHEMA_VERSION as DECISIONPOINT_SCHEMA_VERSION,
    DECISION_POINT_OPENED as DECISION_POINT_OPENED,
    DECISION_POINT_DISCUSSING as DECISION_POINT_DISCUSSING,
    DECISION_POINT_RESOLVED as DECISION_POINT_RESOLVED,
    DECISION_POINT_OVERRIDDEN as DECISION_POINT_OVERRIDDEN,
    DECISION_POINT_EVENT_TYPES as DECISION_POINT_EVENT_TYPES,
    DecisionAuthorityRole as DecisionAuthorityRole,
    DecisionPointOpenedPayload as DecisionPointOpenedPayload,
    DecisionPointOpenedAdrPayload as DecisionPointOpenedAdrPayload,
    DecisionPointOpenedInterviewPayload as DecisionPointOpenedInterviewPayload,
    DecisionPointDiscussingPayload as DecisionPointDiscussingPayload,
    DecisionPointDiscussingAdrPayload as DecisionPointDiscussingAdrPayload,
    DecisionPointDiscussingInterviewPayload as DecisionPointDiscussingInterviewPayload,
    DecisionPointResolvedPayload as DecisionPointResolvedPayload,
    DecisionPointResolvedAdrPayload as DecisionPointResolvedAdrPayload,
    DecisionPointResolvedInterviewPayload as DecisionPointResolvedInterviewPayload,
    DecisionPointOverriddenPayload as DecisionPointOverriddenPayload,
)

# Decision Moment V1 shared models (4.0.0)
from spec_kitty_events.decision_moment import (
    DiscussingSnapshotKind,
    OriginFlow,
    OriginSurface,
    ParticipantIdentity,
    SummaryBlock,
    SummarySource,
    TerminalOutcome,
)

# Profile invocation contracts (3.1.0)
from spec_kitty_events.profile_invocation import (
    PROFILE_INVOCATION_SCHEMA_VERSION as PROFILE_INVOCATION_SCHEMA_VERSION,
    PROFILE_INVOCATION_STARTED as PROFILE_INVOCATION_STARTED,
    PROFILE_INVOCATION_COMPLETED as PROFILE_INVOCATION_COMPLETED,
    PROFILE_INVOCATION_FAILED as PROFILE_INVOCATION_FAILED,
    PROFILE_INVOCATION_EVENT_TYPES as PROFILE_INVOCATION_EVENT_TYPES,
    PROFILE_INVOCATION_RESERVED_TYPES as PROFILE_INVOCATION_RESERVED_TYPES,
    ProfileInvocationStartedPayload as ProfileInvocationStartedPayload,
)

# Retrospective contracts (4.1.0)
from spec_kitty_events.retrospective import (
    RETROSPECTIVE_SCHEMA_VERSION as RETROSPECTIVE_SCHEMA_VERSION,
    RETROSPECTIVE_COMPLETED as RETROSPECTIVE_COMPLETED,
    RETROSPECTIVE_SKIPPED as RETROSPECTIVE_SKIPPED,
    RETROSPECTIVE_REQUESTED_EVENT as RETROSPECTIVE_REQUESTED_EVENT,
    RETROSPECTIVE_STARTED_EVENT as RETROSPECTIVE_STARTED_EVENT,
    RETROSPECTIVE_COMPLETED_EVENT as RETROSPECTIVE_COMPLETED_EVENT,
    RETROSPECTIVE_SKIPPED_EVENT as RETROSPECTIVE_SKIPPED_EVENT,
    RETROSPECTIVE_FAILED_EVENT as RETROSPECTIVE_FAILED_EVENT,
    RETROSPECTIVE_PROPOSAL_GENERATED_EVENT as RETROSPECTIVE_PROPOSAL_GENERATED_EVENT,
    RETROSPECTIVE_PROPOSAL_APPLIED_EVENT as RETROSPECTIVE_PROPOSAL_APPLIED_EVENT,
    RETROSPECTIVE_PROPOSAL_REJECTED_EVENT as RETROSPECTIVE_PROPOSAL_REJECTED_EVENT,
    RETROSPECTIVE_EVENT_NAMES as RETROSPECTIVE_EVENT_NAMES,
    RETROSPECTIVE_EVENT_TYPES as RETROSPECTIVE_EVENT_TYPES,
    RetrospectiveActorRef as RetrospectiveActorRef,
    RetrospectiveModeSourceSignal as RetrospectiveModeSourceSignal,
    RetrospectiveMode as RetrospectiveMode,
    RetrospectiveRequestedPayload as RetrospectiveRequestedPayload,
    RetrospectiveStartedPayload as RetrospectiveStartedPayload,
    RetrospectiveLifecycleCompletedPayload as RetrospectiveLifecycleCompletedPayload,
    RetrospectiveLifecycleSkippedPayload as RetrospectiveLifecycleSkippedPayload,
    RetrospectiveFailedPayload as RetrospectiveFailedPayload,
    RetrospectiveProposalGeneratedPayload as RetrospectiveProposalGeneratedPayload,
    RetrospectiveProposalAppliedPayload as RetrospectiveProposalAppliedPayload,
    RetrospectiveProposalRejectedPayload as RetrospectiveProposalRejectedPayload,
    RequestedPayload as RequestedPayload,
    StartedPayload as StartedPayload,
    CompletedPayload as CompletedPayload,
    SkippedPayload as SkippedPayload,
    FailedPayload as FailedPayload,
    ProposalGeneratedPayload as ProposalGeneratedPayload,
    ProposalAppliedPayload as ProposalAppliedPayload,
    ProposalRejectedPayload as ProposalRejectedPayload,
    RetrospectiveCompletedPayload as RetrospectiveCompletedPayload,
    RetrospectiveSkippedPayload as RetrospectiveSkippedPayload,
    TriggerSourceT as TriggerSourceT,
)

# Backward-compatible dossier aliases without the Payload suffix.
# Older consumers import these names directly.
MissionDossierArtifactIndexed = MissionDossierArtifactIndexedPayload
MissionDossierArtifactMissing = MissionDossierArtifactMissingPayload
MissionDossierSnapshotComputed = MissionDossierSnapshotComputedPayload
MissionDossierParityDriftDetected = MissionDossierParityDriftDetectedPayload

# Public API (controls what's exported with "from spec_kitty_events import *")
__all__ = [
    # Version
    "__version__",
    # Models
    "Event",
    "ErrorEntry",
    "normalize_event_id",
    # Exceptions
    "SpecKittyEventsError",
    "StorageError",
    "ValidationError",
    "CyclicDependencyError",
    # Storage
    "EventStore",
    "ClockStorage",
    "ErrorStorage",
    "InMemoryEventStore",
    "InMemoryClockStorage",
    "InMemoryErrorStorage",
    # Clock
    "LamportClock",
    # Conflict detection
    "is_concurrent",
    "total_order_key",
    "topological_sort",
    # Merge functions
    "merge_gset",
    "merge_counter",
    # Error logging
    "ErrorLog",
    # Gate observability
    "GatePayloadBase",
    "GatePassedPayload",
    "GateFailedPayload",
    "UnknownConclusionError",
    "map_check_run_conclusion",
    # Lifecycle event contracts
    "SCHEMA_VERSION",
    "MISSION_CREATED",
    "MISSION_CLOSED",
    "MISSION_STARTED",
    "MISSION_COMPLETED",
    "MISSION_CANCELLED",
    "PHASE_ENTERED",
    "REVIEW_ROLLBACK",
    "MISSION_EVENT_TYPES",
    "MissionCreatedPayload",
    "MissionClosedPayload",
    "MissionStartedPayload",
    "MissionCompletedPayload",
    "MissionCancelledPayload",
    "PhaseEnteredPayload",
    "ReviewRollbackPayload",
    # Status state model
    "ExecutionMode",
    "RepoEvidence",
    "VerificationEntry",
    "ReviewVerdict",
    "DoneEvidence",
    "DefinitionReference",
    "StatusTransitionPayload",
    "TransitionError",
    "Events12LogError",
    "EVENTS_12_LOG",
    "WP_STATUS_CHANGED",
    "status_event_sort_key",
    "dedup_events",
    "reduce_status_events",
    "WPState",
    "TransitionAnomaly",
    "ReducedStatus",
    # Canonical project / artifact / WP lifecycle event contracts
    "PROJECT_INITIALIZED",
    "SPECIFY_STARTED",
    "SPECIFY_COMPLETED",
    "PLAN_STARTED",
    "PLAN_COMPLETED",
    "TASKS_STARTED",
    "TASKS_COMPLETED",
    "WP_CREATED",
    "PROJECT_LIFECYCLE_EVENT_TYPES",
    "ARTIFACT_LIFECYCLE_EVENT_TYPES",
    "WP_LIFECYCLE_EVENT_TYPES",
    "CANONICAL_LIFECYCLE_EVENT_TYPES",
    "ArtifactPhase",
    "ProjectInitializedPayload",
    "SpecifyStartedPayload",
    "SpecifyCompletedPayload",
    "PlanStartedPayload",
    "PlanCompletedPayload",
    "TasksStartedPayload",
    "TasksCompletedPayload",
    "WPCreatedPayload",
    # Glossary semantic integrity contracts
    "GLOSSARY_SCOPE_ACTIVATED",
    "TERM_CANDIDATE_OBSERVED",
    "SEMANTIC_CHECK_EVALUATED",
    "GLOSSARY_CLARIFICATION_REQUESTED",
    "GLOSSARY_CLARIFICATION_RESOLVED",
    "GLOSSARY_SENSE_UPDATED",
    "GENERATION_BLOCKED_BY_SEMANTIC_CONFLICT",
    "GLOSSARY_STRICTNESS_SET",
    "GLOSSARY_EVENT_TYPES",
    "STEP_CHECKPOINTED",
    "GlossaryActor",
    "GlossaryActorType",
    "GlossaryConflictType",
    "GlossaryFinding",
    "GlossaryNewSense",
    "GlossaryProvenance",
    "GlossaryRecommendedAction",
    "GlossaryResolutionMode",
    "GlossaryScope",
    "GlossarySenseStatus",
    "GlossarySeverity",
    "GlossaryStrictness",
    "GlossaryTermSurface",
    "GlossaryUpdateType",
    "ScopeRef",
    "SenseRef",
    "StepCheckpointedPayload",
    "GlossaryScopeActivatedPayload",
    "TermCandidateObservedPayload",
    "SemanticCheckEvaluatedPayload",
    "GlossaryClarificationRequestedPayload",
    "GlossaryClarificationResolvedPayload",
    "GlossarySenseUpdatedPayload",
    "GenerationBlockedBySemanticConflictPayload",
    "GlossaryStrictnessSetPayload",
    # Mission-next runtime contracts
    "MISSION_RUN_STARTED",
    "NEXT_STEP_PLANNED",
    "NEXT_STEP_ISSUED",
    "NEXT_STEP_AUTO_COMPLETED",
    "DECISION_INPUT_REQUESTED",
    "DECISION_INPUT_ANSWERED",
    "MISSION_RUN_COMPLETED",
    "MISSION_NEXT_EVENT_TYPES",
    "MissionRunStatus",
    "RuntimeActorIdentity",
    "MissionRunStartedPayload",
    "NextStepIssuedPayload",
    "NextStepAutoCompletedPayload",
    "DecisionInputRequestedPayload",
    "DecisionInputAnsweredPayload",
    "MissionRunCompletedPayload",
    "MissionNextAnomaly",
    "ReducedMissionRunState",
    "reduce_mission_next_events",
    # Decision-significance (RACI) event contracts
    "SIGNIFICANCE_EVALUATED",
    "DECISION_TIMEOUT_EXPIRED",
    "DECISION_SIGNIFICANCE_EVENT_TYPES",
    "HUMAN_IN_CHARGE_ACTOR_ID",
    "UNKNOWN_ACTOR_ID",
    "RaciRoleBinding",
    "ResolvedRaciSnapshot",
    "SignificanceEvaluatedPayload",
    "DecisionTimeoutExpiredPayload",
    # Analytics event contracts
    "TOKEN_USAGE_RECORDED",
    "DIFF_SUMMARY_RECORDED",
    "ANALYTICS_EVENT_TYPES",
    "TokenUsageRecordedPayload",
    "DiffSummaryRecordedPayload",
    # Dossier event contracts
    "MISSION_DOSSIER_ARTIFACT_INDEXED",
    "MISSION_DOSSIER_ARTIFACT_MISSING",
    "MISSION_DOSSIER_SNAPSHOT_COMPUTED",
    "MISSION_DOSSIER_PARITY_DRIFT_DETECTED",
    "DOSSIER_EVENT_TYPES",
    "NamespaceMixedStreamError",
    "LocalNamespaceTuple",
    "ArtifactIdentity",
    "ContentHashRef",
    "ProvenanceRef",
    "MissionDossierArtifactIndexedPayload",
    "MissionDossierArtifactMissingPayload",
    "MissionDossierSnapshotComputedPayload",
    "MissionDossierParityDriftDetectedPayload",
    "MissionDossierArtifactIndexed",
    "MissionDossierArtifactMissing",
    "MissionDossierSnapshotComputed",
    "MissionDossierParityDriftDetected",
    "ArtifactEntry",
    "AnomalyEntry",
    "SnapshotSummary",
    "DriftRecord",
    "MissionDossierState",
    "reduce_mission_dossier",
    # Mission Audit Lifecycle Contracts (2.5.0)
    "AUDIT_SCHEMA_VERSION",
    "MISSION_AUDIT_REQUESTED",
    "MISSION_AUDIT_STARTED",
    "MISSION_AUDIT_DECISION_REQUESTED",
    "MISSION_AUDIT_COMPLETED",
    "MISSION_AUDIT_FAILED",
    "MISSION_AUDIT_EVENT_TYPES",
    "AuditVerdict",
    "AuditSeverity",
    "AuditArtifactRef",
    "MissionAuditRequestedPayload",
    "MissionAuditStartedPayload",
    "MissionAuditDecisionRequestedPayload",
    "MissionAuditCompletedPayload",
    "MissionAuditFailedPayload",
    # DecisionPoint Lifecycle Contracts (4.0.0 / V1)
    "DECISIONPOINT_SCHEMA_VERSION",
    "DECISION_POINT_DISCUSSING",
    "DECISION_POINT_EVENT_TYPES",
    "DECISION_POINT_OPENED",
    "DECISION_POINT_OVERRIDDEN",
    "DECISION_POINT_RESOLVED",
    "DecisionAuthorityRole",
    "DecisionPointDiscussingAdrPayload",
    "DecisionPointDiscussingInterviewPayload",
    "DecisionPointDiscussingPayload",
    "DecisionPointOpenedAdrPayload",
    "DecisionPointOpenedInterviewPayload",
    "DecisionPointOpenedPayload",
    "DecisionPointOverriddenPayload",
    "DecisionPointResolvedAdrPayload",
    "DecisionPointResolvedInterviewPayload",
    "DecisionPointResolvedPayload",
    # Decision Moment V1 shared models (4.0.0)
    "DiscussingSnapshotKind",
    "OriginFlow",
    "OriginSurface",
    "ParticipantIdentity",
    "SummaryBlock",
    "SummarySource",
    "TerminalOutcome",
    # Profile invocation contracts (3.1.0)
    "PROFILE_INVOCATION_SCHEMA_VERSION",
    "PROFILE_INVOCATION_STARTED",
    "PROFILE_INVOCATION_COMPLETED",
    "PROFILE_INVOCATION_FAILED",
    "PROFILE_INVOCATION_EVENT_TYPES",
    "PROFILE_INVOCATION_RESERVED_TYPES",
    "ProfileInvocationStartedPayload",
    # Retrospective contracts (4.1.0)
    "RETROSPECTIVE_SCHEMA_VERSION",
    "RETROSPECTIVE_COMPLETED",
    "RETROSPECTIVE_SKIPPED",
    "RETROSPECTIVE_REQUESTED_EVENT",
    "RETROSPECTIVE_STARTED_EVENT",
    "RETROSPECTIVE_COMPLETED_EVENT",
    "RETROSPECTIVE_SKIPPED_EVENT",
    "RETROSPECTIVE_FAILED_EVENT",
    "RETROSPECTIVE_PROPOSAL_GENERATED_EVENT",
    "RETROSPECTIVE_PROPOSAL_APPLIED_EVENT",
    "RETROSPECTIVE_PROPOSAL_REJECTED_EVENT",
    "RETROSPECTIVE_EVENT_NAMES",
    "RETROSPECTIVE_EVENT_TYPES",
    "RetrospectiveActorRef",
    "RetrospectiveModeSourceSignal",
    "RetrospectiveMode",
    "RetrospectiveRequestedPayload",
    "RetrospectiveStartedPayload",
    "RetrospectiveLifecycleCompletedPayload",
    "RetrospectiveLifecycleSkippedPayload",
    "RetrospectiveFailedPayload",
    "RetrospectiveProposalGeneratedPayload",
    "RetrospectiveProposalAppliedPayload",
    "RetrospectiveProposalRejectedPayload",
    "RequestedPayload",
    "StartedPayload",
    "CompletedPayload",
    "SkippedPayload",
    "FailedPayload",
    "ProposalGeneratedPayload",
    "ProposalAppliedPayload",
    "ProposalRejectedPayload",
    "RetrospectiveCompletedPayload",
    "RetrospectiveSkippedPayload",
    "TriggerSourceT",
    # Seven canonical contracts shipped by
    # canonical-producer-contracts-legacy-envelope-01KS7JM3 (5.2.0).
    "WP_ASSIGNED",
    "HISTORY_ADDED",
    "ERROR_LOGGED",
    "DEPENDENCY_RESOLVED",
    "REVIEWER_SELF_APPROVAL",
    "WPAssignedPayload",
    "HistoryAddedPayload",
    "ErrorLoggedPayload",
    "DependencyResolvedPayload",
    "ReviewerSelfApprovalPayload",
    "MISSION_ORIGIN_BOUND",
    "MissionOriginBoundPayload",
    # Post-mission lifecycle events
    # (mission-lifecycle-dispatch-drg-closeout-01KV0S99).
    "MISSION_REOPENED",
    "FOLLOW_UP_RECORDED",
    "MissionReopenedPayload",
    "FollowUpRecordedPayload",
    "BUILD_REGISTERED",
    "BUILD_HEARTBEAT",
    "BUILD_LIFECYCLE_EVENT_TYPES",
    "BuildRegisteredPayload",
    "BuildHeartbeatPayload",
    # Machine-readable classification surface.
    # Strict journal profile (F1-T1, 7.0.0).
    "STRICT_PROFILE_ID",
    "STRICT_ENVELOPE_KEYS",
    "STRICT_EVENT_TYPES",
    "STRICT_TIMESTAMP_RULES",
    "validate_strict_envelope",
    "SupportRow",
    "SUPPORT_MATRIX",
    "support_matrix_digest",
]
