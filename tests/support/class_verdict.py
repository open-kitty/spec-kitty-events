"""The class-taxonomy envelope verdict, shared by the pytest suite and the BDD scenarios (test-only).

Moved verbatim from ``tests/test_conformance_classes.py`` (spec-kitty-events#197) so that the
``envelope/`` scenarios under ``tests/scenarios/`` judge the class-taxonomy fixtures with the same
verdict as the conformance class test, not a copy of it. It is not part of the package: the
fixture-class names it dispatches on are test taxonomy, not public API (C-007).

:func:`envelope_verdict` runs its checks in a fixed order, and the first failing check decides
the code (``tests/test_class_taxonomy_support.py`` pins the order):

1. Wrapper must be a JSON object.
2. Required *Event* envelope fields must be present.
3. No forbidden legacy keys (recursive walk via
   :func:`spec_kitty_events.forbidden_keys.find_forbidden_keys`).
4. ``payload`` must be a JSON object.
5. The full envelope must validate against
   :class:`spec_kitty_events.models.Event`. A ``payload``-localised
   failure becomes ``PAYLOAD_SCHEMA_FAIL``; any other envelope-level
   failure becomes ``ENVELOPE_SHAPE_INVALID``.
6. The typed payload model (when known) must accept the inner payload
   — this catches payload-level rejections (e.g. ``extra='forbid'``,
   missing required fields, type mismatches).

So an input that lacks a required field *and* carries a forbidden key is refused as
``ENVELOPE_SHAPE_INVALID``, not ``FORBIDDEN_KEY``.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from pydantic import ValidationError as PydanticValidationError

from spec_kitty_events import (
    MISSION_CLOSED,
    MISSION_CREATED,
    MissionClosedPayload,
    MissionCreatedPayload,
    StatusTransitionPayload,
    WP_STATUS_CHANGED,
)
from spec_kitty_events.forbidden_keys import (
    FORBIDDEN_LEGACY_KEYS,
    find_forbidden_keys,
)
from spec_kitty_events.models import Event
from spec_kitty_events.validation_errors import (
    ValidationError,
    ValidationErrorCode,
)


@dataclass(frozen=True)
class VerdictOutcome:
    ok: bool
    error: ValidationError | None


_PAYLOAD_MODELS: dict[str, type] = {
    MISSION_CREATED: MissionCreatedPayload,
    MISSION_CLOSED: MissionClosedPayload,
    WP_STATUS_CHANGED: StatusTransitionPayload,
}

# Required envelope fields per the public Event model. We pre-check
# these so the wrapper can emit ENVELOPE_SHAPE_INVALID with a clear
# missing-fields list before Event.model_validate runs (which would
# emit a Pydantic-internal "Field required" error).
_REQUIRED_ENVELOPE_FIELDS: tuple[str, ...] = (
    "event_id",
    "event_type",
    "aggregate_id",
    "payload",
    "timestamp",
    "build_id",
    "node_id",
    "lamport_clock",
    "correlation_id",
    "project_uuid",
)


def _classify_pydantic_error(exc: PydanticValidationError) -> ValidationErrorCode:
    """Map a Pydantic Event-level error to a public ValidationErrorCode.

    Errors anchored at ``payload`` (or below) are payload schema
    failures; anything else is an envelope shape failure.
    """

    for err in exc.errors():
        loc = err.get("loc") or ()
        if loc and loc[0] == "payload":
            return ValidationErrorCode.PAYLOAD_SCHEMA_FAIL
    return ValidationErrorCode.ENVELOPE_SHAPE_INVALID


def envelope_verdict(envelope: Any) -> VerdictOutcome:
    """Validate a JSON-shape envelope against the package contract.

    Uses the real :class:`Event` model as the envelope source of truth.
    """

    # 1. Wrapper shape.
    if not isinstance(envelope, dict):
        return VerdictOutcome(
            ok=False,
            error=ValidationError(
                code=ValidationErrorCode.ENVELOPE_SHAPE_INVALID,
                message="envelope must be a JSON object",
                path=[],
                details={"actual_type": type(envelope).__name__},
            ),
        )

    # 2. Required envelope fields (pre-check so ENVELOPE_SHAPE_INVALID
    # surfaces a clean missing-fields list ahead of Pydantic).
    missing = [f for f in _REQUIRED_ENVELOPE_FIELDS if f not in envelope]
    if missing:
        return VerdictOutcome(
            ok=False,
            error=ValidationError(
                code=ValidationErrorCode.ENVELOPE_SHAPE_INVALID,
                message=f"envelope missing required fields: {missing!r}",
                path=[],
                details={"missing": missing},
            ),
        )

    # 3. Forbidden keys (recursive). Runs before Event.model_validate so
    # that a deeply nested or array-element forbidden key reports
    # FORBIDDEN_KEY rather than getting masked by a Pydantic
    # extra='forbid' rejection.
    first_forbidden = next(
        find_forbidden_keys(envelope, forbidden=FORBIDDEN_LEGACY_KEYS),
        None,
    )
    if first_forbidden is not None:
        return VerdictOutcome(ok=False, error=first_forbidden)

    # 4. Payload shape.
    payload = envelope["payload"]
    if not isinstance(payload, dict):
        return VerdictOutcome(
            ok=False,
            error=ValidationError(
                code=ValidationErrorCode.PAYLOAD_SCHEMA_FAIL,
                message="payload must be a JSON object",
                path=["payload"],
                details={"actual_type": type(payload).__name__},
            ),
        )

    event_type = envelope["event_type"]

    # 5. Real Event model validation. Public envelope SSOT.
    try:
        Event.model_validate(envelope)
    except PydanticValidationError as exc:
        code = _classify_pydantic_error(exc)
        return VerdictOutcome(
            ok=False,
            error=ValidationError(
                code=code,
                message=str(exc),
                path=["payload"] if code == ValidationErrorCode.PAYLOAD_SCHEMA_FAIL else [],
                details={"event_type": event_type},
            ),
        )

    # 6. Typed payload model (catches payload-level errors that Event
    # doesn't constrain because it carries `payload: Dict[str, Any]`).
    model = _PAYLOAD_MODELS.get(event_type)
    if model is not None:
        try:
            model(**payload)
        except Exception as exc:  # pydantic.ValidationError or similar
            return VerdictOutcome(
                ok=False,
                error=ValidationError(
                    code=ValidationErrorCode.PAYLOAD_SCHEMA_FAIL,
                    message=str(exc),
                    path=["payload"],
                    details={"event_type": event_type},
                ),
            )

    return VerdictOutcome(ok=True, error=None)


def class_verdict(fixture_class: str, input_obj: Any) -> VerdictOutcome:
    return envelope_verdict(input_obj)
