"""Status state model contracts for work-package lane transitions.

This module holds the wire form of a ``WPStatusChanged`` record
(``StatusTransitionPayload``), the lane vocabulary, the sync-lane mappings and
the reference reducer that folds recorded transitions into per-WP state.

## No lane legality (13.0.0)

Events is a ledger: it records transitions and reconstructs state from the
record, and it does not judge whether a move is permitted. Lifecycle legality
belongs to core and the Charter-defined lifecycles (Operator ruling of
2026-12-25; open-kitty/wayfinder ADR-0008). Package 13.0.0 therefore removed
``validate_transition``, ``TransitionValidationResult`` and the 12.x
lane-transition rules (the unforced edge graph, the review-rejection and
review-ref-gated rewind family guards, the terminal-lane check), and the
conformance gate (``conformance.validate_event``) no longer applies them to a
``WPStatusChanged`` payload (#394). What the package still checks is form:
the model's own rules (a forced record carries a non-empty ``reason``; an
unreferenced record into ``approved`` or ``done`` carries ``evidence``; the
closed ``Lane`` vocabulary without ``definition``) and the JSON Schema.

## Bootstrap-planned records

A forced ``* -> planned`` record with ``from_lane`` ``None`` or ``planned`` is a
*bootstrap-planned event* (``is_bootstrap_planned_event()``): it seeds a work
package's first state and is initialize-only, so the reducer ignores one that
arrives once the work package already holds a state (spec-kitty-events#25).

## Relationship to ReviewRollback

``ReviewRollbackPayload`` (``src/spec_kitty_events/lifecycle.py``) is a
mission-level record of a review rejection (``mission_id``, ``review_ref``,
``target_phase``, ``affected_wp_ids``, ``actor``). It complements, and does not
replace, the per-WP ``WPStatusChanged`` records of the same rollback; a
projection that wants both views reduces both streams.
"""

import json
import logging
from datetime import datetime
from enum import Enum
from types import MappingProxyType
from typing import (
    Any,
    Dict,
    FrozenSet,
    List,
    Literal,
    Mapping,
    Optional,
    Sequence,
    Set,
    Tuple,
    Union,
)

from pydantic_core.core_schema import (
    SerializerFunctionWrapHandler,
    ValidationInfo,
    ValidatorFunctionWrapHandler,
)
from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    TypeAdapter,
    field_validator,
    model_serializer,
    model_validator,
)

# Diary-format contracts (issue #41): the CLI's ``status.events.jsonl`` ->
# kanban-state reducer moved to :mod:`spec_kitty_events.diary`; re-exported
# here so every consumer finds the shared entry point at
# ``spec_kitty_events.status.reduce``.
# ``DefinitionReference`` moved to :mod:`spec_kitty_events.definition_reference` (#379); it is
# re-exported here, where #377 introduced it.
from spec_kitty_events.definition_reference import (
    NO_SPACE_OR_CONTROL_PATTERN,
)
from spec_kitty_events.definition_reference import (
    DefinitionReference as DefinitionReference,
)
from spec_kitty_events.diary import (
    DiaryError,
    State,
    open_state_name,
    parse_diary,
    reduce,
)
from spec_kitty_events.models import Event, SpecKittyEventsError, ValidationError
from spec_kitty_events.ordering import canonical_order_key

logger = logging.getLogger(__name__)

#: Names re-exported from :mod:`spec_kitty_events.diary` (see the import
#: above): the shared ``status.events.jsonl`` -> kanban-state contract.
diary_reexports = (DiaryError, State, parse_diary, reduce)


class Lane(str, Enum):
    """Work-package lifecycle lanes.

    ``GENESIS`` is the non-display, pre-finalize origin lane: a work-package
    with no recorded lane events derives as ``genesis`` until ``finalize-tasks``
    seeds it to ``planned``. It is a producer-side state only — it is never a
    display/summary lane and the only legal edges out of it are
    ``genesis -> planned`` (the seed) and ``genesis -> canceled``.
    """

    GENESIS = "genesis"
    PLANNED = "planned"
    CLAIMED = "claimed"
    IN_PROGRESS = "in_progress"
    FOR_REVIEW = "for_review"
    IN_REVIEW = "in_review"
    APPROVED = "approved"
    DONE = "done"
    BLOCKED = "blocked"
    CANCELED = "canceled"


