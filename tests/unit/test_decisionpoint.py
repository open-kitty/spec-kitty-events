"""Unit tests for DecisionPoint payload models, constants, and enums (FR-001, FR-002).

Covers: constant values, enum members, payload validation, mandatory audit fields,
authority role constraints, frozen model immutability, V1 discriminated-union
payloads (Opened/Discussing/Resolved) and Overridden extension.
"""

from __future__ import annotations

from datetime import datetime, timezone
from typing import Callable, Union

import pytest
from pydantic import ValidationError

from spec_kitty_events.decision_moment import (
    DiscussingSnapshotKind,
    OriginFlow,
    OriginSurface,
    TerminalOutcome,
)
from spec_kitty_events.decisionpoint import (
    DECISION_POINT_DISCUSSING,
    DECISION_POINT_EVENT_TYPES,
    DECISION_POINT_OPENED,
    DECISION_POINT_OVERRIDDEN,
    DECISION_POINT_RESOLVED,
    DECISIONPOINT_SCHEMA_VERSION,
    DecisionAuthorityRole,
    DecisionPointDiscussingAdrPayload,
    DecisionPointDiscussingInterviewPayload,
    DecisionPointDiscussingPayload,
    DecisionPointOpenedAdrPayload,
    DecisionPointOpenedInterviewPayload,
    DecisionPointOpenedPayload,
    DecisionPointOverriddenPayload,
    DecisionPointResolvedAdrPayload,
    DecisionPointResolvedInterviewPayload,
    DecisionPointDeferredPayload,
    DecisionPointCanceledPayload,
    DecisionPointResolvedPayload,
)


# ── Constants tests (FR-001) ────────────────────────────────────────────────


class TestConstants:
    def test_event_type_values(self) -> None:
        assert DECISION_POINT_OPENED == "DecisionPointOpened"
        assert DECISION_POINT_DISCUSSING == "DecisionPointDiscussing"
        assert DECISION_POINT_RESOLVED == "DecisionPointResolved"
        assert DECISION_POINT_OVERRIDDEN == "DecisionPointOverridden"

    def test_event_types_frozenset(self) -> None:
        assert isinstance(DECISION_POINT_EVENT_TYPES, frozenset)
        assert DECISION_POINT_EVENT_TYPES == frozenset(
            {
                "DecisionPointOpened",
                "DecisionPointDiscussing",
                "DecisionPointResolved",
                "DecisionPointOverridden",
                "DecisionPointDeferred",
                "DecisionPointCanceled",
            }
        )
        assert len(DECISION_POINT_EVENT_TYPES) == 6

    def test_schema_version(self) -> None:
        assert DECISIONPOINT_SCHEMA_VERSION == "3.0.0"


# ── Enum tests (FR-001) ─────────────────────────────────────────────────────


class TestEnums:
    def test_decision_authority_role_members(self) -> None:
        assert DecisionAuthorityRole.MISSION_OWNER.value == "mission_owner"
        assert DecisionAuthorityRole.ADVISORY.value == "advisory"
        assert DecisionAuthorityRole.INFORMED.value == "informed"
        assert len(DecisionAuthorityRole) == 3

    def test_role_is_str_enum(self) -> None:
        assert isinstance(DecisionAuthorityRole.MISSION_OWNER, str)
        assert DecisionAuthorityRole.MISSION_OWNER == "mission_owner"


# ── Payload test helpers ─────────────────────────────────────────────────────

_NOW = datetime.now(timezone.utc)


def _valid_adr_payload_dict() -> dict:
    """Return a valid ADR-style payload dict (origin_surface=adr)."""
    return {
        "origin_surface": "adr",
        "decision_point_id": "dp-001",
        "mission_id": "m-001",
        "run_id": "run-001",
        "mission_slug": "mission-x",
        "mission_type": "software-dev",
        "phase": "P1",
        "actor_id": "human-1",
        "actor_type": "human",
        "authority_role": "mission_owner",
        "mission_owner_authority_flag": True,
        "mission_owner_authority_path": "/missions/m-001/owner",
        "rationale": "This is the best option",
        "alternatives_considered": ("Option A", "Option B"),
        "evidence_refs": ("ref-001",),
        "state_entered_at": _NOW.isoformat(),
        "recorded_at": _NOW.isoformat(),
    }


