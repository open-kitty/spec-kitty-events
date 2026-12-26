"""Mission-next runtime event contracts.

Defines event type constants, value objects, payload models,
reducer output models, and the mission-next reducer for
run-scoped mission execution state materialization.
"""

from __future__ import annotations

from enum import Enum
from typing import Any, Dict, FrozenSet, List, Optional, Sequence, Tuple

from pydantic import BaseModel, ConfigDict, Field, ValidationInfo, field_validator

from spec_kitty_events.definition_reference import (
    MISSION_ID_PATTERN,
    NO_SPACE_OR_CONTROL_PATTERN,
    MissionDefinition,
)
from spec_kitty_events.diary import open_state_name
from spec_kitty_events.models import Event
from spec_kitty_events.ordering import canonical_order_key

# ── Section 1: Constants ─────────────────────────────────────────────────────

MISSION_RUN_STARTED: str = "MissionRunStarted"
NEXT_STEP_PLANNED: str = (
    "NextStepPlanned"  # Reserved — payload contract deferred until runtime emits
)
NEXT_STEP_ISSUED: str = "NextStepIssued"
NEXT_STEP_AUTO_COMPLETED: str = "NextStepAutoCompleted"
DECISION_INPUT_REQUESTED: str = "DecisionInputRequested"
DECISION_INPUT_ANSWERED: str = "DecisionInputAnswered"
MISSION_RUN_COMPLETED: str = "MissionRunCompleted"

MISSION_NEXT_EVENT_TYPES: FrozenSet[str] = frozenset(
    {
        MISSION_RUN_STARTED,
        NEXT_STEP_PLANNED,
        NEXT_STEP_ISSUED,
        NEXT_STEP_AUTO_COMPLETED,
        DECISION_INPUT_REQUESTED,
        DECISION_INPUT_ANSWERED,
        MISSION_RUN_COMPLETED,
    }
)

# ── Section 2: Value Objects ─────────────────────────────────────────────────


