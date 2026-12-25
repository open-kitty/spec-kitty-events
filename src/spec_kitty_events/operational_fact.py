"""Typed operational facts recorded in the status diary (spec-kitty-events#379, 13.0.0).

Core produces attributed facts about its operation that Events records and returns
without judging them (the Operator's ruling "Operational facts in Events 13", 24 December
2026). A fact is a diary row of its own, ``kind: "operational_fact"``, with a
``fact_type`` and a typed ``payload``:

* ``admission``: a decision to admit or exclude content, and its basis;
* ``contribution_boundary``: the start of a new contribution to a work package;
* ``landing``: the content a consolidation incorporated, where and how;
* ``progression_outcome``: a progression attempted, taken or refused, with its guard
  outcomes and the definition it was evaluated under.

Events owns their structure, record consistency, durable storage and retrieval. It
does not adjudicate methodological legality, reviewer independence, authorisation or
lifecycle progression (open-kitty/wayfinder ADR-0008 §3, proposed): every closed value
below types what a fact says, never whether it should have happened. The models here
are the one authoritative representation: the diary decodes with them and the
published JSON Schema (``operational_fact_row.schema.json``) is generated from them.
"""

from __future__ import annotations

from typing import Annotated, Any, Dict, List, Literal, Optional, Tuple, Union, get_args, get_origin

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    RootModel,
    SerializerFunctionWrapHandler,
    StrictBool,
    field_validator,
    model_serializer,
)

from spec_kitty_events.definition_reference import (
    NO_SPACE_OR_CONTROL_PATTERN,
    WHITESPACE,
    DefinitionReference,
)
from spec_kitty_events.diary import (
    IDEMPOTENCY_KEY_PATTERN,
    OPERATIONAL_FACT_KIND,
    decode_actor,
    _idempotency_key_value,
    open_state_name,
)

__all__ = [
    "OPERATIONAL_FACT_KIND",
    "AdmissionBasis",
    "AdmissionFact",
    "AdmissionPayload",
    "ContributionBoundaryFact",
    "ContributionBoundaryPayload",
    "GuardFinding",
    "GuardOutcome",
    "LandingFact",
    "LandingPayload",
    "OperationalFact",
    "OperationalFactRow",
    "ProgressionOutcomeFact",
    "ProgressionOutcomePayload",
    "ProgressionTransition",
]


_ULID_PATTERN = "^[0-9A-HJKMNP-TV-Z]{26}$"
#: RFC 3339 with a mandatory offset (the lane row's ``at`` form in the producer contract).
_RFC3339_PATTERN = (
    "^[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])[Tt]([01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9]"
    "(\\.[0-9]{1,9})?([Zz]|[+-]([01][0-9]|2[0-3]):[0-5][0-9])$"
)
_FROZEN = ConfigDict(frozen=True, extra="forbid")

#: A non-empty opaque string: Events checks presence only.
_Opaque = Annotated[str, Field(min_length=1)]
#: An identifier Events keeps as written: non-empty, no whitespace, no control or zero-width character.
_Identifier = Annotated[str, Field(min_length=1, pattern=NO_SPACE_OR_CONTROL_PATTERN)]
#: An open state name, by the lane row's rule (:func:`spec_kitty_events.diary.open_state_name`).
_StateName = Annotated[str, Field(min_length=1, pattern=NO_SPACE_OR_CONTROL_PATTERN)]


class AdmissionBasis(BaseModel):
    """What an admission decision rests on, as Core recorded it."""

    model_config = _FROZEN

    kind: _Opaque = Field(
        ...,
        description="Core's name for the basis (e.g. review, attestation, none); opaque to Events",
    )
    ref: Optional[_Opaque] = Field(None, description="A pointer to the review or attestation")


class AdmissionPayload(BaseModel):
    """A decision to admit or exclude content of a work package."""

    model_config = _FROZEN

    decision: Literal["admit", "exclude"]
    content_revision: _Opaque = Field(
        ..., description="The content the decision is about: a commit, a document version, ..."
    )
    basis: AdmissionBasis
    lane_event_id: Optional[_Identifier] = Field(
        None, description="The lane row the decision was made on, when there is one"
    )


class ContributionBoundaryPayload(BaseModel):
    """The start of a new contribution; before the first, a WP is in its implicit first one."""

    model_config = _FROZEN

    contribution_id: _Opaque


