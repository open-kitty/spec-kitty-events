#!/usr/bin/env python3
"""Generate (or check) the ``wp.fact.recorded.v1`` data schema of the producer contract.

The operational-fact models (``spec_kitty_events.operational_fact``, #379) are the one
authoritative representation of a fact row. The CloudEvents ``data`` of a fact
(spec-kitty-events#382) is that row without the members the registry lifts into
attributes (``event_id``, ``at``, ``mission_id``, ``mission_slug``, ``wp_id``,
``actor``) and without the ``kind`` discriminator, which the type replaces; a
structured actor rides whole in ``actorbinding``, as on the lane row. This script
derives the producer-contract form from the models: self-contained (no ``$ref``), no
``default``, patterns anchored with ``(?![\\s\\S])`` as every producer-contract pattern
is, and one ``if``/``then`` per ``fact_type`` for its payload and ``definition``.

Usage:
    uv run python scripts/generate_fact_data_schema.py           # write
    uv run python scripts/generate_fact_data_schema.py --check   # fail on drift
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from typing import Any, Dict, List

from spec_kitty_events import producer_contract as pc
from spec_kitty_events.operational_fact import OperationalFactRow

NAME = "wp.fact.recorded.v1"
TARGET = Path(pc.__file__).resolve().parent / "data" / f"{NAME}.schema.json"
#: Row members that are attributes of the CloudEvent (or, for ``kind``, its type).
_LIFTED = ("kind", "event_id", "at", "mission_id", "mission_slug", "wp_id", "actor")
_END = "(?![\\s\\S])"
#: ``$`` accepts a trailing newline in Python and Java; the contract's patterns never do.
_UNESCAPED_DOLLAR = re.compile(r"(?<!\\)\$")


def _inline(node: Any, defs: Dict[str, Any]) -> Any:
    """Resolve ``$ref``, drop ``title`` and ``default``, and re-anchor patterns."""
    if isinstance(node, list):
        return [_inline(item, defs) for item in node]
    if not isinstance(node, dict):
        return node
    if "$ref" in node:
        target = _inline(defs[node["$ref"].rsplit("/", 1)[1]], defs)
        extra = {k: v for k, v in node.items() if k != "$ref"}
        return {**target, **_inline(extra, defs)}
    out: Dict[str, Any] = {}
    for key, value in node.items():
        if key in ("title", "default"):
            continue
        if key == "pattern" and isinstance(value, str):
            value = _UNESCAPED_DOLLAR.sub(lambda _: _END, value)
        out[key] = (
            {k: _inline(v, defs) for k, v in value.items()}
            if key == "properties"
            else _inline(value, defs)
        )
    return out


def _fact_types(model: Dict[str, Any]) -> List[str]:
    return list(model["discriminator"]["mapping"])


def _key(variant: Dict[str, Any]) -> Dict[str, Any]:
    """The row's optional ``idempotency_key`` (#418), as data: its text form (a written key is never null)."""
    field = variant["properties"]["idempotency_key"]
    text = {name: value for name, value in field.items() if name not in ("title", "description")}
    return {**_inline(text, {}), "description": field["description"]}


def build() -> Dict[str, Any]:
    """The ``data`` schema of ``wp.fact.recorded.v1``, derived from the fact models."""
    model = OperationalFactRow.model_json_schema()
    defs = model["$defs"]
    variants = {
        fact_type: defs[ref.rsplit("/", 1)[1]]
        for fact_type, ref in model["discriminator"]["mapping"].items()
    }
    for variant in variants.values():
        assert set(_LIFTED) <= set(variant["properties"]), "a lifted member left the fact row"
        assert set(variant["properties"]) - set(_LIFTED) <= {
            "fact_type",
            "payload",
            "definition",
            "idempotency_key",
        }
    actor = _inline(next(iter(variants.values()))["properties"]["actor"], defs)
    structured = [option for option in actor["anyOf"] if option.get("type") == "object"]
    progression = variants["progression_outcome"]
    conditions: List[Dict[str, Any]] = []
    for fact_type, variant in variants.items():
        then: Dict[str, Any] = {
            "properties": {"payload": _inline(variant["properties"]["payload"], defs)}
        }
        if "definition" in variant.get("required", []):
            then["required"] = ["definition"]
        else:
            then["not"] = {"required": ["definition"]}
        conditions.append(
            {
                "if": {
                    "properties": {"fact_type": {"const": fact_type}},
                    "required": ["fact_type"],
                },
                "then": then,
            }
        )
    return {
        "$schema": "https://json-schema.org/draft/2020-12/schema",
        "$id": f"{pc.load_registry()['dataschema_base']}{NAME}",
        "title": f"{pc.load_registry()['type_prefix']}.{NAME} data",
        "type": "object",
        "properties": {
            "fact_type": {
                "type": "string",
                "enum": _fact_types(model),
                "description": "What the fact is about; it selects the payload's schema.",
            },
            "payload": {
                "type": "object",
                "description": "The typed payload of the fact_type (the allOf below).",
            },
            "definition": {
                **_inline(progression["properties"]["definition"], defs),
                "description": (
                    "The definition a progression was evaluated under "
                    "(progression_outcome only, and required there)."
                ),
            },
            "idempotency_key": _key(progression),
            "actorbinding": {
                "anyOf": structured,
                "description": "Structured actor, kept whole when the row's actor is an object.",
            },
        },
        "required": ["fact_type", "payload"],
        "additionalProperties": False,
        "allOf": conditions,
        "description": (
            "An operational fact about a work package, recorded as Core produced it "
            "(13.0.0, #379, #382): a status-diary row of kind operational_fact. "
            "The lifted members (event_id, at, mission_id, mission_slug, wp_id, actor) "
            "are context attributes, not data. Derived from "
            "spec_kitty_events.operational_fact by scripts/generate_fact_data_schema.py."
        ),
    }


def render() -> str:
    return json.dumps(build(), indent=2, ensure_ascii=False) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="fail if the committed file differs")
    args = parser.parse_args()
    wanted = render()
    if args.check:
        on_disk = TARGET.read_text(encoding="utf-8") if TARGET.exists() else ""
        if on_disk != wanted:
            print(f"{TARGET.name} differs from what the fact models give")
            return 1
        print(f"{TARGET.name} in sync")
        return 0
    TARGET.write_text(wanted, encoding="utf-8")
    print(f"wrote {TARGET}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
