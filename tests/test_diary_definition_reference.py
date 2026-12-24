"""Referenced lane-transition rows in the status diary (spec-kitty-events#377, 13.0.0).

The replay goldens (``status-diary-referenced-*``) pin the folds; these tests pin the form boundary
a referenced row must meet and the 12.x boundary it must not move.
"""

from __future__ import annotations

import ast
import json
from itertools import permutations
from pathlib import Path
from typing import Any

import pytest

from spec_kitty_events.diary import (
    IMPLICIT_DEFINITION,
    DiaryError,
    StatusEvent,
    parse_diary,
    reduce,
)

DEFINITION = {
    "lifecycle_id": "research-inquiry",
    "definition_ref": "kitty-specs/044-crossroads/mission-type/",
    "revision": "sha256:00ff",
}


def _row(from_lane: str | None, to_lane: str, **extra: Any) -> dict[str, Any]:
    row: dict[str, Any] = {
        "event_id": "01JRSRCH000000000000000001",
        "mission_slug": "044-research-inquiry",
        "wp_id": "WP01",
        "from_lane": from_lane,
        "to_lane": to_lane,
        "at": "2026-12-24T10:00:00+00:00",
        "actor": "claude",
        "force": False,
        "execution_mode": "worktree",
    }
    row.update(extra)
    return row


def test_an_open_state_without_definition_is_still_refused() -> None:
    """A 12.x row keeps the closed ``Lane``: the #377 failure stays a failure without a reference."""
    with pytest.raises(DiaryError, match="'open' is not a valid Lane"):
        reduce([_row("open", "investigating")])


def test_a_referenced_open_state_parses_as_written() -> None:
    (event,) = parse_diary([_row("open", "investigating", definition=DEFINITION)]).transitions
    assert (event.from_lane, event.to_lane) == ("open", "investigating")
    assert type(event.to_lane) is str
    assert event.definition is not None and event.definition.to_dict() == DEFINITION


def test_a_referenced_row_round_trips_and_a_12x_row_gains_no_key() -> None:
    referenced = _row("open", "investigating", definition=DEFINITION)
    assert StatusEvent.from_dict(referenced).to_dict()["definition"] == DEFINITION
    assert "definition" not in StatusEvent.from_dict(_row("planned", "claimed")).to_dict()


@pytest.mark.parametrize(
    "definition",
    [
        "research-inquiry",
        {k: v for k, v in DEFINITION.items() if k != "revision"},
        {**DEFINITION, "extra": "x"},
        {**DEFINITION, "definition_ref": None},
        {**DEFINITION, "lifecycle_id": ""},
        {**DEFINITION, "revision": " sha256:00ff"},
        {**DEFINITION, "revision": 7},
        {**DEFINITION, "definition_ref": "kitty-specs/\x00/"},
    ],
    ids=[
        "not-an-object",
        "missing-key",
        "extra-key",
        "null-ref-is-the-implicit-reference",
        "empty",
        "surrounding-whitespace",
        "not-a-string",
        "control-character",
    ],
)
def test_a_malformed_definition_is_refused(definition: Any) -> None:
    with pytest.raises(DiaryError, match="definition"):
        reduce([_row("open", "investigating", definition=definition)])


@pytest.mark.parametrize(
    ("member", "value"),
    [
        ("from_lane", ""),
        ("to_lane", "in review"),
        ("to_lane", "accepted\n"),
        ("to_lane", None),
        ("from_lane", 3),
        ("event_id", None),
        ("at", None),
    ],
)
def test_a_malformed_referenced_member_is_refused(member: str, value: Any) -> None:
    with pytest.raises(DiaryError):
        row = _row("open", "investigating", definition=DEFINITION)
        row[member] = value
        reduce([row])


def test_the_implicit_reference_is_fixed() -> None:
    assert IMPLICIT_DEFINITION.to_dict() == {
        "lifecycle_id": "spec-kitty-incumbent-lanes",
        "definition_ref": None,
        "revision": "events-12",
    }


