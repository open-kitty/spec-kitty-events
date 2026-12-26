"""Unit tests for mission-next runtime event contracts."""

from __future__ import annotations

import pytest
from pydantic import ValidationError as PydanticValidationError

from spec_kitty_events.mission_next import (
    DECISION_INPUT_ANSWERED,
    DECISION_INPUT_REQUESTED,
    MISSION_NEXT_EVENT_TYPES,
    MISSION_RUN_COMPLETED,
    MISSION_RUN_STARTED,
    NEXT_STEP_AUTO_COMPLETED,
    NEXT_STEP_ISSUED,
    NEXT_STEP_PLANNED,
    DecisionInputAnsweredPayload,
    DecisionInputRequestedPayload,
    MissionNextAnomaly,
    MissionRunCompletedPayload,
    MissionRunStartedPayload,
    MissionRunStatus,
    NextStepAutoCompletedPayload,
    NextStepIssuedPayload,
    ReducedMissionRunState,
    RuntimeActorIdentity,
)

# The members every Mission-level row carries since 13.0.0 (#402), and a move's.
_ML: dict[str, object] = {
    "mission_id": "01J0000000000000000000MSN1",
    "definition": {"definition_ref": "evidence-review", "revision": "sha256:00ff"},
}
_MOVE: dict[str, object] = {"from_step": None, "event": "next"}
# The final move always leaves a step: its from_step is never null (ruling of 26 Dec 2026).
_END: dict[str, object] = {"from_step": "s1", "event": "next"}


# ── Constants ────────────────────────────────────────────────────────────────


class TestConstants:
    """Tests for event type constants."""

    def test_event_type_values(self) -> None:
        assert MISSION_RUN_STARTED == "MissionRunStarted"
        assert NEXT_STEP_PLANNED == "NextStepPlanned"
        assert NEXT_STEP_ISSUED == "NextStepIssued"
        assert NEXT_STEP_AUTO_COMPLETED == "NextStepAutoCompleted"
        assert DECISION_INPUT_REQUESTED == "DecisionInputRequested"
        assert DECISION_INPUT_ANSWERED == "DecisionInputAnswered"
        assert MISSION_RUN_COMPLETED == "MissionRunCompleted"

    def test_frozenset_contains_all_types(self) -> None:
        assert MISSION_RUN_STARTED in MISSION_NEXT_EVENT_TYPES
        assert NEXT_STEP_PLANNED in MISSION_NEXT_EVENT_TYPES
        assert NEXT_STEP_ISSUED in MISSION_NEXT_EVENT_TYPES
        assert NEXT_STEP_AUTO_COMPLETED in MISSION_NEXT_EVENT_TYPES
        assert DECISION_INPUT_REQUESTED in MISSION_NEXT_EVENT_TYPES
        assert DECISION_INPUT_ANSWERED in MISSION_NEXT_EVENT_TYPES
        assert MISSION_RUN_COMPLETED in MISSION_NEXT_EVENT_TYPES
        assert "MissionCompleted" not in MISSION_NEXT_EVENT_TYPES

    def test_frozenset_is_frozen(self) -> None:
        assert isinstance(MISSION_NEXT_EVENT_TYPES, frozenset)

    def test_frozenset_size(self) -> None:
        assert len(MISSION_NEXT_EVENT_TYPES) == 7


# ── MissionRunStatus Enum ────────────────────────────────────────────────────


class TestMissionRunStatus:
    """Tests for MissionRunStatus enum."""

    def test_enum_values(self) -> None:
        assert MissionRunStatus.RUNNING == "running"
        assert MissionRunStatus.COMPLETED == "completed"


# ── RuntimeActorIdentity ─────────────────────────────────────────────────────


def _make_actor(**overrides: object) -> RuntimeActorIdentity:
    defaults = {
        "actor_id": "agent-claude",
        "actor_type": "llm",
        "display_name": "Claude",
        "provider": "anthropic",
        "model": "claude-opus-4-6",
        "tool": None,
    }
    defaults.update(overrides)
    return RuntimeActorIdentity(**defaults)  # type: ignore[arg-type]