class SyncLaneV1(str, Enum):
    """V1 compatibility sync lanes for downstream consumers."""

    PLANNED = "planned"
    DOING = "doing"
    FOR_REVIEW = "for_review"
    DONE = "done"


class SyncLaneV2(str, Enum):
    """V2 sync lanes preserving the explicit approved review outcome."""

    PLANNED = "planned"
    DOING = "doing"
    FOR_REVIEW = "for_review"
    APPROVED = "approved"
    DONE = "done"


CANONICAL_TO_SYNC_V1: Mapping[Lane, SyncLaneV1] = MappingProxyType(
    {
        Lane.GENESIS: SyncLaneV1.PLANNED,
        Lane.PLANNED: SyncLaneV1.PLANNED,
        Lane.CLAIMED: SyncLaneV1.PLANNED,
        Lane.IN_PROGRESS: SyncLaneV1.DOING,
        Lane.FOR_REVIEW: SyncLaneV1.FOR_REVIEW,
        Lane.IN_REVIEW: SyncLaneV1.FOR_REVIEW,
        Lane.APPROVED: SyncLaneV1.DONE,
        Lane.DONE: SyncLaneV1.DONE,
        Lane.BLOCKED: SyncLaneV1.DOING,
        Lane.CANCELED: SyncLaneV1.PLANNED,
    }
)


CANONICAL_TO_SYNC_V2: Mapping[Lane, SyncLaneV2] = MappingProxyType(
    {
        Lane.GENESIS: SyncLaneV2.PLANNED,
        Lane.PLANNED: SyncLaneV2.PLANNED,
        Lane.CLAIMED: SyncLaneV2.PLANNED,
        Lane.IN_PROGRESS: SyncLaneV2.DOING,
        Lane.FOR_REVIEW: SyncLaneV2.FOR_REVIEW,
        Lane.IN_REVIEW: SyncLaneV2.FOR_REVIEW,
        Lane.APPROVED: SyncLaneV2.APPROVED,
        Lane.DONE: SyncLaneV2.DONE,
        Lane.BLOCKED: SyncLaneV2.DOING,
        Lane.CANCELED: SyncLaneV2.PLANNED,
    }
)


def canonical_to_sync_v1(lane: Lane) -> SyncLaneV1:
    """Apply the V1 canonical-to-sync lane mapping.

    Args:
        lane: A canonical Lane enum value.

    Returns:
        The corresponding SyncLaneV1 value.

    Raises:
        KeyError: If lane is not in the V1 mapping.
    """
    return CANONICAL_TO_SYNC_V1[lane]


def canonical_to_sync_v2(lane: Lane) -> SyncLaneV2:
    """Apply the V2 canonical-to-sync lane mapping."""
    return CANONICAL_TO_SYNC_V2[lane]


class ExecutionMode(str, Enum):
    """How a work-package is being executed."""

    WORKTREE = "worktree"
    DIRECT_REPO = "direct_repo"


TERMINAL_LANES: FrozenSet[Lane] = frozenset({Lane.DONE, Lane.CANCELED})

NON_DISPLAY_LANES: FrozenSet[Lane] = frozenset({Lane.GENESIS})

DISPLAY_LANES: Tuple[Lane, ...] = tuple(lane for lane in Lane if lane not in NON_DISPLAY_LANES)

LANE_ALIASES: Dict[str, Lane] = {"doing": Lane.IN_PROGRESS}

_LANE_ADAPTER: TypeAdapter[Lane] = TypeAdapter(Lane)


def _without_unset_definition(data: Any) -> Any:
    """``data`` without a ``definition`` key whose value is ``None`` (13.0.0, #377)."""
    if isinstance(data, dict) and data.get("definition", ...) is None:
        data.pop("definition")
    return data


WP_STATUS_CHANGED: str = "WPStatusChanged"


