"""Decision-significance event contracts (RACI-aware).

``SignificanceEvaluated`` mirrors, by shape and never by import (C-002), core's
emitted ``SignificanceEvaluatedPayload`` from
``src/runtime/next/_internal_runtime/significance.py`` (lines 485-522) and the
RACI value objects from ``schema.py`` (lines 79-140). ``DecisionTimeoutExpired``
has no core emitter yet — core defines ``TimeoutExpiredPayload`` in that file but
does not emit it, so the event-type name and this payload's contract are the
package's own (see COMPATIBILITY.md / CHANGELOG 11.1.0).

Deliberate differences from the producer (operator rulings):

* R1: ``RuntimeActorIdentity`` is untouched; a new ``RaciRoleBinding`` is used.
* T1: ``DecisionTimeoutExpired.effective_band`` is ``Literal["medium", "high"]``
  — never ``"low"``, because a low-significance decision auto-proceeds and so
  never times out.

Two earlier narrowings are withdrawn in 13.0.0 (#402, #428; Operator ruling of 26 Dec 2026,
"Keep optional"). The payloads are now the models of the ``.v2`` rows, whose data schemas are
derived from them, and the rows keep the openness of their ``.v1`` form, which mirrors core:

* R2: ``RaciRoleBinding.actor_id`` is optional and may be null, as core emits
  ``str | None = None``, in every binding (``actor``, ``escalation_targets`` and the roles of a
  ``ResolvedRaciSnapshot``). Until 13.0.0 the package refused a null, empty or absent
  ``actor_id``; requiring it again waits on core setting it (#131, open).
* D6: ``DecisionTimeoutExpiredPayload.raci_snapshot`` is an open object, as core carries an
  untyped ``dict``. ``ResolvedRaciSnapshot`` stays the typed form of a resolved binding, with
  its provenance rules, for a consumer that reads the snapshot as one.

``DecisionAuthorityDenied`` (an actor was denied authority over a decision) has had a
row type since the producer contract (``run.decision.denied``); its model here states that
form, so its data schema is derived from it as the other two are.

Since 13.0.0 (#402, #428) the three are Mission-level rows of the run journal
(``run.significance.evaluated.v2``, ``run.decision.timeoutexpired.v2``,
``run.decision.denied.v2``): each names its Mission (``mission_id``, a ULID) and carries
``definition``; a row without them was written for Events 12. None moves a Mission position.
"""

from __future__ import annotations

from typing import Any, Dict, Final, FrozenSet, List, Literal, Optional, Tuple

from pydantic import BaseModel, ConfigDict, Field, model_validator

from spec_kitty_events.definition_reference import MISSION_ID_PATTERN, MissionDefinition

SIGNIFICANCE_EVALUATED: str = "SignificanceEvaluated"
DECISION_TIMEOUT_EXPIRED: str = "DecisionTimeoutExpired"
DECISION_AUTHORITY_DENIED: str = "DecisionAuthorityDenied"

DECISION_SIGNIFICANCE_EVENT_TYPES: FrozenSet[str] = frozenset(
    {SIGNIFICANCE_EVALUATED, DECISION_TIMEOUT_EXPIRED}
)

# RACI actor-id sentinels (operator ruling 2026-10-19, #136). A producer that
# resolves a binding with no actor_id may map it before emitting (R2 required it
# until 13.0.0; a null or absent actor_id is accepted again since then):
#   * an inferred HUMAN binding -> HUMAN_IN_CHARGE_ACTOR_ID (the built-in
#     human-in-charge agent profile, i.e. the human operator);
#   * any other binding that cannot be attributed to the human operator
#     (llm/service with no id) -> UNKNOWN_ACTOR_ID.
# These are conventions only: actor_id is any string, or null.
HUMAN_IN_CHARGE_ACTOR_ID: Final = "human-in-charge"
UNKNOWN_ACTOR_ID: Final = "UNKNOWN"


class RaciRoleBinding(BaseModel):
    """Single actor-role binding; ``actor_id`` is optional and may be null, as core emits it."""

    # R2 withdrawn in 13.0.0 (Operator ruling of 26 Dec 2026, "Keep optional"); #131 stays open

    model_config = ConfigDict(frozen=True, extra="forbid")

    actor_type: Literal["human", "llm", "service"]
    actor_id: Optional[str] = None