class TestRuntimeActorIdentity:
    """Tests for RuntimeActorIdentity value object."""

    def test_llm_actor(self) -> None:
        actor = _make_actor()
        assert actor.actor_id == "agent-claude"
        assert actor.actor_type == "llm"
        assert actor.display_name == "Claude"
        assert actor.provider == "anthropic"
        assert actor.model == "claude-opus-4-6"

    def test_human_actor(self) -> None:
        actor = _make_actor(actor_id="user-1", actor_type="human")
        assert actor.actor_type == "human"

    def test_service_actor(self) -> None:
        actor = _make_actor(actor_id="svc-ci", actor_type="service")
        assert actor.actor_type == "service"

    def test_invalid_actor_type(self) -> None:
        with pytest.raises(PydanticValidationError):
            _make_actor(actor_type="robot")

    def test_empty_actor_id_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            _make_actor(actor_id="")

    def test_frozen(self) -> None:
        actor = _make_actor()
        with pytest.raises(Exception):
            actor.actor_id = "new"  # type: ignore[misc]

    def test_default_display_name(self) -> None:
        actor = RuntimeActorIdentity(actor_id="x", actor_type="human")
        assert actor.display_name == ""

    def test_optional_fields_default_none(self) -> None:
        actor = RuntimeActorIdentity(actor_id="x", actor_type="human")
        assert actor.provider is None
        assert actor.model is None
        assert actor.tool is None


# ── Payload Models ───────────────────────────────────────────────────────────