def is_bootstrap_planned_event(payload: "StatusTransitionPayload") -> bool:
    """Return True for forced bootstrap-planned status events.

    A *bootstrap planned* event is a forced WPStatusChanged event whose
    declared transition seeds initial ``PLANNED`` state for a work-package:

    * ``force == True``
    * ``to_lane == Lane.PLANNED``
    * ``from_lane`` is ``None`` or ``Lane.PLANNED``

    These events are emitted by producers such as Spec Kitty's
    ``finalize-tasks`` bootstrap path when the local canonical event log is
    empty for a WP. They are **initialize-only**: when reduced against state
    that already records a later lane (claimed, in_progress, approved, done,
    etc.), the reducer must ignore them rather than regress the WP.

    Legitimate forced repair paths (e.g. ``approved -> planned`` with a real
    review_ref) are distinguished by carrying a non-PLANNED ``from_lane`` and
    are therefore *not* matched by this predicate.
    """
    return (
        not payload.referenced
        and payload.force
        and payload.to_lane == Lane.PLANNED
        and payload.from_lane in (None, Lane.PLANNED)
    )


def normalize_lane(value: str) -> Lane:
    """Resolve a string to a Lane, handling aliases.

    Args:
        value: A lane value string, either a canonical Lane member value
            or a known alias.

    Returns:
        The corresponding Lane enum member.

    Raises:
        ValidationError: If value is not a valid lane or alias.
    """
    # Check if value is already a Lane member value
    for member in Lane:
        if member.value == value:
            return member

    # Check aliases
    if value in LANE_ALIASES:
        return LANE_ALIASES[value]

    raise ValidationError(
        f"Unknown lane value: {value!r}. "
        f"Valid values: {[m.value for m in Lane]}. "
        f"Aliases: {list(LANE_ALIASES.keys())}"
    )


# ---------------------------------------------------------------------------
# Evidence models
# ---------------------------------------------------------------------------


class RepoEvidence(BaseModel):
    """Evidence of repository changes for a completed work-package."""

    model_config = ConfigDict(frozen=True)

    repo: str = Field(..., min_length=1, description="Repository identifier")
    branch: str = Field(..., min_length=1, description="Branch name")
    commit: str = Field(..., min_length=1, description="Commit SHA or reference")
    files_touched: Optional[List[str]] = Field(None, description="List of files modified")


class VerificationEntry(BaseModel):
    """A single verification step (e.g. test run, lint check)."""

    model_config = ConfigDict(frozen=True)

    command: str = Field(..., min_length=1, description="Command that was executed")
    result: str = Field(..., min_length=1, description="Outcome of the command")
    summary: Optional[str] = Field(None, description="Human-readable summary")


class ReviewVerdict(BaseModel):
    """Verdict from a human or automated reviewer."""

    model_config = ConfigDict(frozen=True)

    reviewer: str = Field(..., min_length=1, description="Who reviewed")
    verdict: str = Field(..., min_length=1, description="Verdict string")
    reference: Optional[str] = Field(None, description="URL or reference for the review")


class DoneEvidence(BaseModel):
    """Evidence bundle required when a WP transitions to DONE."""

    model_config = ConfigDict(frozen=True)

    repos: List[RepoEvidence] = Field(
        ..., min_length=1, description="At least one repo with changes"
    )
    verification: List[VerificationEntry] = Field(
        default_factory=list, description="Verification steps executed"
    )
    review: ReviewVerdict = Field(..., description="Review verdict")


# ---------------------------------------------------------------------------
# Transition models
# ---------------------------------------------------------------------------


class ForceMetadata(BaseModel):
    """Metadata attached when a transition is forced."""

    model_config = ConfigDict(frozen=True)

    force: Literal[True] = Field(True, description="Always True for forced transitions")
    actor: str = Field(..., min_length=1, description="Who forced the transition")
    reason: str = Field(..., min_length=1, description="Why the transition was forced")


#: A referenced payload's ``from_lane``/``to_lane`` (open state name) JSON Schema form;
#: :func:`spec_kitty_events.diary.open_state_name` is the rule.
_OPEN_STATE_SCHEMA: Dict[str, Any] = {
    "type": "string",
    "minLength": 1,
    "pattern": NO_SPACE_OR_CONTROL_PATTERN,
}