class RuntimeActorIdentity(BaseModel):
    """Identity of a runtime actor (human, LLM, or service)."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    actor_id: str = Field(..., min_length=1, description="Unique actor identifier")
    actor_type: str = Field(
        ...,
        description="Actor category",
        pattern=r"^(human|llm|service)$",
    )
    display_name: str = Field(default="", description="Human-readable display name")
    provider: Optional[str] = Field(None, description="Provider (e.g., 'anthropic', 'openai')")
    model: Optional[str] = Field(None, description="Model identifier (e.g., 'claude-opus-4-6')")
    tool: Optional[str] = Field(None, description="Tool identifier")

    @property
    def actor_label(self) -> str:
        """Canonical string form of the actor for moments, logs, and display.

        Exactly the required opaque ``actor_id`` — never ``display_name``
        (or any other free-text field): moments are identifiers and
        transition facts, and a label derived from prose would both leak
        that text onto the team relay for the whole retention window and
        make an oversize name drop the entire moment at the bound.
        """
        return self.actor_id


# ── Section 3: Enum ──────────────────────────────────────────────────────────


class MissionRunStatus(str, Enum):
    """The run-lifecycle fact recorded last for a run.

    ``RUNNING`` when the latest recorded run-lifecycle event is a
    ``MissionRunStarted``, ``COMPLETED`` when it is a ``MissionRunCompleted``.
    It names what was recorded; it is not a verdict on what may follow
    (13.0.0, #397: no status is terminal here).
    """

    RUNNING = "running"
    COMPLETED = "completed"


# ── Section 4: Payload Models ────────────────────────────────────────────────

# Every payload below is a Mission-level row (13.0.0, #402): it names its Mission
# (``mission_id``, required and non-null: rows are addressed by it) and carries the
# ``definition`` it was made under (:data:`MissionDefinition`, a reference or a
# declared marker). ``mission_slug`` stays optional display. A row without
# ``definition`` was written for Events 12; 13.0.0 does not read it.
#
# A row that moves the Mission's position (``NextStepIssued``, ``MissionRunCompleted``)
# also records the move as written: ``from_step`` (the step left; the key is required)
# and ``event`` (the triggering event, never ``null``). Only a ``NextStepIssued`` may
# carry ``from_step: null``, and only as the Mission's first move; a ``MissionRunCompleted``
# always leaves a step, so its ``from_step`` is never ``null`` (Operator ruling of
# 26 Dec 2026). Which ``NextStepIssued`` is the first move the package does not check: it
# holds no position. The write service's continuity check does. Every step name (``step_id``,
# ``from_step``) and the event have the form of an open state name (``diary.open_state_name``: no whitespace, no control
# character), so a stray space cannot pass as a different step. Events checks form only
# and applies no graph.


def _step_name_schema(schema: Dict[str, Any]) -> None:
    """Give a row's step names and event the open-name pattern (13.0.0, #402)."""
    for member in ("step_id", "from_step", "event"):
        prop = schema["properties"].get(member)
        if prop is None:
            continue
        for branch in prop.get("anyOf", [prop]):
            if branch.get("type") == "string":
                branch["pattern"] = NO_SPACE_OR_CONTROL_PATTERN


def _step_name(value: Optional[str], info: ValidationInfo) -> Optional[str]:
    if value is None:
        return None
    return open_state_name(value, info.field_name or "step")


class MissionRunStartedPayload(BaseModel):
    """Payload for MissionRunStarted event."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    run_id: str = Field(..., min_length=1, description="Unique run identifier")
    mission_type: str = Field(
        ..., min_length=1, description="Mission workflow/template type being executed"
    )
    actor: RuntimeActorIdentity = Field(..., description="Actor who started the run")
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description="Canonical machine-facing mission identity (ULID) the run belongs to",
    )
    mission_slug: str | None = Field(
        None,
        min_length=1,
        description="Canonical mission slug (display; mission_id is the identity)",
    )
    definition: MissionDefinition = Field(
        ..., description="The definition the row was made under: a reference or a marker"
    )

    @property
    def actor_label(self) -> str:
        """Single-label projection of ``actor``."""
        return self.actor.actor_label


class NextStepIssuedPayload(BaseModel):
    """Payload for NextStepIssued event: a move from ``from_step`` to ``step_id``."""

    model_config = ConfigDict(frozen=True, extra="forbid", json_schema_extra=_step_name_schema)

    run_id: str = Field(..., min_length=1, description="Run identifier")
    step_id: str = Field(..., min_length=1, description="Step being issued: the step moved to")
    agent_id: str = Field(..., min_length=1, description="Agent handling the step")
    actor: RuntimeActorIdentity = Field(..., description="Actor who issued the step")
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description="Canonical machine-facing mission identity (ULID) the run belongs to",
    )
    mission_slug: str | None = Field(
        None,
        min_length=1,
        description="Canonical mission slug (display; mission_id is the identity)",
    )
    definition: MissionDefinition = Field(
        ..., description="The definition the row was made under: a reference or a marker"
    )
    from_step: str | None = Field(
        ...,
        min_length=1,
        description=(
            "The step left, as written; null on the Mission's first move (not checked "
            "here: the write service's continuity check holds the position)"
        ),
    )
    event: str = Field(
        ...,
        min_length=1,
        description="The event that triggered the move, as written (Core writes 'next' by default)",
    )

    @field_validator("step_id", "from_step", "event", mode="after")
    @classmethod
    def _step_names(cls, value: Optional[str], info: ValidationInfo) -> Optional[str]:
        return _step_name(value, info)

    @property
    def actor_label(self) -> str:
        """Single-label projection of ``actor``."""
        return self.actor.actor_label


class NextStepAutoCompletedPayload(BaseModel):
    """Payload for NextStepAutoCompleted event."""

    model_config = ConfigDict(frozen=True, extra="forbid", json_schema_extra=_step_name_schema)

    run_id: str = Field(..., min_length=1, description="Run identifier")
    step_id: str = Field(..., min_length=1, description="Step that completed")
    agent_id: str = Field(..., min_length=1, description="Agent that completed the step")
    result: str = Field(..., min_length=1, description="Step result (e.g., 'success', 'failed')")
    actor: RuntimeActorIdentity = Field(..., description="Actor context for the completion")
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description="Canonical machine-facing mission identity (ULID) the run belongs to",
    )
    mission_slug: str | None = Field(
        None,
        min_length=1,
        description="Canonical mission slug (display; mission_id is the identity)",
    )
    definition: MissionDefinition = Field(
        ..., description="The definition the row was made under: a reference or a marker"
    )

    @field_validator("step_id", mode="after")
    @classmethod
    def _step_names(cls, value: Optional[str], info: ValidationInfo) -> Optional[str]:
        return _step_name(value, info)

    @property
    def actor_label(self) -> str:
        """Single-label projection of ``actor``."""
        return self.actor.actor_label


class DecisionInputRequestedPayload(BaseModel):
    """Payload for DecisionInputRequested event."""

    model_config = ConfigDict(frozen=True, extra="forbid", json_schema_extra=_step_name_schema)

    run_id: str = Field(..., min_length=1, description="Run identifier")
    decision_id: str = Field(..., min_length=1, description="Unique decision identifier")
    step_id: str = Field(..., min_length=1, description="Step requiring the decision")
    question: str = Field(..., min_length=1, description="Question posed to the decision maker")
    options: Tuple[str, ...] = Field(default_factory=tuple, description="Suggested answer options")
    input_key: Optional[str] = Field(None, description="Input key for input-keyed decisions")
    actor: RuntimeActorIdentity = Field(..., description="Actor who requested the decision")
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description="Canonical machine-facing mission identity (ULID) the run belongs to",
    )
    mission_slug: str | None = Field(
        None,
        min_length=1,
        description="Canonical mission slug (display; mission_id is the identity)",
    )
    definition: MissionDefinition = Field(
        ..., description="The definition the row was made under: a reference or a marker"
    )

    @field_validator("step_id", mode="after")
    @classmethod
    def _step_names(cls, value: Optional[str], info: ValidationInfo) -> Optional[str]:
        return _step_name(value, info)

    @property
    def actor_label(self) -> str:
        """Single-label projection of ``actor``."""
        return self.actor.actor_label


class DecisionInputAnsweredPayload(BaseModel):
    """Payload for DecisionInputAnswered event."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    run_id: str = Field(..., min_length=1, description="Run identifier")
    decision_id: str = Field(..., min_length=1, description="Decision being answered")
    answer: str = Field(..., min_length=1, description="The answer provided")
    actor: RuntimeActorIdentity = Field(..., description="Actor who answered the decision")
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description="Canonical machine-facing mission identity (ULID) the run belongs to",
    )
    mission_slug: str | None = Field(
        None,
        min_length=1,
        description="Canonical mission slug (display; mission_id is the identity)",
    )
    definition: MissionDefinition = Field(
        ..., description="The definition the row was made under: a reference or a marker"
    )

    @property
    def actor_label(self) -> str:
        """Single-label projection of ``actor``."""
        return self.actor.actor_label


