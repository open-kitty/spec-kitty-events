"""DecisionPoint Lifecycle Event Contracts domain module.

Provides enums, event type constants and payload models for the DecisionPoint
Lifecycle contract.

Covers FR-001, FR-002, FR-004, FR-005, FR-007, FR-008, FR-010, FR-011, FR-015.

V1 changes (spec-kitty-events 4.0.0):
  - DecisionPointWidened event type.
  - Discriminated-union payloads for Opened, Discussing, Resolved keyed on
    origin_surface ∈ {adr, planning_interview}.
  - Optional origin_surface on DecisionPointOverriddenPayload.

13.0.0 (#397) retired the DecisionPoint reducers (``reduce_decision_point_events``,
``reduce_decision_point_records``) with ``ReducedDecisionPointState``,
``DecisionPointAnomaly``, ``DecisionPointFoldError`` and ``DecisionPointState``.
They carried a second decision executor: the ``_ALLOWED_TRANSITIONS`` state
machine, the mission-owner authority and LLM policies, terminal-after-overridden,
and the deferred-to-resolved reopen rule ``DECISION_POINT_TERMINAL_REOPEN`` that
chose which ``DecisionPointResolved`` stands. Those are decision and authorisation
semantics, which belong to the applicable definition and its executor. No
consumer found in this repository or core at ``8ac64c4e`` folded decisions through them; the payload contracts are unchanged.
"""

from __future__ import annotations

from datetime import datetime
from enum import Enum
from typing import (
    Annotated,
    Any,
    FrozenSet,
    Literal,
    Optional,
    Tuple,
    Union,
    cast,
)

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    TypeAdapter,
    model_validator,
)

from spec_kitty_events.collaboration import ParticipantIdentity
from spec_kitty_events.decision_moment import (
    ClosureMessageRef,
    DefaultChannelRef,
    DiscussingSnapshotKind,
    OriginFlow,
    OriginSurface,
    SummaryBlock,
    TeamspaceRef,
    TerminalOutcome,
    ThreadRef,
    WideningChannel,
)

# ── Section 1: Schema Version ─────────────────────────────────────────────────

DECISIONPOINT_SCHEMA_VERSION: str = "3.0.0"

# ── Section 2: Event Type Constants (FR-001) ─────────────────────────────────

DECISION_POINT_OPENED: str = "DecisionPointOpened"
DECISION_POINT_WIDENED: str = "DecisionPointWidened"
DECISION_POINT_DISCUSSING: str = "DecisionPointDiscussing"
DECISION_POINT_RESOLVED: str = "DecisionPointResolved"
DECISION_POINT_OVERRIDDEN: str = "DecisionPointOverridden"

DECISION_POINT_EVENT_TYPES: FrozenSet[str] = frozenset(
    {
        DECISION_POINT_OPENED,
        DECISION_POINT_WIDENED,
        DECISION_POINT_DISCUSSING,
        DECISION_POINT_RESOLVED,
        DECISION_POINT_OVERRIDDEN,
    }
)

# ── Section 3: Enums (FR-001) ────────────────────────────────────────────────


class DecisionAuthorityRole(str, Enum):
    MISSION_OWNER = "mission_owner"
    ADVISORY = "advisory"
    INFORMED = "informed"


# ── Section 4: Payload Models (FR-002) ───────────────────────────────────────

# ── 5a: DecisionPointOpened — discriminated union ────────────────────────────


class DecisionPointOpenedAdrPayload(BaseModel):
    """3.x-compatible ADR-style Opened payload."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    origin_surface: Literal[OriginSurface.ADR] = Field(...)

    decision_point_id: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_type: str = Field(..., min_length=1)
    phase: str = Field(..., min_length=1)

    actor_id: str = Field(..., min_length=1)
    actor_type: Literal["human", "llm", "service"] = Field(...)
    authority_role: DecisionAuthorityRole
    mission_owner_authority_flag: bool
    mission_owner_authority_path: str

    rationale: str = Field(..., min_length=1)
    alternatives_considered: Tuple[str, ...] = Field(..., min_length=1)
    evidence_refs: Tuple[str, ...] = Field(..., min_length=1)

    state_entered_at: datetime
    recorded_at: datetime


class DecisionPointOpenedInterviewPayload(BaseModel):
    """V1 interview-origin Opened payload (ask-time)."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    origin_surface: Literal[OriginSurface.PLANNING_INTERVIEW] = Field(...)

    decision_point_id: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_type: str = Field(..., min_length=1)
    phase: str = Field(..., min_length=1)

    origin_flow: OriginFlow = Field(...)
    question: str = Field(..., min_length=1)
    options: Tuple[str, ...] = Field(..., min_length=0)
    input_key: str = Field(..., min_length=1)
    step_id: str = Field(..., min_length=1)

    actor_id: str = Field(..., min_length=1)
    actor_type: Literal["human", "llm", "service"] = Field(...)

    state_entered_at: datetime
    recorded_at: datetime


# The discriminated union type (for TypeAdapter and type annotations)
_DecisionPointOpenedUnion = Annotated[
    Union[DecisionPointOpenedAdrPayload, DecisionPointOpenedInterviewPayload],
    Field(discriminator="origin_surface"),
]