def _closed_lanes_unless_referenced(schema: Dict[str, Any]) -> None:
    """Shape the generated schema: open names only with ``definition`` (13.0.0, #377).

    The ``str`` branch of ``from_lane``/``to_lane`` gets the open-name form, and
    a payload without ``definition`` (absent or ``null``) keeps the closed
    ``Lane`` vocabulary.
    """
    properties = schema["properties"]
    for member in ("from_lane", "to_lane"):
        for branch in properties[member]["anyOf"]:
            if branch.get("type") == "string":
                branch.update(_OPEN_STATE_SCHEMA)
    lane_ref = next(b for b in properties["to_lane"]["anyOf"] if "$ref" in b)
    unreferenced = {
        "anyOf": [
            {"not": {"required": ["definition"]}},
            {"properties": {"definition": {"type": "null"}}, "required": ["definition"]},
        ]
    }
    schema["allOf"] = [
        {
            "if": unreferenced,
            "then": {
                "properties": {
                    "from_lane": {"anyOf": [dict(lane_ref), {"type": "null"}]},
                    "to_lane": dict(lane_ref),
                }
            },
        }
    ]


class StatusTransitionPayload(BaseModel):
    """Payload for a WPStatusChanged event describing a lane transition.

    With ``definition`` (13.0.0, #377) the payload is *referenced*: ``from_lane``
    and ``to_lane`` are open state names, kept as written (``str``), and no rule
    keyed on a lane name applies to it. Without it, the 12.x closed ``Lane``
    vocabulary and rules hold.
    """

    model_config = ConfigDict(
        frozen=True, extra="forbid", json_schema_extra=_closed_lanes_unless_referenced
    )

    mission_slug: str = Field(..., min_length=1, description="Mission identifier")
    mission_id: Optional[str] = Field(
        None,
        min_length=1,
        description=(
            "Canonical machine-facing mission identity (ULID); optional, rides "
            "alongside mission_slug so a consumer can join this moment against "
            "PhaseEntered (whose frame ref is mission_id) for the same mission "
            "aggregate (spec-kitty-events#69)"
        ),
    )
    wp_id: str = Field(..., min_length=1, description="Work-package identifier")
    definition: Optional[DefinitionReference] = Field(
        None,
        description=(
            "The lifecycle definition the transition was made under (13.0.0). Set: "
            "from_lane/to_lane are open state names and no lane-keyed rule applies. "
            "Absent: a 12.x payload, read with the closed Lane vocabulary."
        ),
    )
    from_lane: Optional[Union[Lane, str]] = Field(
        None,
        description=(
            "Lane the WP is transitioning from (None for initial); an open state name "
            "when definition is set"
        ),
    )
    to_lane: Union[Lane, str] = Field(
        ...,
        description="Lane the WP is transitioning to; an open state name when definition is set",
    )
    actor: Union[str, Dict[str, Any]] = Field(
        ...,
        description=(
            "Who initiated the transition. Accepts either a plain string identifier "
            "(e.g. 'claude', 'user', 'migration') or a structured dict carrying "
            "richer audit fields such as {role, profile, tool, model}. Use "
            "``actor_label`` for a canonical string form. The status diary "
            "(``diary.decode_actor``) accepts exactly {role, profile, tool, model}, "
            "or those four plus profile_source (one of invocation, flag, "
            "agent_string, wp_frontmatter, or null; null exactly when profile is "
            "null)."
        ),
    )
    force: bool = Field(False, description="Whether this is a forced transition")
    reason: Optional[str] = Field(
        None, description="Reason for the transition (required when force=True)"
    )
    execution_mode: ExecutionMode = Field(..., description="How the work-package is being executed")
    review_ref: Optional[str] = Field(
        None,
        description=(
            "Reference to an external review — a pointer (review-cycle://…, "
            "feedback://…, auto-approval:…, a PR ref), never prose (#3954: the "
            "240-byte relay attr bound drops a prose-carrying ref whole)"
        ),
    )
    summary: Optional[str] = Field(
        None,
        description=(
            "One-line, human-readable gist of this transition for the NOW view "
            "(spec-kitty/spec-kitty#4327). Producer-supplied and producer-validated "
            "(the CLI bounds it to one printable line of at most 240 UTF-8 bytes "
            "at creation); the zeitgeist codec projects it as the bounded "
            "``summary`` attr and never broadcasts this raw field. The full "
            "note stays in ``reason``."
        ),
    )
    evidence: Optional[DoneEvidence] = Field(
        None, description="Evidence bundle (required when to_lane=DONE)"
    )

    @field_validator("from_lane", "to_lane", mode="wrap")
    @classmethod
    def _decode_state(
        cls, value: Any, handler: ValidatorFunctionWrapHandler, info: ValidationInfo
    ) -> Any:
        """The closed ``Lane`` (aliases included) on a 12.x payload; an open name otherwise.

        ``definition`` is declared before both lanes, so ``info.data`` holds it.
        A payload without one, or with ``definition: None`` (the Python default),
        validates exactly as the 12.x ``Lane`` field did, with the same errors.
        """
        if info.data.get("definition") is None:
            if value is None and info.field_name == "from_lane":
                return None
            if isinstance(value, str) and value in LANE_ALIASES:
                value = LANE_ALIASES[value].value
            return _LANE_ADAPTER.validate_python(value)
        if isinstance(value, str) and not isinstance(value, Lane):
            return open_state_name(value, info.field_name or "state")
        return handler(value)

    @property
    def referenced(self) -> bool:
        """Whether the payload carries its own ``definition`` (13.0.0, #377)."""
        return self.definition is not None

    @model_serializer(mode="wrap")
    def _omit_unset_definition(self, handler: SerializerFunctionWrapHandler):  # type: ignore[no-untyped-def]
        """Serialize ``definition`` only when set: a 12.x payload dumps exactly as before.

        Unannotated on purpose: a return annotation replaces the model's
        serialization JSON schema with the annotation's.
        """
        return _without_unset_definition(handler(self))

    @field_validator("actor", mode="after")
    @classmethod
    def _validate_actor(cls, v: Union[str, Dict[str, Any]]) -> Union[str, Dict[str, Any]]:
        """Ensure actor is a non-empty string or non-empty dict."""
        if isinstance(v, str):
            if not v.strip():
                raise ValueError("actor string must be non-empty")
            return v
        if isinstance(v, dict):
            if not v:
                raise ValueError("actor dict must be non-empty")
            return v
        raise ValueError("actor must be a string or dict")

    @property
    def actor_label(self) -> str:
        """Canonical string form of ``actor`` for reducers, logs, and display.

        Returns the string itself if ``actor`` is a string. For dict actors,
        prefers ``profile`` then ``role`` then ``display_name`` then ``actor_id``
        then the first non-empty string value, falling back to ``"unknown"``.

        Intentionally a plain ``@property`` rather than ``@computed_field`` so
        that the derived value is not round-tripped through ``model_dump()``
        (which would conflict with ``extra="forbid"`` on reload).
        """
        if isinstance(self.actor, str):
            return self.actor
        for key in ("profile", "role", "display_name", "actor_id"):
            value = self.actor.get(key)
            if isinstance(value, str) and value:
                return value
        for value in self.actor.values():
            if isinstance(value, str) and value:
                return value
        return "unknown"

    @model_validator(mode="after")
    def _check_business_rules(self) -> "StatusTransitionPayload":
        """Enforce business rules on the transition payload."""
        if self.force and (self.reason is None or self.reason.strip() == ""):
            raise ValueError("force=True requires a non-empty reason")
        if self.referenced:
            return self
        if self.to_lane in {Lane.APPROVED, Lane.DONE} and self.evidence is None:
            raise ValueError("to_lane in {'approved', 'done'} requires evidence")
        return self


