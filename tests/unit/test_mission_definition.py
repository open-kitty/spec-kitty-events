"""A Mission-level row's ``definition`` (spec-kitty-events#402, FR-002).

Exactly one of two forms, checked on form only: a reference to the Mission Type as
frozen at creation (``definition_ref``, ``revision``, optional ``lifecycle_id``), or a
declared marker (``ungoverned`` / ``user-defined``) with an optional free label. Each
refusal below is a single defect against an accepted baseline, and the model and its
JSON Schema must agree on every case (the schema is what a non-Python binding checks).
"""

from __future__ import annotations

from typing import Any

import pytest
from pydantic import TypeAdapter, ValidationError

from spec_kitty_events import (
    MissionDefinition,
    MissionDefinitionMarker,
    MissionDefinitionReference,
)

jsonschema = pytest.importorskip("jsonschema")

_ADAPTER: TypeAdapter[Any] = TypeAdapter(MissionDefinition)
_VALIDATOR = jsonschema.Draft202012Validator(_ADAPTER.json_schema())

# The form Core writes today (evidence-review Mission Type, frozen at creation).
REFERENCE = {
    "definition_ref": "evidence-review",
    "revision": "sha256:870206ac00f45ab28a6770c2e6551a4fdbfdf28f7472ba0d826d9f57086fc5be",
}
MARKER = {"marker": "user-defined", "label": "Quarterly audit, as agreed"}

ACCEPTED = {
    "reference": REFERENCE,
    "reference with lifecycle": dict(REFERENCE, lifecycle_id="research-inquiry"),
    "marker ungoverned": {"marker": "ungoverned"},
    "marker user-defined": {"marker": "user-defined"},
    "marker with label": MARKER,
    "inner spaces are opaque": dict(REFERENCE, definition_ref="my mission type"),
}

REFUSED = {
    "no form": {},
    "reference without revision": {"definition_ref": "evidence-review"},
    "reference without definition_ref": {"revision": REFERENCE["revision"]},
    "marker and reference together": dict(REFERENCE, marker="ungoverned"),
    "marker plus definition_ref": {"marker": "ungoverned", "definition_ref": "x"},
    "unknown marker": {"marker": "governed"},
    "marker in another case": {"marker": "Ungoverned"},
    "unknown member on a reference": dict(REFERENCE, zz="1"),
    "unknown member on a marker": dict(MARKER, zz="1"),
    "empty definition_ref": dict(REFERENCE, definition_ref=""),
    "leading space": dict(REFERENCE, revision=" " + REFERENCE["revision"]),
    "trailing space": dict(REFERENCE, definition_ref="evidence-review "),
    "non-ASCII edge space": dict(REFERENCE, definition_ref="evidence-review\u00a0"),
    "control character": dict(REFERENCE, definition_ref="evidence\u0000review"),
    "non-string revision": dict(REFERENCE, revision=1),
    "null lifecycle_id": dict(REFERENCE, lifecycle_id=None),
    "empty label": dict(MARKER, label=""),
    "padded label": dict(MARKER, label=" padded"),
    "null label": dict(MARKER, label=None),
    "a bare marker string": "ungoverned",
    "null": None,
}


@pytest.mark.parametrize("name", sorted(ACCEPTED))
def test_each_form_is_accepted_and_round_trips(name: str) -> None:
    data = ACCEPTED[name]
    model = _ADAPTER.validate_python(data)
    # stored as written: nothing is added, normalised or interpreted
    assert _ADAPTER.dump_python(model) == data
    assert _ADAPTER.validate_json(_ADAPTER.dump_json(model)) == model
    assert _VALIDATOR.is_valid(data)


@pytest.mark.parametrize("name", sorted(REFUSED))
def test_each_defect_is_refused_by_the_model_and_the_schema(name: str) -> None:
    data = REFUSED[name]
    with pytest.raises(ValidationError):
        _ADAPTER.validate_python(data)
    assert not _VALIDATOR.is_valid(data)


def test_the_forms_are_told_apart() -> None:
    assert isinstance(_ADAPTER.validate_python(REFERENCE), MissionDefinitionReference)
    marker = _ADAPTER.validate_python(MARKER)
    assert isinstance(marker, MissionDefinitionMarker)
    assert marker.label == MARKER["label"]