class LandingPayload(BaseModel):
    """The content one consolidation incorporated for a work package."""

    model_config = _FROZEN

    consolidation_id: _Opaque = Field(..., description="Groups the facts of one consolidation run")
    content_revision: _Opaque = Field(..., description="The content incorporated")
    target: _Opaque = Field(
        ..., description="Where it was incorporated: a branch, a manuscript, ..."
    )
    target_revision: Optional[_Opaque] = Field(
        None, description="The target's revision after the incorporation, when it has one"
    )
    strategy: Optional[_Opaque] = Field(
        None, description="Core's name for how it was incorporated, when it has one"
    )


class GuardFinding(BaseModel):
    """One finding of a guard evaluation (Charter ADR-0054's guard/1 verdict shape)."""

    model_config = _FROZEN

    message: _Opaque
    path: Optional[_Opaque] = None
    severity: Optional[_Opaque] = None


class GuardOutcome(BaseModel):
    """The outcome of one guard Core evaluated."""

    model_config = _FROZEN

    guard: _Opaque
    result: Literal["pass", "fail", "indeterminate"]
    blocking: Optional[StrictBool] = None
    findings: Optional[List[GuardFinding]] = None


class ProgressionTransition(BaseModel):
    """The transition a progression attempted."""

    model_config = _FROZEN

    to: _StateName = Field(..., description="The state it would move to")
    event: _Opaque = Field(..., description="The definition's event that names the move")

    @field_validator("to")
    @classmethod
    def _open_name(cls, value: str) -> str:
        return open_state_name(value, "transition.to")


class ProgressionOutcomePayload(BaseModel):
    """A progression attempted after an occurrence or a mover's request: taken or refused.

    ``lane_event_id`` names the lane row that carried a taken move; a refused move
    writes no lane row. Whether a fact keeps to that, and whether the row it names is
    in the log, is record consistency: the reducer reports it and never refuses it.
    """

    model_config = _FROZEN

    occurrence: _Opaque = Field(..., description="What prompted it, e.g. landed or requested")
    from_state: Optional[_StateName] = Field(None, description="The state held; null for none")
    transition: ProgressionTransition
    result: Literal["taken", "refused"]
    reason: Optional[_Opaque] = None
    guard_outcomes: List[GuardOutcome] = Field(default_factory=list)
    lane_event_id: Optional[_Identifier] = None

    @field_validator("from_state")
    @classmethod
    def _open_name(cls, value: Optional[str]) -> Optional[str]:
        return None if value is None else open_state_name(value, "from_state")


def _fact_row_schema(schema: Dict[str, Any]) -> None:
    """The published form of ``actor``: a non-blank string or one of the two structured key sets."""
    nullable = {"type": ["string", "null"]}
    keys = ["role", "profile", "tool", "model"]
    four = {k: nullable for k in keys}
    sources = ["invocation", "flag", "agent_string", "wp_frontmatter"]
    structured = [
        {"type": "object", "properties": four, "required": keys, "additionalProperties": False},
        # profile_source is null exactly when profile is (diary.decode_actor).
        {
            "type": "object",
            "properties": {
                **four,
                "profile": {"type": "string"},
                "profile_source": {"enum": sources},
            },
            "required": [*keys, "profile_source"],
            "additionalProperties": False,
        },
        {
            "type": "object",
            "properties": {**four, "profile": {"type": "null"}, "profile_source": {"type": "null"}},
            "required": [*keys, "profile_source"],
            "additionalProperties": False,
        },
    ]
    # The key may be absent but is never null: no default and no null are published for it. The
    # model's pattern ends in ``$``, which pydantic's regex engine (no look-around) reads as the end of
    # the text; the published pattern spells the end ``(?![\s\S])``, as the producer contract does,
    # because a JSON Schema validator on Python's ``re`` matches ``$`` before a final newline too.
    key = schema["properties"]["idempotency_key"]
    schema["properties"]["idempotency_key"] = {
        "description": key["description"],
        "pattern": IDEMPOTENCY_KEY_PATTERN.pattern[: -len("$")] + "(?![\\s\\S])",
        "title": key["title"],
        "type": "string",
    }
    schema["properties"]["actor"]["anyOf"] = [
        {"type": "string", "pattern": f"[^{WHITESPACE}]"},
        *structured,
    ]


def _actor_as_written(value: Any) -> Any:
    """Attribution as written: no coercion of a non-string scalar (unlike a 12.x lane row)."""
    if isinstance(value, str):
        if not value.strip():
            raise ValueError("actor must not be blank")
        return value
    if isinstance(value, dict):
        return decode_actor(value)
    raise ValueError(f"actor must be a string or a structured actor, got {type(value).__name__}")