class MissionRunCompletedPayload(BaseModel):
    """Payload for MissionRunCompleted event: the final move, from ``from_step``, to no step."""

    model_config = ConfigDict(frozen=True, extra="forbid", json_schema_extra=_step_name_schema)

    run_id: str = Field(..., min_length=1, description="Run identifier")
    mission_type: str = Field(
        ..., min_length=1, description="Mission workflow/template type that completed"
    )
    actor: RuntimeActorIdentity = Field(..., description="Actor context for the completion")
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description="Canonical machine-facing mission identity (ULID) the run belongs to",
    )
    mission_slug: str | None = Field(
        None,
        min_length=1,
        description="Canonical mission slug (display; mission_id is the identity)",
    )
    definition: MissionDefinition = Field(
        ..., description="The definition the row was made under: a reference or a marker"
    )
    from_step: str = Field(
        ...,
        min_length=1,
        description=(
            "The step left, as written; never null: the final move always leaves a step "
            "(a Mission that ends was at a step)"
        ),
    )
    event: str = Field(
        ...,
        min_length=1,
        description="The event that triggered the move, as written (Core writes 'next' by default)",
    )

    @field_validator("from_step", "event", mode="after")
    @classmethod
    def _step_names(cls, value: Optional[str], info: ValidationInfo) -> Optional[str]:
        return _step_name(value, info)

    @property
    def actor_label(self) -> str:
        """Single-label projection of ``actor``."""
        return self.actor.actor_label