def _valid_payload_dict() -> dict:
    """Backward-compat alias: return valid ADR-style payload dict without origin_surface.

    Used by tests that don't need to specify origin_surface (factories default to ADR).
    """
    d = _valid_adr_payload_dict()
    d.pop("origin_surface")
    return d


_MISSION_ID = "01J0000000000000000000MSN1"
_DEFINITION = {"marker": "ungoverned"}


def _valid_interview_opened_dict() -> dict:
    """Return a valid interview-origin Opened payload dict."""
    return {
        "origin_surface": "planning_interview",
        "decision_point_id": "dp-001",
        "mission_id": _MISSION_ID,
        "definition": _DEFINITION,
        "run_id": "run-001",
        "mission_slug": "mission-x",
        "mission_type": "software-dev",
        "phase": "P1",
        "origin_flow": "charter",
        "question": "Which approach should we use?",
        "options": ("Option A", "Option B"),
        "input_key": "approach_choice",
        "step_id": "step-001",
        "actor_id": "human-1",
        "actor_type": "human",
        "state_entered_at": _NOW.isoformat(),
        "recorded_at": _NOW.isoformat(),
    }


# ── Payload validation tests (FR-002) ───────────────────────────────────────


class TestPayloadValidation:
    """Test that all payload models validate mandatory fields."""

    @pytest.mark.parametrize(
        "payload_cls",
        [
            DecisionPointOpenedPayload,
            DecisionPointDiscussingPayload,
            DecisionPointResolvedPayload,
            DecisionPointOverriddenPayload,
        ],
    )
    def test_valid_payload_succeeds(self, payload_cls: type) -> None:
        payload = payload_cls.model_validate(_valid_payload_dict())
        assert payload.decision_point_id == "dp-001"
        assert payload.mission_id == "m-001"
        assert payload.run_id == "run-001"
        assert payload.mission_slug == "mission-x"
        assert payload.mission_type == "software-dev"
        assert payload.actor_id == "human-1"
        assert payload.actor_type == "human"
        assert payload.authority_role == DecisionAuthorityRole.MISSION_OWNER
        assert payload.mission_owner_authority_flag is True
        assert payload.rationale == "This is the best option"
        assert len(payload.alternatives_considered) == 2
        assert len(payload.evidence_refs) == 1

    @pytest.mark.parametrize(
        "missing_field",
        [
            "decision_point_id",
            "mission_id",
            "run_id",
            "mission_slug",
            "mission_type",
            "phase",
            "actor_id",
            "actor_type",
            "authority_role",
            "mission_owner_authority_flag",
            "mission_owner_authority_path",
            "rationale",
            "alternatives_considered",
            "evidence_refs",
            "state_entered_at",
            "recorded_at",
        ],
    )
    def test_missing_mandatory_field_raises(self, missing_field: str) -> None:
        data = _valid_adr_payload_dict()
        del data[missing_field]
        with pytest.raises(ValidationError):
            DecisionPointOpenedPayload.model_validate(data)

    def test_empty_alternatives_raises(self) -> None:
        data = _valid_adr_payload_dict()
        data["alternatives_considered"] = ()
        with pytest.raises(ValidationError):
            DecisionPointOpenedPayload.model_validate(data)

    def test_empty_evidence_refs_raises(self) -> None:
        data = _valid_adr_payload_dict()
        data["evidence_refs"] = ()
        with pytest.raises(ValidationError):
            DecisionPointOpenedPayload.model_validate(data)

    def test_empty_string_fields_raise(self) -> None:
        for field in [
            "decision_point_id",
            "mission_id",
            "run_id",
            "mission_slug",
            "mission_type",
            "phase",
            "actor_id",
            "rationale",
        ]:
            data = _valid_adr_payload_dict()
            data[field] = ""
            with pytest.raises(ValidationError):
                DecisionPointOpenedPayload.model_validate(data)

    def test_legacy_feature_slug_field_is_rejected(self) -> None:
        data = _valid_adr_payload_dict()
        data["feature_slug"] = "legacy-feature"
        with pytest.raises(ValidationError):
            DecisionPointOpenedPayload.model_validate(data)

    def test_invalid_actor_type_raises(self) -> None:
        data = _valid_adr_payload_dict()
        data["actor_type"] = "robot"
        with pytest.raises(ValidationError):
            DecisionPointOpenedPayload.model_validate(data)

    def test_invalid_authority_role_raises(self) -> None:
        data = _valid_adr_payload_dict()
        data["authority_role"] = "admin"
        with pytest.raises(ValidationError):
            DecisionPointOpenedPayload.model_validate(data)