def test_name_keyed_slot_rules_do_not_run_on_a_referenced_row() -> None:
    """``planned -> claimed`` under a definition writes no claim slot; an ``in_review`` exit no verdict."""
    seed_wp01 = _row(None, "planned", definition=DEFINITION, event_id="01JRSRCH000000000000000003")
    claim = _row(
        "planned",
        "claimed",
        definition=DEFINITION,
        at="2026-12-24T10:01:00+00:00",
        policy_metadata={"agent": "claude", "shell_pid": 1, "shell_pid_created_at": "x"},
    )
    seed_wp02 = _row(
        None,
        "in_review",
        definition=DEFINITION,
        event_id="01JRSRCH000000000000000004",
        wp_id="WP02",
    )
    exit_review = _row(
        "in_review",
        "planned",
        definition=DEFINITION,
        event_id="01JRSRCH000000000000000002",
        wp_id="WP02",
        at="2026-12-24T10:01:00+00:00",
    )
    reduced = reduce([seed_wp01, claim, seed_wp02, exit_review]).to_dict()
    assert "anomalies" not in reduced
    state = reduced["work_packages"]
    assert (state["WP01"]["lane"], state["WP02"]["lane"]) == ("claimed", "planned")
    assert not {"agent", "shell_pid", "shell_pid_created_at"} & set(state["WP01"])
    assert "review_result" not in state["WP02"]


def test_a_referenced_verdict_lands_as_written() -> None:
    verdict = {"reviewer": "r", "verdict": "accepted", "reference": "review-cycle://1"}
    row = _row(None, "accepted", definition=DEFINITION, review_result=verdict)
    state = reduce([row]).to_dict()["work_packages"]["WP01"]
    assert state["review_result"]["verdict"] == "accepted"


def test_a_continuous_referenced_log_reports_nothing_and_keeps_the_snapshot_shape() -> None:
    state = reduce([_row(None, "proposed", definition=DEFINITION)]).to_dict()
    assert "anomalies" not in state
    assert state["summary"]["proposed"] == 1


def test_a_null_from_lane_is_no_state_held() -> None:
    """``from_lane: null`` opens a WP's referenced history; later, it is discontinuous."""
    first = _row(None, "proposed", definition=DEFINITION)
    again = _row(
        None,
        "proposed",
        definition=DEFINITION,
        event_id="01JRSRCH000000000000000009",
        at="2026-12-24T10:05:00+00:00",
    )
    state = reduce([first, again]).to_dict()
    assert state["work_packages"]["WP01"]["last_event_id"] == first["event_id"]
    assert [(a["event_id"], a["lane_in_force"]) for a in state["anomalies"]] == [
        (again["event_id"], "proposed")
    ]
    assert StatusEvent.from_dict(first).to_dict()["from_lane"] is None


def test_a_12x_row_still_refuses_a_null_from_lane() -> None:
    with pytest.raises(DiaryError):
        reduce([_row(None, "planned")])


def test_no_module_imports_charter() -> None:
    """#377 acceptance: no module of Events imports or calls Charter (wayfinder ADR-0008 §7)."""
    package = Path(__file__).resolve().parents[1] / "src" / "spec_kitty_events"
    offenders = []
    for path in package.rglob("*.py"):
        for node in ast.walk(ast.parse(path.read_text(encoding="utf-8"))):
            names: list[str] = []
            if isinstance(node, ast.Import):
                names = [alias.name for alias in node.names]
            elif isinstance(node, ast.ImportFrom) and node.module:
                names = [node.module]
            offenders += [f"{path.name}: {n}" for n in names if "charter" in n.lower()]
    assert offenders == []


def test_duplicates_in_the_continuity_region_are_order_independent_and_reported() -> None:
    """An unreferenced duplicate after a WP's first referenced row follows the referenced rule."""
    start = _row(None, "planned", definition=DEFINITION, event_id="01JRSRCH00000000000000000A")
    late = {"event_id": "01JRSRCH00000000000000000B", "at": "2026-12-24T10:02:00+00:00"}
    claimed, blocked = _row("planned", "claimed", **late), _row("planned", "blocked", **late)
    other_wp = [
        _row(None, "x", definition=DEFINITION, event_id="01JRSRCH00000000000000000C", wp_id="WP02"),
        _row(None, "y", definition=DEFINITION, event_id="01JRSRCH00000000000000000C", wp_id="WP02"),
    ]
    rows = [start, claimed, blocked, *other_wp]
    outputs = {json.dumps(reduce(order).to_dict(), sort_keys=True) for order in permutations(rows)}
    assert len(outputs) == 1
    state = reduce(rows).to_dict()
    assert [a["reason"] for a in state["anomalies"]] == ["duplicate_event_id_disagrees"] * 2
