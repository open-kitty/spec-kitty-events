"""The legacy-row upcaster: each form, each issue code, strict and permissive use.

Expectations here are written by hand from design sections 3 and 4 and the upcaster
contract, independently of the golden corpus (which is generated, then reviewed).
"""

from __future__ import annotations

import copy
import json
from typing import Any, Dict

import pytest

from spec_kitty_events.cloudevents import (
    IssueCode,
    UpcastContext,
    UpcastError,
    upcast,
    upcast_line,
)

MSN = "01J0000000000000000000MSN1"
PRJ = "5c0f6f0e-3b1a-4d8e-9a55-0d7e3f2b9c11"
URN = "urn:org.open-kitty:schema:"
CTX = UpcastContext(missionid=MSN, missionslug="041-demo")
# Every lane row and WPStatusChanged payload carries definition since 13.0.0 (#396).
DEFINITION = {
    "lifecycle_id": "software-dev",
    "definition_ref": "kitty-specs/041-demo/mission-type/",
    "revision": "sha256:00",
}


def _constants(name: str) -> Dict[str, Any]:
    return {
        "specversion": "1.0",
        "type": "org.open-kitty." + name,
        "datacontenttype": "application/json",
        "dataschema": URN + name,
        "schemaversion": "4.0.0",
    }


def _lane_row(**overrides: Any) -> Dict[str, Any]:
    row: Dict[str, Any] = {
        "event_id": "01J0000000000000000000F001",
        "mission_slug": "041-demo",
        "wp_id": "WP01",
        "definition": dict(DEFINITION),
        "from_lane": "planned",
        "to_lane": "claimed",
        "at": "2026-01-01T00:00:00+00:00",
        "actor": "claude",
        "force": False,
        "execution_mode": "worktree",
        "reason": None,
        "review_ref": None,
        "evidence": None,
    }
    row.update(overrides)
    return row


def _transport_row(**overrides: Any) -> Dict[str, Any]:
    row: Dict[str, Any] = {
        "event_id": "01J0000000000000000000E001",
        "event_type": "WPStatusChanged",
        "aggregate_id": f"mission/{MSN}/wp/WP01",
        "payload": {
            "mission_slug": "041-demo",
            "mission_id": MSN,
            "wp_id": "WP01",
            "definition": dict(DEFINITION),
            "from_lane": "claimed",
            "to_lane": "doing",
            "actor": "claude",
            "force": False,
            "reason": None,
            "execution_mode": "worktree",
            "review_ref": None,
            "summary": "started",
            "evidence": None,
        },
        "timestamp": "2026-01-01T00:00:01Z",
        "build_id": "build-1",
        "node_id": "node-a",
        "lamport_clock": 7,
        "causation_id": None,
        "project_uuid": PRJ,
        "project_slug": "demo",
        "correlation_id": "01J0000000000000000000C001",
        "schema_version": "3.0.0",
        "data_tier": 0,
    }
    row.update(overrides)
    return row


# ------------------------------------------------------------------ shape B: diary
def test_diary_lane_row_maps_per_design_section_4() -> None:
    result = upcast(_lane_row(), CTX)
    assert result.mapped and result.form == "flat" and result.issues == ()
    assert result.row == {
        **_constants("lane.transitioned.v2"),
        "id": "01J0000000000000000000F001",
        "source": f"/spec-kitty/missions/{MSN}",
        "time": "2026-01-01T00:00:00+00:00",
        "subject": "WP01",
        "missionid": MSN,
        "missionslug": "041-demo",
        "actor": "claude",
        "executionmode": "worktree",
        "data": {
            "definition": DEFINITION,
            "from_lane": "planned",
            "to_lane": "claimed",
            "force": False,
            "reason": None,
            "review_ref": None,
            "evidence": None,
        },
    }