# ── Frozen immutability tests ────────────────────────────────────────────────


class TestFrozenModels:
    def test_payload_is_frozen(self) -> None:
        payload = DecisionPointOpenedPayload.model_validate(_valid_payload_dict())
        with pytest.raises(ValidationError):
            payload.rationale = "changed"  # type: ignore[misc]

    def test_all_payload_types_frozen(self) -> None:
        for cls in [
            DecisionPointOpenedPayload,
            DecisionPointDiscussingPayload,
            DecisionPointResolvedPayload,
            DecisionPointOverriddenPayload,
        ]:
            payload = cls.model_validate(_valid_payload_dict())
            assert payload.model_config.get("frozen") is True


# ── V1: Opened discriminated union ───────────────────────────────────────────


class TestOpenedDiscriminatedUnion:
    def test_adr_shape_validates_to_adr_variant(self) -> None:
        payload = DecisionPointOpenedPayload.model_validate(_valid_adr_payload_dict())
        assert isinstance(payload, DecisionPointOpenedAdrPayload)
        assert payload.origin_surface == OriginSurface.ADR
        assert payload.rationale == "This is the best option"

    def test_interview_shape_validates_to_interview_variant(self) -> None:
        payload = DecisionPointOpenedPayload.model_validate(_valid_interview_opened_dict())
        assert isinstance(payload, DecisionPointOpenedInterviewPayload)
        assert payload.origin_surface == OriginSurface.PLANNING_INTERVIEW
        assert payload.question == "Which approach should we use?"
        assert payload.origin_flow == OriginFlow.CHARTER
        assert payload.input_key == "approach_choice"
        assert payload.step_id == "step-001"
        assert payload.options == ("Option A", "Option B")

    def test_adr_direct_construction_succeeds(self) -> None:
        """DecisionPointOpenedAdrPayload can be constructed directly."""
        payload = DecisionPointOpenedAdrPayload.model_validate(_valid_adr_payload_dict())
        assert payload.origin_surface == OriginSurface.ADR

    def test_interview_direct_construction_succeeds(self) -> None:
        """DecisionPointOpenedInterviewPayload can be constructed directly."""
        payload = DecisionPointOpenedInterviewPayload.model_validate(_valid_interview_opened_dict())
        assert payload.origin_surface == OriginSurface.PLANNING_INTERVIEW

    def test_adr_variant_rejects_interview_origin_surface(self) -> None:
        """ADR variant rejects planning_interview origin_surface."""
        data = _valid_adr_payload_dict()
        data["origin_surface"] = "planning_interview"
        with pytest.raises(ValidationError):
            DecisionPointOpenedAdrPayload.model_validate(data)

    def test_interview_variant_missing_question_fails(self) -> None:
        data = _valid_interview_opened_dict()
        del data["question"]
        with pytest.raises(ValidationError):
            DecisionPointOpenedInterviewPayload.model_validate(data)

    def test_interview_variant_missing_origin_flow_fails(self) -> None:
        data = _valid_interview_opened_dict()
        del data["origin_flow"]
        with pytest.raises(ValidationError):
            DecisionPointOpenedInterviewPayload.model_validate(data)

    def test_interview_variant_empty_options_ok(self) -> None:
        """options may be empty tuple for free-form interview questions."""
        data = _valid_interview_opened_dict()
        data["options"] = []
        payload = DecisionPointOpenedInterviewPayload.model_validate(data)
        assert payload.options == ()

    def test_adr_variant_has_no_interview_fields(self) -> None:
        payload = DecisionPointOpenedAdrPayload.model_validate(_valid_adr_payload_dict())
        assert not hasattr(payload, "question")
        assert not hasattr(payload, "options")
        assert not hasattr(payload, "origin_flow")

    def test_interview_variant_has_no_adr_fields(self) -> None:
        payload = DecisionPointOpenedInterviewPayload.model_validate(_valid_interview_opened_dict())
        assert not hasattr(payload, "rationale")
        assert not hasattr(payload, "alternatives_considered")
        assert not hasattr(payload, "authority_role")


# ── V1: Discussing discriminated union ───────────────────────────────────────


