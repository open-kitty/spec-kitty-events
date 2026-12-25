"""Glossary semantic integrity event contracts (11.0.0).

Defines event type constants, nested value objects, enums and payload models
for mission-level semantic integrity.

13.0.0 (#397) retired the glossary reducer (``reduce_glossary_events``,
``ReducedGlossaryState``, ``GlossaryAnomaly``, ``ClarificationRecord``). Beside
factual views (latest scope, strictness, sense and checkpoint per key, ordered
histories) it applied glossary policy: a cap of three active clarifications per
semantic check (later requests dropped), refusal of a request naming an
unrecorded semantic check, anomalies for a sense update on an unactivated scope
or unobserved term, a strict mode that raised on any of them, and a default
``medium`` strictness no event recorded. No consumer found in this repository or core at ``8ac64c4e`` folded through it.

The eight core-emitted payloads (``GlossaryScopeActivated`` ...
``StepCheckpointed``) mirror the records spec-kitty core's glossary builders
produce (#120). ``GlossaryStrictnessSet`` is a package-only contract that core
does not emit today. The nested value objects and enums are the
single contract definition; each payload class belongs to exactly one event
type.
"""

from __future__ import annotations

from datetime import datetime
from enum import Enum
from typing import FrozenSet, Literal, Optional, Tuple

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    field_validator,
    model_validator,
)


# ── Section 1: Constants ─────────────────────────────────────────────────────

GLOSSARY_SCOPE_ACTIVATED: str = "GlossaryScopeActivated"
TERM_CANDIDATE_OBSERVED: str = "TermCandidateObserved"
SEMANTIC_CHECK_EVALUATED: str = "SemanticCheckEvaluated"
GLOSSARY_CLARIFICATION_REQUESTED: str = "GlossaryClarificationRequested"
GLOSSARY_CLARIFICATION_RESOLVED: str = "GlossaryClarificationResolved"
GLOSSARY_SENSE_UPDATED: str = "GlossarySenseUpdated"
GENERATION_BLOCKED_BY_SEMANTIC_CONFLICT: str = "GenerationBlockedBySemanticConflict"
GLOSSARY_STRICTNESS_SET: str = "GlossaryStrictnessSet"
STEP_CHECKPOINTED: str = "StepCheckpointed"

GLOSSARY_EVENT_TYPES: FrozenSet[str] = frozenset(
    {
        GLOSSARY_SCOPE_ACTIVATED,
        TERM_CANDIDATE_OBSERVED,
        SEMANTIC_CHECK_EVALUATED,
        GLOSSARY_CLARIFICATION_REQUESTED,
        GLOSSARY_CLARIFICATION_RESOLVED,
        GLOSSARY_SENSE_UPDATED,
        GENERATION_BLOCKED_BY_SEMANTIC_CONFLICT,
        GLOSSARY_STRICTNESS_SET,
        STEP_CHECKPOINTED,
    }
)

# Burst cap: at most this many unresolved clarifications per semantic check.
_STRICT_MODEL_CONFIG = ConfigDict(frozen=True, extra="forbid")

# ── Section 2: Enums and Value Objects ───────────────────────────────────────


class GlossarySeverity(str, Enum):
    """Severity of a conflict finding or of a whole semantic check."""

    LOW = "low"
    MEDIUM = "medium"
    HIGH = "high"


class GlossaryStrictness(str, Enum):
    """Glossary enforcement strictness."""

    OFF = "off"
    MEDIUM = "medium"
    MAX = "max"


class GlossaryRecommendedAction(str, Enum):
    """Action a semantic check recommends (``proceed`` is core's spelling of pass)."""

    PROCEED = "proceed"
    WARN = "warn"
    BLOCK = "block"


class GlossaryConflictType(str, Enum):
    """Kind of semantic conflict a finding reports."""

    UNKNOWN = "unknown"
    AMBIGUOUS = "ambiguous"
    INCONSISTENT = "inconsistent"
    UNRESOLVED_CRITICAL = "unresolved_critical"


class GlossaryScope(str, Enum):
    """Glossary scope levels."""

    MISSION_LOCAL = "mission_local"
    TEAM_DOMAIN = "team_domain"
    AUDIENCE_DOMAIN = "audience_domain"
    SPEC_KITTY_CORE = "spec_kitty_core"


class GlossaryUpdateType(str, Enum):
    """Whether a sense update created or changed a sense."""

    CREATE = "create"
    UPDATE = "update"


class GlossaryResolutionMode(str, Enum):
    """How a clarification was resolved."""

    INTERACTIVE = "interactive"
    ASYNC = "async"


class GlossaryActorType(str, Enum):
    """Kind of actor behind a glossary action."""

    HUMAN = "human"
    LLM = "llm"
    SERVICE = "service"


class GlossarySenseStatus(str, Enum):
    """Lifecycle status of a term sense."""

    DRAFT = "draft"
    ACTIVE = "active"
    DEPRECATED = "deprecated"