class ResolvedRaciSnapshot(BaseModel):
    """Fully resolved RACI binding with provenance (core ``ResolvedRACIBinding``).

    Core enforces no accountable-is-human rule on the resolved binding (that
    belongs to ``RACIAssignment``), so none is enforced here.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    step_id: str
    responsible: RaciRoleBinding
    accountable: RaciRoleBinding
    consulted: List[RaciRoleBinding] = Field(default_factory=list)
    informed: List[RaciRoleBinding] = Field(default_factory=list)
    source: Literal["inferred", "explicit"]
    inferred_rule: Optional[str] = None
    override_reason: Optional[str] = None

    @model_validator(mode="after")
    def _validate_provenance(self) -> "ResolvedRaciSnapshot":
        # Mirrors core schema.py _validate_provenance (three rules).
        if self.source == "explicit" and not self.override_reason:
            raise ValueError("source='explicit' requires non-empty override_reason")
        if self.source == "inferred" and not self.inferred_rule:
            raise ValueError("source='inferred' requires non-empty inferred_rule")
        if self.source == "inferred" and self.override_reason is not None:
            raise ValueError("source='inferred' must not have override_reason")
        return self


class SignificanceEvaluatedPayload(BaseModel):
    """A decision's significance was scored and routed."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    run_id: str = Field(..., min_length=1)
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description=(
            "Canonical machine-facing mission identity (ULID): the Mission the row "
            "is addressed to (13.0.0, #402)"
        ),
    )
    definition: MissionDefinition = Field(
        ...,
        description="The definition the row was made under: a reference or a marker (13.0.0, #402)",
    )
    decision_id: str = Field(..., min_length=1)
    step_id: str = Field(..., min_length=1)
    significance_score: Dict[str, Any]
    hard_trigger_classes: Tuple[str, ...] = ()
    effective_band: Literal["low", "medium", "high"]
    actor: RaciRoleBinding


class DecisionTimeoutExpiredPayload(BaseModel):
    """A decision exceeded its configured timeout window."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    run_id: str = Field(..., min_length=1)
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description=(
            "Canonical machine-facing mission identity (ULID): the Mission the row "
            "is addressed to (13.0.0, #402)"
        ),
    )
    definition: MissionDefinition = Field(
        ...,
        description="The definition the row was made under: a reference or a marker (13.0.0, #402)",
    )
    decision_id: str = Field(..., min_length=1)
    step_id: str = Field(..., min_length=1)
    significance_score: Dict[str, Any]
    effective_band: Literal["medium", "high"]  # never "low": low auto-proceeds
    # ge=1, not gt=0: the same integers, stated as the minimum the persisted-row reader checks
    timeout_configured_seconds: int = Field(..., ge=1)
    escalation_targets: Tuple[RaciRoleBinding, ...] = ()
    # an open object, as core carries it and as the .v1 row stated it (D6 withdrawn in 13.0.0)
    raci_snapshot: Dict[str, Any]
    actor: RaciRoleBinding


class DecisionAuthorityDeniedPayload(BaseModel):
    """An actor was denied authority over a decision (``run.decision.denied.v2``).

    The members are those of the type's ``.v1`` data schema, unchanged; ``rationale_linkage``
    is required and may be null, ``raci_source`` and ``override_reason`` are optional.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    run_id: str = Field(..., min_length=1)
    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description=(
            "Canonical machine-facing mission identity (ULID): the Mission the row "
            "is addressed to (13.0.0, #402)"
        ),
    )
    definition: MissionDefinition = Field(
        ...,
        description="The definition the row was made under: a reference or a marker (13.0.0, #402)",
    )
    decision_id: str = Field(..., min_length=1)
    actor_type: Literal["human", "llm", "service"]
    actor_id: str = Field(..., min_length=1)
    authority_role: str = Field(..., min_length=1)
    rationale_linkage: Optional[str]
    reason: str = Field(..., min_length=1)
    raci_source: Optional[str] = None
    override_reason: Optional[str] = None


__all__ = [
    "SIGNIFICANCE_EVALUATED",
    "DECISION_TIMEOUT_EXPIRED",
    "DECISION_AUTHORITY_DENIED",
    "DECISION_SIGNIFICANCE_EVENT_TYPES",
    "HUMAN_IN_CHARGE_ACTOR_ID",
    "UNKNOWN_ACTOR_ID",
    "RaciRoleBinding",
    "ResolvedRaciSnapshot",
    "SignificanceEvaluatedPayload",
    "DecisionTimeoutExpiredPayload",
    "DecisionAuthorityDeniedPayload",
]