class TestDiscussingDiscriminatedUnion:
    def test_adr_shape_validates_to_adr_variant(self) -> None:
        payload = DecisionPointDiscussingPayload.model_validate(_valid_adr_payload_dict())
        assert isinstance(payload, DecisionPointDiscussingAdrPayload)
        assert payload.origin_surface == OriginSurface.ADR
        assert payload.rationale == "This is the best option"

    def test_interview_shape_validates_to_interview_variant(self) -> None:
        data = {
            "origin_surface": "planning_interview",
            "decision_point_id": "dp-001",
            "mission_id": "m-001",
            "run_id": "run-001",
            "mission_slug": "mission-x",
            "mission_type": "software-dev",
            "snapshot_kind": "participant_contribution",
            "actor_id": "human-1",
            "actor_type": "human",
            "state_entered_at": _NOW.isoformat(),
            "recorded_at": _NOW.isoformat(),
        }
        payload = DecisionPointDiscussingPayload.model_validate(data)
        assert isinstance(payload, DecisionPointDiscussingInterviewPayload)
        assert payload.origin_surface == OriginSurface.PLANNING_INTERVIEW
        assert payload.snapshot_kind == DiscussingSnapshotKind.PARTICIPANT_CONTRIBUTION
        assert payload.contributions == ()

    def test_interview_missing_snapshot_kind_fails(self) -> None:
        data = {
            "origin_surface": "planning_interview",
            "decision_point_id": "dp-001",
            "mission_id": "m-001",
            "run_id": "run-001",
            "mission_slug": "mission-x",
            "mission_type": "software-dev",
            "actor_id": "human-1",
            "actor_type": "human",
            "state_entered_at": _NOW.isoformat(),
            "recorded_at": _NOW.isoformat(),
        }
        with pytest.raises(ValidationError):
            DecisionPointDiscussingInterviewPayload.model_validate(data)

    def test_interview_has_no_adr_fields(self) -> None:
        data = {
            "origin_surface": "planning_interview",
            "decision_point_id": "dp-001",
            "mission_id": "m-001",
            "run_id": "run-001",
            "mission_slug": "mission-x",
            "mission_type": "software-dev",
            "snapshot_kind": "digest",
            "actor_id": "human-1",
            "actor_type": "human",
            "state_entered_at": _NOW.isoformat(),
            "recorded_at": _NOW.isoformat(),
        }
        payload = DecisionPointDiscussingInterviewPayload.model_validate(data)
        assert not hasattr(payload, "rationale")
        assert not hasattr(payload, "authority_role")


# ── V1: Resolved discriminated union ─────────────────────────────────────────


def _valid_resolved_interview_base() -> dict:
    """Base dict for interview-origin Resolved payloads."""
    return {
        "origin_surface": "planning_interview",
        "decision_point_id": "dp-001",
        "mission_id": _MISSION_ID,
        "definition": _DEFINITION,
        "run_id": "run-001",
        "mission_slug": "mission-x",
        "mission_type": "software-dev",
        "resolved_by": "participant-001",
        "state_entered_at": _NOW.isoformat(),
        "recorded_at": _NOW.isoformat(),
    }