class _FactRow(BaseModel):
    """Members every operational-fact row carries."""

    model_config = ConfigDict(frozen=True, extra="forbid", json_schema_extra=_fact_row_schema)

    kind: Literal["operational_fact"]
    event_id: str = Field(..., pattern=_ULID_PATTERN, description="ULID of the fact")
    mission_id: _Opaque
    mission_slug: _Opaque
    wp_id: _Identifier
    at: str = Field(..., pattern=_RFC3339_PATTERN, description="When the fact occurred")
    actor: Union[_Opaque, Dict[str, Any]] = Field(
        ...,
        description="Who produced it: a non-blank string, or a structured actor (diary.decode_actor)",
    )
    # Absent or text: a written key is never null (the producer contract, the write service). The
    # default is not validated, so an absent key reads as None; an explicit null is refused, and an
    # absent key is left out when the row is dumped, so a dump validates again.
    idempotency_key: Optional[str] = Field(
        None,
        pattern=IDEMPOTENCY_KEY_PATTERN.pattern,
        description=(
            "The idempotency key the client sent with the write that produced the row, stored by the "
            "Events write service (#418); absent when it sent none, never null"
        ),
    )

    @field_validator("actor", mode="before")
    @classmethod
    def _actor(cls, value: Any) -> Any:
        return _actor_as_written(value)

    @field_validator("idempotency_key", mode="before")
    @classmethod
    def _key_never_null(cls, value: Any) -> Any:
        if value is None:
            raise ValueError("idempotency_key is absent or text, never null")
        return value

    @model_serializer(mode="wrap")
    def _omit_absent_key(self, handler: SerializerFunctionWrapHandler) -> Any:
        # pydantic 2.0 has no per-field exclusion by value; the published schema is generated in
        # validation mode (schemas/generate.py), which this serializer does not change.
        data = handler(self)
        if self.idempotency_key is None and isinstance(data, dict):
            data.pop("idempotency_key", None)
        return data


class AdmissionFact(_FactRow):
    fact_type: Literal["admission"]
    payload: AdmissionPayload


class ContributionBoundaryFact(_FactRow):
    fact_type: Literal["contribution_boundary"]
    payload: ContributionBoundaryPayload


class LandingFact(_FactRow):
    fact_type: Literal["landing"]
    payload: LandingPayload


class ProgressionOutcomeFact(_FactRow):
    fact_type: Literal["progression_outcome"]
    definition: DefinitionReference = Field(
        ..., description="The definition the progression was evaluated under"
    )
    payload: ProgressionOutcomePayload


#: One operational-fact row, discriminated by ``fact_type``.
OperationalFact = Annotated[
    Union[AdmissionFact, ContributionBoundaryFact, LandingFact, ProgressionOutcomeFact],
    Field(
        discriminator="fact_type",
        title="OperationalFactRow",
        description=(
            "A status-diary row of kind operational_fact (13.0.0): an attributed fact Core produces "
            "about its operation, typed by fact_type. Strict for producers; readers read it tolerantly."
        ),
    ),
]


class OperationalFactRow(RootModel[OperationalFact]):
    """A diary row of ``kind: "operational_fact"``, validated by its ``fact_type``."""

    def to_dict(self) -> Dict[str, Any]:
        """The row as written: unset optional members are omitted."""
        data: Dict[str, Any] = self.root.model_dump(mode="json", exclude_none=True)
        return data


# ---------------------------------------------------------------------------
# Tolerant reading (the Operator's decision of 24 December 2026)
# ---------------------------------------------------------------------------

#: The models a reader knows, by ``fact_type``.
_FACT_MODELS: Dict[str, type[BaseModel]] = {
    "admission": AdmissionFact,
    "contribution_boundary": ContributionBoundaryFact,
    "landing": LandingFact,
    "progression_outcome": ProgressionOutcomeFact,
}

#: ``State.anomalies`` reasons of tolerant reading.
ANOMALY_FACT_TYPE_UNKNOWN = "fact_type_unknown"
ANOMALY_VALUE_UNKNOWN = "value_unknown"

_Path = Tuple[Union[str, int], ...]