_OPENED_ADAPTER: TypeAdapter[Any] = TypeAdapter(_DecisionPointOpenedUnion)


class _DecisionPointOpenedPayloadFactory:
    """Callable factory for DecisionPointOpenedPayload.

    Backward-compat: when called without origin_surface, defaults to ADR variant.
    Supports model_validate (discriminated union) and direct construction (ADR default).
    """

    _ReturnType = Union[DecisionPointOpenedAdrPayload, DecisionPointOpenedInterviewPayload]

    def __call__(self, **kwargs: Any) -> _ReturnType:
        if "origin_surface" not in kwargs:
            kwargs["origin_surface"] = OriginSurface.ADR.value
        return cast(
            _DecisionPointOpenedPayloadFactory._ReturnType,
            _OPENED_ADAPTER.validate_python(kwargs),
        )

    @staticmethod
    def model_validate(
        obj: Any,
    ) -> Union[DecisionPointOpenedAdrPayload, DecisionPointOpenedInterviewPayload]:
        if isinstance(obj, dict) and "origin_surface" not in obj:
            obj = {**obj, "origin_surface": OriginSurface.ADR.value}
        return cast(
            Union[DecisionPointOpenedAdrPayload, DecisionPointOpenedInterviewPayload],
            _OPENED_ADAPTER.validate_python(obj),
        )


DecisionPointOpenedPayload = _DecisionPointOpenedPayloadFactory()

# ── 5b: DecisionPointWidened ─────────────────────────────────────────────────


class DecisionPointWidenedPayload(BaseModel):
    """V1-only: one Slack thread created for an interview-origin Decision Moment."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    origin_surface: Literal[OriginSurface.PLANNING_INTERVIEW] = Field(...)

    decision_point_id: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_type: str = Field(..., min_length=1)

    channel: Literal[WideningChannel.SLACK] = Field(...)
    teamspace_ref: TeamspaceRef
    default_channel_ref: DefaultChannelRef
    thread_ref: ThreadRef
    invited_participants: Tuple[ParticipantIdentity, ...] = Field(default_factory=tuple)

    widened_by: str = Field(..., min_length=1)
    widened_at: datetime
    recorded_at: datetime


# ── 5c: DecisionPointDiscussing — discriminated union ────────────────────────


class DecisionPointDiscussingAdrPayload(BaseModel):
    """3.x-compatible ADR-style Discussing payload."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    origin_surface: Literal[OriginSurface.ADR] = Field(...)

    decision_point_id: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_type: str = Field(..., min_length=1)
    phase: str = Field(..., min_length=1)

    actor_id: str = Field(..., min_length=1)
    actor_type: Literal["human", "llm", "service"] = Field(...)
    authority_role: DecisionAuthorityRole
    mission_owner_authority_flag: bool
    mission_owner_authority_path: str

    rationale: str = Field(..., min_length=1)
    alternatives_considered: Tuple[str, ...] = Field(..., min_length=1)
    evidence_refs: Tuple[str, ...] = Field(..., min_length=1)

    state_entered_at: datetime
    recorded_at: datetime


class DecisionPointDiscussingInterviewPayload(BaseModel):
    """V1: synthesized contribution snapshot for interview-origin discussion."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    origin_surface: Literal[OriginSurface.PLANNING_INTERVIEW] = Field(...)

    decision_point_id: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_type: str = Field(..., min_length=1)

    snapshot_kind: DiscussingSnapshotKind
    contributions: Tuple[str, ...] = Field(default_factory=tuple)

    actor_id: str = Field(..., min_length=1)
    actor_type: Literal["human", "llm", "service"] = Field(...)

    state_entered_at: datetime
    recorded_at: datetime


_DecisionPointDiscussingUnion = Annotated[
    Union[DecisionPointDiscussingAdrPayload, DecisionPointDiscussingInterviewPayload],
    Field(discriminator="origin_surface"),
]

_DISCUSSING_ADAPTER: TypeAdapter[Any] = TypeAdapter(_DecisionPointDiscussingUnion)


class _DecisionPointDiscussingPayloadFactory:
    """Callable factory for DecisionPointDiscussingPayload.

    Backward-compat: when called without origin_surface, defaults to ADR variant.
    """

    _ReturnType = Union[DecisionPointDiscussingAdrPayload, DecisionPointDiscussingInterviewPayload]

    def __call__(self, **kwargs: Any) -> _ReturnType:
        if "origin_surface" not in kwargs:
            kwargs["origin_surface"] = OriginSurface.ADR.value
        return cast(
            _DecisionPointDiscussingPayloadFactory._ReturnType,
            _DISCUSSING_ADAPTER.validate_python(kwargs),
        )

    @staticmethod
    def model_validate(
        obj: Any,
    ) -> Union[DecisionPointDiscussingAdrPayload, DecisionPointDiscussingInterviewPayload]:
        if isinstance(obj, dict) and "origin_surface" not in obj:
            obj = {**obj, "origin_surface": OriginSurface.ADR.value}
        return cast(
            Union[DecisionPointDiscussingAdrPayload, DecisionPointDiscussingInterviewPayload],
            _DISCUSSING_ADAPTER.validate_python(obj),
        )


DecisionPointDiscussingPayload = _DecisionPointDiscussingPayloadFactory()

# ── 5d: DecisionPointResolved — discriminated union ──────────────────────────


class DecisionPointResolvedAdrPayload(BaseModel):
    """3.x-compatible ADR-style Resolved payload."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    origin_surface: Literal[OriginSurface.ADR] = Field(...)

    decision_point_id: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_type: str = Field(..., min_length=1)
    phase: str = Field(..., min_length=1)

    actor_id: str = Field(..., min_length=1)
    actor_type: Literal["human", "llm", "service"] = Field(...)
    authority_role: DecisionAuthorityRole
    mission_owner_authority_flag: bool
    mission_owner_authority_path: str

    rationale: str = Field(..., min_length=1)
    alternatives_considered: Tuple[str, ...] = Field(..., min_length=1)
    evidence_refs: Tuple[str, ...] = Field(..., min_length=1)

    state_entered_at: datetime
    recorded_at: datetime


