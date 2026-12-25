"""Unit tests for Decision Moment V1 shared models and enums."""

from __future__ import annotations

import json
from datetime import datetime, timezone

import pytest
from pydantic import ValidationError

from spec_kitty_events.decision_moment import (
    DiscussingSnapshotKind,
    OriginFlow,
    OriginSurface,
    ParticipantIdentity,
    SummaryBlock,
    SummarySource,
    TerminalOutcome,
)


# ── OriginSurface ─────────────────────────────────────────────────────────────


def test_origin_surface_values() -> None:
    assert OriginSurface.ADR.value == "adr"
    assert OriginSurface.PLANNING_INTERVIEW.value == "planning_interview"


def test_origin_surface_is_str_backed() -> None:
    assert isinstance(OriginSurface.ADR, str)
    assert isinstance(OriginSurface.PLANNING_INTERVIEW, str)


def test_origin_surface_has_exactly_two_members() -> None:
    assert len(list(OriginSurface)) == 2


# ── OriginFlow ────────────────────────────────────────────────────────────────


def test_origin_flow_values() -> None:
    assert OriginFlow.CHARTER.value == "charter"
    assert OriginFlow.SPECIFY.value == "specify"
    assert OriginFlow.PLAN.value == "plan"


def test_origin_flow_is_str_backed() -> None:
    assert isinstance(OriginFlow.CHARTER, str)
    assert isinstance(OriginFlow.SPECIFY, str)
    assert isinstance(OriginFlow.PLAN, str)


def test_origin_flow_has_exactly_three_members() -> None:
    assert len(list(OriginFlow)) == 3


# ── TerminalOutcome ───────────────────────────────────────────────────────────


def test_terminal_outcome_values() -> None:
    assert TerminalOutcome.RESOLVED.value == "resolved"
    assert TerminalOutcome.DEFERRED.value == "deferred"
    assert TerminalOutcome.CANCELED.value == "canceled"


def test_terminal_outcome_is_str_backed() -> None:
    assert isinstance(TerminalOutcome.RESOLVED, str)
    assert isinstance(TerminalOutcome.DEFERRED, str)
    assert isinstance(TerminalOutcome.CANCELED, str)


def test_terminal_outcome_has_exactly_three_members() -> None:
    assert len(list(TerminalOutcome)) == 3


# ── SummarySource ─────────────────────────────────────────────────────────────


def test_summary_source_values() -> None:
    assert SummarySource.MANUAL.value == "manual"
    assert SummarySource.MISSION_OWNER_OVERRIDE.value == "mission_owner_override"


def test_summary_source_is_str_backed() -> None:
    assert isinstance(SummarySource.MANUAL, str)
    assert isinstance(SummarySource.MISSION_OWNER_OVERRIDE, str)


def test_summary_source_has_exactly_two_members() -> None:
    assert len(list(SummarySource)) == 2


# ── DiscussingSnapshotKind ────────────────────────────────────────────────────


def test_discussing_snapshot_kind_values() -> None:
    assert DiscussingSnapshotKind.PARTICIPANT_CONTRIBUTION.value == "participant_contribution"
    assert DiscussingSnapshotKind.DIGEST.value == "digest"
    assert DiscussingSnapshotKind.OWNER_NOTE.value == "owner_note"


def test_discussing_snapshot_kind_is_str_backed() -> None:
    assert isinstance(DiscussingSnapshotKind.PARTICIPANT_CONTRIBUTION, str)
    assert isinstance(DiscussingSnapshotKind.DIGEST, str)
    assert isinstance(DiscussingSnapshotKind.OWNER_NOTE, str)


def test_discussing_snapshot_kind_has_exactly_three_members() -> None:
    assert len(list(DiscussingSnapshotKind)) == 3


# ── SummaryBlock ──────────────────────────────────────────────────────────────


def test_summary_block_minimal() -> None:
    sb = SummaryBlock(text="A decision was made", source=SummarySource.MANUAL)
    assert sb.text == "A decision was made"
    assert sb.source == SummarySource.MANUAL
    assert sb.extracted_at is None
    assert sb.candidate_answer is None


def test_summary_block_full() -> None:
    now = datetime(2026, 4, 23, 12, 0, 0, tzinfo=timezone.utc)
    sb = SummaryBlock(
        text="Summary of discussion",
        source=SummarySource.MANUAL,
        extracted_at=now,
        candidate_answer="Option B",
    )
    assert sb.text == "Summary of discussion"
    assert sb.source == SummarySource.MANUAL
    assert sb.extracted_at == now
    assert sb.candidate_answer == "Option B"


def test_summary_block_rejects_empty_text() -> None:
    with pytest.raises(ValidationError):
        SummaryBlock(text="", source=SummarySource.MANUAL)


def test_summary_block_frozen() -> None:
    sb = SummaryBlock(text="Some text", source=SummarySource.MANUAL)
    with pytest.raises(ValidationError):
        sb.text = "changed"  # type: ignore[misc]


def test_summary_block_extra_fields_rejected() -> None:
    with pytest.raises(ValidationError):
        SummaryBlock(text="ok", source=SummarySource.MANUAL, unknown_field="x")  # type: ignore[call-arg]


@pytest.mark.parametrize("source", list(SummarySource))
def test_summary_block_each_source_roundtrips(source: SummarySource) -> None:
    sb = SummaryBlock(text="Roundtrip test", source=source)
    json_str = sb.model_dump_json()
    data = json.loads(json_str)
    restored = SummaryBlock.model_validate(data)
    assert restored == sb
    assert restored.source == source


def test_summary_block_extracted_at_roundtrips_via_json() -> None:
    now = datetime(2026, 4, 23, 9, 0, 0, tzinfo=timezone.utc)
    sb = SummaryBlock(
        text="Extracted summary",
        source=SummarySource.MANUAL,
        extracted_at=now,
    )
    json_str = sb.model_dump_json()
    restored = SummaryBlock.model_validate_json(json_str)
    assert restored.extracted_at == now


# ── ParticipantIdentity ───────────────────────────────────────────────────────


def test_participant_identity_reads_members_it_no_longer_names() -> None:
    # A row written before 13.0.0 may carry the retired session_id/external_refs.
    identity = ParticipantIdentity.model_validate(
        {
            "participant_id": "p-001",
            "participant_type": "human",
            "session_id": "sess-1",
            "external_refs": {"teamspace_member_id": "tm-1"},
        }
    )
    assert identity.participant_id == "p-001"
    assert "session_id" not in identity.model_dump()


def test_participant_identity_requires_id_and_type() -> None:
    with pytest.raises(ValidationError):
        ParticipantIdentity.model_validate({"participant_type": "human"})
    with pytest.raises(ValidationError):
        ParticipantIdentity.model_validate({"participant_id": "p-1", "participant_type": "bot"})
