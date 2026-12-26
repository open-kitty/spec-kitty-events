"""Unit tests for mission lifecycle event contracts."""

import pytest
from pydantic import ValidationError as PydanticValidationError

from spec_kitty_events.lifecycle import (
    FOLLOW_UP_RECORDED,
    MISSION_CLOSED,
    MISSION_CANCELLED,
    MISSION_COMPLETED,
    MISSION_CREATED,
    MISSION_EVENT_TYPES,
    MISSION_REOPENED,
    MISSION_STARTED,
    PHASE_ENTERED,
    REVIEW_ROLLBACK,
    SCHEMA_VERSION,
    FollowUpRecordedPayload,
    MissionClosedPayload,
    MissionCancelledPayload,
    MissionCompletedPayload,
    MissionCreatedPayload,
    MissionReopenedPayload,
    MissionStartedPayload,
    PhaseEnteredPayload,
    ReviewRollbackPayload,
)


#: A Mission-level row names its Mission (a ULID) and carries its definition (13.0.0, #402, #428).
_MID = "01KTESTM1SS10N1D0000000000"
_DEF = {"marker": "ungoverned"}


def _mission_created_payload(**overrides: object) -> MissionCreatedPayload:
    """Return a valid MissionCreated payload for lifecycle contract tests."""
    payload: dict[str, object] = {
        "mission_id": "01KTESTM1SS10N1D0000000000",
        "mission_slug": "mission-contract-cutover",
        "mission_number": 14,
        "mission_type": "software-dev",
        "target_branch": "main",
        "wp_count": 3,
        "friendly_name": "Mission Contract Cutover",
        "purpose_tldr": "Keep mission creation readable to product leadership.",
        "purpose_context": "This mission makes new work readable at a product and leadership level so teams can understand practical intent without parsing technical implementation detail.",
        "definition": {"marker": "ungoverned"},
    }
    payload.update(overrides)
    return MissionCreatedPayload(**payload)


# ── Constants ─────────────────────────────────────────────────────────────────


class TestConstants:
    """Tests for event type constants."""

    def test_schema_version(self) -> None:
        assert SCHEMA_VERSION == "3.0.0"

    def test_mission_started(self) -> None:
        assert MISSION_STARTED == "MissionStarted"

    def test_mission_created(self) -> None:
        assert MISSION_CREATED == "MissionCreated"

    def test_mission_closed(self) -> None:
        assert MISSION_CLOSED == "MissionClosed"

    def test_mission_completed(self) -> None:
        assert MISSION_COMPLETED == "MissionCompleted"

    def test_mission_cancelled(self) -> None:
        assert MISSION_CANCELLED == "MissionCancelled"

    def test_phase_entered(self) -> None:
        assert PHASE_ENTERED == "PhaseEntered"

    def test_review_rollback(self) -> None:
        assert REVIEW_ROLLBACK == "ReviewRollback"

    def test_mission_reopened(self) -> None:
        assert MISSION_REOPENED == "MissionReopened"

    def test_follow_up_recorded(self) -> None:
        assert FOLLOW_UP_RECORDED == "FollowUpRecorded"

    def test_mission_event_types_contains_all(self) -> None:
        assert MISSION_CREATED in MISSION_EVENT_TYPES
        assert MISSION_CLOSED in MISSION_EVENT_TYPES
        assert MISSION_STARTED in MISSION_EVENT_TYPES
        assert MISSION_COMPLETED in MISSION_EVENT_TYPES
        assert MISSION_CANCELLED in MISSION_EVENT_TYPES
        assert PHASE_ENTERED in MISSION_EVENT_TYPES
        assert REVIEW_ROLLBACK in MISSION_EVENT_TYPES
        assert MISSION_REOPENED in MISSION_EVENT_TYPES
        assert FOLLOW_UP_RECORDED in MISSION_EVENT_TYPES
        assert len(MISSION_EVENT_TYPES) == 9

    def test_mission_event_types_frozen(self) -> None:
        assert isinstance(MISSION_EVENT_TYPES, frozenset)

    def test_wp_event_not_in_mission_types(self) -> None:
        assert "WPStatusChanged" not in MISSION_EVENT_TYPES


# ── MissionStartedPayload ────────────────────────────────────────────────────