def test_structured_actor_projects_and_keeps_the_binding_whole() -> None:
    actor = {"role": "reviewer", "profile": "p", "tool": "claude", "model": "m"}
    result = upcast(_lane_row(actor=actor), CTX)
    assert result.row["actor"] == "claude"
    assert result.row["data"]["actorbinding"] == actor
    role_only = upcast(_lane_row(actor={"role": "reviewer"}), CTX)
    assert role_only.row["actor"] == "reviewer"
    empty = upcast(_lane_row(actor={"profile": "p"}), CTX)
    assert "actor" not in empty.row and empty.row["data"]["actorbinding"] == {"profile": "p"}


def test_row_mission_id_is_used_and_must_agree_with_context() -> None:
    row = _lane_row(mission_id=MSN.lower())
    assert upcast(row).row["missionid"] == MSN
    assert upcast(row, CTX).row["missionid"] == MSN
    other = UpcastContext(missionid="01J0000000000000000000MSN2")
    assert upcast(row, other).codes == (IssueCode.MISSION_ID_CONFLICT,)
    with pytest.raises(UpcastError) as raised:
        upcast(row, other, strict=True)
    assert raised.value.code == IssueCode.MISSION_ID_CONFLICT


def test_mission_slug_must_agree_with_context() -> None:
    result = upcast(_lane_row(), UpcastContext(missionid=MSN, missionslug="other"))
    assert result.codes == (IssueCode.MISSION_SLUG_CONFLICT,)


def test_feature_slug_is_the_published_legacy_name_of_mission_slug() -> None:
    row = _lane_row()
    row["feature_slug"] = row.pop("mission_slug")
    assert upcast(row, CTX).row["missionslug"] == "041-demo"
    both = _lane_row(feature_slug="041-demo")
    assert upcast(both, CTX).row == upcast(_lane_row(), CTX).row
    clash = _lane_row(feature_slug="else")
    assert upcast(clash, CTX).codes == (IssueCode.MISSION_SLUG_CONFLICT,)


def test_without_any_mission_id_a_project_uuid_gives_the_fallback_source() -> None:
    missing = upcast(_lane_row())
    assert missing.codes == (IssueCode.MISSION_ID_MISSING,)
    fallback = upcast(_lane_row(), UpcastContext(projectuuid=PRJ))
    assert fallback.row["source"] == f"/spec-kitty/projects/{PRJ}"
    assert fallback.row["subject"] == "WP01" and "missionid" not in fallback.row


def test_a_missing_required_lifted_member_is_named() -> None:
    row = _lane_row()
    del row["execution_mode"]
    assert upcast(row, CTX).codes == (IssueCode.MISSING_MEMBER,)


def test_annotation_row_maps_to_the_annotation_type() -> None:
    row = {
        "event_id": "01J0000000000000000000A001",
        "at": "2026-01-01T00:00:02+00:00",
        "wp_id": "WP01",
        "actor": "claude",
        "kind": "annotation",
        "delta": {"subtasks": {"T001": "done"}},
    }
    result = upcast(row, CTX)
    assert result.row == {
        **_constants("wp.innerstate.changed.v1"),
        "id": "01J0000000000000000000A001",
        "source": f"/spec-kitty/missions/{MSN}",
        "time": "2026-01-01T00:00:02+00:00",
        "subject": "WP01",
        "missionid": MSN,
        "missionslug": "041-demo",
        "actor": "claude",
        "data": {"delta": {"subtasks": {"T001": "done"}}},
    }


