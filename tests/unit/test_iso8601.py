"""spec-kitty-events#143: pins the private ISO-8601 shape-normalization
helper to exactly one implementation.

``retrospective.py`` and ``conformance/timestamp_semantics.py`` (and, until
13.0.0, ``strict.py``) each carried a byte-identical ~45-line copy of this
helper after spec-kitty-events#137. Consolidated into the private ``_iso8601``
module; each module re-exports it under its existing local name
(``_normalize_iso8601_shape``) so no consumer import path changes. This test
asserts both resolve to the *same function object*, so a future copy-paste at
either call site is caught immediately rather than silently drifting again.

The reshape matrix below (#135) was pinned in ``tests/unit/test_strict.py``
through the strict profile's parser; it moved here when the strict profile was
retired (13.0.0, #421), because the helper still serves both modules.
"""

from __future__ import annotations

from datetime import datetime

import pytest

from spec_kitty_events._iso8601 import normalize_iso8601_shape
from spec_kitty_events.conformance.timestamp_semantics import (
    _normalize_iso8601_shape as _timestamp_semantics_normalize,
)
from spec_kitty_events.retrospective import _normalize_iso8601_shape as _retrospective_normalize


def test_both_call_sites_resolve_to_the_same_function_object() -> None:
    assert _retrospective_normalize is normalize_iso8601_shape
    assert _timestamp_semantics_normalize is normalize_iso8601_shape


def test_shared_helper_still_reshapes_basic_format_with_fractional_seconds() -> None:
    """Smoke test on the shared helper directly."""
    assert (
        normalize_iso8601_shape("20260825T090000.123456789Z") == "2026-08-25T09:00:00.123456+00:00"
    )


@pytest.mark.parametrize(
    "value,reshaped",
    [
        ("2026-01-01T00:00:00.123456789Z", "2026-01-01T00:00:00.123456+00:00"),
        ("20260101T000000Z", "2026-01-01T00:00:00+00:00"),
        ("20260101T020000+0200", "2026-01-01T02:00:00+02:00"),
        ("2026-01-01T00:00Z", "2026-01-01T00:00:00+00:00"),
        ("2026-01-01T00Z", "2026-01-01T00:00:00+00:00"),
        ("20260101T0000Z", "2026-01-01T00:00:00+00:00"),
        ("20260101T00Z", "2026-01-01T00:00:00+00:00"),
        # Shapes the regex does not match still get the unconditional Z rewrite.
        ("2026-01-01t00:00:00Z", "2026-01-01t00:00:00+00:00"),
        ("2026-01-01T00:00:00 Z", "2026-01-01T00:00:00 +00:00"),
    ],
)
def test_shapes_that_split_by_python_version_are_reshaped(value: str, reshaped: str) -> None:
    """#135: every interpreter from 3.10 parses the reshaped value the same way."""
    assert normalize_iso8601_shape(value) == reshaped
    datetime.fromisoformat(reshaped)


@pytest.mark.parametrize(
    "value",
    ["2026-01-01T00:00:00ZZ", "2026-01-01T00:00ZZ", "2026-01-01T00ZZ", "2026-01-01T00:00:00zZ"],
)
def test_a_doubled_trailing_designator_is_refused(value: str) -> None:
    """#124: never laundered into "...Z+00:00", which only 3.10's fromisoformat accepts."""
    with pytest.raises(ValueError):
        normalize_iso8601_shape(value)