# ── Section 5: Reducer Output Models ─────────────────────────────────────────


class MissionNextAnomaly(BaseModel):
    """Non-fatal issue encountered during mission-next event reduction."""

    model_config = ConfigDict(frozen=True)

    event_id: str = Field(..., description="ID of the event that caused the anomaly")
    event_type: str = Field(..., description="Type of the problematic event")
    reason: str = Field(..., description="Human-readable explanation")


class ReducedMissionRunState(BaseModel):
    """Factual view of one run's record, from reduce_mission_next_events()."""

    model_config = ConfigDict(frozen=True)

    run_id: Optional[str] = Field(
        default=None,
        description=(
            "Run ID of the first recorded MissionRunStarted; without one, of the first "
            "event with a valid payload"
        ),
    )
    mission_type: Optional[str] = Field(
        default=None, description="Mission workflow/template type from MissionRunStarted"
    )
    run_status: Optional[MissionRunStatus] = Field(
        default=None, description="Latest recorded run-lifecycle fact"
    )
    current_step_id: Optional[str] = Field(
        default=None, description="Currently issued step (None if idle or completed)"
    )
    completed_steps: Tuple[str, ...] = Field(
        default_factory=tuple, description="Ordered list of completed step IDs"
    )
    pending_decisions: Dict[str, DecisionInputRequestedPayload] = Field(
        default_factory=dict,
        description="decision_id → pending request payload",
    )
    answered_decisions: Dict[str, DecisionInputAnsweredPayload] = Field(
        default_factory=dict,
        description="decision_id → answered payload",
    )
    anomalies: Tuple[MissionNextAnomaly, ...] = Field(
        default_factory=tuple, description="Non-fatal issues encountered"
    )
    event_count: int = Field(default=0, description="Total events processed")
    last_processed_event_id: Optional[str] = Field(
        default=None, description="Last event_id in processed sequence"
    )


# ── Section 6: Reducer ───────────────────────────────────────────────────────


_PAYLOAD_MODELS: Dict[str, type[BaseModel]] = {
    MISSION_RUN_STARTED: MissionRunStartedPayload,
    NEXT_STEP_ISSUED: NextStepIssuedPayload,
    NEXT_STEP_AUTO_COMPLETED: NextStepAutoCompletedPayload,
    DECISION_INPUT_REQUESTED: DecisionInputRequestedPayload,
    DECISION_INPUT_ANSWERED: DecisionInputAnsweredPayload,
    MISSION_RUN_COMPLETED: MissionRunCompletedPayload,
}


def _valid_payload(event: Event) -> Optional[Any]:
    """The event's payload model, or ``None`` when it does not validate."""
    try:
        return _PAYLOAD_MODELS[event.event_type](**event.payload)
    except Exception:
        return None


def _identify_run(events: Sequence[Event]) -> Optional[str]:
    """The run the view is about: the first recorded start, else the first valid event."""
    fallback: Optional[str] = None
    for event in events:
        if event.event_type == NEXT_STEP_PLANNED:
            continue
        payload = _valid_payload(event)
        if payload is None:
            continue
        if isinstance(payload, MissionRunStartedPayload):
            return payload.run_id
        if fallback is None:
            fallback = payload.run_id
    return fallback