class _CommonRow(BaseModel):
    """The members every fact row carries, read before its ``fact_type`` is known."""

    model_config = ConfigDict(frozen=True, extra="ignore")

    kind: Literal["operational_fact"]
    event_id: str = Field(..., pattern=_ULID_PATTERN)
    mission_id: _Opaque
    mission_slug: _Opaque
    wp_id: _Identifier
    at: str = Field(..., pattern=_RFC3339_PATTERN)
    actor: Union[_Opaque, Dict[str, Any]]
    fact_type: _Opaque

    @field_validator("actor", mode="before")
    @classmethod
    def _actor(cls, value: Any) -> Any:
        return _actor_as_written(value)


def _members(annotation: Any) -> Tuple[Optional[type[BaseModel]], bool, Tuple[Any, ...]]:
    """What a field holds: a nested model (and whether in a list), or the values of a closed Literal."""
    origin = get_origin(annotation)
    if origin is Union:
        inner = [a for a in get_args(annotation) if a is not type(None)]
        return _members(inner[0]) if len(inner) == 1 else (None, False, ())
    if origin in (list, List):
        model, _, _ = _members(get_args(annotation)[0])
        return model, True, ()
    if origin is Literal:
        return None, False, get_args(annotation)
    if isinstance(annotation, type) and issubclass(annotation, BaseModel):
        return annotation, False, ()
    return None, False, ()


def _tolerate(
    model: type[BaseModel], data: Any, path: _Path, unknown: Dict[_Path, Any], top: bool
) -> Any:
    """``data`` without members ``model`` does not know; an unknown closed value is noted and stood in for."""
    if not isinstance(data, dict):
        return data
    kept: Dict[str, Any] = {}
    for name, field in model.model_fields.items():
        if name not in data:
            continue
        value = data[name]
        nested, in_list, literals = _members(field.annotation)
        # Only a non-empty string can be a value a later producer adds; any other type is a
        # malformed known member, left to validation to refuse.
        if (
            literals
            and not (top and name in ("kind", "fact_type"))
            and isinstance(value, str)
            and value
            and value not in literals
        ):
            unknown[(*path, name)] = value
            value = literals[0]
        elif nested is not None and in_list and isinstance(value, list):
            value = [
                _tolerate(nested, item, (*path, name, i), unknown, False)
                for i, item in enumerate(value)
            ]
        elif nested is not None:
            value = _tolerate(nested, value, (*path, name), unknown, False)
        kept[name] = value
    return kept


def _put(target: Any, path: _Path, value: Any) -> None:
    for step in path[:-1]:
        target = target[step]
    target[path[-1]] = value


def read_fact(row: Dict[str, Any]) -> Tuple[Optional[Dict[str, Any]], List[Dict[str, Any]]]:
    """Read one fact row as a reader does: tolerant of what a later producer may add.

    Members the reader does not know are ignored, at the top level and in the
    payload. An unknown ``fact_type`` is reported (``fact_type_unknown``) and
    the row is not recorded; an ``idempotency_key`` that is not text of the
    published form is read as no key; an unknown value of a closed member (``decision``,
    a guard's ``result``, ...) is reported (``value_unknown``) and the fact is
    recorded with the value as written. Anything else malformed, a common
    member or a ``definition`` included, raises ``ValueError`` (pydantic's
    ``ValidationError``): the row cannot be read. Producers are held to the
    strict models and the published schema.
    """
    if "idempotency_key" in row and _idempotency_key_value(row["idempotency_key"]) is None:
        # A malformed key (not text, or not of the published form) is read as no key, as the lane
        # and annotation readers read it; the rest of the row reads (#418).
        row = {name: value for name, value in row.items() if name != "idempotency_key"}
    common = _CommonRow.model_validate(row)
    model = _FACT_MODELS.get(common.fact_type)
    base = {"event_id": common.event_id, "wp_id": common.wp_id, "fact_type": common.fact_type}
    if model is None:
        return None, [{**base, "reason": ANOMALY_FACT_TYPE_UNKNOWN, "row": row}]
    unknown: Dict[_Path, Any] = {}
    probe = _tolerate(model, row, (), unknown, True)
    fact: Dict[str, Any] = model.model_validate(probe).model_dump(mode="json", exclude_none=True)
    anomalies = []
    for path, value in unknown.items():
        _put(fact, path, value)
        anomalies.append(
            {
                **base,
                "reason": ANOMALY_VALUE_UNKNOWN,
                "path": ".".join(map(str, path)),
                "value": value,
            }
        )
    return fact, anomalies