# ------------------------------------------------------------------ shape A: transport
def test_transport_lane_envelope_maps_per_design_section_3() -> None:
    result = upcast(_transport_row())
    assert result.mapped and result.form == "transport_envelope"
    assert result.row == {
        **_constants("lane.transitioned.v2"),
        "id": "01J0000000000000000000E001",
        "source": f"/spec-kitty/missions/{MSN}",
        "time": "2026-01-01T00:00:01Z",
        "subject": "WP01",
        "missionid": MSN,
        "missionslug": "041-demo",
        "actor": "claude",
        "executionmode": "worktree",
        "buildid": "build-1",
        "nodeid": "node-a",
        "lamportclock": 7,
        "correlationid": "01J0000000000000000000C001",
        "projectuuid": PRJ,
        "projectslug": "demo",
        "datatier": 0,
        "data": {
            "definition": DEFINITION,
            "from_lane": "claimed",
            # an open state name, copied as written: the doing alias is retired (#382)
            "to_lane": "doing",
            "force": False,
            "reason": None,
            "review_ref": None,
            "summary": "started",
            "evidence": None,
        },
    }


def test_transport_ids_are_normalized_and_nulls_omitted() -> None:
    row = _transport_row(
        event_id="0F8FAD5BD9CB469FA16570867728950E",
        causation_id="01j0000000000000000000e000",
        project_slug=None,
        lamport_clock=None,
    )
    del row["data_tier"]
    result = upcast(row)
    assert result.row["id"] == "0f8fad5b-d9cb-469f-a165-70867728950e"
    assert result.row["causationid"] == "01J0000000000000000000E000"
    for absent in ("projectslug", "lamportclock", "datatier"):
        assert absent not in result.row


def test_slug_and_unprefixed_aggregates_take_the_project_source() -> None:
    # ReviewRollback: a Mission-scope type that lifts nothing (MissionStarted names its Mission
    # since 13.0.0, #428, so it is no longer the example)
    payload = {"actor": "u", "mission_id": "M-R1", "review_ref": "PR-1", "target_phase": "plan"}
    slug = upcast(
        _transport_row(event_type="ReviewRollback", aggregate_id="mission/M-R1", payload=payload)
    )
    assert slug.row["source"] == f"/spec-kitty/projects/{PRJ}"
    assert slug.row["subject"] == "mission/M-R1" and "missionid" not in slug.row
    assert slug.row["data"] == payload  # a slug is never presented as a mission id
    session = upcast(
        _transport_row(
            event_type="ReviewRollback",
            aggregate_id="session/sess-1",
            payload=payload,
        )
    )
    assert session.row["subject"] == "session/sess-1"
    lane = _transport_row(aggregate_id="WP01")
    del lane["payload"]["mission_id"]
    unprefixed = upcast(lane)
    assert unprefixed.row["subject"] == "WP01" and unprefixed.row["source"].startswith(
        "/spec-kitty/projects/"
    )


def test_aggregate_and_payload_disagreements_are_named() -> None:
    other = _transport_row()
    other["payload"]["mission_id"] = "01J0000000000000000000MSN2"
    assert upcast(other).codes == (IssueCode.MISSION_ID_CONFLICT,)
    wp = _transport_row(aggregate_id=f"mission/{MSN}/wp/WP02")
    assert upcast(wp).codes == (IssueCode.SUBJECT_CONFLICT,)
    mission_level = _transport_row(
        event_type="MissionStarted",
        aggregate_id=f"mission/{MSN}/wp/WP01",
        payload={
            "actor": "u",
            "initial_phase": "specify",
            "mission_id": MSN,
            "definition": {"marker": "ungoverned"},
            "mission_type": "sd",
        },
    )
    assert upcast(mission_level).codes == (IssueCode.AGGREGATE_UNMAPPABLE,)
    foreign = _transport_row(aggregate_id="mission/some-other/wp/WP01")
    assert upcast(foreign).codes == (IssueCode.AGGREGATE_UNMAPPABLE,)