class GlossaryTermSurface(BaseModel):
    """A term as written in the text under check."""

    model_config = _STRICT_MODEL_CONFIG

    surface_text: str = Field(..., min_length=1, description="Raw text form of the term")


class SenseRef(BaseModel):
    """Reference to one sense (meaning) of a term within a scope."""

    model_config = _STRICT_MODEL_CONFIG

    surface: str = Field(..., min_length=1, description="Term surface text")
    scope: GlossaryScope = Field(..., description="Scope that owns the sense")
    definition: str = Field(..., min_length=1, description="Definition of the sense")
    confidence: float = Field(..., ge=0.0, le=1.0, description="Confidence (0.0-1.0)")


class GlossaryNewSense(SenseRef):
    """A sense as written by a ``GlossarySenseUpdated`` event (adds ``status``)."""

    status: GlossarySenseStatus = Field(..., description="Lifecycle status of the sense")


class GlossaryActor(BaseModel):
    """Identity of the actor behind a glossary action."""

    model_config = _STRICT_MODEL_CONFIG

    actor_id: str = Field(..., min_length=1, description="Stable actor identifier")
    actor_type: GlossaryActorType = Field(..., description="Kind of actor")
    display_name: str = Field(..., min_length=1, description="Human-readable actor name")


class GlossaryProvenance(BaseModel):
    """Where a clarification or sense update came from."""

    model_config = _STRICT_MODEL_CONFIG

    source: str = Field(..., min_length=1, description="Origin, e.g. user_clarification")
    timestamp: str = Field(..., min_length=1, description="ISO-8601 time the action happened")
    actor_id: str = Field(..., min_length=1, description="Actor who produced the record")

    @field_validator("timestamp")
    @classmethod
    def _timestamp_is_iso(cls, value: str) -> str:
        try:
            datetime.fromisoformat(value.replace("Z", "+00:00"))
        except ValueError as exc:
            raise ValueError(f"provenance timestamp is not ISO-8601: {value!r}") from exc
        return value


class ScopeRef(BaseModel):
    """A glossary scope pinned to a version, as recorded in a checkpoint."""

    model_config = _STRICT_MODEL_CONFIG

    scope: GlossaryScope = Field(..., description="Scope level")
    version_id: str = Field(..., min_length=1, description="Glossary version of the scope")


class GlossaryFinding(BaseModel):
    """One semantic-conflict finding within a check or a generation block."""

    model_config = _STRICT_MODEL_CONFIG

    term: GlossaryTermSurface = Field(..., description="The conflicting term")
    conflict_type: GlossaryConflictType = Field(..., description="Kind of conflict")
    severity: GlossarySeverity = Field(..., description="Severity of this finding")
    confidence: float = Field(..., ge=0.0, le=1.0, description="Confidence in the detection")
    candidate_senses: Tuple[SenseRef, ...] = Field(
        default=(), description="Candidate senses (required for ambiguous findings)"
    )
    context: str = Field(default="", description="Where the term was used")

    @model_validator(mode="after")
    def _ambiguous_needs_candidates(self) -> "GlossaryFinding":
        if self.conflict_type is GlossaryConflictType.AMBIGUOUS and not self.candidate_senses:
            raise ValueError("an ambiguous finding must carry candidate_senses")
        return self


# ── Section 3: Payload Models ────────────────────────────────────────────────


class GlossaryScopeActivatedPayload(BaseModel):
    """Payload for GlossaryScopeActivated event."""

    model_config = _STRICT_MODEL_CONFIG

    mission_id: str = Field(..., min_length=1, description="Mission context")
    run_id: str = Field(..., min_length=1, description="Run context")
    scope_id: str = Field(..., min_length=1, description="Activated glossary scope")
    glossary_version_id: str = Field(
        ..., min_length=1, description="Version of the glossary being activated"
    )


class TermCandidateObservedPayload(BaseModel):
    """Payload for TermCandidateObserved event."""

    model_config = _STRICT_MODEL_CONFIG

    mission_id: str = Field(..., min_length=1, description="Mission context")
    run_id: str = Field(..., min_length=1, description="Run context")
    term: str = Field(..., min_length=1, description="Extracted term surface text")
    source_step: str = Field(..., min_length=1, description="Step that produced the term")
    actor_id: str = Field(..., min_length=1, description="Actor who triggered extraction")
    confidence: float = Field(..., ge=0.0, le=1.0, description="Extraction confidence (0.0-1.0)")
    extraction_method: str = Field(..., min_length=1, description="How the term was extracted")
    context: str = Field(..., description="Where the term was found")


class GlossarySenseUpdatedPayload(BaseModel):
    """Payload for GlossarySenseUpdated event."""

    model_config = _STRICT_MODEL_CONFIG

    term_surface: str = Field(..., min_length=1, description="Term being updated")
    scope: GlossaryScope = Field(..., description="Scope of the sense")
    new_sense: GlossaryNewSense = Field(..., description="The sense after the update")
    actor: GlossaryActor = Field(..., description="Actor who made the change")
    update_type: GlossaryUpdateType = Field(..., description="Created or updated")
    provenance: GlossaryProvenance = Field(..., description="Where the change came from")


