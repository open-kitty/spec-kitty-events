"""DecisionPoint Lifecycle Event Contracts domain module.

Provides enums, event type constants and payload models for the DecisionPoint
Lifecycle contract.

Covers FR-001, FR-002, FR-004, FR-005, FR-007, FR-008, FR-010, FR-011, FR-015.

V1 changes (spec-kitty-events 4.0.0):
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

13.0.0 (#421) retired ``DecisionPointWidened`` (``DECISION_POINT_WIDENED``,
``DecisionPointWidenedPayload``): it recorded a decision widened to a Slack
thread through the discontinued hosted product. An old row of that type is not
validated here; the upcaster passes it through unmapped and every log reader
skips it like any other non-lane row. A resolved interview decision keeps its
``closed_locally_while_widened`` and ``closure_message`` members because Core's
writer still emits them, always as ``false`` and ``null``; the producer contract's
``decision.resolved.v2`` (which replaces ``v1``) narrows ``closure_message`` to
``null``.

13.0.0 (#402, #427) makes the two interview rows Core writes Mission-level rows:
``DecisionPointOpenedInterviewPayload`` and ``DecisionPointResolvedInterviewPayload``
require ``definition`` (:data:`MissionDefinition`, a reference or a declared marker)
and a ULID ``mission_id``. The producer contract's ``decision.opened.v2`` (replacing
``v1``) and the same ``decision.resolved.v2`` carry them; a stored row without
``definition`` was written for Events 12 and is not read. The ADR-origin variants,
``Discussing`` and ``Overridden`` are not Mission-level rows Core writes and are
unchanged. Form only: no decision ordering or "resolve once" rule is checked.

#428 also gives a deferral and a cancellation their own rows (Core S1b's shapes; Operator
ruling, "One form: own rows"): ``DecisionPointDeferred`` and ``DecisionPointCanceled``
(``decision.deferred.v2``, ``decision.canceled.v2``), one shared payload. So
``decision.resolved.v2`` means resolved only: its ``terminal_outcome`` keeps the member
with the one value ``resolved``, and a stored row with ``deferred`` or ``canceled`` is
refused by form. One representation per fact. Events checks no order or finality.
"""

from __future__ import annotations

import re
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
    BeforeValidator,
    ConfigDict,
    Field,
    TypeAdapter,
)

from spec_kitty_events.decision_moment import (
    DiscussingSnapshotKind,
    OriginFlow,
    OriginSurface,
    ParticipantIdentity,
    SummaryBlock,
    TerminalOutcome,
)
from spec_kitty_events.definition_reference import MISSION_ID_PATTERN, MissionDefinition

# ── Section 1: Schema Version ─────────────────────────────────────────────────

DECISIONPOINT_SCHEMA_VERSION: str = "3.0.0"

# ── Section 2: Event Type Constants (FR-001) ─────────────────────────────────

DECISION_POINT_OPENED: str = "DecisionPointOpened"
DECISION_POINT_DISCUSSING: str = "DecisionPointDiscussing"
DECISION_POINT_RESOLVED: str = "DecisionPointResolved"
DECISION_POINT_OVERRIDDEN: str = "DecisionPointOverridden"
DECISION_POINT_DEFERRED: str = "DecisionPointDeferred"
DECISION_POINT_CANCELED: str = "DecisionPointCanceled"

DECISION_POINT_EVENT_TYPES: FrozenSet[str] = frozenset(
    {
        DECISION_POINT_OPENED,
        DECISION_POINT_DISCUSSING,
        DECISION_POINT_RESOLVED,
        DECISION_POINT_OVERRIDDEN,
        DECISION_POINT_DEFERRED,
        DECISION_POINT_CANCELED,
    }
)

#: The RFC 3339 form of a Mission-level decision row's times (13.0.0, #402): the persisted
#: form's ``date-time`` pattern (the lifecycle envelope's ``timestamp`` rule, which
#: ``scripts/generate_mission_row_data_schemas.py`` gives every ``date-time`` member): a
#: date, ``T``, a time with at most nine fractional digits, and ``Z`` or a numeric offset.
_RFC3339_RE = re.compile(
    r"[0-9]{4}-[0-9]{2}-[0-9]{2}[Tt][0-9]{2}:[0-9]{2}:[0-9]{2}(\.[0-9]{1,9})?([Zz]|[+-][0-9]{2}:[0-9]{2})"
)


def _rfc3339(value: Any) -> Any:
    """Refuse a time the persisted form refuses: text that is no RFC 3339 date-time with an
    offset, a datetime without one, or any other kind (a number, say). Pydantic alone takes
    more (a date, epoch seconds, a naive time), which the data schema would refuse."""
    if isinstance(value, str):
        if _RFC3339_RE.fullmatch(value) is None:
            raise ValueError("must be an RFC 3339 date-time with an offset")
        return value
    if isinstance(value, datetime):
        if value.utcoffset() is None:
            raise ValueError("must carry an offset")
        return value
    raise ValueError("must be an RFC 3339 date-time")