@pytest.mark.parametrize(
    "overrides, code",
    [
        ({"schema_version": "2.9.0"}, IssueCode.UNSUPPORTED_SCHEMA_VERSION),
        ({"event_type": "Sparkle"}, IssueCode.UNREGISTERED_TYPE),
        ({"team_slug": "t"}, IssueCode.UNEXPECTED_MEMBER),
        ({"correlation_id": None}, IssueCode.MISSING_MEMBER),
        ({"lamport_clock": 2**31}, IssueCode.CLOCK_OUT_OF_RANGE),
        ({"lamport_clock": -1}, IssueCode.CLOCK_OUT_OF_RANGE),
        ({"lamport_clock": True}, IssueCode.INVALID_MEMBER),
        ({"data_tier": 5}, IssueCode.INVALID_MEMBER),
        ({"event_id": "not-an-id"}, IssueCode.INVALID_ID),
        ({"timestamp": "yesterday"}, IssueCode.INVALID_TIME),
        ({"project_uuid": "nope"}, IssueCode.INVALID_MEMBER),
        ({"payload": []}, IssueCode.INVALID_MEMBER),
    ],
)
def test_transport_issue_codes(overrides: Dict[str, Any], code: str) -> None:
    row = _transport_row(**overrides)
    result = upcast(row)
    assert result.outcome == "passthrough" and result.codes == (code,)
    assert result.row is row
    with pytest.raises(UpcastError) as raised:
        upcast(row, strict=True)
    assert raised.value.code == code


def test_a_project_scoped_type_needs_its_project_as_aggregate() -> None:
    payload = {"project_slug": "demo"}
    ok = _transport_row(event_type="ProjectInitialized", aggregate_id=PRJ, payload=payload)
    assert upcast(ok, CTX).row["source"] == f"/spec-kitty/projects/{PRJ}"
    assert "missionid" not in upcast(ok, CTX).row
    bad = _transport_row(
        event_type="ProjectInitialized", aggregate_id="project/else", payload=payload
    )
    assert upcast(bad).codes == (IssueCode.AGGREGATE_UNMAPPABLE,)


# ------------------------------------------------------------------ CLI envelopes
def test_lifecycle_envelope_uses_the_ulid_aggregate_and_keeps_the_project() -> None:
    row = {
        "event_id": "01J0000000000000000000F007",
        "event_type": "MissionReopened",
        "aggregate_id": MSN,
        "aggregate_type": "Mission",
        "schema_version": "5.0.0",
        "timestamp": "2026-01-01T00:00:00+00:00",
        "project_uuid": PRJ,
        "project_slug": None,
        # since 13.0.0 (#402) a MissionReopened row carries definition; the upcaster checks no
        # other data member
        "payload": {"anything": 1, "definition": {"marker": "ungoverned"}},
    }
    result = upcast(row)
    assert result.form == "lifecycle_envelope"
    assert result.row["missionid"] == MSN and result.row["projectuuid"] == PRJ
    assert "projectslug" not in result.row and result.row["data"] == row["payload"]
    assert upcast(dict(row, zz=1)).codes == (IssueCode.UNEXPECTED_MEMBER,)
    assert upcast(dict(row, event_type="GlossaryTermAdded")).codes == (IssueCode.UNREGISTERED_TYPE,)


def test_decision_and_journal_envelopes_need_the_mission_from_context() -> None:
    decision = {
        "event_id": "01J0000000000000000000F019",
        "at": "2026-01-01T00:00:00+00:00",
        "event_type": "DecisionPointOpened",
        "payload": {"x": 1, "definition": {"marker": "ungoverned"}},
    }
    assert upcast(decision).codes == (IssueCode.MISSION_ID_MISSING,)
    assert upcast(decision, CTX).row["type"] == "org.open-kitty.decision.opened.v2"
    journal = {
        "event_id": "01J0000000000000000000F021",
        "row_version": 1,
        "event_type": "MissionRunStarted",
        "timestamp": "2026-01-01T00:00:00+00:00",
        "payload": {"y": 2, "definition": {"marker": "ungoverned"}},
    }
    result = upcast(journal, CTX)
    assert result.form == "journal_envelope" and "row_version" not in json.dumps(result.row)


