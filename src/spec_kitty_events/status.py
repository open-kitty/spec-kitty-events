"""Status state model contracts for work-package lane transitions.

This module holds the wire form of a ``WPStatusChanged`` record
(``StatusTransitionPayload``), the sync-lane mappings and the reference reducer
that folds recorded transitions into per-WP state.

## Every record carries ``definition`` (13.0.0)

A ``WPStatusChanged`` payload names the lifecycle definition it was made under
(``definition``, #377); ``from_lane`` and ``to_lane`` are open state names of that
definition. Since #396 ``definition`` is required: a payload without one was
written for Events 12. The model refuses it, and ``reduce_status_events``
refuses a stream holding one with :class:`~spec_kitty_events.diary.Events12LogError`
(code ``EVENTS_12_LOG``). A 12.x release of this package still reads such records.

## No lane legality (13.0.0)

Events is a ledger: it records transitions and reconstructs state from the
record, and it does not judge whether a move is permitted. Lifecycle legality
belongs to core and the Charter-defined lifecycles (Operator ruling of
2026-12-25; open-kitty/wayfinder ADR-0008). Package 13.0.0 therefore removed
``validate_transition`` and the 12.x lane-transition rules (#394), and the 12.x
record rules with them (#396): the closed ``Lane`` vocabulary on the payload,
the ``doing`` alias, the ``approved``/``done`` evidence rule, the bootstrap-planned
seed rule, the ``force`` continuity exemption and the rollback ordering. What
the package still checks is form: open state names, the ``definition``
reference, a forced record's non-empty ``reason``, and the JSON Schema.

## Relationship to ReviewRollback

``ReviewRollbackPayload`` (``src/spec_kitty_events/lifecycle.py``) is a
mission-level record of a review rejection (``mission_id``, ``review_ref``,
``target_phase``, ``affected_wp_ids``, ``actor``). It complements, and does not
replace, the per-WP ``WPStatusChanged`` records of the same rollback; a
projection that wants both views reduces both streams.
"""

import json
from datetime import datetime
from enum import Enum
from types import MappingProxyType
from typing import (
    Any,
    Dict,
    List,
    Literal,
    Mapping,
    Optional,
    Sequence,
    Set,
    Tuple,
    Union,
)

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    ValidationInfo,
    field_validator,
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
    Events12LogError,
    State,
    open_state_name,
    parse_diary,
    reduce,
    refuse_events_12_rows,
)
from spec_kitty_events.models import Event, SpecKittyEventsError
from spec_kitty_events.ordering import canonical_order_key

#: Names re-exported from :mod:`spec_kitty_events.diary` (see the import
#: above): the shared ``status.events.jsonl`` -> kanban-state contract.
diary_reexports = (DiaryError, Events12LogError, State, parse_diary, reduce)


class Lane(str, Enum):
    """The incumbent Spec Kitty work-package lane names.

    Not a payload or state type since 13.0.0 (#396): a ``WPStatusChanged``
    payload carries open state names under its ``definition``. Kept as the
    domain of the sync-lane mappings (``CANONICAL_TO_SYNC_V1``/``V2``) and of
    ``harness_observation.HarnessObservationPayload.lane``.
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


WP_STATUS_CHANGED: str = "WPStatusChanged"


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
    """Evidence bundle a producer may record on a transition (no lane requires it)."""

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


#: A payload's ``from_lane``/``to_lane`` (open state name) JSON Schema form;
#: :func:`spec_kitty_events.diary.open_state_name` is the rule.
_OPEN_STATE_SCHEMA: Dict[str, Any] = {
    "type": "string",
    "minLength": 1,
    "pattern": NO_SPACE_OR_CONTROL_PATTERN,
}


def _open_state_schema(schema: Dict[str, Any]) -> None:
    """Give ``from_lane``/``to_lane``'s string form the open-name pattern (13.0.0, #377)."""
    properties = schema["properties"]
    for member in ("from_lane", "to_lane"):
        prop = properties[member]
        for branch in prop.get("anyOf", [prop]):
            if branch.get("type") == "string":
                branch.update(_OPEN_STATE_SCHEMA)


class StatusTransitionPayload(BaseModel):
    """Payload for a WPStatusChanged event describing a lane transition.

    ``definition`` is required (13.0.0, #396): ``from_lane`` and ``to_lane`` are
    open state names of that definition, kept as written, and no rule keyed on a
    lane name applies. A payload without ``definition`` was written for Events 12
    and is refused.
    """

    model_config = ConfigDict(frozen=True, extra="forbid", json_schema_extra=_open_state_schema)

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
    definition: DefinitionReference = Field(
        ...,
        description=(
            "The lifecycle definition the transition was made under (required since "
            "13.0.0). from_lane/to_lane are open state names of it; no lane-keyed rule "
            "applies."
        ),
    )
    from_lane: Optional[str] = Field(
        None,
        description="State the WP is transitioning from, an open state name (None: no state held)",
    )
    to_lane: str = Field(
        ...,
        description="State the WP is transitioning to, an open state name",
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
        None, description="Evidence bundle, recorded as the producer supplied it"
    )

    @field_validator("from_lane", "to_lane", mode="after")
    @classmethod
    def _open_state(cls, value: Optional[str], info: ValidationInfo) -> Optional[str]:
        """An open state name (``diary.open_state_name``); ``from_lane`` may be ``None``."""
        if value is None:
            return None
        return open_state_name(value, info.field_name or "state")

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
        """A forced transition records why it was forced."""
        if self.force and (self.reason is None or self.reason.strip() == ""):
            raise ValueError("force=True requires a non-empty reason")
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
    #: The state as written by the record that set it.
    current_lane: str
    last_event_id: str = Field(..., min_length=1)
    last_transition_at: datetime
    evidence: Optional[DoneEvidence] = None
    #: The definition the state was written under.
    definition: DefinitionReference


