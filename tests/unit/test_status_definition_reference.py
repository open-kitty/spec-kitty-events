"""Referenced ``WPStatusChanged`` payloads (spec-kitty-events#377, 13.0.0).

A payload carrying ``definition`` has open state names and no lane-keyed rule; ``reduce_status_events``
folds a WP by continuity only from its first referenced payload on.
"""

from __future__ import annotations

import uuid
from datetime import datetime, timezone
from typing import Any

import pytest
from pydantic import ValidationError

from spec_kitty_events.models import Event
from spec_kitty_events.status import (
    WP_STATUS_CHANGED,
    Lane,
    StatusTransitionPayload,
    reduce_status_events,
    validate_transition,
)
from spec_kitty_events.zeitgeist_attrs import from_zeitgeist_attrs, to_zeitgeist_attrs

DEFINITION = {
    "lifecycle_id": "research-inquiry",
    "definition_ref": "architectural-research",
    "revision": "sha256:00ff",
}


def _payload(from_lane: Any, to_lane: Any, **extra: Any) -> dict[str, Any]:
    return {
        "mission_slug": "044-research-inquiry",
        "wp_id": extra.pop("wp_id", "WP01"),
        "from_lane": from_lane,
        "to_lane": to_lane,
        "actor": "claude",
        "execution_mode": "worktree",
        **extra,
    }


def _event(n: int, payload: dict[str, Any]) -> Event:
    return Event(
        event_id=f"01HV{n:022d}",
        event_type=WP_STATUS_CHANGED,
        aggregate_id=f"044-research-inquiry/{payload['wp_id']}",
        payload=StatusTransitionPayload.model_validate(payload).model_dump(),
        timestamp=datetime(2026, 12, 24, 10, n, tzinfo=timezone.utc),
        build_id="b",
        node_id="n",
        lamport_clock=n,
        project_uuid=uuid.UUID(int=1),
        correlation_id=f"01HV{n:022d}",
    )


def test_open_states_need_a_definition() -> None:
    with pytest.raises(ValidationError, match="not a Lane"):
        StatusTransitionPayload.model_validate(_payload("investigating", "accepted"))
    referenced = StatusTransitionPayload.model_validate(
        _payload("investigating", "accepted", definition=DEFINITION)
    )
    assert (referenced.from_lane, referenced.to_lane) == ("investigating", "accepted")
    assert type(referenced.to_lane) is str


def test_a_12x_payload_still_reads_lanes_and_aliases() -> None:
    payload = StatusTransitionPayload.model_validate(_payload("doing", "for_review"))
    assert (payload.from_lane, payload.to_lane) == (Lane.IN_PROGRESS, Lane.FOR_REVIEW)
    again = StatusTransitionPayload.model_validate(payload.model_dump())
    assert again == payload and again.definition is None


def test_no_lane_keyed_rule_applies_to_a_referenced_payload() -> None:
    """``done`` without evidence, out of a terminal lane, forced or not: valid under a definition."""
    for extra in ({}, {"force": True, "reason": "override"}):
        payload = StatusTransitionPayload.model_validate(
            _payload("done", "planned", definition=DEFINITION, **extra)
        )
        assert validate_transition(payload).valid
    unreferenced = StatusTransitionPayload.model_validate(_payload("done", "planned"))
    assert not validate_transition(unreferenced).valid


def test_force_still_needs_a_reason() -> None:
    with pytest.raises(ValidationError, match="reason"):
        StatusTransitionPayload.model_validate(
            _payload("open", "investigating", definition=DEFINITION, force=True)
        )


def test_referenced_payloads_fold_by_continuity_only() -> None:
    events = [
        _event(1, _payload(None, "proposed", definition=DEFINITION)),
        _event(2, _payload("proposed", "investigating", definition=DEFINITION)),
        _event(3, _payload("investigating", "challenged", definition=DEFINITION)),
        _event(4, _payload("challenged", "investigating", definition=DEFINITION)),
        _event(5, _payload("investigating", "accepted", definition=DEFINITION)),
        # Discontinuous, and forced: no exemption.
        _event(
            6,
            _payload("investigating", "rejected", definition=DEFINITION, force=True, reason="x"),
        ),
    ]
    reduced = reduce_status_events(events)
    state = reduced.wp_states["WP01"]
    assert state.current_lane == "accepted"
    assert state.definition is not None and state.definition.lifecycle_id == "research-inquiry"
    assert [(a.event_id, a.reason.split(":")[0]) for a in reduced.anomalies] == [
        (events[5].event_id, "discontinuous")
    ]
    assert state.model_dump()["definition"] == DEFINITION


def test_a_mixed_wp_switches_to_continuity_at_its_first_referenced_payload() -> None:
    events = [
        _event(1, _payload(None, "planned")),
        _event(2, _payload("planned", "claimed")),
        _event(3, _payload("claimed", "in_progress", definition=DEFINITION)),
        # After the switch a 12.x payload folds by continuity only: canceled -> planned,
        # terminal under the 12.x rules, is not refused.
        _event(4, _payload("in_progress", "canceled")),
        _event(5, _payload("canceled", "planned")),
    ]
    reduced = reduce_status_events(events)
    assert reduced.anomalies == []
    state = reduced.wp_states["WP01"]
    assert state.current_lane == Lane.PLANNED and state.definition is None


def test_a_12x_state_dumps_without_definition() -> None:
    reduced = reduce_status_events([_event(1, _payload(None, "planned"))])
    assert "definition" not in reduced.wp_states["WP01"].model_dump()


def test_a_referenced_payload_crosses_the_zeitgeist_codec() -> None:
    payload = StatusTransitionPayload.model_validate(
        _payload("investigating", "accepted", definition=DEFINITION)
    )
    event = _event(1, _payload("investigating", "accepted", definition=DEFINITION))
    attrs = to_zeitgeist_attrs(payload, event)
    assert attrs["to_lane"] == "accepted"
    assert attrs["definition.revision"] == DEFINITION["revision"]
    from_zeitgeist_attrs(WP_STATUS_CHANGED, attrs)