@pytest.mark.parametrize("definition", [None, "absent"])
def test_a_mission_level_row_without_definition_is_an_events_12_row(definition: Any) -> None:
    # 13.0.0 (#402): the Mission-level rows require definition, as the lane row does (#382).
    journal: Dict[str, Any] = {
        "event_id": "01J0000000000000000000F021",
        "row_version": 1,
        "event_type": "MissionRunStarted",
        "timestamp": "2026-01-01T00:00:00+00:00",
        "payload": {"y": 2},
    }
    if definition is None:
        journal["payload"]["definition"] = None
    result = upcast(journal, CTX)
    assert result.outcome == "passthrough" and result.codes == (IssueCode.EVENTS_12_LOG,)
    with pytest.raises(UpcastError):
        upcast(journal, CTX, strict=True)
    journal["payload"]["definition"] = {"marker": "ungoverned"}
    assert upcast(journal, CTX).outcome == "mapped"


@pytest.mark.parametrize("event_type", ["DecisionPointOpened", "DecisionPointResolved"])
@pytest.mark.parametrize("definition", [None, "absent"])
def test_a_decision_row_without_definition_is_an_events_12_row(
    event_type: str, definition: Any
) -> None:
    # #402 (#427): decision.opened.v2 and decision.resolved.v2 require definition, so a stored
    # decision line as Core wrote it for Events 12 is refused, not mapped.
    decision: Dict[str, Any] = {
        "event_id": "01J0000000000000000000F019",
        "at": "2026-01-01T00:00:00+00:00",
        "event_type": event_type,
        "payload": {"x": 1},
    }
    if definition is None:
        decision["payload"]["definition"] = None
    result = upcast(decision, CTX)
    assert result.outcome == "passthrough" and result.codes == (IssueCode.EVENTS_12_LOG,)
    with pytest.raises(UpcastError):
        upcast(decision, CTX, strict=True)
    decision["payload"]["definition"] = {"marker": "ungoverned"}
    assert upcast(decision, CTX).outcome == "mapped"


# ------------------------------------------------------------------ pass-through
@pytest.mark.parametrize(
    "row, code",
    [
        ([1, 2], IssueCode.NOT_AN_OBJECT),
        ("text", IssueCode.NOT_AN_OBJECT),
        (None, IssueCode.NOT_AN_OBJECT),
        ({"event_id": "x", "event_name": "Retro", "payload": {}}, IssueCode.UNRECOGNISED_ROW),
        (
            {"event_id": "x", "event_type": "Kind", "mission_slug": "m", "payload": {}},
            IssueCode.UNRECOGNISED_ROW,
        ),
    ],
)
def test_unmapped_rows_pass_through_permissively_and_fail_strictly(row: Any, code: str) -> None:
    result = upcast(row, CTX)
    assert result.outcome == "passthrough" and result.codes == (code,) and result.row is row
    with pytest.raises(UpcastError):
        upcast(row, CTX, strict=True)


def test_a_cloudevent_passes_through_in_both_modes() -> None:
    event = upcast(_lane_row(), CTX).row
    for strict in (False, True):
        again = upcast(event, CTX, strict=strict)
        assert again.outcome == "passthrough" and again.form == "cloudevent"
        assert again.codes == (IssueCode.ALREADY_CLOUDEVENT,) and again.row is event


def test_lines_keep_their_bytes_and_bad_json_is_named() -> None:
    raw = json.dumps(_lane_row(), separators=(", ", ": ")).encode("utf-8") + b"\n"
    result = upcast_line(raw, CTX)
    assert result.mapped and result.original_line == raw
    assert upcast_line(raw.decode("utf-8"), CTX).original_line == raw
    broken = upcast_line(b"{not json\n", CTX)
    assert broken.codes == (IssueCode.NOT_JSON,) and broken.original_line == b"{not json\n"
    assert upcast_line(b"\xff\xfe", CTX).codes == (IssueCode.NOT_JSON,)
    with pytest.raises(UpcastError):
        upcast_line(b"", CTX, strict=True)


