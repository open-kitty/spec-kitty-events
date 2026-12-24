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
    with pytest.raises(ValidationError, match="Input should be 'genesis'"):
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


def test_validate_transition_does_not_judge_a_referenced_payload() -> None:
    payload = StatusTransitionPayload.model_validate(
        _payload("investigating", "accepted", definition=DEFINITION)
    )
    result = validate_transition(payload)
    assert (result.valid, result.judged) == (True, False)
    assert validate_transition(
        StatusTransitionPayload.model_validate(_payload(None, "planned"))
    ).judged


def test_a_12x_payload_dumps_without_definition_and_keeps_its_lane_errors() -> None:
    assert (
        "definition"
        not in StatusTransitionPayload.model_validate(_payload(None, "planned")).model_dump()
    )
    with pytest.raises(ValidationError) as caught:
        StatusTransitionPayload.model_validate(_payload(None, "bogus", zzz=1))
    assert {(e["type"], e["loc"]) for e in caught.value.errors()} == {
        ("enum", ("to_lane",)),
        ("extra_forbidden", ("zzz",)),
    }


def test_two_referenced_writes_at_one_clock_keep_the_first_and_report_the_other() -> None:
    """Continuity is judged against the state held, not the concurrent group's snapshot."""
    first = _event(1, _payload(None, "proposed", definition=DEFINITION))
    a = _event(2, _payload("proposed", "investigating", definition=DEFINITION))
    b = _event(3, _payload("proposed", "rejected", definition=DEFINITION))
    b = b.model_copy(update={"lamport_clock": a.lamport_clock, "timestamp": a.timestamp})
    for events in ([first, a, b], [b, a, first]):
        reduced = reduce_status_events(events)
        assert reduced.wp_states["WP01"].current_lane == "investigating"
        assert [x.event_id for x in reduced.anomalies] == [b.event_id]


def test_a_disagreeing_referenced_duplicate_is_reported_whatever_the_order() -> None:
    kept = _event(1, _payload(None, "investigating", definition=DEFINITION))
    other = _event(1, _payload(None, "proposed", definition=DEFINITION))
    outcomes = {
        reduce_status_events(order).model_dump_json() for order in ([kept, other], [other, kept])
    }
    assert len(outcomes) == 1
    reduced = reduce_status_events([kept, other])
    assert [a.reason.split(":")[0] for a in reduced.anomalies] == ["duplicate_event_id_disagrees"]