class TransitionError(SpecKittyEventsError):
    """A status transition refused by its producer, with the violation strings.

    The package raises it nowhere since 13.0.0 (#394): it keeps no lane rules.
    It stays for producers that report a refusal in this shape
    (``validation_errors.transition_error_to_validation_error``).
    """

    def __init__(self, violations: Tuple[str, ...]) -> None:
        self.violations = violations
        super().__init__(f"Invalid transition: {'; '.join(violations)}")


# ---------------------------------------------------------------------------
# Section 5: Ordering
# ---------------------------------------------------------------------------


def status_event_sort_key(event: Event) -> Tuple[int, int, str, str]:
    """Deterministic sort key for status events.

    Delegates to :func:`spec_kitty_events.ordering.canonical_order_key`:
    ``(1 if clocked else 0, clock or 0, utc_timestamp_iso, event_id)``.
    """
    return canonical_order_key(event)


def dedup_events(events: Sequence[Event]) -> List[Event]:
    """Remove duplicate events by event_id, preserving first occurrence."""
    seen: Set[str] = set()
    result: List[Event] = []
    for event in events:
        if event.event_id not in seen:
            seen.add(event.event_id)
            result.append(event)
    return result


# ---------------------------------------------------------------------------
# Section 6: Reducer
# ---------------------------------------------------------------------------