def test_the_input_is_never_mutated() -> None:
    for row in (_lane_row(actor={"tool": "t"}), _transport_row()):
        before = copy.deepcopy(row)
        result = upcast(row, CTX if "wp_id" in row else None)
        assert row == before
        result.row["data"]["mutated"] = True
        assert row == before


def test_every_issue_code_is_named_once() -> None:
    assert len(IssueCode.ALL) == len(set(IssueCode.ALL))


# ------------------------------------------------------- Events 12 rows (13.0.0, #382)
@pytest.mark.parametrize(
    "row",
    [
        {k: v for k, v in _lane_row().items() if k != "definition"},
        _lane_row(definition=None),
        _transport_row(
            payload={k: v for k, v in _transport_row()["payload"].items() if k != "definition"}
        ),
        _transport_row(payload=dict(_transport_row()["payload"], definition=None)),
    ],
    ids=["diary-absent", "diary-null", "transport-absent", "transport-null"],
)
def test_a_lane_row_without_definition_is_an_events_12_row_in_both_modes(
    row: Dict[str, Any],
) -> None:
    permissive = upcast(row, CTX)
    assert permissive.outcome == "passthrough" and permissive.row is row
    assert permissive.codes == (IssueCode.EVENTS_12_LOG,)
    with pytest.raises(UpcastError) as raised:
        upcast(row, CTX, strict=True)
    assert raised.value.code == "EVENTS_12_LOG"


def test_events_12_is_refused_before_any_other_defect_of_the_row() -> None:
    row = {k: v for k, v in _lane_row(event_id="evt-1").items() if k != "definition"}
    assert upcast(row, CTX).codes == (IssueCode.EVENTS_12_LOG,)


def test_strict_upcast_of_a_13_row_is_a_valid_cloudevent() -> None:
    # The #382 defect: strict upcast passed a 12.x row that validated, and a 13 row that did not.
    from spec_kitty_events.cloudevents import validate_cloudevent

    for row in (_lane_row(), _transport_row()):
        assert validate_cloudevent(upcast(row, CTX, strict=True).row) == []


# ------------------------------------------------------- operational facts (#379, #382)
def _fact_row(**overrides: Any) -> Dict[str, Any]:
    row: Dict[str, Any] = {
        "kind": "operational_fact",
        "event_id": "01J0000000000000000000FA01",
        "mission_id": MSN,
        "mission_slug": "041-demo",
        "wp_id": "WP01",
        "at": "2026-01-01T00:06:00+00:00",
        "actor": "claude",
        "fact_type": "landing",
        "payload": {"consolidation_id": "c-1", "content_revision": "3f2a9c1", "target": "main"},
    }
    row.update(overrides)
    return row


def test_an_operational_fact_row_maps_to_its_type() -> None:
    result = upcast(_fact_row(), CTX)
    assert result.mapped and result.form == "flat" and result.issues == ()
    assert result.row == {
        **_constants("wp.fact.recorded.v1"),
        "id": "01J0000000000000000000FA01",
        "source": f"/spec-kitty/missions/{MSN}",
        "time": "2026-01-01T00:06:00+00:00",
        "subject": "WP01",
        "missionid": MSN,
        "missionslug": "041-demo",
        "actor": "claude",
        "data": {
            "fact_type": "landing",
            "payload": {"consolidation_id": "c-1", "content_revision": "3f2a9c1", "target": "main"},
        },
    }


def test_a_fact_with_a_structured_actor_keeps_the_binding_whole() -> None:
    actor = {"role": "merger", "profile": None, "tool": "spec-kitty", "model": None}
    result = upcast(_fact_row(actor=actor), CTX)
    assert result.row["actor"] == "spec-kitty" and result.row["data"]["actorbinding"] == actor


def test_a_fact_row_without_its_mission_is_named() -> None:
    row = {k: v for k, v in _fact_row().items() if k != "mission_id"}
    assert upcast(row, CTX).codes == (IssueCode.MISSING_MEMBER,)


