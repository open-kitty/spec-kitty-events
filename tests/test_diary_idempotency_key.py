"""A row's optional ``idempotency_key`` (spec-kitty-events#418).

The Events write service stores the key a client sent with a write in every row that write produced, so
that a retry is recognised from the ledger alone. The member is optional on the three row kinds the
service writes (lane transition, annotation, operational fact): a reader carries it as written, a row
without it reads as before, and it never changes what the record holds.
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
from spec_kitty_events.diary import (
    IDEMPOTENCY_KEY_PATTERN,
    InnerStateChanged,
    StatusEvent,
    parse_diary,
    reduce,
)
from spec_kitty_events.operational_fact import OperationalFactRow, read_fact

KEY = "retry-7f3a.2026-12-25"
DEFINITION = {
    "lifecycle_id": "software-dev",
    "definition_ref": "charter:software-dev",
    "revision": "1",
}


def _lane(event_id: str, **extra: Any) -> dict[str, Any]:
    row: dict[str, Any] = {
        "event_id": event_id,
        "mission_slug": "m",
        "mission_id": "01J01000000000000000000001",
        "wp_id": "WP01",
        "from_lane": None,
        "to_lane": "claimed",
        "at": "2026-12-25T10:00:00+00:00",
        "actor": "claude",
        "force": False,
        "execution_mode": "worktree",
        "definition": DEFINITION,
    }
    row.update(extra)
    return row


def _annotation(**extra: Any) -> dict[str, Any]:
    row: dict[str, Any] = {
        "event_id": "01J0000000000000000000A001",
        "kind": "annotation",
        "wp_id": "WP01",
        "at": "2026-12-25T10:01:00+00:00",
        "actor": "claude",
        "delta": {"note": "hello"},
    }
    row.update(extra)
    return row


def _fact() -> dict[str, Any]:
    rows = load_replay_stream("status-diary-referenced-operational-facts")
    return copy.deepcopy(next(r for r in rows if r.get("fact_type") == "admission"))


def test_a_lane_row_and_an_annotation_carry_the_key_as_written_and_omit_it_when_absent() -> None:
    lane = StatusEvent.from_dict(_lane("01J0000000000000000000L001", idempotency_key=KEY))
    assert lane.idempotency_key == KEY
    assert lane.to_dict()["idempotency_key"] == KEY
    assert (
        "idempotency_key"
        not in StatusEvent.from_dict(_lane("01J0000000000000000000L002")).to_dict()
    )

    annotation = InnerStateChanged.from_dict(_annotation(idempotency_key=KEY))
    assert annotation.to_dict()["idempotency_key"] == KEY
    assert "idempotency_key" not in InnerStateChanged.from_dict(_annotation()).to_dict()


MALFORMED_KEYS = [7, None, ["k"], {"k": 1}, "", "has space", "x" * 129, "key\n"]


@pytest.mark.parametrize("value", MALFORMED_KEYS)
def test_a_key_that_is_not_text_of_the_published_form_is_no_key(value: Any) -> None:
    assert (
        StatusEvent.from_dict(
            _lane("01J0000000000000000000L001", idempotency_key=value)
        ).idempotency_key
        is None
    )
    assert InnerStateChanged.from_dict(_annotation(idempotency_key=value)).idempotency_key is None


@pytest.mark.parametrize("value", MALFORMED_KEYS)
def test_a_fact_row_with_a_malformed_key_reads_as_no_key_and_the_ledger_reads(
    value: Any,
) -> None:
    fact = _fact()
    fact["idempotency_key"] = value
    read, anomalies = read_fact(fact)
    assert read is not None
    assert "idempotency_key" not in read
    assert anomalies == []
    stream = parse_diary([_lane("01J0000000000000000000L001"), fact])
    assert len(stream.transitions) == 1
    assert len(stream.facts) == 1
    assert stream.facts[0].get("idempotency_key") is None


def test_a_fact_row_reads_a_well_formed_key_as_written() -> None:
    fact = _fact()
    fact["idempotency_key"] = KEY
    read, _ = read_fact(fact)
    assert read is not None and read["idempotency_key"] == KEY


def test_the_key_changes_nothing_the_record_holds() -> None:
    plain = [_lane("01J0000000000000000000L001"), _annotation()]
    keyed = [
        _lane("01J0000000000000000000L001", idempotency_key=KEY),
        _annotation(idempotency_key=KEY),
    ]
    assert reduce(keyed) == reduce(plain)
    assert len(parse_diary(keyed).transitions) == 1


def test_a_fact_row_takes_a_key_of_the_published_form_and_refuses_any_other() -> None:
    fact = _fact()
    fact["idempotency_key"] = KEY
    assert OperationalFactRow.model_validate(fact).to_dict()["idempotency_key"] == KEY
    schema = json.loads(
        resources.files("spec_kitty_events.schemas")
        .joinpath("operational_fact_row.schema.json")
        .read_text(encoding="utf-8")
    )
    jsonschema.Draft202012Validator(schema).validate(fact)
    for bad in ["", "has space", "x" * 129, "key\n", None, 7]:
        fact["idempotency_key"] = bad
        with pytest.raises(ValidationError):
            OperationalFactRow.model_validate(fact)
        # the published pattern ends in (?![\s\S]), so Python's jsonschema refuses "key\n" too
        with pytest.raises(jsonschema.ValidationError):
            jsonschema.Draft202012Validator(schema).validate(fact)
    assert IDEMPOTENCY_KEY_PATTERN.fullmatch("x" * 128)
    assert not IDEMPOTENCY_KEY_PATTERN.fullmatch("x" * 129)
    assert not IDEMPOTENCY_KEY_PATTERN.fullmatch("key\n")


def test_a_dumped_fact_row_validates_again_with_or_without_a_key() -> None:
    """#419: an absent key is left out of a full dump, so the dump is a row the model takes again."""
    for key in (None, KEY):
        fact = _fact()
        if key is not None:
            fact["idempotency_key"] = key
        row = OperationalFactRow.model_validate(fact)
        for dumped in (
            row.model_dump(),
            row.model_dump(mode="json"),
            json.loads(row.model_dump_json()),
        ):
            assert ("idempotency_key" in dumped) is (key is not None)
            assert OperationalFactRow.model_validate(dumped) == row