class TransitionAnomaly(BaseModel):
    """Records a record the reducer did not fold (malformed, discontinuous or ignored)."""

    model_config = ConfigDict(frozen=True)

    event_id: str = Field(..., min_length=1)
    wp_id: str = Field(..., min_length=1)
    from_lane: Optional[str] = None
    to_lane: Optional[str] = None
    reason: str = Field(..., min_length=1)


class ReducedStatus(BaseModel):
    """Output of the reference reducer."""

    model_config = ConfigDict(frozen=True)

    wp_states: Dict[str, WPState] = Field(default_factory=dict)
    anomalies: List[TransitionAnomaly] = Field(default_factory=list)
    event_count: int = Field(default=0, ge=0)
    last_processed_event_id: Optional[str] = None


def _dedup_status_events(
    sorted_events: List[Event],
) -> Tuple[List[Event], List[TransitionAnomaly]]:
    """Deduplicate by ``event_id``, independently of input order (13.0.0, #377).

    A group sharing an ``event_id`` keeps its canonical-minimum event and reports
    each event that disagrees with it; identical events are one event.
    """

    def _key(event: Event) -> str:
        return json.dumps(event.model_dump(mode="json"), sort_keys=True)

    groups: Dict[str, List[Event]] = {}
    for event in sorted_events:
        groups.setdefault(event.event_id, []).append(event)
    kept: List[Event] = []
    anomalies: List[TransitionAnomaly] = []
    for group in groups.values():
        if len(group) == 1:
            kept.append(group[0])
            continue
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


def _raw_state(value: object) -> Optional[str]:
    return value if isinstance(value, str) else None


def reduce_status_events(events: Sequence[Event]) -> ReducedStatus:
    """Reduce status events to per-WP current state.

    Pipeline: filter -> refuse Events 12 records -> sort -> dedup -> fold.
    Pure function, no I/O. Deterministic for any permutation.

    A fold of the record, not a judge of it: a record applies when its
    ``from_lane`` names the state the record holds for its WP (``None``: none),
    in canonical order, and is otherwise reported in ``anomalies``. No
    lane-transition, seed, ``force`` or rollback rule applies (13.0.0, #394,
    #396). A payload that does not validate is reported, not applied.

    Raises:
        Events12LogError: When any ``WPStatusChanged`` payload carries no
            ``definition`` (absent or ``null``): the stream was written for
            Events 12 (code ``EVENTS_12_LOG``).
    """
    # 1. Filter: keep only WPStatusChanged events
    status_events = [e for e in events if e.event_type == WP_STATUS_CHANGED]

    # 2. Refuse a stream holding any Events 12 record (#396)
    refuse_events_12_rows(
        {
            "event_id": e.event_id,
            "definition": e.payload.get("definition") if isinstance(e.payload, dict) else None,
        }
        for e in status_events
    )

    # 3. Sort, then dedup (a disagreeing duplicate is reported)
    sorted_events = sorted(status_events, key=status_event_sort_key)
    unique_events, anomalies = _dedup_status_events(sorted_events)

    if not unique_events:
        return ReducedStatus()

    # 4. Fold by record-level continuity, in canonical order
    wp_states: Dict[str, WPState] = {}
    for event in unique_events:
        try:
            payload = StatusTransitionPayload.model_validate(event.payload)
        except Exception as exc:
            payload_dict = event.payload if isinstance(event.payload, dict) else {}
            wp_id_raw = payload_dict.get("wp_id")
            anomalies.append(
                TransitionAnomaly(
                    event_id=event.event_id,
                    wp_id=wp_id_raw if isinstance(wp_id_raw, str) and wp_id_raw else "<unknown>",
                    from_lane=_raw_state(payload_dict.get("from_lane")),
                    to_lane=_raw_state(payload_dict.get("to_lane")),
                    reason=f"payload validation failed: {exc}",
                )
            )
            continue
        wp_id = payload.wp_id
        current = wp_states.get(wp_id)
        held = current.current_lane if current else None
        if payload.from_lane != held:
            anomalies.append(
                TransitionAnomaly(
                    event_id=event.event_id,
                    wp_id=wp_id,
                    from_lane=payload.from_lane,
                    to_lane=payload.to_lane,
                    reason=(
                        f"discontinuous: from_lane {payload.from_lane!r} is not the state "
                        f"held ({held!r})"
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

    return ReducedStatus(
        wp_states=wp_states,
        anomalies=anomalies,
        event_count=len(unique_events),
        last_processed_event_id=unique_events[-1].event_id,
    )
