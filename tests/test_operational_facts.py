"""Operational-fact rows in the status diary (spec-kitty-events#379, 13.0.0).

The replay golden ``status-diary-referenced-operational-facts`` pins the fold; these tests pin the
form boundary, the agreement of the published schema with the model, and that facts move no lane.
"""

from __future__ import annotations

import copy
import json
from importlib import resources
from typing import Any

import jsonschema
import pytest
from pydantic import ValidationError

from spec_kitty_events.conformance.loader import load_replay_stream
from spec_kitty_events.diary import DiaryError, reduce
from spec_kitty_events.operational_fact import OperationalFactRow

GOLDEN = "status-diary-referenced-operational-facts"


def _facts() -> list[dict[str, Any]]:
    return [r for r in load_replay_stream(GOLDEN) if r.get("kind") == "operational_fact"]


def _lanes() -> list[dict[str, Any]]:
    """The golden's lane rows, which its facts' ``lane_event_id`` values name."""
    return [r for r in load_replay_stream(GOLDEN) if r.get("kind") is None]


def _fact(fact_type: str) -> dict[str, Any]:
    return copy.deepcopy(next(f for f in _facts() if f["fact_type"] == fact_type))


def _schema_validator() -> jsonschema.Draft202012Validator:
    text = (
        resources.files("spec_kitty_events.schemas")
        .joinpath("operational_fact_row.schema.json")
        .read_text(encoding="utf-8")
    )
    return jsonschema.Draft202012Validator(json.loads(text))


def _refused(row: dict[str, Any]) -> None:
    with pytest.raises(DiaryError, match="operational_fact"):
        reduce([row])


@pytest.mark.parametrize(
    ("fact_type", "mutate"),
    [
        ("admission", lambda f: f["payload"].pop("decision")),
        ("admission", lambda f: f.update(event_id="not-a-ulid")),
        ("admission", lambda f: f.update(at="yesterday")),
        ("admission", lambda f: f.update(at="2026-13-45T25:61:61Z")),
        ("admission", lambda f: f.pop("mission_id")),
        ("admission", lambda f: f.update(actor="")),
        ("admission", lambda f: f.update(wp_id="\u200b")),
        ("admission", lambda f: f["payload"].update(lane_event_id=" ")),
        ("contribution_boundary", lambda f: f["payload"].update(contribution_id="")),
        ("landing", lambda f: f["payload"].pop("consolidation_id")),
        ("progression_outcome", lambda f: f.pop("definition")),
        ("progression_outcome", lambda f: f["definition"].update(revision=" r")),
        ("progression_outcome", lambda f: f["payload"]["transition"].update(to="in review")),
        ("admission", lambda f: f["payload"].update(decision=5)),
        ("admission", lambda f: f["payload"].update(decision=None)),
        ("admission", lambda f: f["payload"].update(decision=["admit"])),
        ("admission", lambda f: f["payload"].update(decision="")),
        ("progression_outcome", lambda f: f["payload"].update(result=1)),
        ("progression_outcome", lambda f: f["payload"]["guard_outcomes"][0].update(result=None)),
    ],
)
def test_a_malformed_fact_cannot_be_read_and_the_schema_refuses_it(
    fact_type: str, mutate: Any
) -> None:
    """What still refuses the whole log under tolerant reading: a malformed member it knows."""
    row = _fact(fact_type)
    mutate(row)
    _refused(row)
    assert not _schema_validator().is_valid(row)


@pytest.mark.parametrize(
    ("fact_type", "mutate", "reason"),
    [
        ("admission", lambda f: f.update(fact_type="verdict"), "fact_type_unknown"),
        ("admission", lambda f: f["payload"].update(decision="defer"), "value_unknown"),
        (
            "progression_outcome",
            lambda f: f["payload"]["guard_outcomes"][0].update(result="waived"),
            "value_unknown",
        ),
        ("admission", lambda f: f["payload"].update(extra="x"), None),
        ("admission", lambda f: f.update(added_later={"a": 1}), None),
    ],
)
def test_a_producer_is_held_strictly_and_a_reader_reads_tolerantly(
    fact_type: str, mutate: Any, reason: str | None
) -> None:
    """The Operator's decision of 24 Dec 2026: strict for producers, tolerant for readers."""
    row = _fact(fact_type)
    mutate(row)
    with pytest.raises(ValidationError):
        OperationalFactRow.model_validate(row)
    assert not _schema_validator().is_valid(row)
    state = reduce([*_lanes(), row]).to_dict()
    reported = [a["reason"] for a in state.get("anomalies", [])]
    assert reported == ([reason] if reason else [])
    recorded = state.get("operational_facts", {}).get(row["wp_id"], [])
    if reason == "fact_type_unknown":
        assert recorded == []
    else:
        assert [r["event_id"] for r in recorded] == [row["event_id"]]
        assert "extra" not in recorded[0]["payload"] and "added_later" not in recorded[0]


def test_an_unknown_value_is_recorded_as_written() -> None:
    row = _fact("admission")
    row["payload"]["decision"] = "defer"
    state = reduce([*_lanes(), row]).to_dict()
    assert state["operational_facts"]["WP01"][0]["payload"]["decision"] == "defer"
    assert state["anomalies"][0]["path"] == "payload.decision"


def test_basis_kind_is_opaque() -> None:
    row = _fact("admission")
    row["payload"]["basis"]["kind"] = "editor_approval"
    OperationalFactRow.model_validate(row)
    assert _schema_validator().is_valid(row)
    assert "anomalies" not in reduce([*_lanes(), row]).to_dict()