class WPState(BaseModel):
    """Per-work-package current state from reducer."""

    model_config = ConfigDict(frozen=True)

    wp_id: str = Field(..., min_length=1)
    #: A ``Lane`` from a 12.x payload; the state as written from a referenced one.
    current_lane: Union[Lane, str]
    last_event_id: str = Field(..., min_length=1)
    last_transition_at: datetime
    evidence: Optional[DoneEvidence] = None
    #: The definition the state was written under; ``None`` for a 12.x payload.
    definition: Optional[DefinitionReference] = None

    @model_serializer(mode="wrap")
    def _omit_unset_definition(self, handler: SerializerFunctionWrapHandler):  # type: ignore[no-untyped-def]
        """Serialize ``definition`` only when set, so a 12.x state dumps as before.

        Unannotated on purpose: a return annotation replaces the model's
        serialization JSON schema with the annotation's.
        """
        return _without_unset_definition(handler(self))


class TransitionAnomaly(BaseModel):
    """Records a record the reducer did not fold (malformed, discontinuous or ignored)."""

    model_config = ConfigDict(frozen=True)

    event_id: str = Field(..., min_length=1)
    wp_id: str = Field(..., min_length=1)
    from_lane: Optional[Union[Lane, str]] = None
    to_lane: Optional[Union[Lane, str]] = None
    reason: str = Field(..., min_length=1)


class ReducedStatus(BaseModel):
    """Output of the reference reducer."""

    model_config = ConfigDict(frozen=True)

    wp_states: Dict[str, WPState] = Field(default_factory=dict)
    anomalies: List[TransitionAnomaly] = Field(default_factory=list)
    event_count: int = Field(default=0, ge=0)
    last_processed_event_id: Optional[str] = None


def _state_value(lane: Optional[Union[Lane, str]]) -> Optional[str]:
    """A lane or open state name as its plain value (``None`` stays ``None``)."""
    if isinstance(lane, Lane):
        return lane.value
    return lane


def _carries_definition(event: Event) -> bool:
    return isinstance(event.payload, dict) and event.payload.get("definition") is not None


def _dedup_referenced_status_events(
    sorted_events: List[Event],
) -> Tuple[List[Event], List[TransitionAnomaly]]:
    """:func:`dedup_events`, except for an ``event_id`` shared with a referenced payload.

    Such a group keeps its canonical-minimum event, whatever the input order, and
    reports each event that disagrees with it (13.0.0, #377); identical events are
    one event. A group with no referenced payload keeps its first event, as before.
    """
    groups: Dict[str, List[Event]] = {}
    for event in sorted_events:
        groups.setdefault(event.event_id, []).append(event)
    if all(
        len(group) == 1 or not any(map(_carries_definition, group)) for group in groups.values()
    ):
        return dedup_events(sorted_events), []
    kept: List[Event] = []
    anomalies: List[TransitionAnomaly] = []
    for group in groups.values():
        if len(group) == 1 or not any(map(_carries_definition, group)):
            kept.append(group[0])
            continue

        def _key(event: Event) -> str:
            return json.dumps(event.model_dump(mode="json"), sort_keys=True)

        winner = min(group, key=_key)
        kept.append(winner)
        reported: Set[str] = {_key(winner)}
        for event in sorted(group, key=_key):
            key = _key(event)
            if key in reported:
                continue
            reported.add(key)
            payload = event.payload if isinstance(event.payload, dict) else {}
            wp_id = payload.get("wp_id")
            anomalies.append(
                TransitionAnomaly(
                    event_id=event.event_id,
                    wp_id=wp_id if isinstance(wp_id, str) and wp_id else "<unknown>",
                    reason="duplicate_event_id_disagrees: another event with this id was kept",
                )
            )
    return sorted(kept, key=status_event_sort_key), anomalies