class TestResolvedDiscriminatedUnion:
    def test_adr_shape_validates_to_adr_variant(self) -> None:
        payload = DecisionPointResolvedPayload.model_validate(_valid_adr_payload_dict())
        assert isinstance(payload, DecisionPointResolvedAdrPayload)
        assert payload.origin_surface == OriginSurface.ADR

    def test_interview_resolved_outcome_succeeds(self) -> None:
        data = {
            **_valid_resolved_interview_base(),
            "terminal_outcome": "resolved",
            "final_answer": "Option A",
        }
        payload = DecisionPointResolvedPayload.model_validate(data)
        assert isinstance(payload, DecisionPointResolvedInterviewPayload)
        assert payload.terminal_outcome == TerminalOutcome.RESOLVED
        assert payload.final_answer == "Option A"
        assert payload.other_answer is False

    def test_interview_resolved_other_answer_succeeds(self) -> None:
        data = {
            **_valid_resolved_interview_base(),
            "terminal_outcome": "resolved",
            "final_answer": "Custom free-form answer",
            "other_answer": True,
        }
        payload = DecisionPointResolvedInterviewPayload.model_validate(data)
        assert payload.other_answer is True
        assert payload.final_answer == "Custom free-form answer"

    @pytest.mark.parametrize("outcome", ["deferred", "canceled"])
    def test_a_deferral_or_cancellation_is_no_resolved_row(self, outcome: str) -> None:
        # 13.0.0 (#428): decision.resolved.v2 means resolved only; a deferral or a
        # cancellation is its own row (DecisionPointDeferred, DecisionPointCanceled)
        data = {
            **_valid_resolved_interview_base(),
            "terminal_outcome": outcome,
            "rationale": "Need more info before deciding",
        }
        with pytest.raises(ValidationError, match="terminal_outcome"):
            DecisionPointResolvedInterviewPayload.model_validate(data)

    # Cross-field validator (exhaustive)

    def test_resolved_without_final_answer_fails(self) -> None:
        """terminal=resolved requires final_answer."""
        data = {**_valid_resolved_interview_base(), "terminal_outcome": "resolved"}
        with pytest.raises(ValidationError, match="final_answer\n  Field required"):
            DecisionPointResolvedInterviewPayload.model_validate(data)

    def test_resolved_with_empty_final_answer_fails(self) -> None:
        """terminal=resolved with empty string final_answer fails."""
        data = {
            **_valid_resolved_interview_base(),
            "terminal_outcome": "resolved",
            "final_answer": "",
        }
        with pytest.raises(ValidationError, match="final_answer\n  String should have at least 1"):
            DecisionPointResolvedInterviewPayload.model_validate(data)


# ── V1: Overridden with optional origin_surface ───────────────────────────────


class TestOverriddenPayload:
    def test_valid_without_origin_surface(self) -> None:
        """3.x payloads without origin_surface still validate."""
        payload = DecisionPointOverriddenPayload.model_validate(_valid_adr_payload_dict())
        # origin_surface comes from the ADR dict; test without it too
        data = dict(_valid_adr_payload_dict())
        data.pop("origin_surface")
        payload = DecisionPointOverriddenPayload.model_validate(data)
        assert payload.origin_surface is None

    def test_valid_with_adr_origin_surface(self) -> None:
        payload = DecisionPointOverriddenPayload.model_validate(_valid_adr_payload_dict())
        assert payload.origin_surface == OriginSurface.ADR

    def test_valid_with_planning_interview_origin_surface(self) -> None:
        data = dict(_valid_adr_payload_dict())
        data["origin_surface"] = "planning_interview"
        payload = DecisionPointOverriddenPayload.model_validate(data)
        assert payload.origin_surface == OriginSurface.PLANNING_INTERVIEW

    def test_invalid_origin_surface_rejected(self) -> None:
        data = dict(_valid_adr_payload_dict())
        data["origin_surface"] = "invalid_value"
        with pytest.raises(ValidationError):
            DecisionPointOverriddenPayload.model_validate(data)


# ── #402 (#427): the interview Opened and Resolved rows name their Mission and carry definition ──

_InterviewRow = Union[DecisionPointOpenedInterviewPayload, DecisionPointResolvedInterviewPayload]


def _resolved_interview_resolved() -> dict:
    return {**_valid_resolved_interview_base(), "terminal_outcome": "resolved", "final_answer": "A"}


def _validate_interview(data: dict) -> _InterviewRow:
    if "question" in data:
        return DecisionPointOpenedInterviewPayload.model_validate(data)
    return DecisionPointResolvedInterviewPayload.model_validate(data)


@pytest.mark.parametrize("base", [_valid_interview_opened_dict, _resolved_interview_resolved])
class TestInterviewRowsAreMissionLevel:
    def test_definition_is_required(self, base: Callable[[], dict]) -> None:
        data = base()
        del data["definition"]
        with pytest.raises(ValidationError, match="definition"):
            _validate_interview(data)

    def test_mission_id_is_a_ulid(self, base: Callable[[], dict]) -> None:
        for bad in ("m-001", None, "01J0000000000000000000MSNI"):
            with pytest.raises(ValidationError, match="mission_id"):
                _validate_interview(dict(base(), mission_id=bad))

    def test_a_reference_or_a_marker_is_accepted(self, base: Callable[[], dict]) -> None:
        reference = {"definition_ref": "evidence-review", "revision": "sha256:" + "0" * 64}
        for definition in (reference, {"marker": "user-defined", "label": "house checklist"}):
            row = _validate_interview(dict(base(), definition=definition))
            assert row.model_dump(mode="json")["definition"] == definition