#: A Mission-level decision row's ``state_entered_at`` and ``recorded_at`` (13.0.0, #402):
#: the model refuses what the data schema refuses.
_RowTime = Annotated[datetime, BeforeValidator(_rfc3339)]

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
    """Interview-origin Opened payload (ask-time): the ``decision.opened.v2`` shape.

    Since 13.0.0 (#402, #427) the row names its Mission (``mission_id``, a ULID) and carries
    ``definition``; a row without them was written for Events 12.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    origin_surface: Literal[OriginSurface.PLANNING_INTERVIEW] = Field(...)

    decision_point_id: str = Field(..., min_length=1)
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description=(
            "Canonical machine-facing mission identity (ULID): the Mission the row "
            "is addressed to (a ULID since 13.0.0, #402)"
        ),
    )
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_type: str = Field(..., min_length=1)
    phase: str = Field(..., min_length=1)

    definition: MissionDefinition = Field(
        ...,
        description="The definition the row was made under: a reference or a marker (13.0.0, #402)",
    )

    origin_flow: OriginFlow = Field(...)
    question: str = Field(..., min_length=1)
    options: Tuple[str, ...] = Field(..., min_length=0)
    input_key: str = Field(..., min_length=1)
    step_id: str = Field(..., min_length=1)

    actor_id: str = Field(..., min_length=1)
    actor_type: Literal["human", "llm", "service"] = Field(...)

    state_entered_at: _RowTime
    recorded_at: _RowTime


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
    """Interview-origin Resolved payload (the ``decision.resolved.v2`` shape since 13.0.0).

    #402 (#427) extends the same ``v2``: the row names its Mission (``mission_id``, a ULID) and
    carries ``definition``; a row without them was written for Events 12.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    origin_surface: Literal[OriginSurface.PLANNING_INTERVIEW] = Field(...)

    decision_point_id: str = Field(..., min_length=1)
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description=(
            "Canonical machine-facing mission identity (ULID): the Mission the row "
            "is addressed to (a ULID since 13.0.0, #402)"
        ),
    )
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_type: str = Field(..., min_length=1)

    definition: MissionDefinition = Field(
        ...,
        description="The definition the row was made under: a reference or a marker (13.0.0, #402)",
    )

    # One representation per fact (#402, #428; Operator ruling in Core S1b, 26 Dec 2026: "One
    # form: own rows"): a resolved row is resolved only; a deferral or cancellation is its own
    # row, DecisionPointDeferred or DecisionPointCanceled. The member stays, with one value.
    terminal_outcome: Literal[TerminalOutcome.RESOLVED] = Field(
        ...,
        description=(
            "Always resolved (13.0.0, #428): a deferral or a cancellation is its own row, "
            "DecisionPointDeferred or DecisionPointCanceled"
        ),
    )
    # A resolved decision has its answer: required and non-empty, in the model and so in the
    # data schema derived from it (one statement of the rule).
    final_answer: str = Field(..., min_length=1, description="The answer the decision resolved to")
    other_answer: bool = False
    rationale: Optional[str] = None
    summary: Optional[SummaryBlock] = None
    actual_participants: Tuple[ParticipantIdentity, ...] = Field(default_factory=tuple)

    resolved_by: str = Field(..., min_length=1)
    # Nothing widens a decision any more (13.0.0, #421); Core still writes
    # these two members, always as false and null.
    closed_locally_while_widened: bool = False
    closure_message: None = None

    state_entered_at: _RowTime
    recorded_at: _RowTime


# ── 5d': DecisionPointDeferred and DecisionPointCanceled (13.0.0, #402, #428) ─


class _DecisionPointClosedWithoutAnswerPayload(BaseModel):
    """The one payload of a deferral and a cancellation (13.0.0, #402, #428).

    Core S1b's shape (Operator ruling in its session, 26 Dec 2026: "One form: own rows"): a
    deferral or a cancellation is its own row, never a ``DecisionPointResolved`` with a
    ``terminal_outcome``. ``decision_point_id`` names the opened decision and is the only
    reference member. Like every Mission-level row it names its Mission (``mission_id``, a
    ULID) and carries ``definition``. Form only: Events checks no order or finality (Core
    enforces "deferred may be followed by resolved; canceled is final").
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    decision_point_id: str = Field(
        ..., min_length=1, description="The opened decision this row closes or defers"
    )
    origin_surface: OriginSurface = Field(...)
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description=(
            "Canonical machine-facing mission identity (ULID): the Mission the row "
            "is addressed to (13.0.0, #402)"
        ),
    )
    run_id: str = Field(..., min_length=1)
    mission_slug: str = Field(..., min_length=1)
    mission_type: str = Field(..., min_length=1)
    definition: MissionDefinition = Field(
        ...,
        description="The definition the row was made under: a reference or a marker (13.0.0, #402)",
    )
    rationale: str = Field(..., min_length=1)

    state_entered_at: _RowTime
    recorded_at: _RowTime


class DecisionPointDeferredPayload(_DecisionPointClosedWithoutAnswerPayload):
    """A decision was deferred (``decision.deferred.v2``, 13.0.0, #428)."""

    deferred_by: str = Field(..., min_length=1)


class DecisionPointCanceledPayload(_DecisionPointClosedWithoutAnswerPayload):
    """A decision was canceled (``decision.canceled.v2``, 13.0.0, #428)."""

    canceled_by: str = Field(..., min_length=1)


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
