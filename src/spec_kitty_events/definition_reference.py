"""The definition a row was made under (13.0.0).

spec-kitty-events#377: a row made under an authored lifecycle carries the definition
it was made under. Events checks the form only: three opaque, non-empty strings. It
never checks a state name against the lifecycle and never consults Charter
(open-kitty/wayfinder ADR-0008 §3, §7, proposed).

spec-kitty-events#402: a Mission-level row carries a :data:`MissionDefinition`, either
a reference to the Mission Type definition as frozen at creation (the lifecycle part
optional) or a declared marker for a row with no executable definition. Form only, too.
"""

from __future__ import annotations

from typing import Any, Callable, Dict, Literal, Optional, Union

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    SerializerFunctionWrapHandler,
    model_serializer,
    model_validator,
)

from spec_kitty_events.diary import DefinitionRef, definition_string

__all__ = [
    "DEFINITION_STRING_PATTERN",
    "MISSION_ID_PATTERN",
    "MISSION_DEFINITION_MARKERS",
    "NO_SPACE_OR_CONTROL_PATTERN",
    "WHITESPACE",
    "DefinitionReference",
    "MissionDefinition",
    "MissionDefinitionMarker",
    "MissionDefinitionReference",
]

#: The characters ``str.isspace`` accepts, spelled out for a character class. Never
#: ``\s``/``\S`` in a schema pattern: Python's ``re`` reads them as Unicode
#: whitespace, Java's ``java.util.regex`` (the networknt validator) as ASCII only, so
#: the bindings would disagree on a row with a NO-BREAK SPACE (#401 review).
WHITESPACE = (
    "\\u0009-\\u000d\\u001c-\\u001f\\u0020\\u0085\\u00a0\\u1680"
    "\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000"
)
#: The JSON Schema forms of the two form rules. ``DEFINITION_STRING_PATTERN`` states
#: exactly the rule of ``diary.definition_string`` (13.0.0, #402: model, schemas and the
#: Java binding agree on every definition string). ``NO_SPACE_OR_CONTROL_PATTERN``
#: approximates ``diary.open_state_name``, which refuses every non-printable character
#: and is authoritative; that schema is looser (#386).
NO_SPACE_OR_CONTROL_PATTERN = (
    f"^[^{WHITESPACE}\\u0000-\\u001f\\u007f-\\u009f\\u200b-\\u200f\\u2028-\\u202f"
    "\\u2060-\\u206f\\ufeff]+$"
)
DEFINITION_STRING_PATTERN = (
    f"^(?=[^{WHITESPACE}])(?!.*[{WHITESPACE}]$)[^\\u0000-\\u001f\\u007f-\\u009f\\u2028\\u2029]+$"
)


#: A Mission-level row's ``mission_id``: a ULID, in either case (13.0.0, #402). The
#: upcaster lifts it to ``missionid`` with the same rule (``INVALID_ID`` otherwise), in
#: both bindings, so the model, the schemas and the upcaster refuse the same values.
MISSION_ID_PATTERN = "^[0-9A-HJKMNP-TV-Za-hjkmnp-tv-z]{26}$"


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


#: The declared markers of a Mission-level row with no executable definition (#402, R4).
MISSION_DEFINITION_MARKERS = ("ungoverned", "user-defined")


def _closed_string_members(model: type[BaseModel], data: Any, required: tuple[str, ...]) -> Any:
    """Check a Mission ``definition`` form: known keys, required keys, opaque strings.

    An optional member is either absent or a well-formed string; an explicit ``null`` is
    refused, so the persisted form has one spelling of "not given".
    """
    if not isinstance(data, dict):
        return data  # pydantic reports the type
    known = set(model.model_fields)
    unexpected = sorted(str(k) for k in set(data) - known)
    missing = sorted(set(required) - set(data))
    if unexpected or missing:
        raise ValueError(f"definition keys: missing {missing}, unexpected {unexpected}")
    for key, value in data.items():
        definition_string(value, f"definition.{key}")
    return data


def _closed_string_schema(description: str) -> Callable[[Dict[str, Any]], None]:
    """Optional members are absent or a string, never null; every string has the form."""

    def apply(schema: Dict[str, Any]) -> None:
        schema["description"] = description
        _closed_string_members_schema(schema)

    return apply


def _closed_string_members_schema(schema: Dict[str, Any]) -> None:
    for member in schema["properties"].values():
        member.pop("anyOf", None)
        member.pop("default", None)
        if "enum" not in member:
            member["type"] = "string"
            member["minLength"] = 1
            member["pattern"] = DEFINITION_STRING_PATTERN


def _omit_absent(
    model: BaseModel, handler: SerializerFunctionWrapHandler, optional: tuple[str, ...]
) -> Any:
    dumped = handler(model)
    if isinstance(dumped, dict):
        for key in optional:
            if dumped.get(key) is None:
                dumped.pop(key, None)
    return dumped


class MissionDefinitionReference(BaseModel):
    """A Mission-level row's definition: the Mission Type as frozen at creation (#402, R3).

    ``definition_ref`` and ``revision`` (the definition's fingerprint, e.g.
    ``sha256:<digest>``) are required; ``lifecycle_id`` is optional on Mission-level
    rows. Opaque strings: Events checks the form only.
    """

    model_config = ConfigDict(
        frozen=True,
        extra="forbid",
        json_schema_extra=_closed_string_schema(
            "A reference: the Mission Type definition as frozen at creation, with its "
            "fingerprint; the lifecycle is optional. Opaque strings, checked on form only."
        ),
    )

    definition_ref: str = Field(
        ..., min_length=1, description="The Mission Type definition, as frozen at creation"
    )
    revision: str = Field(..., min_length=1, description="That definition's fingerprint")
    lifecycle_id: Optional[str] = Field(
        None, min_length=1, description="The lifecycle's id, when the row names one"
    )

    @model_validator(mode="before")
    @classmethod
    def _check_form(cls, data: Any) -> Any:
        return _closed_string_members(cls, data, ("definition_ref", "revision"))

    @model_serializer(mode="wrap")
    def _serialize(self, handler: SerializerFunctionWrapHandler) -> Any:
        return _omit_absent(self, handler, ("lifecycle_id",))


class MissionDefinitionMarker(BaseModel):
    """A Mission-level row with no executable definition: a declared marker (#402, R4).

    ``marker`` is ``ungoverned`` or ``user-defined``; ``label`` is an optional free
    label that Events stores as written and never interprets.
    """

    model_config = ConfigDict(
        frozen=True,
        extra="forbid",
        json_schema_extra=_closed_string_schema(
            "A declared marker for a row with no executable definition, with an optional "
            "free label that Events never interprets."
        ),
    )

    marker: Literal["ungoverned", "user-defined"] = Field(
        ..., description="Why the row has no executable definition"
    )
    label: Optional[str] = Field(
        None, min_length=1, description="A free label; Events never interprets it"
    )

    @model_validator(mode="before")
    @classmethod
    def _check_form(cls, data: Any) -> Any:
        return _closed_string_members(cls, data, ("marker",))

    @model_serializer(mode="wrap")
    def _serialize(self, handler: SerializerFunctionWrapHandler) -> Any:
        return _omit_absent(self, handler, ("label",))


#: A Mission-level row's ``definition`` (#402, FR-002): exactly one of the two forms.
#: Both are closed objects with disjoint required members, so an object mixing a marker
#: with a reference matches neither.
MissionDefinition = Union[MissionDefinitionReference, MissionDefinitionMarker]
