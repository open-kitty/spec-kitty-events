"""The ``run.decision.timeoutexpired.v2`` producer row and the package payload agree.

Until 13.0.0 the ``.v1`` row mirrored core's ``TimeoutExpiredPayload`` with two deliberate
differences from the package: ``actor_id`` (in ``actor`` and each ``escalation_targets``
item) could be null or absent (operator ruling R2 refuses that in the package), and
``raci_snapshot`` was an open object (the package types it as ``ResolvedRaciSnapshot``).
Since 13.0.0 (#402, #428) the row is a Mission-level row whose data schema is derived from
:class:`DecisionTimeoutExpiredPayload`, so both differences are gone: R2 holds in the row and
the snapshot is structured. The snapshot's provenance rules (``explicit`` needs an
``override_reason``; ``inferred`` needs an ``inferred_rule`` and no ``override_reason``) are
the model's; the data schema does not state them (a known gap, COMPATIBILITY.md).
"""

from __future__ import annotations

import copy
import json
from pathlib import Path
from typing import Any, Dict, List

import pytest
from jsonschema import Draft202012Validator

import spec_kitty_events
from spec_kitty_events.conformance import validate_event
from spec_kitty_events.producer_contract import data_schema

PKG = Path(spec_kitty_events.__file__).parent
ROWS = PKG / "producer_contract" / "fixtures" / "rows"
ROW_NAME = "run.decision.timeoutexpired.v2"
EVENT_TYPE = "DecisionTimeoutExpired"
BINDINGS = ("actor", "escalation_targets")


def _row() -> Draft202012Validator:
    return Draft202012Validator(data_schema(ROW_NAME))


def _row_data() -> List[Dict[str, Any]]:
    out = []
    for path in sorted((ROWS / "valid").glob(f"{ROW_NAME}*.json")):
        out.append(json.loads(path.read_text(encoding="utf-8"))["input"]["data"])
    assert out, "no valid fixture for the row"
    return out


def test_valid_rows_are_accepted_by_the_package() -> None:
    for data in _row_data():
        payload = {k: v for k, v in data.items() if k != "idempotency_key"}
        assert validate_event(payload, EVENT_TYPE).valid


@pytest.mark.parametrize("name", BINDINGS)
def test_null_actor_id_refused_by_row_and_package(name: str) -> None:
    data = copy.deepcopy(_row_data()[0])
    if name == "actor":
        data["actor"]["actor_id"] = None
    else:
        data["escalation_targets"] = [{"actor_type": "human", "actor_id": None}]
    assert not _row().is_valid(data)
    assert not validate_event(data, EVENT_TYPE).valid


def test_the_snapshot_is_structured_in_the_row() -> None:
    data = copy.deepcopy(_row_data()[0])
    data["raci_snapshot"] = {"anything": 1}
    assert not _row().is_valid(data)


@pytest.mark.parametrize("seconds", [0, -1])
def test_the_timeout_is_positive_in_the_row(seconds: int) -> None:
    data = copy.deepcopy(_row_data()[0])
    data["timeout_configured_seconds"] = seconds
    assert not _row().is_valid(data)
    assert not validate_event(data, EVENT_TYPE).valid