def _rollback_aware_order(
    group: List[Tuple[Event, StatusTransitionPayload]],
) -> List[Tuple[Event, StatusTransitionPayload]]:
    """Within a concurrent group, ensure reviewer rollbacks are applied last."""

    def _is_rollback(payload: StatusTransitionPayload) -> bool:
        return (
            not payload.referenced
            and payload.from_lane in {Lane.FOR_REVIEW, Lane.IN_REVIEW}
            and payload.to_lane == Lane.IN_PROGRESS
            and payload.review_ref is not None
        )

    non_rollbacks: List[Tuple[Event, StatusTransitionPayload]] = [
        (e, p) for e, p in group if not _is_rollback(p)
    ]
    rollbacks: List[Tuple[Event, StatusTransitionPayload]] = [
        (e, p) for e, p in group if _is_rollback(p)
    ]
    return non_rollbacks + rollbacks


def reduce_status_events(events: Sequence[Event]) -> ReducedStatus:
    """Reduce status events to per-WP current lane state.

    Pipeline: filter -> sort -> dedup -> rollback-aware reduce.
    Pure function, no I/O. Deterministic for any permutation.

    A fold of the record, not a judge of it: a record applies when its
    ``from_lane`` continues the state held (a forced 12.x record may skip
    that check), a bootstrap-planned record only seeds, and no lane-transition
    rule is applied (13.0.0, #394). A record that does not apply is reported
    in ``anomalies``.
    """
    # 1. Filter: keep only WPStatusChanged events
    status_events = [e for e in events if e.event_type == WP_STATUS_CHANGED]

    # 2. Sort: deterministic ordering
    sorted_events = sorted(status_events, key=status_event_sort_key)

    # 3. Dedup (a disagreeing duplicate of a referenced payload is reported)
    unique_events, anomalies = _dedup_referenced_status_events(sorted_events)

    if not unique_events:
        return ReducedStatus()

    def _safe_lane(raw_lane: object) -> Optional[Lane]:
        if isinstance(raw_lane, Lane):
            return raw_lane
        if isinstance(raw_lane, str):
            try:
                return normalize_lane(raw_lane)
            except ValidationError:
                return None
        return None

    # 4. Parse payloads
    parsed: List[Tuple[Event, StatusTransitionPayload]] = []
    for event in unique_events:
        try:
            payload = StatusTransitionPayload.model_validate(event.payload)
            parsed.append((event, payload))
        except Exception as exc:
            payload_dict = event.payload if isinstance(event.payload, dict) else {}
            wp_id_raw = payload_dict.get("wp_id")
            wp_id = wp_id_raw if isinstance(wp_id_raw, str) and wp_id_raw else "<unknown>"
            anomalies.append(
                TransitionAnomaly(
                    event_id=event.event_id,
                    wp_id=wp_id,
                    from_lane=_safe_lane(payload_dict.get("from_lane")),
                    to_lane=_safe_lane(payload_dict.get("to_lane")),
                    reason=f"payload validation failed: {exc}",
                )
            )
            continue

    if not parsed:
        return ReducedStatus(
            anomalies=anomalies,
            event_count=len(unique_events),
            last_processed_event_id=unique_events[-1].event_id,
        )

    # 5. Rollback-aware reordering: group by (wp_id, lamport_clock); unclocked = singleton
    # Use insertion-order dict grouping to handle interleaving keys correctly.
    grouped: List[List[Tuple[Event, StatusTransitionPayload]]] = []
    grouped_by_key: Dict[
        Tuple[str, Optional[int], str], List[Tuple[Event, StatusTransitionPayload]]
    ] = {}
    for event, payload in parsed:
        # An unclocked event is never concurrent: it forms its own singleton group.
        key = (
            payload.wp_id,
            event.lamport_clock,
            event.event_id if event.lamport_clock is None else "",
        )
        grouped_by_key.setdefault(key, []).append((event, payload))
    for group in grouped_by_key.values():
        grouped.append(_rollback_aware_order(group))

    # Per WP, every payload from its first referenced one on folds by continuity
    # only (13.0.0, #377); payloads before it keep the 12.x fold: the force
    # exemption from continuity and the bootstrap-planned rule. Neither path
    # judges whether a move is permitted (#394).
    continuity_from: Dict[str, int] = {}
    for position, (_event, payload) in enumerate(parsed):
        if payload.referenced:
            continuity_from.setdefault(payload.wp_id, position)
    continuity_only: Set[str] = {
        event.event_id
        for position, (event, payload) in enumerate(parsed)
        if continuity_from.get(payload.wp_id, len(parsed)) <= position
    }

    # 6. Sequential reduce with concurrent-group awareness
    wp_states: Dict[str, WPState] = {}

    for group in grouped:
        # Snapshot state at the start of each concurrent group.
        # Within a group, every record's from_lane is checked against the
        # snapshot, and the last continuing record wins (overwriting earlier ones).
        snapshot: Dict[str, Optional[WPState]] = {}
        for _evt, p in group:
            if p.wp_id not in snapshot:
                snapshot[p.wp_id] = wp_states.get(p.wp_id)

        for event, payload in group:
            wp_id = payload.wp_id
            snapped = snapshot[wp_id]

            if event.event_id in continuity_only:
                # Record-level continuity only: no bootstrap rule, no force
                # exemption (wayfinder ADR-0008 §3).
                # Against the state the record holds now, not the group's
                # snapshot: of two referenced writes from one state at one
                # clock, the one folded first holds and the other is reported.
                current = wp_states.get(wp_id)
                held = current.current_lane if current else None
                if _state_value(payload.from_lane) != _state_value(held):
                    anomalies.append(
                        TransitionAnomaly(
                            event_id=event.event_id,
                            wp_id=wp_id,
                            from_lane=payload.from_lane,
                            to_lane=payload.to_lane,
                            reason=(
                                "discontinuous: from_lane "
                                f"{_state_value(payload.from_lane)!r} is not the state held "
                                f"({_state_value(held)!r})"
                            ),
                        )
                    )
                    continue
                wp_states[wp_id] = WPState(
                    wp_id=wp_id,
                    current_lane=payload.to_lane,
                    last_event_id=event.event_id,
                    last_transition_at=event.timestamp,
                    evidence=payload.evidence,
                    definition=payload.definition,
                )
                continue

            # Bootstrap-planned events are initialize-only. They may seed
            # initial PLANNED state but must never regress a WP that already
            # has a later lane recorded (issue spec-kitty-events#25).
            if is_bootstrap_planned_event(payload) and snapped is not None:
                current_lane_value = (
                    snapped.current_lane.value
                    if isinstance(snapped.current_lane, Lane)
                    else str(snapped.current_lane)
                )
                anomalies.append(
                    TransitionAnomaly(
                        event_id=event.event_id,
                        wp_id=wp_id,
                        from_lane=payload.from_lane,
                        to_lane=payload.to_lane,
                        reason=(
                            "bootstrap planned ignored: WP already "
                            f"initialized at {current_lane_value}"
                        ),
                    )
                )
                continue

            # Check from_lane matches state at group start
            expected_lane = snapped.current_lane if snapped else None
            if payload.from_lane != expected_lane:
                if payload.force:
                    # Historical/bootstrap migration events (e.g. frontmatter-to-JSONL
                    # backfill) legitimately carry mid-lifecycle from_lane values.
                    # StatusTransitionPayload requires a non-empty reason when
                    # force=true, which provides the audit trail.
                    logger.warning(
                        "forced transition bypassing from_lane mismatch: "
                        "wp=%s event=%s expected=%s got=%s reason=%s",
                        wp_id,
                        event.event_id,
                        expected_lane,
                        payload.from_lane,
                        payload.reason,
                    )
                else:
                    anomalies.append(
                        TransitionAnomaly(
                            event_id=event.event_id,
                            wp_id=wp_id,
                            from_lane=payload.from_lane,
                            to_lane=payload.to_lane,
                            reason=(
                                f"from_lane mismatch: expected {expected_lane}, "
                                f"got {payload.from_lane}"
                            ),
                        )
                    )
                    continue

            # Apply transition (last continuing record in group wins)
            evidence = payload.evidence if payload.to_lane == Lane.DONE else None
            wp_states[wp_id] = WPState(
                wp_id=wp_id,
                current_lane=payload.to_lane,
                last_event_id=event.event_id,
                last_transition_at=event.timestamp,
                evidence=evidence,
            )

    # 7. Return
    return ReducedStatus(
        wp_states=wp_states,
        anomalies=anomalies,
        event_count=len(unique_events),
        last_processed_event_id=unique_events[-1].event_id,
    )
