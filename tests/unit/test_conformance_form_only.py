"""The conformance gate checks form, never lane legality (13.0.0, #394, #396).

``validate_event`` validates a payload against its model and its JSON Schema.
Since 13.0.0 it applies no lane-transition rule to a ``WPStatusChanged``
payload: Events is a ledger, and lifecycle legality is core's and the
Charter's. The model's own form rules still hold (``definition`` required,
open state names; ``force`` and ``reason`` are recorded as written), and every other event type
validates as before (core's ``MissionCreated`` check among them).
"""

from __future__ import annotations

import json
from importlib import resources
from typing import Any, Dict

import pytest

from spec_kitty_events.conformance.validators import validate_event
from spec_kitty_events.lifecycle import MISSION_CREATED


def _status_payload(from_lane: Any, to_lane: str, **overrides: Any) -> Dict[str, Any]:
    payload: Dict[str, Any] = {
        "mission_slug": "mission-test",
        "wp_id": "WP01",
        "definition": {
            "lifecycle_id": "software-dev",
            "definition_ref": "kitty-specs/mission-test/mission-type/",
            "revision": "sha256:00ff",
        },
        "from_lane": from_lane,
        "to_lane": to_lane,
        "actor": "user",
        "force": False,
        "execution_mode": "worktree",
    }
    payload.update(overrides)
    return payload


_EVIDENCE = {
    "repos": [{"repo": "r", "branch": "main", "commit": "abc123"}],
    "verification": [],
    "review": {"reviewer": "alice", "verdict": "approved"},
}


@pytest.mark.parametrize(
    "payload",
    [
        # Off core's 12.x edge graph, unforced.
        pytest.param(_status_payload("for_review", "planned"), id="for_review_to_planned"),
        pytest.param(
            _status_payload("for_review", "done", evidence=_EVIDENCE), id="for_review_to_done"
        ),
        # A 12.x guard (review_ref on a rewind) the package no longer applies.
        pytest.param(_status_payload("approved", "in_progress"), id="rewind_without_review_ref"),
        # A terminal-lane exit, unforced.
        pytest.param(_status_payload("done", "in_progress"), id="terminal_exit"),
        # 12.x record rules gone in #396: approved/done without evidence, a name outside Lane.
        pytest.param(_status_payload("in_review", "approved"), id="approved_without_evidence"),
        pytest.param(_status_payload("planned", "doing_it"), id="open_state_name"),
        # force and reason are recorded as written (Operator ruling, 2026-12-25).
        pytest.param(
            _status_payload("in_review", "planned", force=True, reason=" "),
            id="forced_without_reason",
        ),
    ],
)
def test_a_well_formed_record_passes_whatever_the_move(payload: Dict[str, Any]) -> None:
    result = validate_event(payload, "WPStatusChanged", strict=True)
    assert result.valid, (result.model_violations, result.schema_violations)
    assert not result.schema_check_skipped


@pytest.mark.parametrize(
    ("payload", "field"),
    [
        pytest.param(
            {k: v for k, v in _status_payload("planned", "claimed").items() if k != "definition"},
            "definition",
            id="without_definition",
        ),
        pytest.param(_status_payload("planned", "in review"), "to_lane", id="malformed_state_name"),
        pytest.param(_status_payload("planned", "claimed", extra=1), "extra", id="unknown_field"),
    ],
)
def test_the_form_rules_still_refuse(payload: Dict[str, Any], field: str) -> None:
    result = validate_event(payload, "WPStatusChanged", strict=True)
    assert not result.valid
    assert result.model_violations
    assert all(v.violation_type != "transition_rule" for v in result.model_violations)
    if field:
        assert any(v.field.startswith(field) for v in result.model_violations), [
            v.field for v in result.model_violations
        ]


def _fixture(path: str) -> Dict[str, Any]:
    text = (
        resources.files("spec_kitty_events.conformance")
        .joinpath("fixtures", *path.split("/"))
        .read_text(encoding="utf-8")
    )
    loaded: Dict[str, Any] = json.loads(text)
    return loaded


def test_mission_created_validates_strictly_as_core_calls_it() -> None:
    """Core checks a ``MissionCreated`` payload with ``validate_event(..., strict=True)``."""
    result = validate_event(
        _fixture("events/valid/mission_created.json"), MISSION_CREATED, strict=True
    )
    assert result.valid, (result.model_violations, result.schema_violations)
    assert not result.schema_check_skipped

    refused = validate_event(
        _fixture("lifecycle/invalid/mission_created_missing_mission_slug.json"),
        MISSION_CREATED,
        strict=True,
    )
    assert not refused.valid
    assert any(v.field == "mission_slug" for v in refused.model_violations)
    assert refused.schema_violations
