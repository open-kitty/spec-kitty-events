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

from spec_kitty_events.conformance.loader import load_replay_stream
from spec_kitty_events.diary import DiaryError, reduce

GOLDEN = "status-diary-referenced-operational-facts"


def _facts() -> list[dict[str, Any]]:
    return [r for r in load_replay_stream(GOLDEN) if r.get("kind") == "operational_fact"]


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
        ("admission", lambda f: f.update(fact_type="verdict")),
        ("admission", lambda f: f["payload"].update(decision="maybe")),
        ("admission", lambda f: f["payload"]["basis"].update(kind="gut-feeling")),
        ("admission", lambda f: f["payload"].pop("content_sha")),
        ("admission", lambda f: f["payload"].update(extra="x")),
        ("admission", lambda f: f.update(event_id="not-a-ulid")),
        ("admission", lambda f: f.update(at="yesterday")),
        ("admission", lambda f: f.pop("mission_id")),
        ("admission", lambda f: f.update(actor="")),
        ("contribution_boundary", lambda f: f["payload"].update(contribution_id="")),
        ("landing", lambda f: f["payload"].pop("target_sha")),
        ("progression_outcome", lambda f: f.pop("definition")),
        ("progression_outcome", lambda f: f["payload"]["transition"].update(to="in review")),
        ("progression_outcome", lambda f: f["payload"]["guard_outcomes"][0].update(result="ok")),
    ],
)
def test_a_malformed_fact_is_refused_by_the_model_and_the_schema(
    fact_type: str, mutate: Any
) -> None:
    row = _fact(fact_type)
    mutate(row)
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


def test_every_golden_fact_row_is_valid_against_the_published_schema() -> None:
    validator = _schema_validator()
    for row in _facts():
        assert validator.is_valid(row), list(validator.iter_errors(row))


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
    assert sum(len(v) for v in state["operational_facts"].values()) == 8