class TestMissionRunStartedPayload:
    """Tests for MissionRunStartedPayload."""

    def test_valid(self) -> None:
        p = MissionRunStartedPayload(
            **_ML, run_id="run-1", mission_type="software-dev", actor=_make_actor()
        )
        assert p.run_id == "run-1"
        assert p.mission_type == "software-dev"

    def test_missing_run_id(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionRunStartedPayload(**_ML, mission_type="software-dev", actor=_make_actor())  # type: ignore[call-arg]

    def test_frozen(self) -> None:
        p = MissionRunStartedPayload(
            **_ML, run_id="run-1", mission_type="software-dev", actor=_make_actor()
        )
        with pytest.raises(Exception):
            p.run_id = "new"  # type: ignore[misc]

    def test_round_trip(self) -> None:
        p = MissionRunStartedPayload(
            **_ML, run_id="run-1", mission_type="software-dev", actor=_make_actor()
        )
        data = p.model_dump()
        p2 = MissionRunStartedPayload(**data)
        assert p == p2


class TestNextStepIssuedPayload:
    """Tests for NextStepIssuedPayload."""

    def test_valid(self) -> None:
        p = NextStepIssuedPayload(
            **_ML, **_MOVE, run_id="run-1", step_id="s1", agent_id="a1", actor=_make_actor()
        )
        assert p.step_id == "s1"
        assert p.agent_id == "a1"

    def test_missing_step_id(self) -> None:
        with pytest.raises(PydanticValidationError):
            NextStepIssuedPayload(
                **_ML, **_MOVE, run_id="run-1", agent_id="a1", actor=_make_actor()
            )  # type: ignore[call-arg]


class TestNextStepAutoCompletedPayload:
    """Tests for NextStepAutoCompletedPayload."""

    def test_valid(self) -> None:
        p = NextStepAutoCompletedPayload(
            **_ML,
            run_id="run-1",
            step_id="s1",
            agent_id="a1",
            result="success",
            actor=_make_actor(),
        )
        assert p.result == "success"

    def test_missing_result(self) -> None:
        with pytest.raises(PydanticValidationError):
            NextStepAutoCompletedPayload(
                **_ML, run_id="run-1", step_id="s1", agent_id="a1", actor=_make_actor()
            )  # type: ignore[call-arg]


class TestDecisionInputRequestedPayload:
    """Tests for DecisionInputRequestedPayload."""

    def test_valid(self) -> None:
        p = DecisionInputRequestedPayload(
            **_ML,
            run_id="run-1",
            decision_id="d1",
            step_id="s1",
            question="Which DB?",
            options=("pg", "mysql"),
            actor=_make_actor(),
        )
        assert p.question == "Which DB?"
        assert p.options == ("pg", "mysql")

    def test_missing_question(self) -> None:
        with pytest.raises(PydanticValidationError):
            DecisionInputRequestedPayload(
                **_ML, run_id="run-1", decision_id="d1", step_id="s1", actor=_make_actor()
            )  # type: ignore[call-arg]

    def test_optional_input_key(self) -> None:
        p = DecisionInputRequestedPayload(
            **_ML,
            run_id="run-1",
            decision_id="d1",
            step_id="s1",
            question="Q?",
            actor=_make_actor(),
        )
        assert p.input_key is None

    def test_with_input_key(self) -> None:
        p = DecisionInputRequestedPayload(
            **_ML,
            run_id="run-1",
            decision_id="input:pw",
            step_id="s1",
            question="Q?",
            input_key="pw",
            actor=_make_actor(),
        )
        assert p.input_key == "pw"


class TestDecisionInputAnsweredPayload:
    """Tests for DecisionInputAnsweredPayload."""

    def test_valid(self) -> None:
        p = DecisionInputAnsweredPayload(
            **_ML,
            run_id="run-1",
            decision_id="d1",
            answer="pg",
            actor=_make_actor(actor_type="human", actor_id="user-1"),
        )
        assert p.answer == "pg"

    def test_missing_answer(self) -> None:
        with pytest.raises(PydanticValidationError):
            DecisionInputAnsweredPayload(
                **_ML, run_id="run-1", decision_id="d1", actor=_make_actor()
            )  # type: ignore[call-arg]


class TestMissionRunCompletedPayload:
    """Tests for MissionRunCompletedPayload."""

    def test_valid(self) -> None:
        p = MissionRunCompletedPayload(
            **_ML, **_END, run_id="run-1", mission_type="software-dev", actor=_make_actor()
        )
        assert p.run_id == "run-1"
        assert p.mission_type == "software-dev"

    def test_missing_mission_type(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionRunCompletedPayload(**_ML, **_END, run_id="run-1", actor=_make_actor())  # type: ignore[call-arg]


# ── Mission-level members (13.0.0, #402) ─────────────────────────────────────

_ALL_PAYLOADS = (
    (MissionRunStartedPayload, {"run_id": "run-1", "mission_type": "software-dev"}),
    (NextStepIssuedPayload, {"run_id": "run-1", "step_id": "s1", "agent_id": "a1", **_MOVE}),
    (
        NextStepAutoCompletedPayload,
        {"run_id": "run-1", "step_id": "s1", "agent_id": "a1", "result": "success"},
    ),
    (
        DecisionInputRequestedPayload,
        {"run_id": "run-1", "decision_id": "d1", "step_id": "s1", "question": "Go?"},
    ),
    (DecisionInputAnsweredPayload, {"run_id": "run-1", "decision_id": "d1", "answer": "yes"}),
    (MissionRunCompletedPayload, {"run_id": "run-1", "mission_type": "software-dev", **_END}),
)


def _row(own: dict[str, object], **changes: object) -> dict[str, object]:
    row = {**_ML, **own, "actor": {"actor_id": "a1", "actor_type": "llm"}}
    row.update(changes)
    return {k: v for k, v in row.items() if v is not _ABSENT}


_ABSENT = object()


@pytest.mark.parametrize("model, own", _ALL_PAYLOADS, ids=lambda v: getattr(v, "__name__", ""))
class TestEveryMissionLevelRow:
    """Each row names its Mission and carries a definition (form only)."""

    def test_accepted_with_either_definition_form(self, model: type, own: dict) -> None:  # type: ignore[type-arg]
        assert model(**_row(own)).mission_id == _ML["mission_id"]
        marker = model(**_row(own, definition={"marker": "user-defined", "label": "My flow"}))
        assert marker.definition.label == "My flow"

    @pytest.mark.parametrize(
        "change",
        [
            {"definition": _ABSENT},
            {"definition": None},
            {"definition": {"marker": "governed"}},
            {"definition": {"marker": "ungoverned", "definition_ref": "x", "revision": "y"}},
            {"mission_id": _ABSENT},
            {"mission_id": None},
            {"mission_id": ""},
            {"mission_id": "mission-demo"},  # a ULID, as the upcaster lifts it
            {"mission_id": "01J0000000000000000000MSNI"},  # I is not Crockford base32
        ],
    )
    def test_refused(self, model: type, own: dict, change: dict) -> None:  # type: ignore[type-arg]
        model(**_row(own))  # the baseline is accepted: the refusal is the change's
        with pytest.raises(PydanticValidationError):
            model(**_row(own, **change))


@pytest.mark.parametrize("model", [NextStepIssuedPayload, MissionRunCompletedPayload])
class TestAMoveRecordsItsSourceAndEvent:
    """from_step is present; null only on a NextStepIssued (the Mission's first move: the
    package does not check which move is first, the write service's continuity does),
    never on the final move (ruling of 26 Dec 2026); event is never null."""

    def _own(self, model: type) -> dict[str, object]:
        return dict(next(own for m, own in _ALL_PAYLOADS if m is model))

    def test_only_a_step_issue_may_leave_no_step(self, model: type) -> None:
        own = self._own(model)
        if model is MissionRunCompletedPayload:
            # a Mission that ends was at a step: ending from no step is refused
            with pytest.raises(PydanticValidationError):
                model(**_row(own, from_step=None))

    def test_the_to_step_has_the_same_form(self, model: type) -> None:
        if model is NextStepIssuedPayload:
            with pytest.raises(PydanticValidationError):
                model(**_row(self._own(model), step_id="re port"))

    def test_first_move_and_back_edge_are_recorded_as_written(self, model: type) -> None:
        own = self._own(model)
        if model is NextStepIssuedPayload:
            assert model(**_row(own, from_step=None)).from_step is None
        back = model(**_row(own, from_step="report", event="revise"))
        assert (back.from_step, back.event) == ("report", "revise")

    @pytest.mark.parametrize(
        "change",
        [
            {"from_step": _ABSENT},
            {"from_step": ""},
            {"event": _ABSENT},
            {"event": None},
            {"event": ""},
            # step names and the event have the open-state-name form (no whitespace), so a
            # stray space cannot pass as another step (it would be a 409 at the service)
            {"from_step": "assess "},
            {"from_step": "as sess"},
            {"event": "next\u00a0"},
            {"event": "ne\txt"},
        ],
    )
    def test_refused(self, model: type, change: dict) -> None:  # type: ignore[type-arg]
        own = self._own(model)
        model(**_row(own))
        with pytest.raises(PydanticValidationError):
            model(**_row(own, **change))


@pytest.mark.parametrize("model", [NextStepAutoCompletedPayload, DecisionInputRequestedPayload])
def test_every_step_name_has_the_open_name_form(model: type) -> None:
    own = dict(next(own for m, own in _ALL_PAYLOADS if m is model))
    assert model(**_row(own)).step_id == "s1"
    for bad in ("s 1", "s1 ", "s\u00a01"):
        with pytest.raises(PydanticValidationError):
            model(**_row(own, step_id=bad))


# ── Anomaly Model ────────────────────────────────────────────────────────────


class TestMissionNextAnomaly:
    """Tests for MissionNextAnomaly model."""

    def test_valid(self) -> None:
        a = MissionNextAnomaly(
            event_id="evt1", event_type="MissionRunStarted", reason="Duplicate start"
        )
        assert a.reason == "Duplicate start"

    def test_frozen(self) -> None:
        a = MissionNextAnomaly(event_id="evt1", event_type="X", reason="Y")
        with pytest.raises(Exception):
            a.reason = "Z"  # type: ignore[misc]


# ── ReducedMissionRunState Defaults ──────────────────────────────────────────


class TestReducedMissionRunStateDefaults:
    """Tests for ReducedMissionRunState default values."""

    def test_empty_state(self) -> None:
        state = ReducedMissionRunState()
        assert state.run_id is None
        assert state.mission_type is None
        assert state.run_status is None
        assert state.current_step_id is None
        assert state.completed_steps == ()
        assert state.pending_decisions == {}
        assert state.answered_decisions == {}
        assert state.anomalies == ()
        assert state.event_count == 0
        assert state.last_processed_event_id is None

    def test_frozen(self) -> None:
        state = ReducedMissionRunState()
        with pytest.raises(Exception):
            state.run_id = "new"  # type: ignore[misc]