def _journal_step(mission_id: Any = MSN) -> Dict[str, Any]:
    """A NextStepIssued run-journal row as Core writes it for 13.0.0 (#402)."""
    return {
        "event_id": "01J0000000000000000000F022",
        "row_version": 1,
        "event_type": "NextStepIssued",
        "timestamp": "2026-01-01T00:00:00+00:00",
        "payload": {
            "run_id": "run-1",
            "step_id": "report",
            "agent_id": "claude",
            "actor": {"actor_id": "claude", "actor_type": "llm"},
            "mission_id": mission_id,
            "mission_slug": None,
            "definition": {"marker": "ungoverned"},
            "from_step": "assess",
            "event": "sufficient",
        },
    }


def test_a_mission_level_row_names_its_mission_and_keeps_it_in_data() -> None:
    # #402: payload mission_id gives missionid and the source; no context is needed.
    from spec_kitty_events.cloudevents import validate_cloudevent

    result = upcast(_journal_step())
    assert result.outcome == "mapped", result.codes
    assert result.row["missionid"] == MSN
    assert result.row["source"] == f"/spec-kitty/missions/{MSN}"
    assert result.row["data"]["mission_id"] == MSN
    assert validate_cloudevent(result.row, profile="read") == []


def test_payload_mission_id_must_agree_with_the_context() -> None:
    assert upcast(_journal_step(), CTX).outcome == "mapped"
    other = UpcastContext(missionid="01J0000000000000000000MSN2")
    result = upcast(_journal_step(), other)
    assert result.codes == (IssueCode.MISSION_ID_CONFLICT,)


def test_payload_mission_id_must_agree_with_the_aggregate() -> None:
    created: Dict[str, Any] = {
        "event_id": "01J0000000000000000000F007",
        "event_type": "MissionCreated",
        "aggregate_id": MSN,
        "aggregate_type": "Mission",
        "schema_version": "5.0.0",
        "timestamp": "2026-01-01T00:00:00+00:00",
        "payload": {"mission_id": MSN, "definition": {"marker": "ungoverned"}},
    }
    assert upcast(created).outcome == "mapped"
    created["payload"]["mission_id"] = "01J0000000000000000000MSN2"
    assert upcast(created).codes == (IssueCode.MISSION_ID_CONFLICT,)


def test_a_mission_level_row_has_no_project_scoped_fallback() -> None:
    # An Events 12-style null mission_id and no context: a run-journal row has no aggregate
    # to fall back to, so it is not mapped; the persisted form requires missionid anyway.
    result = upcast(_journal_step(mission_id=None), UpcastContext(projectuuid=PRJ))
    assert result.codes == (IssueCode.MISSION_ID_MISSING,)


def _decision_resolved(mission_id: Any = MSN) -> Dict[str, Any]:
    return {
        "event_id": "01J0000000000000000000F020",
        "at": "2026-01-01T00:00:00+00:00",
        "event_type": "DecisionPointResolved",
        "payload": {"mission_id": mission_id, "definition": {"marker": "ungoverned"}},
    }


def test_a_decision_row_names_its_mission_and_it_must_agree_with_the_context() -> None:
    # #402 (#427): the decision envelope carries no aggregate, so before 13.0.0 the Mission came
    # from the context alone; the payload's mission_id is now lifted to missionid, kept in data.
    result = upcast(_decision_resolved())
    assert result.outcome == "mapped", result.codes
    assert result.row["missionid"] == MSN and result.row["data"]["mission_id"] == MSN
    assert upcast(_decision_resolved(), CTX).outcome == "mapped"
    other = UpcastContext(missionid="01J0000000000000000000MSN2")
    assert upcast(_decision_resolved(), other).codes == (IssueCode.MISSION_ID_CONFLICT,)
    assert upcast(_decision_resolved("not-a-ulid"), CTX).codes == (IssueCode.INVALID_ID,)
