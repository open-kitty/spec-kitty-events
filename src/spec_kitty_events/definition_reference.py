"""The definition reference of a lane-transition row or an operational fact (13.0.0).

spec-kitty-events#377: a row made under an authored lifecycle carries the definition
it was made under. Events checks the form only: three opaque, non-empty strings. It
never checks a state name against the lifecycle and never consults Charter
(open-kitty/wayfinder ADR-0008 §3, §7, proposed).
"""

from __future__ import annotations

from typing import Any, Dict

from pydantic import BaseModel, ConfigDict, Field, model_validator

from spec_kitty_events.diary import DefinitionRef

__all__ = [
    "DEFINITION_STRING_PATTERN",
    "NO_SPACE_OR_CONTROL_PATTERN",
    "WHITESPACE",
    "DefinitionReference",
]

#: The characters ``str.isspace`` accepts, spelled out for a character class. Never
#: ``\s``/``\S`` in a schema pattern: Python's ``re`` reads them as Unicode
#: whitespace, Java's ``java.util.regex`` (the networknt validator) as ASCII only, so
#: the bindings would disagree on a row with a NO-BREAK SPACE (#401 review).
WHITESPACE = (
    "\\u0009-\\u000d\\u001c-\\u001f\\u0020\\u0085\\u00a0\\u1680"
    "\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000"
)
#: JSON Schema approximations of the two form rules; the model's validators
#: (``diary.open_state_name``, ``diary.DefinitionRef.from_dict``, which refuse every
#: non-printable character) are authoritative, and the schemas are looser (#386).
NO_SPACE_OR_CONTROL_PATTERN = (
    f"^[^{WHITESPACE}\\u0000-\\u001f\\u007f-\\u009f\\u200b-\\u200f\\u2028-\\u202f"
    "\\u2060-\\u206f\\ufeff]+$"
)
DEFINITION_STRING_PATTERN = (
    f"^(?=[^{WHITESPACE}])(?!.*[{WHITESPACE}]$)[^\\u0000-\\u001f\\u007f-\\u009f\\u2028\\u2029]+$"
)


def _definition_string_patterns(schema: Dict[str, Any]) -> None:
    for member in schema["properties"].values():
        member["pattern"] = DEFINITION_STRING_PATTERN


class DefinitionReference(BaseModel):
    """The lifecycle definition a transition was made under (13.0.0, #377).

    Three opaque, non-empty strings; Events checks the form only (the one rule,
    :meth:`spec_kitty_events.diary.DefinitionRef.from_dict`) and never checks a
    state name against the lifecycle or consults Charter.
    """

    model_config = ConfigDict(
        frozen=True, extra="forbid", json_schema_extra=_definition_string_patterns
    )

    lifecycle_id: str = Field(
        ...,
        min_length=1,
        description="The lifecycle's id",
    )
    definition_ref: str = Field(
        ...,
        min_length=1,
        description="The Mission Type definition the row was made under",
    )
    revision: str = Field(
        ...,
        min_length=1,
        description="That definition's fingerprint",
    )

    @model_validator(mode="before")
    @classmethod
    def _check_form(cls, data: Any) -> Any:
        DefinitionRef.from_dict(data)
        return data