class GlossaryStrictnessSetPayload(BaseModel):
    """Payload for GlossaryStrictnessSet event (mission-wide policy change)."""

    model_config = ConfigDict(frozen=True)

    mission_id: str = Field(..., min_length=1, description="Mission context")
    new_strictness: Literal["off", "medium", "max"] = Field(
        ..., description="The new strictness mode"
    )
    previous_strictness: Optional[Literal["off", "medium", "max"]] = Field(
        None, description="Previous mode (None if initial setting)"
    )
    actor: str = Field(..., min_length=1, description="Actor who changed the setting")


class SemanticCheckEvaluatedPayload(BaseModel):
    """Payload for SemanticCheckEvaluated event (step-level semantic check)."""

    model_config = _STRICT_MODEL_CONFIG

    mission_id: str = Field(..., min_length=1, description="Mission context")
    run_id: str = Field(..., min_length=1, description="Run context")
    step_id: str = Field(..., min_length=1, description="Step being evaluated")
    findings: Tuple[GlossaryFinding, ...] = Field(..., description="Detected conflicts")
    overall_severity: GlossarySeverity = Field(
        ..., description="Overall check severity (max of findings)"
    )
    confidence: float = Field(..., ge=0.0, le=1.0, description="Overall confidence score")
    effective_strictness: GlossaryStrictness = Field(
        ..., description="Strictness mode used for this evaluation"
    )
    recommended_action: GlossaryRecommendedAction = Field(
        ..., description="Action recommendation based on severity and strictness"
    )
    blocked: bool = Field(..., description="Whether generation was blocked")


class GlossaryClarificationRequestedPayload(BaseModel):
    """Payload for GlossaryClarificationRequested event."""

    model_config = _STRICT_MODEL_CONFIG

    mission_id: str = Field(..., min_length=1, description="Mission context")
    run_id: str = Field(..., min_length=1, description="Run context")
    step_id: str = Field(..., min_length=1, description="Step that triggered clarification")
    conflict_id: str = Field(
        ..., min_length=1, description="Tracking id correlating request and resolution"
    )
    semantic_check_event_id: Optional[str] = Field(
        default=None,
        min_length=1,
        description="Event ID of the triggering SemanticCheckEvaluated (burst-window key)",
    )
    term: str = Field(..., min_length=1, description="The ambiguous term")
    question: str = Field(..., description="Clarification question text")
    options: Tuple[str, ...] = Field(..., description="Available answer options")
    urgency: Literal["low", "medium", "high"] = Field(..., description="Urgency level")


class GlossaryClarificationResolvedPayload(BaseModel):
    """Payload for GlossaryClarificationResolved event."""

    model_config = _STRICT_MODEL_CONFIG

    conflict_id: str = Field(
        ..., min_length=1, description="conflict_id of the originating request"
    )
    term_surface: str = Field(..., min_length=1, description="Term that was clarified")
    selected_sense: SenseRef = Field(..., description="The chosen sense")
    actor: GlossaryActor = Field(..., description="Resolving actor")
    resolution_mode: GlossaryResolutionMode = Field(..., description="How it was resolved")
    provenance: GlossaryProvenance = Field(..., description="Where the resolution came from")


class GenerationBlockedBySemanticConflictPayload(BaseModel):
    """Payload for GenerationBlockedBySemanticConflict event."""

    model_config = _STRICT_MODEL_CONFIG

    mission_id: str = Field(..., min_length=1, description="Mission context")
    run_id: str = Field(..., min_length=1, description="Run context")
    step_id: str = Field(..., min_length=1, description="Step that was blocked")
    conflicts: Tuple[GlossaryFinding, ...] = Field(..., description="Blocking findings")
    strictness_mode: GlossaryStrictness = Field(..., description="Configured strictness mode")
    effective_strictness: GlossaryStrictness = Field(
        ..., description="Strictness in force when the block happened"
    )


class StepCheckpointedPayload(BaseModel):
    """Payload for StepCheckpointed event (resumable step checkpoint)."""

    model_config = _STRICT_MODEL_CONFIG

    mission_id: str = Field(..., min_length=1, description="Mission context")
    run_id: str = Field(..., min_length=1, description="Run context")
    step_id: str = Field(..., min_length=1, description="Checkpointed step")
    strictness: GlossaryStrictness = Field(..., description="Resolved strictness mode")
    scope_refs: Tuple[ScopeRef, ...] = Field(..., description="Active scope versions")
    input_hash: str = Field(
        ..., pattern=r"^[0-9a-f]{64}$", description="SHA-256 hex digest of the step inputs"
    )
    cursor: Literal["pre_generation_gate", "post_clarification", "post_gate"] = Field(
        ..., description="Execution stage reached"
    )
    retry_token: str = Field(
        ...,
        min_length=36,
        max_length=36,
        description="Idempotent retry token; 36 characters, as core enforces (a UUID string)",
    )