# ── #428: a deferral and a cancellation are their own rows (Core S1b's shape) ──


def _closed(by: str) -> dict:
    return {
        "decision_point_id": "01MARVPZ0C3D5F7H9K1M3P5R7T",
        "origin_surface": "planning_interview",
        "mission_id": _MISSION_ID,
        "run_id": "01MARVPZ0C3D5F7H9K1M3P5R7T",
        "mission_slug": "authored-states",
        "mission_type": "software-dev",
        "definition": _DEFINITION,
        "rationale": "Waits for the Events 13.0.0 release",
        by: "claude",
        "state_entered_at": _NOW.isoformat(),
        "recorded_at": _NOW.isoformat(),
    }


_CLOSED = [
    (DecisionPointDeferredPayload, "deferred_by"),
    (DecisionPointCanceledPayload, "canceled_by"),
]


@pytest.mark.parametrize("model, by", _CLOSED)
class TestDeferredAndCanceled:
    def test_the_s1b_row_validates(self, model: type, by: str) -> None:
        assert getattr(model.model_validate(_closed(by)), by) == "claude"

    @pytest.mark.parametrize(
        "member", ["definition", "mission_id", "decision_point_id", "rationale", "recorded_at"]
    )
    def test_a_required_member_is_required(self, model: type, by: str, member: str) -> None:
        data = _closed(by)
        del data[member]
        with pytest.raises(ValidationError, match=member):
            model.model_validate(data)

    def test_the_actor_is_required(self, model: type, by: str) -> None:
        data = _closed(by)
        del data[by]
        with pytest.raises(ValidationError, match=by):
            model.model_validate(data)

    def test_rationale_is_never_empty_and_mission_id_is_a_ulid(self, model: type, by: str) -> None:
        with pytest.raises(ValidationError, match="rationale"):
            model.model_validate(dict(_closed(by), rationale=""))
        with pytest.raises(ValidationError, match="mission_id"):
            model.model_validate(dict(_closed(by), mission_id="authored-states"))

    @pytest.mark.parametrize(
        "member",
        [
            "deferred_until",
            "summary",
            "actual_participants",
            "closure_message",
            "terminal_outcome",
            "final_answer",
        ],
    )
    def test_no_outcome_or_widening_member(self, model: type, by: str, member: str) -> None:
        with pytest.raises(ValidationError, match=member):
            model.model_validate(dict(_closed(by), **{member: None}))


# ── #402: a Mission-level decision row's times have the persisted form's RFC 3339 shape ──

_MISSION_LEVEL_DECISION_ROWS: list[Callable[[], dict]] = [
    _valid_interview_opened_dict,
    _resolved_interview_resolved,
    lambda: _closed("deferred_by"),
    lambda: _closed("canceled_by"),
]


def _validate_mission_level(data: dict) -> object:
    if "deferred_by" in data:
        return DecisionPointDeferredPayload.model_validate(data)
    if "canceled_by" in data:
        return DecisionPointCanceledPayload.model_validate(data)
    return _validate_interview(data)


@pytest.mark.parametrize("base", _MISSION_LEVEL_DECISION_ROWS)
@pytest.mark.parametrize("member", ["state_entered_at", "recorded_at"])
class TestMissionLevelDecisionTimes:
    """The model refuses what the data schema's date-time pattern refuses (squad finding on #428):
    pydantic alone would take a date, a naive time or epoch seconds."""

    @pytest.mark.parametrize(
        "value",
        ["2026-01-01T00:00:00Z", "2026-01-01t00:00:00.123456789+02:00", _NOW],
    )
    def test_an_rfc_3339_time_is_accepted(
        self, base: Callable[[], dict], member: str, value: object
    ) -> None:
        _validate_mission_level(dict(base(), **{member: value}))

    @pytest.mark.parametrize(
        "value",
        [
            "2026-01-01",
            "2026-01-01T00:00:00",
            "2026-01-01 00:00:00+00:00",
            "2026-01-01T00:00:00Z\n",
            1767225600,
            datetime(2026, 1, 1),
        ],
    )
    def test_anything_else_is_refused(
        self, base: Callable[[], dict], member: str, value: object
    ) -> None:
        with pytest.raises(ValidationError, match=member):
            _validate_mission_level(dict(base(), **{member: value}))