def reduce_mission_next_events(
    events: Sequence[Event],
) -> ReducedMissionRunState:
    """Fold mission-next events into a factual view of one run's record.

    Pipeline:
    1. Filter to canonical mission-next event types
    2. Sort by the canonical ordering key (unclocked first by timestamp, then
       clocked by lamport_clock; see ordering.py)
    3. Deduplicate by event_id
    4. Apply each event in that order
    5. Assemble frozen ReducedMissionRunState

    The view records what was recorded, in order (13.0.0, #397):

    * ``run_id`` is the run of the first recorded ``MissionRunStarted`` with a
      valid payload; when no start is recorded, the run of the first event with
      a valid payload. An event naming another run belongs to another record:
      it is reported as a ``run_id mismatch`` and not applied (correlation).
      A stray event of another run that sorts first therefore cannot take the
      view over from the run that was started.
    * ``run_status`` follows the latest recorded ``MissionRunStarted`` /
      ``MissionRunCompleted``; ``mission_type`` the latest ``MissionRunStarted``.
    * ``current_step_id`` is the latest issued step, cleared once that step's
      auto-completion is recorded; ``completed_steps`` lists completed step
      ids in first-recorded order.
    * A decision request is pending until an answer with its ``decision_id``
      is recorded. A second request for a decision_id already pending is a
      duplicate key and is reported.
    * A payload that does not validate is reported and not applied (form).

    No event is refused for arriving after a completion or before a start:
    Events does not decide what a run may do next.

    Pure function. No I/O. Deterministic for any permutation of the input.
    """
    from spec_kitty_events.status import dedup_events

    if not events:
        return ReducedMissionRunState()

    # 1. Filter
    next_events = [e for e in events if e.event_type in MISSION_NEXT_EVENT_TYPES]

    if not next_events:
        return ReducedMissionRunState()

    # 2. Sort
    sorted_events = sorted(next_events, key=canonical_order_key)

    # 3. Dedup
    unique_events = dedup_events(sorted_events)

    # 4. Apply (mutable intermediates)
    run_id: Optional[str] = _identify_run(unique_events)
    mission_type: Optional[str] = None
    run_status: Optional[MissionRunStatus] = None
    current_step_id: Optional[str] = None
    completed_steps: List[str] = []
    pending_decisions: Dict[str, DecisionInputRequestedPayload] = {}
    answered_decisions: Dict[str, DecisionInputAnsweredPayload] = {}
    anomalies: List[MissionNextAnomaly] = []

    for event in unique_events:
        etype = event.event_type

        # Skip reserved event type (no payload, no anomaly)
        if etype == NEXT_STEP_PLANNED:
            continue

        try:
            payload: Any = _PAYLOAD_MODELS[etype](**event.payload)
        except Exception:
            anomalies.append(
                MissionNextAnomaly(
                    event_id=event.event_id,
                    event_type=etype,
                    reason=f"Invalid {etype} payload",
                )
            )
            continue

        if payload.run_id != run_id:
            anomalies.append(
                MissionNextAnomaly(
                    event_id=event.event_id,
                    event_type=etype,
                    reason=f"run_id mismatch: expected '{run_id}', got '{payload.run_id}'",
                )
            )
            continue

        if isinstance(payload, MissionRunStartedPayload):
            mission_type = payload.mission_type
            run_status = MissionRunStatus.RUNNING

        elif isinstance(payload, NextStepIssuedPayload):
            current_step_id = payload.step_id

        elif isinstance(payload, NextStepAutoCompletedPayload):
            if payload.step_id not in completed_steps:
                completed_steps.append(payload.step_id)
            if current_step_id == payload.step_id:
                current_step_id = None

        elif isinstance(payload, DecisionInputRequestedPayload):
            if payload.decision_id in pending_decisions:
                anomalies.append(
                    MissionNextAnomaly(
                        event_id=event.event_id,
                        event_type=etype,
                        reason=f"Duplicate decision request '{payload.decision_id}'",
                    )
                )
            else:
                pending_decisions[payload.decision_id] = payload

        elif isinstance(payload, DecisionInputAnsweredPayload):
            answered_decisions[payload.decision_id] = payload
            pending_decisions.pop(payload.decision_id, None)

        elif isinstance(payload, MissionRunCompletedPayload):
            run_status = MissionRunStatus.COMPLETED

    # 5. Assemble frozen state
    last_event = unique_events[-1]

    return ReducedMissionRunState(
        run_id=run_id,
        mission_type=mission_type,
        run_status=run_status,
        current_step_id=current_step_id,
        completed_steps=tuple(completed_steps),
        pending_decisions=pending_decisions,
        answered_decisions=answered_decisions,
        anomalies=tuple(anomalies),
        event_count=len(unique_events),
        last_processed_event_id=last_event.event_id,
    )
