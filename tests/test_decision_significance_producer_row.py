"""The ``run.significance.evaluated.v2`` producer row and the package payload agree.

Until 13.0.0 the ``.v1`` row mirrored core's emitted shape and differed from the package on
``actor.actor_id``: the row allowed it null or absent, the package refused that (ruling R2).
Since 13.0.0 (#402, #428) the row is a Mission-level row whose data schema is derived from
:class:`SignificanceEvaluatedPayload` (``scripts/generate_mission_row_data_schemas.py``), and
the row keeps its ``.v1`` openness (Operator ruling of 26 Dec 2026, "Keep optional"): R2 is
withdrawn from the package, so both accept a null, empty or absent ``actor_id``, as core emits
it. Requiring it again waits on core (#131, open). ``actor_type`` stays required in both.
"""

from __future__ import annotations

import copy
import json
from pathlib import Path
from typing import Any, Dict

import pytest
from jsonschema import Draft202012Validator

import spec_kitty_events
from spec_kitty_events.conformance import validate_event
from spec_kitty_events.producer_contract import data_schema

PKG = Path(spec_kitty_events.__file__).parent
ROWS = PKG / "producer_contract" / "fixtures" / "rows"
ROW_NAME = "run.significance.evaluated.v2"


def _row_data(path: Path) -> Dict[str, Any]:
    data: Dict[str, Any] = json.loads(path.read_text())["input"]["data"]
    return data


def _valid_rows() -> list[Path]:
    return sorted((ROWS / "valid").glob(f"{ROW_NAME}*.json"))


def test_there_is_a_valid_row_to_check() -> None:
    assert _valid_rows()


@pytest.mark.parametrize("path", _valid_rows(), ids=lambda p: p.name)
def test_a_valid_row_is_a_valid_payload(path: Path) -> None:
    data = {k: v for k, v in _row_data(path).items() if k != "idempotency_key"}
    assert validate_event(data, "SignificanceEvaluated").valid


@pytest.mark.parametrize("path", _valid_rows(), ids=lambda p: p.name)
def test_an_unattributed_actor_is_accepted_by_the_row_and_the_package(path: Path) -> None:
    row = Draft202012Validator(data_schema(ROW_NAME))
    for actor_id in (None, ""):
        data = copy.deepcopy(_row_data(path))
        data["actor"]["actor_id"] = actor_id
        assert row.is_valid(data)
        assert validate_event(_payload(data), "SignificanceEvaluated").valid
    data = copy.deepcopy(_row_data(path))
    del data["actor"]["actor_id"]
    assert row.is_valid(data)
    assert validate_event(_payload(data), "SignificanceEvaluated").valid


@pytest.mark.parametrize("path", _valid_rows(), ids=lambda p: p.name)
def test_an_actor_without_its_type_is_refused_by_the_row_and_the_package(path: Path) -> None:
    row = Draft202012Validator(data_schema(ROW_NAME))
    data = copy.deepcopy(_row_data(path))
    del data["actor"]["actor_type"]
    assert not row.is_valid(data)
    assert not validate_event(_payload(data), "SignificanceEvaluated").valid


def _payload(data: Dict[str, Any]) -> Dict[str, Any]:
    return {k: v for k, v in data.items() if k != "idempotency_key"}