def test_facts_order_by_at_before_event_id() -> None:
    """A smaller id with a later ``at`` sorts after: the record's order is ``(at, event_id)``."""
    first = _fact("contribution_boundary")
    later = copy.deepcopy(first)
    first["event_id"], first["at"] = "01JQPFT0000000000000000Z09", "2026-12-24T10:00:00+00:00"
    later["event_id"], later["at"] = "01JQPFT0000000000000000Z01", "2026-12-24T11:00:00+00:00"
    later["payload"]["contribution_id"] = "WP01-c9"
    for rows in ([first, later], [later, first]):
        recorded = reduce(rows).to_dict()["operational_facts"]["WP01"]
        assert [r["event_id"] for r in recorded] == [first["event_id"], later["event_id"]]


@pytest.mark.parametrize(
    "actor",
    [
        {"role": "r", "profile": "p", "tool": "t", "model": None, "profile_source": "bogus"},
        {"role": "r", "profile": None, "tool": "t", "model": None, "profile_source": "flag"},
        {"role": "r", "profile": "p", "tool": "t", "model": None, "profile_source": None},
    ],
)
def test_the_schema_holds_the_profile_source_rule(actor: dict[str, Any]) -> None:
    row = _fact("landing")
    row["actor"] = actor
    _refused(row)
    assert not _schema_validator().is_valid(row)


def test_progression_lane_row_rules_are_reported_not_refused() -> None:
    """A taken outcome naming no lane row, or a refused one naming one, is an anomaly."""
    taken = copy.deepcopy(next(f for f in _facts() if f["payload"].get("result") == "taken"))
    taken["payload"].pop("lane_event_id")
    refused = copy.deepcopy(next(f for f in _facts() if f["payload"].get("result") == "refused"))
    refused["payload"]["lane_event_id"] = "01JQPFT0000000000000000W01"
    validator = _schema_validator()
    assert validator.is_valid(taken) and validator.is_valid(refused)
    reasons = {
        (a["event_id"], a["reason"]) for a in reduce([taken, refused]).to_dict()["anomalies"]
    }
    assert (taken["event_id"], "taken_without_lane_event_id") in reasons
    assert (refused["event_id"], "refused_with_lane_event_id") in reasons


@pytest.mark.parametrize("actor", [None, 5, True, [1], "  ", {"a": 1}])
def test_attribution_is_never_coerced(actor: Any) -> None:
    row = _fact("landing")
    row["actor"] = actor
    _refused(row)
    assert not _schema_validator().is_valid(row)


def test_a_structured_actor_is_kept_as_written() -> None:
    row = _fact("landing")
    row["actor"] = {"role": "implementer", "profile": "ivan", "tool": "claude", "model": None}
    assert _schema_validator().is_valid(row)
    kept = reduce([row]).to_dict()["operational_facts"]["WP01"][0]
    assert kept["actor"] == row["actor"]


def test_guard_blocking_is_a_strict_boolean() -> None:
    row = _fact("progression_outcome")
    row["payload"]["guard_outcomes"][0]["blocking"] = "yes"
    _refused(row)
    assert not _schema_validator().is_valid(row)


def test_a_fact_sharing_an_id_with_a_lane_row_is_reported() -> None:
    lane = next(r for r in load_replay_stream(GOLDEN) if r.get("kind") is None)
    row = _fact("landing")
    row["event_id"] = lane["event_id"]
    anomalies = reduce([lane, row]).to_dict()["anomalies"]
    assert [a["reason"] for a in anomalies] == ["event_id_shared_with_lane_row"]


#: The golden's WP03 rows pin tolerant reading: what a later producer may write, which this
#: release's producers may not.
TOLERANT_WP = "WP03"


def test_every_golden_producer_row_is_valid_against_the_published_schema() -> None:
    validator = _schema_validator()
    for row in _facts():
        if row["wp_id"] != TOLERANT_WP:
            assert validator.is_valid(row), list(validator.iter_errors(row))


def test_the_golden_tolerant_rows_are_outside_the_producer_schema() -> None:
    validator = _schema_validator()
    tolerant = [row for row in _facts() if row["wp_id"] == TOLERANT_WP]
    assert len(tolerant) == 3
    assert not any(validator.is_valid(row) for row in tolerant)


def test_facts_move_no_lane_and_no_marker() -> None:
    rows = load_replay_stream(GOLDEN)
    lanes_only = [r for r in rows if r.get("kind") != "operational_fact"]
    with_facts, without = reduce(rows).to_dict(), reduce(lanes_only).to_dict()
    for key in ("work_packages", "summary", "event_count", "last_event_id", "materialized_at"):
        assert with_facts[key] == without[key]
    assert "operational_facts" not in without


def test_a_log_of_facts_alone_reduces() -> None:
    state = reduce(_facts()).to_dict()
    assert state["work_packages"] == {}
    assert sum(len(v) for v in state["operational_facts"].values()) == 10


def test_a_log_of_unknown_fact_types_alone_reports_them() -> None:
    """Reported and not recorded, even when nothing else is in the log."""
    row = _fact("admission")
    row["fact_type"] = "admision"
    state = reduce([row]).to_dict()
    assert [a["reason"] for a in state["anomalies"]] == ["fact_type_unknown"]
    assert "operational_facts" not in state
