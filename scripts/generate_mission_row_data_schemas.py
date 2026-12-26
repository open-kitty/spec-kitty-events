#!/usr/bin/env python3
"""Generate (or check) the ``data`` schemas of the Mission-level row types (13.0.0, #402).

The typed payload models (``spec_kitty_events.mission_next``, ``MissionCreatedPayload``
and, since the scope widening of 26 Dec (#427), the ten lifecycle-envelope payloads of
``spec_kitty_events.project_lifecycle`` and ``spec_kitty_events.lifecycle``, the four interview
decision payloads of ``spec_kitty_events.decisionpoint`` and, brought into #428, the three
run-journal payloads of ``spec_kitty_events.decision_significance`` and five more of
``spec_kitty_events.lifecycle``) are the one
authoritative representation of a Mission-level row. The producer-contract form of each is derived from its model the way
``scripts/generate_fact_data_schema.py`` derives the fact row: self-contained (no
``$ref``), no ``title`` or ``default`` inside, patterns anchored with ``(?![\\s\\S])``.

Each also has the optional ``idempotency_key`` (#418, #402): the key the Events write service stores
as a top-level member of every row of a keyed write, beside ``event_id``. It is no payload member, so
the payload models do not carry it; in the CloudEvent it is a ``data`` member, as on the lane row, and
the registry entry names it in ``legacy.data_members`` so the persisted line carries it in the envelope.
Its form is ``diary.IDEMPOTENCY_KEY_PATTERN``.

The ``Started`` rows of the three artifact phases also keep their local-only ``artifact_path``
(:data:`LOCAL_ONLY`): Core writes it, the payload models do not carry it, as in their ``.v1`` form.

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

from spec_kitty_events import decision_significance as ds  # noqa: E402
from spec_kitty_events import decisionpoint as dp  # noqa: E402
from spec_kitty_events import lifecycle as lc  # noqa: E402
from spec_kitty_events import mission_next as mn  # noqa: E402
from spec_kitty_events import producer_contract as pc  # noqa: E402
from spec_kitty_events import project_lifecycle as pl  # noqa: E402
from spec_kitty_events.diary import IDEMPOTENCY_KEY_PATTERN  # noqa: E402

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
    # the ten lifecycle-envelope types of the scope widening of 26 Dec (#427)
    "mission.specify.started.v2": (
        pl.SpecifyStartedPayload,
        "The specify phase of a Mission started.",
    ),
    "mission.specify.completed.v2": (
        pl.SpecifyCompletedPayload,
        "The specify phase of a Mission completed.",
    ),
    "mission.plan.started.v2": (pl.PlanStartedPayload, "The plan phase of a Mission started."),
    "mission.plan.completed.v2": (
        pl.PlanCompletedPayload,
        "The plan phase of a Mission completed.",
    ),
    "mission.tasks.started.v2": (pl.TasksStartedPayload, "The tasks phase of a Mission started."),
    "mission.tasks.completed.v2": (
        pl.TasksCompletedPayload,
        "The tasks phase of a Mission completed.",
    ),
    "wp.created.v2": (pl.WPCreatedPayload, "A work package was created."),
    "wp.reviewer.selfapproved.v2": (
        pl.ReviewerSelfApprovalPayload,
        "A work package was approved by its implementing actor after the intended reviewer failed.",
    ),
    "mission.reopened.v2": (
        lc.MissionReopenedPayload,
        "A merged or closed Mission was returned to an actionable state.",
    ),
    "mission.followup.recorded.v2": (
        lc.FollowUpRecordedPayload,
        "A follow-up commit or pull request was recorded against a Mission.",
    ),
    # the decision-envelope types of the scope widening of 26 Dec (#427)
    "decision.opened.v2": (
        dp.DecisionPointOpenedInterviewPayload,
        "A planning-interview decision point was opened.",
    ),
    "decision.resolved.v2": (
        dp.DecisionPointResolvedInterviewPayload,
        "A planning-interview decision point was resolved (since #428 resolved only: a deferral "
        "or a cancellation is its own row).",
    ),
    "decision.deferred.v2": (
        dp.DecisionPointDeferredPayload,
        "A decision point was deferred: its own row since #428 (one representation per fact).",
    ),
    "decision.canceled.v2": (
        dp.DecisionPointCanceledPayload,
        "A decision point was canceled: its own row since #428 (one representation per fact).",
    ),
    # the eight further Mission-scope types brought into #428 (Operator ruling of 26 Dec,
    # "Bring into #428"): three in the run journal, five in the lifecycle envelope; none moves
    # the Mission's position
    "run.significance.evaluated.v2": (
        ds.SignificanceEvaluatedPayload,
        "The significance of a decision was scored and routed.",
    ),
    "run.decision.timeoutexpired.v2": (
        ds.DecisionTimeoutExpiredPayload,
        "A decision exceeded its configured timeout window.",
    ),
    "run.decision.denied.v2": (
        ds.DecisionAuthorityDeniedPayload,
        "An actor was denied authority over a decision.",
    ),
    "mission.started.v2": (lc.MissionStartedPayload, "A Mission was started."),
    "mission.closed.v2": (lc.MissionClosedPayload, "A Mission was closed."),
    "mission.completed.v2": (lc.MissionCompletedPayload, "A Mission was completed."),
    "mission.cancelled.v2": (lc.MissionCancelledPayload, "A Mission was cancelled."),
    "mission.phase.entered.v2": (
        lc.PhaseEnteredPayload,
        "A Mission entered a phase (a phase is no step: the row moves no position).",
    ),
}

#: The artifact the phase opened: a member Core writes on the ``Started`` rows that the payload
#: models do not carry (local-only, as in the ``.v1`` data schemas).
_ARTIFACT_PATH = {
    "type": "string",
    "minLength": 1,
    "description": "Local-only: the artifact opened by this phase.",
}
LOCAL_ONLY: Dict[str, Dict[str, Any]] = {
    "mission.specify.started.v2": {"artifact_path": _ARTIFACT_PATH},
    "mission.plan.started.v2": {"artifact_path": _ARTIFACT_PATH},
    "mission.tasks.started.v2": {"artifact_path": _ARTIFACT_PATH},
}
_NOTE = (
    " A Mission-level row (13.0.0, #402): it names its Mission and carries the definition "
    "it was made under. Derived from the payload model by "
    "scripts/generate_mission_row_data_schemas.py."
)


#: The stored key of a keyed write (#418), as data: its text form (a written key is never null).
_KEY = {
    "type": "string",
    "pattern": IDEMPOTENCY_KEY_PATTERN.pattern,
    "description": (
        "The idempotency key the client sent with the write that produced the row, stored in the "
        "row by the Events write service (spec-kitty-events#418); absent when it sent none."
    ),
}


#: Text members whose model type is ``str`` but whose ``.v1`` data schema stated an RFC 3339 time:
#: the persisted form keeps that rule (the model takes the text Core writes, the schema its form).
TEXT_TIMESTAMPS: Dict[str, Tuple[str, ...]] = {
    "wp.reviewer.selfapproved.v2": ("timestamp",),
}


def _timestamp_patterns(node: Any, pattern: str) -> Any:
    """Give every ``date-time`` string the RFC 3339 pattern the ``.v1`` data schemas carried: the
    lifecycle envelope's ``timestamp`` pattern, one rule stated once (``format`` is an annotation
    to most validators, the write service's included)."""
    if isinstance(node, list):
        return [_timestamp_patterns(item, pattern) for item in node]
    if not isinstance(node, dict):
        return node
    out = {key: _timestamp_patterns(value, pattern) for key, value in node.items()}
    if out.get("format") == "date-time" and out.get("type") == "string":
        out["pattern"] = pattern
    return out


def build(name: str) -> Dict[str, Any]:
    """The ``data`` schema of one Mission-level row type, derived from its model."""
    model, what = TYPES[name]
    generated = model.model_json_schema()
    assert "idempotency_key" not in generated["properties"], "the payload model carries the key"
    for member, schema in LOCAL_ONLY.get(name, {}).items():
        assert member not in generated["properties"], f"the payload model carries {member}"
        generated["properties"][member] = dict(schema)
    for member in TEXT_TIMESTAMPS.get(name, ()):
        text = generated["properties"][member]
        generated["properties"][member] = {
            "description": text["description"],
            "format": "date-time",
            "type": "string",
        }
    generated["properties"]["idempotency_key"] = _KEY
    body = _inline({k: v for k, v in generated.items() if k != "$defs"}, generated.get("$defs", {}))
    body["description"] = what + _NOTE
    registry = pc.load_registry()
    timestamp = registry["legacy_shapes"]["lifecycle_envelope"]["members"]["timestamp"]
    body = _timestamp_patterns(body, timestamp["pattern"])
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
