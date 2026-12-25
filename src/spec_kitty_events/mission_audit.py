"""Mission Audit Lifecycle Event Contracts domain module.

Provides enums, event type constants, value objects and payload models for
the Mission Audit Lifecycle contract.

13.0.0 (#397) retired the mission audit reducer (``reduce_mission_audit_events``,
``ReducedMissionAuditState``, ``MissionAuditAnomaly``, ``PendingDecision``) and the
derived ``AuditStatus`` / ``TERMINAL_AUDIT_STATUSES``. It decided that a completed
or failed audit ended the record (later events dropped as
``event_after_terminal``) and that a terminal event resolved every pending
decision: audit lifecycle rules, not record facts. No consumer found in this repository or core at ``8ac64c4e`` folded audits
through it; the payload contracts are unchanged.
"""

from __future__ import annotations

from enum import Enum
from typing import FrozenSet, List, Literal, Optional

from pydantic import BaseModel, ConfigDict, Field

from spec_kitty_events.dossier import ContentHashRef, ProvenanceRef

# ── Section 1: Schema Version ─────────────────────────────────────────────────

AUDIT_SCHEMA_VERSION: str = "2.5.0"

# ── Section 2: Event Type Constants ──────────────────────────────────────────

MISSION_AUDIT_REQUESTED: str = "MissionAuditRequested"
MISSION_AUDIT_STARTED: str = "MissionAuditStarted"
MISSION_AUDIT_DECISION_REQUESTED: str = "MissionAuditDecisionRequested"
MISSION_AUDIT_COMPLETED: str = "MissionAuditCompleted"
MISSION_AUDIT_FAILED: str = "MissionAuditFailed"

MISSION_AUDIT_EVENT_TYPES: FrozenSet[str] = frozenset(
    {
        MISSION_AUDIT_REQUESTED,
        MISSION_AUDIT_STARTED,
        MISSION_AUDIT_DECISION_REQUESTED,
        MISSION_AUDIT_COMPLETED,
        MISSION_AUDIT_FAILED,
    }
)

# ── Section 3: Enums ──────────────────────────────────────────────────────────


class AuditVerdict(str, Enum):
    PASS = "pass"
    PASS_WITH_WARNINGS = "pass_with_warnings"
    FAIL = "fail"
    BLOCKED_DECISION_REQUIRED = "blocked_decision_required"


class AuditSeverity(str, Enum):
    INFO = "info"
    WARNING = "warning"
    ERROR = "error"
    CRITICAL = "critical"


# ── Section 4: Value Objects ──────────────────────────────────────────────────


class AuditArtifactRef(BaseModel):
    """Links an audit report to its content hash and provenance."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    report_path: str = Field(..., min_length=1)
    content_hash: ContentHashRef
    provenance: ProvenanceRef


# ── Section 5: Payload Models ─────────────────────────────────────────────────


class MissionAuditRequestedPayload(BaseModel):
    """Payload for MissionAuditRequested events (FR-003)."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_number: int = Field(..., ge=1)
    mission_type: str = Field(..., min_length=1)
    actor: str = Field(..., min_length=1)
    trigger_mode: Literal["manual", "post_merge"]
    audit_scope: List[str] = Field(..., min_length=1)
    enforcement_mode: Literal["advisory", "blocking"]


class MissionAuditStartedPayload(BaseModel):
    """Payload for MissionAuditStarted events (FR-004)."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_number: int = Field(..., ge=1)
    mission_type: str = Field(..., min_length=1)
    actor: str = Field(..., min_length=1)
    audit_scope_hash: str = Field(..., min_length=1)


class MissionAuditDecisionRequestedPayload(BaseModel):
    """Payload for MissionAuditDecisionRequested events (FR-005)."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_number: int = Field(..., ge=1)
    mission_type: str = Field(..., min_length=1)
    actor: str = Field(..., min_length=1)
    decision_id: str = Field(..., min_length=1)
    question: str
    context_summary: str
    severity: AuditSeverity


class MissionAuditCompletedPayload(BaseModel):
    """Payload for MissionAuditCompleted events (FR-006).

    artifact_ref is required — not Optional. If artifact generation fails,
    the emitter MUST emit MissionAuditFailed instead.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_number: int = Field(..., ge=1)
    mission_type: str = Field(..., min_length=1)
    actor: str = Field(..., min_length=1)
    verdict: AuditVerdict
    severity: AuditSeverity
    findings_count: int = Field(..., ge=0)
    artifact_ref: AuditArtifactRef
    summary: str


class MissionAuditFailedPayload(BaseModel):
    """Payload for MissionAuditFailed events (FR-007)."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_number: int = Field(..., ge=1)
    mission_type: str = Field(..., min_length=1)
    actor: str = Field(..., min_length=1)
    error_code: str = Field(..., min_length=1)
    error_message: str
    partial_artifact_ref: Optional[AuditArtifactRef] = None
