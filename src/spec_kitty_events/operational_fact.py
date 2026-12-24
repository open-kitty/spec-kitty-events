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

from typing import Annotated, Any, Dict, List, Literal, Optional, Union

from pydantic import BaseModel, ConfigDict, Field, RootModel, field_validator, model_validator

from spec_kitty_events.definition_reference import (
    NO_SPACE_OR_CONTROL_PATTERN,
    DefinitionReference,
)
from spec_kitty_events.diary import decode_actor, open_state_name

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

#: The diary ``kind`` of an operational-fact row.
OPERATIONAL_FACT_KIND = "operational_fact"

_ULID_PATTERN = "^[0-9A-HJKMNP-TV-Z]{26}$"
#: RFC 3339 with a mandatory offset (the lane row's ``at`` form in the producer contract).
_RFC3339_PATTERN = (
    "^[0-9]{4}-[0-9]{2}-[0-9]{2}[Tt][0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]{1,9})?"
    "([Zz]|[+-][0-9]{2}:[0-9]{2})$"
)
_FROZEN = ConfigDict(frozen=True, extra="forbid")

#: A non-empty opaque string: Events checks presence only.
_Opaque = Annotated[str, Field(min_length=1)]
#: An open state name, by the lane row's rule (:func:`spec_kitty_events.diary.open_state_name`).
_StateName = Annotated[str, Field(min_length=1, pattern=NO_SPACE_OR_CONTROL_PATTERN)]


class AdmissionBasis(BaseModel):
    """What an admission decision rests on, as Core recorded it."""

    model_config = _FROZEN

    kind: Literal["review", "attestation", "none"]
    ref: Optional[_Opaque] = Field(None, description="A pointer to the review or attestation")


class AdmissionPayload(BaseModel):
    """A decision to admit or exclude content of a work package."""

    model_config = _FROZEN

    decision: Literal["admit", "exclude"]
    content_sha: _Opaque = Field(..., description="The content the decision is about")
    basis: AdmissionBasis
    lane_event_id: Optional[_Opaque] = Field(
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
    content_sha: _Opaque = Field(..., description="The content incorporated")
    target_ref: _Opaque
    target_sha: _Opaque
    strategy: _Opaque = Field(..., description="Core's name for how it was incorporated")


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
    blocking: Optional[bool] = None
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

    ``lane_event_id`` names the lane row that carried the move: required when the
    result is ``taken``, absent when it is ``refused`` (a refused move writes no lane
    row). Whether it names a row in the log is record consistency, reported by the
    reducer and never refused here.
    """

    model_config = _FROZEN

    occurrence: _Opaque = Field(..., description="What prompted it, e.g. landed or requested")
    from_state: Optional[_StateName] = Field(None, description="The state held; null for none")
    transition: ProgressionTransition
    result: Literal["taken", "refused"]
    reason: Optional[_Opaque] = None
    guard_outcomes: List[GuardOutcome] = Field(default_factory=list)
    lane_event_id: Optional[_Opaque] = None

    @field_validator("from_state")
    @classmethod
    def _open_name(cls, value: Optional[str]) -> Optional[str]:
        return None if value is None else open_state_name(value, "from_state")

    @model_validator(mode="after")
    def _lane_row_iff_taken(self) -> "ProgressionOutcomePayload":
        if self.result == "taken" and self.lane_event_id is None:
            raise ValueError("a taken progression names the lane row that carried it")
        if self.result == "refused" and self.lane_event_id is not None:
            raise ValueError("a refused progression writes no lane row; omit lane_event_id")
        return self


class _FactRow(BaseModel):
    """Members every operational-fact row carries."""

    model_config = _FROZEN

    kind: Literal["operational_fact"]
    event_id: str = Field(..., pattern=_ULID_PATTERN, description="ULID of the fact")
    mission_id: _Opaque
    mission_slug: _Opaque
    wp_id: _Opaque
    at: str = Field(..., pattern=_RFC3339_PATTERN, description="When the fact occurred")
    actor: Union[_Opaque, Dict[str, Any]] = Field(
        ..., description="Who produced it, in the lane row's encoding (diary.decode_actor)"
    )

    @field_validator("actor", mode="before")
    @classmethod
    def _actor(cls, value: Any) -> Any:
        if isinstance(value, str) and not value.strip():
            raise ValueError("actor must be non-empty")
        return decode_actor(value)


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
    Field(discriminator="fact_type"),
]


class OperationalFactRow(RootModel[OperationalFact]):
    """A diary row of ``kind: "operational_fact"``, validated by its ``fact_type``."""

    def to_dict(self) -> Dict[str, Any]:
        """The row as written: unset optional members are omitted."""
        data: Dict[str, Any] = self.root.model_dump(mode="json", exclude_none=True)
        return data