class DecisionPointResolvedInterviewPayload(BaseModel):
    """V1 interview-origin Resolved payload."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    origin_surface: Literal[OriginSurface.PLANNING_INTERVIEW] = Field(...)

    decision_point_id: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_type: str = Field(..., min_length=1)

    terminal_outcome: TerminalOutcome = Field(...)
    final_answer: Optional[str] = None
    other_answer: bool = False
    rationale: Optional[str] = None
    summary: Optional[SummaryBlock] = None
    actual_participants: Tuple[ParticipantIdentity, ...] = Field(default_factory=tuple)

    resolved_by: str = Field(..., min_length=1)
    closed_locally_while_widened: bool = False
    closure_message: Optional[ClosureMessageRef] = None

    state_entered_at: datetime
    recorded_at: datetime

    @model_validator(mode="after")
    def _enforce_outcome_fields(self) -> "DecisionPointResolvedInterviewPayload":
        if self.terminal_outcome == TerminalOutcome.RESOLVED:
            if self.final_answer is None or len(self.final_answer) == 0:
                raise ValueError("final_answer is required when terminal_outcome=resolved")
        else:
            if self.final_answer is not None:
                raise ValueError(
                    f"final_answer must be absent when terminal_outcome={self.terminal_outcome.value}"
                )
            if self.rationale is None or len(self.rationale) == 0:
                raise ValueError(
                    f"rationale is required when terminal_outcome={self.terminal_outcome.value}"
                )
            if self.other_answer:
                raise ValueError(
                    f"other_answer must be False when terminal_outcome={self.terminal_outcome.value}"
                )
        return self


_DecisionPointResolvedUnion = Annotated[
    Union[DecisionPointResolvedAdrPayload, DecisionPointResolvedInterviewPayload],
    Field(discriminator="origin_surface"),
]

_RESOLVED_ADAPTER: TypeAdapter[Any] = TypeAdapter(_DecisionPointResolvedUnion)


class _DecisionPointResolvedPayloadFactory:
    """Callable factory for DecisionPointResolvedPayload.

    Backward-compat: when called without origin_surface, defaults to ADR variant.
    """

    _ReturnType = Union[DecisionPointResolvedAdrPayload, DecisionPointResolvedInterviewPayload]

    def __call__(self, **kwargs: Any) -> _ReturnType:
        if "origin_surface" not in kwargs:
            kwargs["origin_surface"] = OriginSurface.ADR.value
        return cast(
            _DecisionPointResolvedPayloadFactory._ReturnType,
            _RESOLVED_ADAPTER.validate_python(kwargs),
        )

    @staticmethod
    def model_validate(
        obj: Any,
    ) -> Union[DecisionPointResolvedAdrPayload, DecisionPointResolvedInterviewPayload]:
        if isinstance(obj, dict) and "origin_surface" not in obj:
            obj = {**obj, "origin_surface": OriginSurface.ADR.value}
        return cast(
            Union[DecisionPointResolvedAdrPayload, DecisionPointResolvedInterviewPayload],
            _RESOLVED_ADAPTER.validate_python(obj),
        )


DecisionPointResolvedPayload = _DecisionPointResolvedPayloadFactory()

# ── 5e: DecisionPointOverridden ──────────────────────────────────────────────


class DecisionPointOverriddenPayload(BaseModel):
    """Payload for DecisionPointOverridden events."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    origin_surface: Optional[OriginSurface] = None

    decision_point_id: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_type: str = Field(..., min_length=1)
    phase: str = Field(..., min_length=1)
    actor_id: str = Field(..., min_length=1)
    actor_type: Literal["human", "llm", "service"] = Field(...)
    authority_role: DecisionAuthorityRole
    mission_owner_authority_flag: bool
    mission_owner_authority_path: str
    rationale: str = Field(..., min_length=1)
    alternatives_considered: Tuple[str, ...] = Field(..., min_length=1)
    evidence_refs: Tuple[str, ...] = Field(..., min_length=1)
    state_entered_at: datetime
    recorded_at: datetime
