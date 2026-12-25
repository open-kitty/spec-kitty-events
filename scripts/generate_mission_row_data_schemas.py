#!/usr/bin/env python3
"""Generate (or check) the ``data`` schemas of the Mission-level row types (13.0.0, #402).

The typed payload models (``spec_kitty_events.mission_next`` and
``MissionCreatedPayload``) are the one authoritative representation of a Mission-level
row. The producer-contract form of each is derived from its model the way
``scripts/generate_fact_data_schema.py`` derives the fact row: self-contained (no
``$ref``), no ``title`` or ``default`` inside, patterns anchored with ``(?![\\s\\S])``.

Usage:
    uv run python scripts/generate_mission_row_data_schemas.py           # write
    uv run python scripts/generate_mission_row_data_schemas.py --check   # fail on drift
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any, Dict, Tuple, Type

from pydantic import BaseModel

sys.path.insert(0, str(Path(__file__).resolve().parent))

from generate_fact_data_schema import _inline  # noqa: E402

from spec_kitty_events import lifecycle as lc  # noqa: E402
from spec_kitty_events import mission_next as mn  # noqa: E402
from spec_kitty_events import producer_contract as pc  # noqa: E402

DATA = Path(pc.__file__).resolve().parent / "data"

#: name -> (payload model, what the row records)
TYPES: Dict[str, Tuple[Type[BaseModel], str]] = {
    "mission.created.v2": (lc.MissionCreatedPayload, "A Mission was created."),
    "run.started.v2": (mn.MissionRunStartedPayload, "A mission run started."),
    "run.step.issued.v2": (
        mn.NextStepIssuedPayload,
        "The runtime issued a step: a move of the Mission from from_step to step_id.",
    ),
    "run.step.autocompleted.v2": (
        mn.NextStepAutoCompletedPayload,
        "The runtime auto-completed a step.",
    ),
    "run.decision.requested.v2": (
        mn.DecisionInputRequestedPayload,
        "A run requested decision input.",
    ),
    "run.decision.answered.v2": (
        mn.DecisionInputAnsweredPayload,
        "A requested decision was answered.",
    ),
    "run.completed.v2": (
        mn.MissionRunCompletedPayload,
        "A mission run completed: the final move of the Mission, from from_step to no step.",
    ),
}
_NOTE = (
    " A Mission-level row (13.0.0, #402): it names its Mission and carries the definition "
    "it was made under. Derived from the payload model by "
    "scripts/generate_mission_row_data_schemas.py."
)


def build(name: str) -> Dict[str, Any]:
    """The ``data`` schema of one Mission-level row type, derived from its model."""
    model, what = TYPES[name]
    generated = model.model_json_schema()
    body = _inline({k: v for k, v in generated.items() if k != "$defs"}, generated.get("$defs", {}))
    body["description"] = what + _NOTE
    registry = pc.load_registry()
    head = {
        "$schema": "https://json-schema.org/draft/2020-12/schema",
        "$id": f"{registry['dataschema_base']}{name}",
        "title": f"{registry['type_prefix']}.{name} data",
    }
    return {**head, **{key: body[key] for key in sorted(body)}}


def render(name: str) -> str:
    return json.dumps(build(name), indent=2, ensure_ascii=False) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="fail if a committed file differs")
    args = parser.parse_args()
    drift = 0
    for name in TYPES:
        target = DATA / f"{name}.schema.json"
        wanted = render(name)
        if args.check:
            on_disk = target.read_text(encoding="utf-8") if target.exists() else ""
            if on_disk != wanted:
                print(f"{target.name} differs from what its payload model gives")
                drift = 1
            continue
        target.write_text(wanted, encoding="utf-8")
        print(f"wrote {target}")
    if args.check and not drift:
        print(f"{len(TYPES)} Mission-level data schemas in sync")
    return drift


if __name__ == "__main__":
    sys.exit(main())