class TestMissionStartedPayload:
    """Tests for MissionStartedPayload model."""

    def test_valid_construction(self) -> None:
        p = MissionStartedPayload(
            mission_id=_MID,
            definition=_DEF,
            mission_type="software-dev",
            initial_phase="specify",
            actor="user-1",
        )
        assert p.mission_id == _MID
        assert p.mission_type == "software-dev"
        assert p.initial_phase == "specify"
        assert p.actor == "user-1"

    def test_missing_mission_id(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionStartedPayload(
                mission_type="software-dev",
                initial_phase="specify",
                actor="user-1",
            )  # type: ignore[call-arg]

    def test_missing_mission_type(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionStartedPayload(
                mission_id=_MID,
                definition=_DEF,
                initial_phase="specify",
                actor="user-1",
            )  # type: ignore[call-arg]

    def test_missing_initial_phase(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionStartedPayload(
                mission_id=_MID,
                definition=_DEF,
                mission_type="software-dev",
                actor="user-1",
            )  # type: ignore[call-arg]

    def test_missing_actor(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionStartedPayload(
                mission_id=_MID,
                definition=_DEF,
                mission_type="software-dev",
                initial_phase="specify",
            )  # type: ignore[call-arg]

    def test_empty_mission_id_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionStartedPayload(
                mission_id="",
                mission_type="software-dev",
                initial_phase="specify",
                actor="user-1",
            )

    def test_empty_actor_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionStartedPayload(
                mission_id=_MID,
                definition=_DEF,
                mission_type="software-dev",
                initial_phase="specify",
                actor="",
            )

    def test_frozen(self) -> None:
        p = MissionStartedPayload(
            mission_id=_MID,
            definition=_DEF,
            mission_type="software-dev",
            initial_phase="specify",
            actor="user-1",
        )
        with pytest.raises(Exception):
            setattr(p, "mission_id", "M002")

    def test_round_trip(self) -> None:
        p = MissionStartedPayload(
            mission_id=_MID,
            definition=_DEF,
            mission_type="software-dev",
            initial_phase="specify",
            actor="user-1",
        )
        dumped = p.model_dump()
        assert isinstance(dumped, dict)
        restored = MissionStartedPayload(**dumped)
        assert restored == p

    # ── F1-T1: mission_slug field reconciliation (draft §3.3 step 1) ────────
    # The live spec-kitty producer (emitter.py:1467-1491) always builds this
    # payload and then, when it has a slug, does
    # `payload["mission_slug"] = mission_slug`. The field must be optional
    # (default None) so the four-field shape stays valid too.

    def test_mission_slug_defaults_to_none(self) -> None:
        p = MissionStartedPayload(
            mission_id=_MID,
            definition=_DEF,
            mission_type="software-dev",
            initial_phase="specify",
            actor="user-1",
        )
        assert p.mission_slug is None

    def test_mission_slug_accepted_when_present(self) -> None:
        p = MissionStartedPayload(
            mission_id=_MID,
            definition=_DEF,
            mission_type="software-dev",
            initial_phase="specify",
            actor="user-1",
            mission_slug="mission-contract-cutover",
        )
        assert p.mission_slug == "mission-contract-cutover"

    def test_mission_slug_empty_string_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionStartedPayload(
                mission_id=_MID,
                definition=_DEF,
                mission_type="software-dev",
                initial_phase="specify",
                actor="user-1",
                mission_slug="",
            )

    # ── F1-T1: strictness (draft §3.3 step 2) ────────────────────────────────

    def test_extra_field_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionStartedPayload(
                mission_id=_MID,
                definition=_DEF,
                mission_type="software-dev",
                initial_phase="specify",
                actor="user-1",
                unknown_extra_field="nope",
            )  # type: ignore[call-arg]


# ── MissionCompletedPayload ──────────────────────────────────────────────────


class TestMissionCompletedPayload:
    """Tests for MissionCompletedPayload model."""

    def test_valid_construction(self) -> None:
        p = MissionCompletedPayload(
            mission_id=_MID,
            definition=_DEF,
            mission_type="software-dev",
            final_phase="accept",
            actor="user-1",
        )
        assert p.mission_id == _MID
        assert p.final_phase == "accept"

    def test_missing_final_phase(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionCompletedPayload(
                mission_id=_MID,
                definition=_DEF,
                mission_type="software-dev",
                actor="user-1",
            )  # type: ignore[call-arg]

    def test_empty_mission_type_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionCompletedPayload(
                mission_id=_MID,
                definition=_DEF,
                mission_type="",
                final_phase="accept",
                actor="user-1",
            )

    def test_frozen(self) -> None:
        p = MissionCompletedPayload(
            mission_id=_MID,
            definition=_DEF,
            mission_type="software-dev",
            final_phase="accept",
            actor="user-1",
        )
        with pytest.raises(Exception):
            setattr(p, "final_phase", "plan")

    def test_round_trip(self) -> None:
        p = MissionCompletedPayload(
            mission_id=_MID,
            definition=_DEF,
            mission_type="software-dev",
            final_phase="accept",
            actor="user-1",
        )
        restored = MissionCompletedPayload(**p.model_dump())
        assert restored == p

    def test_mission_slug_defaults_to_none(self) -> None:
        p = MissionCompletedPayload(
            mission_id=_MID,
            definition=_DEF,
            mission_type="software-dev",
            final_phase="accept",
            actor="user-1",
        )
        assert p.mission_slug is None

    def test_mission_slug_accepted_when_present(self) -> None:
        p = MissionCompletedPayload(
            mission_id=_MID,
            definition=_DEF,
            mission_type="software-dev",
            final_phase="accept",
            actor="user-1",
            mission_slug="mission-contract-cutover",
        )
        assert p.mission_slug == "mission-contract-cutover"

    def test_extra_field_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionCompletedPayload(
                mission_id=_MID,
                definition=_DEF,
                mission_type="software-dev",
                final_phase="accept",
                actor="user-1",
                unknown_extra_field="nope",
            )  # type: ignore[call-arg]


# ── MissionCreatedPayload ────────────────────────────────────────────────────


class TestMissionCreatedPayload:
    """Tests for MissionCreatedPayload model."""

    def test_valid_construction(self) -> None:
        payload = _mission_created_payload()
        assert payload.mission_slug == "mission-contract-cutover"
        assert payload.mission_number == 14
        assert payload.mission_type == "software-dev"

    def test_missing_mission_type(self) -> None:
        with pytest.raises(PydanticValidationError):
            _mission_created_payload(mission_type=None)  # type: ignore[arg-type]


# ── MissionClosedPayload ─────────────────────────────────────────────────────


class TestMissionClosedPayload:
    """Tests for MissionClosedPayload model."""

    def test_valid_construction(self) -> None:
        payload = MissionClosedPayload(
            mission_id=_MID,
            definition=_DEF,
            mission_slug="mission-contract-cutover",
            mission_number=14,
            mission_type="software-dev",
        )
        assert payload.mission_slug == "mission-contract-cutover"
        assert payload.mission_number == 14
        assert payload.mission_type == "software-dev"

    def test_rejects_legacy_catalog_fields(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionClosedPayload(
                mission_id=_MID,
                definition=_DEF,
                mission_slug="mission-contract-cutover",
                mission_number=14,
                mission_type="software-dev",
                feature_slug="legacy-feature",
            )

    @pytest.mark.parametrize("member", ["mission_id", "definition"])
    def test_requires_mission_id_and_definition(self, member: str) -> None:
        """Since 13.0.0 (#428) MissionClosed is a Mission-level row: it names its Mission
        (a ULID, no longer optional) and carries its definition."""
        payload = {
            "mission_id": _MID,
            "definition": _DEF,
            "mission_slug": "mission-contract-cutover",
            "mission_number": 14,
            "mission_type": "software-dev",
        }
        del payload[member]
        with pytest.raises(PydanticValidationError, match=member):
            MissionClosedPayload(**payload)  # type: ignore[arg-type]
        with pytest.raises(PydanticValidationError, match="mission_id"):
            MissionClosedPayload(**dict(payload, mission_id="M014", definition=_DEF))  # type: ignore[arg-type]


# ── MissionCancelledPayload ──────────────────────────────────────────────────


class TestMissionCancelledPayload:
    """Tests for MissionCancelledPayload model."""

    def test_valid_construction(self) -> None:
        p = MissionCancelledPayload(
            mission_id=_MID,
            definition=_DEF,
            reason="User requested abort",
            actor="user-1",
        )
        assert p.mission_id == _MID
        assert p.reason == "User requested abort"
        assert p.cancelled_wp_ids == []

    def test_with_cancelled_wp_ids(self) -> None:
        p = MissionCancelledPayload(
            mission_id=_MID,
            definition=_DEF,
            reason="Scope change",
            actor="user-1",
            cancelled_wp_ids=["WP01", "WP02"],
        )
        assert p.cancelled_wp_ids == ["WP01", "WP02"]

    def test_empty_cancelled_wp_ids(self) -> None:
        p = MissionCancelledPayload(
            mission_id=_MID,
            definition=_DEF,
            reason="Timeout",
            actor="user-1",
            cancelled_wp_ids=[],
        )
        assert p.cancelled_wp_ids == []

    def test_missing_reason(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionCancelledPayload(
                mission_id=_MID,
                definition=_DEF,
                actor="user-1",
            )  # type: ignore[call-arg]

    def test_empty_reason_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionCancelledPayload(
                mission_id=_MID,
                definition=_DEF,
                reason="",
                actor="user-1",
            )

    def test_frozen(self) -> None:
        p = MissionCancelledPayload(
            mission_id=_MID,
            definition=_DEF,
            reason="abort",
            actor="user-1",
        )
        with pytest.raises(Exception):
            setattr(p, "reason", "changed")

    def test_round_trip(self) -> None:
        p = MissionCancelledPayload(
            mission_id=_MID,
            definition=_DEF,
            reason="Scope change",
            actor="user-1",
            cancelled_wp_ids=["WP03"],
        )
        restored = MissionCancelledPayload(**p.model_dump())
        assert restored == p

    def test_extra_field_rejected(self) -> None:
        # No live producer exists for MissionCancelled (grep over
        # spec-kitty/src finds zero hits; SaaS only consumes it) so no field
        # is added here — only strictness (draft §3.3 step 2, §6.11).
        with pytest.raises(PydanticValidationError):
            MissionCancelledPayload(
                mission_id=_MID,
                definition=_DEF,
                reason="abort",
                actor="user-1",
                unknown_extra_field="nope",
            )  # type: ignore[call-arg]


# ── PhaseEnteredPayload ──────────────────────────────────────────────────────


class TestPhaseEnteredPayload:
    """Tests for PhaseEnteredPayload model."""

    def test_valid_construction(self) -> None:
        p = PhaseEnteredPayload(
            mission_id=_MID,
            definition=_DEF,
            phase_name="implement",
            previous_phase="plan",
            actor="user-1",
        )
        assert p.phase_name == "implement"
        assert p.previous_phase == "plan"

    def test_previous_phase_none(self) -> None:
        p = PhaseEnteredPayload(
            mission_id=_MID,
            definition=_DEF,
            phase_name="specify",
            previous_phase=None,
            actor="user-1",
        )
        assert p.previous_phase is None

    def test_previous_phase_omitted(self) -> None:
        p = PhaseEnteredPayload(
            mission_id=_MID,
            definition=_DEF,
            phase_name="specify",
            actor="user-1",
        )
        assert p.previous_phase is None

    def test_previous_phase_empty_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            PhaseEnteredPayload(
                mission_id=_MID,
                definition=_DEF,
                phase_name="implement",
                previous_phase="",
                actor="user-1",
            )

    def test_empty_phase_name_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            PhaseEnteredPayload(
                mission_id=_MID,
                definition=_DEF,
                phase_name="",
                actor="user-1",
            )

    def test_frozen(self) -> None:
        p = PhaseEnteredPayload(
            mission_id=_MID,
            definition=_DEF,
            phase_name="plan",
            actor="user-1",
        )
        with pytest.raises(Exception):
            setattr(p, "phase_name", "implement")

    def test_round_trip(self) -> None:
        p = PhaseEnteredPayload(
            mission_id=_MID,
            definition=_DEF,
            phase_name="implement",
            previous_phase="plan",
            actor="user-1",
        )
        restored = PhaseEnteredPayload(**p.model_dump())
        assert restored == p

    def test_round_trip_with_none_previous(self) -> None:
        p = PhaseEnteredPayload(
            mission_id=_MID,
            definition=_DEF,
            phase_name="specify",
            actor="user-1",
        )
        restored = PhaseEnteredPayload(**p.model_dump())
        assert restored == p
        assert restored.previous_phase is None

    def test_mission_slug_defaults_to_none(self) -> None:
        p = PhaseEnteredPayload(
            mission_id=_MID,
            definition=_DEF,
            phase_name="implement",
            actor="user-1",
        )
        assert p.mission_slug is None

    def test_mission_slug_accepted_when_present(self) -> None:
        p = PhaseEnteredPayload(
            mission_id=_MID,
            definition=_DEF,
            phase_name="implement",
            actor="user-1",
            mission_slug="mission-contract-cutover",
        )
        assert p.mission_slug == "mission-contract-cutover"

    def test_extra_field_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            PhaseEnteredPayload(
                mission_id=_MID,
                definition=_DEF,
                phase_name="implement",
                actor="user-1",
                unknown_extra_field="nope",
            )  # type: ignore[call-arg]


# ── ReviewRollbackPayload ────────────────────────────────────────────────────


class TestReviewRollbackPayload:
    """Tests for ReviewRollbackPayload model."""

    def test_valid_construction(self) -> None:
        p = ReviewRollbackPayload(
            mission_id="M001",
            review_ref="PR-42",
            target_phase="implement",
            actor="reviewer-1",
        )
        assert p.review_ref == "PR-42"
        assert p.target_phase == "implement"
        assert p.affected_wp_ids == []

    def test_with_affected_wp_ids(self) -> None:
        p = ReviewRollbackPayload(
            mission_id="M001",
            review_ref="PR-42",
            target_phase="implement",
            affected_wp_ids=["WP02", "WP03"],
            actor="reviewer-1",
        )
        assert p.affected_wp_ids == ["WP02", "WP03"]

    def test_empty_review_ref_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            ReviewRollbackPayload(
                mission_id="M001",
                review_ref="",
                target_phase="implement",
                actor="reviewer-1",
            )

    def test_missing_target_phase(self) -> None:
        with pytest.raises(PydanticValidationError):
            ReviewRollbackPayload(
                mission_id="M001",
                review_ref="PR-42",
                actor="reviewer-1",
            )  # type: ignore[call-arg]

    def test_missing_actor(self) -> None:
        with pytest.raises(PydanticValidationError):
            ReviewRollbackPayload(
                mission_id="M001",
                review_ref="PR-42",
                target_phase="implement",
            )  # type: ignore[call-arg]

    def test_frozen(self) -> None:
        p = ReviewRollbackPayload(
            mission_id="M001",
            review_ref="PR-42",
            target_phase="implement",
            actor="reviewer-1",
        )
        with pytest.raises(Exception):
            setattr(p, "target_phase", "plan")

    def test_round_trip(self) -> None:
        p = ReviewRollbackPayload(
            mission_id="M001",
            review_ref="PR-42",
            target_phase="implement",
            affected_wp_ids=["WP01"],
            actor="reviewer-1",
        )
        restored = ReviewRollbackPayload(**p.model_dump())
        assert restored == p

    def test_model_dump_is_dict(self) -> None:
        p = ReviewRollbackPayload(
            mission_id="M001",
            review_ref="PR-42",
            target_phase="implement",
            actor="reviewer-1",
        )
        dumped = p.model_dump()
        assert isinstance(dumped, dict)
        assert dumped["mission_id"] == "M001"
        assert dumped["review_ref"] == "PR-42"

    def test_extra_field_rejected(self) -> None:
        # No live producer exists for ReviewRollback (grep over
        # spec-kitty/src finds zero hits; SaaS only consumes it) so no field
        # is added here — only strictness (draft §3.3 step 2, §6.11).
        with pytest.raises(PydanticValidationError):
            ReviewRollbackPayload(
                mission_id="M001",
                review_ref="PR-42",
                target_phase="implement",
                actor="reviewer-1",
                unknown_extra_field="nope",
            )  # type: ignore[call-arg]


# ── MissionReopenedPayload ───────────────────────────────────────────────────


class TestMissionReopenedPayload:
    """Tests for MissionReopenedPayload model."""

    def _valid(self, **overrides: object) -> dict:  # type: ignore[type-arg]
        payload: dict = {  # type: ignore[type-arg]
            "mission_id": "01KTESTM1SS10N1D0000000000",
            "definition": {
                "definition_ref": "evidence-review",
                "revision": "sha256:870206ac00f45ab28a6770c2e6551a4fdbfdf28f7472ba0d826d9f57086fc5be",
            },
            "mission_slug": "mission-reopen-followup",
            "reason": "Operator requested re-open to land follow-up fix",
            "reopened_by": "stijn",
            "reopened_at": "2026-06-14T12:00:00+00:00",
        }
        payload.update(overrides)
        return payload

    def test_valid_construction(self) -> None:
        p = MissionReopenedPayload(**self._valid())
        assert p.mission_id == "01KTESTM1SS10N1D0000000000"
        assert p.mission_slug == "mission-reopen-followup"
        assert p.reason.startswith("Operator")
        assert p.reopened_by == "stijn"
        assert p.cleared_merge is None

    def test_optional_cleared_merge_accepted(self) -> None:
        p = MissionReopenedPayload(
            **self._valid(
                cleared_merge={
                    "merged_at": "2026-06-10T00:00:00+00:00",
                    "merged_commit": "abc123",
                }
            )
        )
        assert p.cleared_merge == {
            "merged_at": "2026-06-10T00:00:00+00:00",
            "merged_commit": "abc123",
        }

    def test_missing_mission_id(self) -> None:
        payload = self._valid()
        del payload["mission_id"]
        with pytest.raises(PydanticValidationError):
            MissionReopenedPayload(**payload)  # type: ignore[arg-type]

    def test_missing_reason(self) -> None:
        payload = self._valid()
        del payload["reason"]
        with pytest.raises(PydanticValidationError):
            MissionReopenedPayload(**payload)  # type: ignore[arg-type]

    def test_empty_reason_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionReopenedPayload(**self._valid(reason=""))

    def test_missing_reopened_by(self) -> None:
        payload = self._valid()
        del payload["reopened_by"]
        with pytest.raises(PydanticValidationError):
            MissionReopenedPayload(**payload)  # type: ignore[arg-type]

    def test_rejects_extra_fields(self) -> None:
        with pytest.raises(PydanticValidationError):
            MissionReopenedPayload(**self._valid(unexpected="x"))

    def test_frozen(self) -> None:
        p = MissionReopenedPayload(**self._valid())
        with pytest.raises(Exception):
            setattr(p, "reason", "changed")

    def test_round_trip(self) -> None:
        p = MissionReopenedPayload(**self._valid(cleared_merge={"merged_commit": "abc123"}))
        restored = MissionReopenedPayload(**p.model_dump(mode="json"))
        assert restored == p


# ── FollowUpRecordedPayload ──────────────────────────────────────────────────


class TestFollowUpRecordedPayload:
    """Tests for FollowUpRecordedPayload model."""

    def _commit(self, **overrides: object) -> dict:  # type: ignore[type-arg]
        payload: dict = {  # type: ignore[type-arg]
            "mission_id": "01KTESTM1SS10N1D0000000000",
            "definition": {
                "definition_ref": "evidence-review",
                "revision": "sha256:870206ac00f45ab28a6770c2e6551a4fdbfdf28f7472ba0d826d9f57086fc5be",
            },
            "mission_slug": "mission-reopen-followup",
            "follow_up_type": "commit",
            "commit_sha": "a" * 40,
            "pr_number": None,
            "recorded_by": "stijn",
            "recorded_at": "2026-06-14T12:00:00+00:00",
        }
        payload.update(overrides)
        return payload

    def _pr(self, **overrides: object) -> dict:  # type: ignore[type-arg]
        payload: dict = {  # type: ignore[type-arg]
            "mission_id": "01KTESTM1SS10N1D0000000000",
            "definition": {
                "definition_ref": "evidence-review",
                "revision": "sha256:870206ac00f45ab28a6770c2e6551a4fdbfdf28f7472ba0d826d9f57086fc5be",
            },
            "mission_slug": "mission-reopen-followup",
            "follow_up_type": "pr",
            "commit_sha": None,
            "pr_number": 1926,
            "recorded_by": "stijn",
            "recorded_at": "2026-06-14T12:00:00+00:00",
        }
        payload.update(overrides)
        return payload

    def test_valid_commit(self) -> None:
        p = FollowUpRecordedPayload(**self._commit())
        assert p.follow_up_type == "commit"
        assert p.commit_sha == "a" * 40
        assert p.pr_number is None

    def test_valid_pr(self) -> None:
        p = FollowUpRecordedPayload(**self._pr())
        assert p.follow_up_type == "pr"
        assert p.pr_number == 1926
        assert p.commit_sha is None

    def test_invalid_follow_up_type_rejected(self) -> None:
        with pytest.raises(PydanticValidationError):
            FollowUpRecordedPayload(**self._commit(follow_up_type="branch"))

    def test_commit_type_requires_commit_sha(self) -> None:
        with pytest.raises(PydanticValidationError):
            FollowUpRecordedPayload(**self._commit(commit_sha=None))

    def test_pr_type_requires_pr_number(self) -> None:
        with pytest.raises(PydanticValidationError):
            FollowUpRecordedPayload(**self._pr(pr_number=None))

    def test_pr_number_must_be_positive(self) -> None:
        with pytest.raises(PydanticValidationError):
            FollowUpRecordedPayload(**self._pr(pr_number=0))

    def test_missing_mission_id(self) -> None:
        payload = self._commit()
        del payload["mission_id"]
        with pytest.raises(PydanticValidationError):
            FollowUpRecordedPayload(**payload)  # type: ignore[arg-type]

    def test_missing_recorded_by(self) -> None:
        payload = self._commit()
        del payload["recorded_by"]
        with pytest.raises(PydanticValidationError):
            FollowUpRecordedPayload(**payload)  # type: ignore[arg-type]

    def test_rejects_extra_fields(self) -> None:
        with pytest.raises(PydanticValidationError):
            FollowUpRecordedPayload(**self._commit(unexpected="x"))

    def test_frozen(self) -> None:
        p = FollowUpRecordedPayload(**self._commit())
        with pytest.raises(Exception):
            setattr(p, "follow_up_type", "pr")

    def test_round_trip_commit(self) -> None:
        p = FollowUpRecordedPayload(**self._commit())
        restored = FollowUpRecordedPayload(**p.model_dump(mode="json"))
        assert restored == p

    def test_round_trip_pr(self) -> None:
        p = FollowUpRecordedPayload(**self._pr())
        restored = FollowUpRecordedPayload(**p.model_dump(mode="json"))
        assert restored == p


# ── Conformance registry presence ────────────────────────────────────────────


class TestPostMissionRegistryPresence:
    """The new events must be reachable through the conformance model map."""

    def test_events_registered_in_model_map(self) -> None:
        from spec_kitty_events.conformance.validators import _EVENT_TYPE_TO_MODEL

        assert _EVENT_TYPE_TO_MODEL[MISSION_REOPENED] is MissionReopenedPayload
        assert _EVENT_TYPE_TO_MODEL[FOLLOW_UP_RECORDED] is FollowUpRecordedPayload

    def test_validate_event_accepts_valid_payloads(self) -> None:
        from spec_kitty_events.conformance import validate_event

        reopened = {
            "mission_id": "01KTESTM1SS10N1D0000000000",
            "definition": {
                "definition_ref": "evidence-review",
                "revision": "sha256:870206ac00f45ab28a6770c2e6551a4fdbfdf28f7472ba0d826d9f57086fc5be",
            },
            "mission_slug": "mission-reopen-followup",
            "reason": "land follow-up",
            "reopened_by": "stijn",
            "reopened_at": "2026-06-14T12:00:00+00:00",
            "cleared_merge": None,
        }
        result = validate_event(reopened, MISSION_REOPENED)
        assert not result.model_violations

        follow_up = {
            "mission_id": "01KTESTM1SS10N1D0000000000",
            "definition": {
                "definition_ref": "evidence-review",
                "revision": "sha256:870206ac00f45ab28a6770c2e6551a4fdbfdf28f7472ba0d826d9f57086fc5be",
            },
            "mission_slug": "mission-reopen-followup",
            "follow_up_type": "pr",
            "commit_sha": None,
            "pr_number": 1926,
            "recorded_by": "stijn",
            "recorded_at": "2026-06-14T12:00:00+00:00",
        }
        result = validate_event(follow_up, FOLLOW_UP_RECORDED)
        assert not result.model_violations

    def test_validate_event_flags_invalid_discriminator(self) -> None:
        from spec_kitty_events.conformance import validate_event

        bad = {
            "mission_id": "01KTESTM1SS10N1D0000000000",
            "definition": {
                "definition_ref": "evidence-review",
                "revision": "sha256:870206ac00f45ab28a6770c2e6551a4fdbfdf28f7472ba0d826d9f57086fc5be",
            },
            "mission_slug": "mission-reopen-followup",
            "follow_up_type": "commit",
            "commit_sha": None,
            "pr_number": None,
            "recorded_by": "stijn",
            "recorded_at": "2026-06-14T12:00:00+00:00",
        }
        result = validate_event(bad, FOLLOW_UP_RECORDED)
        assert result.model_violations
