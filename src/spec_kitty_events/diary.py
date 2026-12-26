"""Spec Kitty status diary (``status.events.jsonl``) contracts and reducer.

The *diary* is the append-only JSONL event log each Spec Kitty mission keeps
at ``kitty-specs/<mission>/status.events.jsonl``. Its wire format is part of
this package's contract: the CLI writes it, and a reader reduces it directly
instead of trusting the derived ``status.json`` (planning issue
EXPERIMENTAL-spec-kitty-events#41).

This module is the canonical ``status.events.jsonl -> kanban state``
reducer. It was moved verbatim from the CLI
(``specify_cli/status/models.py`` + ``specify_cli/status/reducer.py`` +
the pure halves of ``specify_cli/status/store.py``, ``core/paths.py`` and
``mission_metadata.py``) so the CLI and every other reader share one implementation.
Adaptations from the CLI are limited to:

* The entry point takes raw wire rows (:func:`reduce`) rather than typed
  records; :func:`parse_diary` performs the row partition the CLI's
  ``store.read_event_stream`` performed, minus the filesystem I/O and the
  legacy ``meta.json`` mission_id back-fill (a dossier reader resolves
  identity from the rows it already has).
* ``State`` is the reduced snapshot. It carries every field the CLI's
  ``StatusSnapshot`` carries except ``retrospective``: that attachment is
  computed by the CLI's materialize step after reduction (it needs the
  CLI-side retrospective schema), never by :func:`reduce`.

Wire format (one JSON object per line)::

    {"event_id": "01HXYZ...", "mission_slug": "034-feature", "wp_id": "WP01",
     "from_lane": "planned", "to_lane": "claimed", "at": "2026-02-08T12:00:00Z",
     "actor": "claude", "force": false, "execution_mode": "worktree",
     "reason": null, "review_ref": null, "evidence": null}

Row partition rules (:func:`parse_diary`):

* ``kind == "annotation"`` decodes as an off-axis :class:`InnerStateChanged`
  runtime-state annotation and is folded by the reducer.
* ``kind == "operational_fact"`` decodes as a typed operational fact
  (:class:`spec_kitty_events.operational_fact.OperationalFactRow`, 13.0.0, #379),
  recorded per WP in ``State.operational_facts``; it moves no lane.
* A row carrying an unknown ``kind`` value fails loud
  (:class:`DiaryError`) -- silently skipping it would lose runtime state.
* Any other row carrying an ``event_type`` key (mission-level events from
  non-status emitters: Decision Point events and any future writer that
  shares this file) or a ``retrospective.*`` ``event_name`` is ignored in
  place -- descriptive lifecycle events, not lane transitions.
* Everything else must decode as a lane :class:`StatusEvent`; a malformed
  lane row raises :class:`DiaryError`.

Every lane row carries ``definition`` (13.0.0, spec-kitty-events#377, #396).
A row carrying ``definition`` (:class:`DefinitionRef`) has open state names,
form-checked only, and folds by record-level continuity only
(:func:`_fold_continuity`): a row applies when its ``from_lane`` names the state
the record holds (``None``: none), and is otherwise reported in
:attr:`State.anomalies`, not applied. No rule keyed on a lane name runs.

A lane row without ``definition`` was written for Events 12. Package 13.0.0
does not read it: :func:`parse_diary`, :func:`reduce` and :func:`reduce_parsed`
refuse the whole log, mixed logs included, with :class:`Events12LogError`
(code :data:`EVENTS_12_LOG`). The file is not changed; a 12.x release of this
package still reads it.
"""

from __future__ import annotations

import json
import logging
import re
from collections.abc import Iterable, Mapping
from dataclasses import dataclass, field, fields
from typing import Any, ClassVar, TypeAlias

from spec_kitty_events.models import SpecKittyEventsError

logger = logging.getLogger(__name__)

__all__ = [
    "ANNOTATION_KIND",
    "OPERATIONAL_FACT_KIND",
    "EVENTS_12_LOG",
    "IDEMPOTENCY_KEY_PATTERN",
    "SNAPSHOT_FILENAME",
    "ActorField",
    "DefinitionRef",
    "DiaryError",
    "DoneEvidence",
    "EventStream",
    "Events12LogError",
    "InnerStateChanged",
    "RepoEvidence",
    "ReviewApproval",
    "ReviewOverride",
    "ReviewResult",
    "State",
    "StatusEvent",
    "VerificationResult",
    "WPInnerStateDelta",
    "actor_identity_str",
    "assert_safe_path_segment",
    "decode_actor",
    "definition_string",
    "mission_identity_fields",
    "mission_number_from_slug",
    "open_state_name",
    "parse_diary",
    "reduce",
    "reduce_parsed",
    "refuse_events_12_rows",
    "safe_mission_slug",
    "with_tracked_mission_slug_aliases",
]


class DiaryError(SpecKittyEventsError):
    """Raised when a status-diary row cannot be decoded.

    Fail-loud counterpart of the CLI store's ``StoreError``: a corrupted or
    structurally invalid lane/annotation row must never be silently skipped,
    because a silent skip loses runtime state while pretending to reduce.
    """


#: Stable code of :class:`Events12LogError`: the log holds a lane row written
#: for Events 12 (no ``definition``), which package 13.0.0 does not read (#396).
EVENTS_12_LOG = "EVENTS_12_LOG"


class Events12LogError(DiaryError):
    """The log holds a status row without ``definition``: it was written for Events 12.

    Package 13.0.0 reads only rows that carry ``definition`` and refuses a log
    holding any row without one, mixed logs included (Operator ruling of
    2026-12-25, #396). The log on disk is not changed; a 12.x release of this
    package still reads it. Route on :attr:`code` (:data:`EVENTS_12_LOG`), not on
    the message.
    """

    code: ClassVar[str] = EVENTS_12_LOG

    def __init__(self, row_count: int, event_id: Any) -> None:
        self.row_count = row_count
        self.event_id = event_id
        super().__init__(
            f"{EVENTS_12_LOG}: this log was written for Events 12: {row_count} status "
            f"row(s) carry no definition (event_id {event_id!r}). spec-kitty-events 13 "
            "reads only rows that carry definition; read this log with a "
            "spec-kitty-events 12.x release."
        )


def refuse_events_12_rows(rows: Iterable[Any]) -> None:
    """Raise :class:`Events12LogError` if any status row carries no ``definition``.

    ``rows`` are :class:`StatusEvent` records or raw row mappings; a mapping
    whose ``definition`` is absent or ``null``, or a record whose ``definition``
    is ``None``, is an Events 12 row. The error names the row count and the
    smallest ``event_id`` among them, so it does not depend on row order.
    """
    found: list[str] = []
    for row in rows:
        if isinstance(row, Mapping):
            definition, event_id = row.get("definition"), row.get("event_id")
        else:
            definition, event_id = getattr(row, "definition", None), getattr(row, "event_id", None)
        if definition is None:
            found.append(json.dumps(event_id, sort_keys=True, default=str))
    if found:
        raise Events12LogError(len(found), json.loads(min(found)))


#: Wire discriminator for off-axis runtime-state annotation events
#: (:class:`InnerStateChanged`). These are surfaced to the reducer -- never
#: skip-and-dropped -- and are decoded by :meth:`InnerStateChanged.from_dict`,
#: never :meth:`StatusEvent.from_dict`.
ANNOTATION_KIND = "annotation"

#: Wire discriminator for an operational-fact row (13.0.0, #379), decoded by
#: :class:`spec_kitty_events.operational_fact.OperationalFactRow`.
OPERATIONAL_FACT_KIND = "operational_fact"

#: Filename of the derived snapshot the CLI writes next to the diary. The
#: dossier read model reduces the diary itself; this constant names the
#: derived artifact it must no longer trust.
SNAPSHOT_FILENAME = "status.json"

ULID_PATTERN = re.compile(r"^[0-9A-HJKMNP-TV-Z]{26}$")

#: The form of a row's optional ``idempotency_key`` (spec-kitty-events#418): the key a client sent with
#: the write that produced the row, which the Events write service stores in every row of that write so
#: that a retry with the same key is recognised from the ledger alone, after a restart or in a clone.
#: Match it with ``fullmatch``: under ``match`` or ``search`` Python's ``$`` also matches before a final
#: newline. The text keeps ``$`` because it is the ``pattern`` of the operational-fact model, and
#: pydantic's regex engine, which has no look-around, reads ``$`` as the end of the text. The published
#: schemas spell the end ``(?![\s\S])`` instead (the producer contract, and the operational-fact row
#: schema through ``operational_fact._fact_row_schema``), since a JSON Schema validator on Python's ``re``
#: would match ``$`` before a final newline.
IDEMPOTENCY_KEY_PATTERN = re.compile(r"^[A-Za-z0-9._:-]{1,128}$")


def _idempotency_key_value(value: Any) -> str | None:
    """A row's ``idempotency_key`` as a tolerant reader takes it: text of the published form, else no key.

    A key that is not text, or text not of ``IDEMPOTENCY_KEY_PATTERN``'s form (empty, with a space,
    longer than 128 characters), is read as no key and the rest of the row reads: the key never changes
    what the record holds.
    """
    return value if isinstance(value, str) and IDEMPOTENCY_KEY_PATTERN.fullmatch(value) else None


def _idempotency_key(data: Mapping[str, Any]) -> str | None:
    """A row's ``idempotency_key`` as read (:func:`_idempotency_key_value`)."""
    return _idempotency_key_value(data.get("idempotency_key"))


# ---------------------------------------------------------------------------
# Definition reference and open state names (spec-kitty-events#377, 13.0.0)
# ---------------------------------------------------------------------------


@dataclass(frozen=True)
class DefinitionRef:
    """The lifecycle definition a lane-transition row was made under.

    ``lifecycle_id`` names the lifecycle, ``definition_ref`` the Mission Type
    definition Core recorded at create, and ``revision`` that definition's
    fingerprint. Events checks the form only: it never checks a state name
    against a lifecycle and never consults Charter (wayfinder ADR-0008 §3, §7).

    Every lane row carries one (13.0.0): its state names are open and it folds
    by record-level continuity only. A row without one was written for Events 12
    and is refused (:class:`Events12LogError`).
    """

    lifecycle_id: str
    definition_ref: str
    revision: str

    _KEYS: ClassVar[tuple[str, ...]] = ("lifecycle_id", "definition_ref", "revision")

    def to_dict(self) -> dict[str, Any]:
        return {
            "lifecycle_id": self.lifecycle_id,
            "definition_ref": self.definition_ref,
            "revision": self.revision,
        }

    @classmethod
    def from_dict(cls, data: Any) -> DefinitionRef:
        """Decode an explicit ``definition``: exactly three non-empty strings."""
        if not isinstance(data, Mapping):
            raise ValueError(f"definition must be an object, got {type(data).__name__}")
        keys = set(data)
        if keys != set(cls._KEYS):
            missing = sorted(set(cls._KEYS) - keys)
            extra = sorted(str(k) for k in keys - set(cls._KEYS))
            raise ValueError(f"definition keys: missing {missing}, unexpected {extra}")
        for key in cls._KEYS:
            definition_string(data[key], f"definition.{key}")
        return cls(data["lifecycle_id"], data["definition_ref"], data["revision"])


#: The characters a definition string may not hold: C0 and C1 controls, DEL and the line
#: and paragraph separators. The one rule, which
#: ``definition_reference.DEFINITION_STRING_PATTERN`` states for the schemas and every
#: binding (13.0.0, #402: the model used ``str.isprintable`` and refused more than the
#: schemas, so a NO-BREAK SPACE inside a free label was valid in one place only).
_DEFINITION_STRING_REFUSED = frozenset(
    [chr(c) for c in range(0x00, 0x20)] + [chr(c) for c in range(0x7F, 0xA0)] + ["\u2028", "\u2029"]
)


def definition_string(value: Any, member: str) -> str:
    """Return *value* if it is a well-formed definition string, else raise ``ValueError``.

    The one form rule for the opaque strings of a ``definition``: a non-empty string
    that neither starts nor ends with whitespace (``str.isspace``) and holds no control
    character (C0, DEL, C1) and no line or paragraph separator. Anything else is
    stored as written: Events never interprets the value.
    """
    if not isinstance(value, str) or not value or value[0].isspace() or value[-1].isspace():
        raise ValueError(
            f"{member} must be a non-empty string without surrounding whitespace, got {value!r}"
        )
    if any(ch in _DEFINITION_STRING_REFUSED for ch in value):
        raise ValueError(f"{member} has a control or separator character: {value!r}")
    return value


def open_state_name(value: Any, member: str = "state") -> str:
    """Return *value* if it is a well-formed open state name, else raise ``ValueError``.

    A state name on a referenced row is any non-empty string without whitespace
    or non-printable characters. Nothing else is checked: the vocabulary is the
    definition's (wayfinder ADR-0008 §4).
    """
    if not isinstance(value, str) or not value:
        raise ValueError(f"{member} must be a non-empty string, got {value!r}")
    if any(ch.isspace() or not ch.isprintable() for ch in value):
        raise ValueError(f"{member} must have no whitespace or control characters: {value!r}")
    return value


# ---------------------------------------------------------------------------
# Actor decoding
# ---------------------------------------------------------------------------

#: The ``actor`` on a ``StatusEvent`` / ``InnerStateChanged`` is EITHER a plain
#: ``str`` identity (the common case) OR a structured *resolved binding*: the
#: ``{role, profile, tool, model}`` dict, optionally with a fifth key
#: ``profile_source`` (#263). The dict form is the delivery vehicle that lets a
#: reader see the transition's *resolved* identity;
#: ``spec_kitty_events.status.StatusTransitionPayload.actor`` accepts
#: ``Union[str, Dict]``, so both shapes ride the envelope uncorrupted.
ActorField: TypeAlias = str | dict[str, str | None]

#: Key set of the structured actor every writer emits.
_STRUCTURED_ACTOR_FIELDS = ("role", "profile", "tool", "model")
#: The optional fifth key: where ``profile`` came from (#263, core #6400 / #6721).
_PROFILE_SOURCE_FIELD = "profile_source"
#: The closed ``profile_source`` vocabulary, core's ``ProfileSource``. ``null`` is
#: also accepted, exactly when ``profile`` is null.
_PROFILE_SOURCES: frozenset[str] = frozenset(
    {"invocation", "flag", "agent_string", "wp_frontmatter"}
)
_PROVENANCE_ACTOR_FIELDS = (*_STRUCTURED_ACTOR_FIELDS, _PROFILE_SOURCE_FIELD)
_ACCEPTED_ACTOR_KEY_SETS: tuple[frozenset[str], ...] = (
    frozenset(_STRUCTURED_ACTOR_FIELDS),
    frozenset(_PROVENANCE_ACTOR_FIELDS),
)


def decode_actor(value: Any) -> ActorField:
    """Decode a wire ``actor`` value, preserving a structured (dict) actor.

    A resolved-binding actor MUST survive the ``status.events.jsonl`` round-trip
    uncorrupted. The legacy ``from_dict`` decoders coerced *every* actor with
    ``str(...)`` -- silently flattening such a dict to its ``repr``
    (``"{'role': …}"``) with **no** exception (the load-bearing silent-corruption
    trap). This decoder validates and copies the dict, accepting exactly two key
    sets: ``{role, profile, tool, model}`` and those four plus ``profile_source``
    (#263). Every value must be ``str | None``; ``profile_source`` must be one of
    ``invocation``, ``flag``, ``agent_string``,
    ``wp_frontmatter`` or null, and null exactly when ``profile`` is null.
    Every other dict raises ``ValueError`` (fail closed). Every non-dict value is
    coerced to ``str`` (the legacy string-actor contract). The rule is core's
    ``specify_cli.status.models.decode_actor``.
    """
    if isinstance(value, dict):
        actual = frozenset(value)
        if actual not in _ACCEPTED_ACTOR_KEY_SETS:
            raise ValueError(
                "structured actor must contain exactly "
                f"{sorted(_STRUCTURED_ACTOR_FIELDS)!r} or "
                f"{sorted(_PROVENANCE_ACTOR_FIELDS)!r}; got {sorted(actual)!r}"
            )
        decoded: dict[str, str | None] = {}
        for field_name in _PROVENANCE_ACTOR_FIELDS:
            if field_name not in actual:
                continue
            field_value = value[field_name]
            if field_value is not None and not isinstance(field_value, str):
                raise ValueError(
                    "structured actor fields must be strings or null; "
                    f"{field_name!r} was {type(field_value).__name__}"
                )
            decoded[field_name] = field_value
        if _PROFILE_SOURCE_FIELD in decoded:
            _check_profile_source(decoded)
        return decoded
    return str(value)


def _check_profile_source(decoded: dict[str, str | None]) -> None:
    """Refuse an unknown ``profile_source`` or one whose null-ness differs from ``profile``."""
    source = decoded[_PROFILE_SOURCE_FIELD]
    if source is not None and source not in _PROFILE_SOURCES:
        raise ValueError(
            "structured actor profile_source must be one of "
            f"{sorted(_PROFILE_SOURCES)!r} or null; got {source!r}"
        )
    if (source is None) != (decoded["profile"] is None):
        raise ValueError(
            "structured actor profile_source must be null exactly when profile is null"
        )


def actor_identity_str(actor: ActorField) -> str:
    """Project an actor to its plain-string identity for guard / snapshot / display.

    A structured (dict) resolved-binding actor projects to its ``tool`` (the agent
    identity a plain-string actor already carries), falling back to ``role`` then
    ``""``. A ``str`` actor is returned verbatim. This keeps guard inputs and the
    reduced-snapshot ``actor`` slot ``str``-typed for the ``.strip()``/display
    consumers, while the dict itself still rides ``StatusEvent.actor`` to its
    readers untouched (the snapshot slot is a display identity, not the
    binding).
    """
    if isinstance(actor, dict):
        identity = actor.get("tool") or actor.get("role") or ""
        return str(identity)
    return actor


# ---------------------------------------------------------------------------
# Evidence models
# ---------------------------------------------------------------------------


@dataclass(frozen=True)
class RepoEvidence:
    """Evidence of code changes in a repository."""

    repo: str
    branch: str
    commit: str  # 7-40 hex chars
    files_touched: list[str] = field(default_factory=list)

    def to_dict(self) -> dict[str, Any]:
        d: dict[str, Any] = {
            "repo": self.repo,
            "branch": self.branch,
            "commit": self.commit,
        }
        if self.files_touched:
            d["files_touched"] = list(self.files_touched)
        return d

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> RepoEvidence:
        return cls(
            repo=data["repo"],
            branch=data["branch"],
            commit=data["commit"],
            files_touched=data.get("files_touched", []),
        )


@dataclass(frozen=True)
class VerificationResult:
    """Result of a verification command (test suite, linter, etc.)."""

    command: str
    result: str  # "pass", "fail", or "skip"
    summary: str

    def to_dict(self) -> dict[str, Any]:
        return {
            "command": self.command,
            "result": self.result,
            "summary": self.summary,
        }

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> VerificationResult:
        return cls(
            command=data["command"],
            result=data["result"],
            summary=data["summary"],
        )


@dataclass(frozen=True)
class ReviewApproval:
    """Reviewer approval or change request record."""

    reviewer: str
    verdict: str  # "approved" or "changes_requested"
    reference: str

    def to_dict(self) -> dict[str, Any]:
        return {
            "reviewer": self.reviewer,
            "verdict": self.verdict,
            "reference": self.reference,
        }

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> ReviewApproval:
        return cls(
            reviewer=data["reviewer"],
            verdict=data["verdict"],
            reference=data["reference"],
        )


@dataclass(frozen=True)
class DoneEvidence:
    """Evidence payload required for done transitions."""

    review: ReviewApproval
    repos: list[RepoEvidence] = field(default_factory=list)
    verification: list[VerificationResult] = field(default_factory=list)

    def to_dict(self) -> dict[str, Any]:
        d: dict[str, Any] = {"review": self.review.to_dict()}
        if self.repos:
            d["repos"] = [r.to_dict() for r in self.repos]
        if self.verification:
            d["verification"] = [v.to_dict() for v in self.verification]
        return d

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> DoneEvidence:
        return cls(
            review=ReviewApproval.from_dict(data["review"]),
            repos=[RepoEvidence.from_dict(r) for r in data.get("repos", [])],
            verification=[VerificationResult.from_dict(v) for v in data.get("verification", [])],
        )


@dataclass(frozen=True)
class ReviewResult:
    """Structured review outcome required for all outbound in_review transitions.

    Unifies the currently asymmetric approval (DoneEvidence.review: ReviewApproval)
    and rejection (review_ref: str) recording paths into a single typed contract.
    """

    reviewer: str
    verdict: str  # "approved" or "changes_requested"
    reference: str  # Approval ref or feedback:// URI
    feedback_path: str | None = None  # Resolved path to feedback file (rejection only)

    def to_dict(self) -> dict[str, Any]:
        data: dict[str, Any] = {
            "reviewer": self.reviewer,
            "verdict": self.verdict,
            "reference": self.reference,
        }
        if self.feedback_path is not None:
            data["feedback_path"] = self.feedback_path
        return data

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> ReviewResult:
        return cls(
            reviewer=data["reviewer"],
            verdict=data["verdict"],
            reference=data["reference"],
            feedback_path=data.get("feedback_path"),
        )


# ---------------------------------------------------------------------------
# Diary rows
# ---------------------------------------------------------------------------


def _refuse_float(data: Mapping[str, Any], fields_: tuple[str, ...], row: str) -> None:
    """Refuse a JSON float in a scalar the reducer keys, orders or spells (#298 case 3).

    ``str(float)`` (``1e+16``, ``1e-05``, ``10000000.0``) is not how the write
    service's Java fold spells a double, and the operator ruled (2026-11-29)
    that neither fold spells one: an ``event_id``, ``wp_id`` or ``at`` that
    decodes as a float is unreadable. ``bool`` is not a ``float``.
    """
    for name in fields_:
        if isinstance(data.get(name), float):
            raise ValueError(f"{row}.{name} must not be a JSON float")


def _wp_id(data: Mapping[str, Any], row: str) -> str:
    """The row's ``wp_id``, which the contract types as a string (#298 case 2).

    Operator re-ruling 2026-12-01: a number, boolean, ``null``, list or object
    is refused rather than ``str()``-coerced, on transitions and annotations
    alike, so the package and the write service's fold read the same rows.
    """
    value = data["wp_id"]
    if not isinstance(value, str):
        raise ValueError(f"{row}.wp_id must be a string, got {type(value).__name__}")
    return value


def _release_flag(value: Any) -> bool:
    """``release_runtime_claim`` as the contract types it: a boolean (#298 case 1).

    Operator re-ruling 2026-12-01: a non-boolean (``1``, ``"yes"``, ``0``, ``""``)
    is refused instead of ``bool()``-coerced; ``null`` reads as absent, like the
    delta's other optional fields.
    """
    if value is None:
        return False
    if not isinstance(value, bool):
        raise ValueError(f"release_runtime_claim must be a boolean, got {type(value).__name__}")
    return value


@dataclass(frozen=True)
class StatusEvent:
    """Immutable record of a single lane transition.

    Each event is one line in status.events.jsonl.

    Wire-format evolution:
    - Legacy events: carry only ``mission_slug`` for mission identity.
    - Newer events carry both ``mission_slug`` AND ``mission_id`` (the ULID
      from meta.json). ``mission_id`` is the canonical machine-facing
      identity; ``mission_slug`` is retained for human readability and
      backward compatibility.
    """

    event_id: str  # ULID
    mission_slug: str  # e.g. "034-feature-name"
    wp_id: str  # e.g. "WP01"
    # Open state names as written (spec-kitty-events#377); ``from_lane`` may be
    # ``None``: no state held.
    from_lane: str | None
    to_lane: str
    at: str  # ISO 8601 UTC
    # ``str`` identity OR a ``{role, profile, tool, model}`` structured
    # resolved binding; see :data:`ActorField` / :func:`decode_actor`.
    actor: ActorField
    force: bool
    execution_mode: str  # "worktree" or "direct_repo"
    reason: str | None = None
    review_ref: str | None = None
    evidence: DoneEvidence | None = None
    review_result: ReviewResult | None = None
    policy_metadata: dict[str, Any] | None = None
    # mission_id added later; None for rows that pre-date it.
    mission_id: str | None = None
    # The client's idempotency key of the write that produced the row (#418); None when it sent none.
    idempotency_key: str | None = None
    # The lifecycle definition the row was made under (13.0.0, #377); required
    # since #396. Keyword-only, so it can follow the defaulted fields.
    definition: DefinitionRef = field(kw_only=True)

    def __post_init__(self) -> None:
        object.__setattr__(self, "actor", decode_actor(self.actor))

    def to_dict(self) -> dict[str, Any]:
        d: dict[str, Any] = {
            "event_id": self.event_id,
            "mission_slug": self.mission_slug,
            "wp_id": self.wp_id,
            "from_lane": self.from_lane,
            "to_lane": self.to_lane,
            "at": self.at,
            "actor": self.actor,
            "force": self.force,
            "execution_mode": self.execution_mode,
            "reason": self.reason,
            "review_ref": self.review_ref,
            "evidence": self.evidence.to_dict() if self.evidence else None,
            "policy_metadata": self.policy_metadata,
        }
        if self.review_result is not None:
            d["review_result"] = self.review_result.to_dict()
        if self.mission_id is not None:
            d["mission_id"] = self.mission_id
        if self.idempotency_key is not None:
            d["idempotency_key"] = self.idempotency_key
        d["definition"] = self.definition.to_dict()
        return d

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> StatusEvent:
        _refuse_float(data, ("event_id", "wp_id", "at"), "StatusEvent")
        evidence_data = data.get("evidence")
        review_result_data = data.get("review_result")
        event_id = data["event_id"]
        mission_slug = data.get("mission_slug") or data.get("feature_slug", "")
        wp_id = _wp_id(data, "StatusEvent")
        if data.get("definition") is None:
            # An Events 12 row: :func:`parse_diary` refuses its log before this.
            raise Events12LogError(1, event_id)
        definition = DefinitionRef.from_dict(data["definition"])
        from_lane = (
            None if data["from_lane"] is None else open_state_name(data["from_lane"], "from_lane")
        )
        to_lane = open_state_name(data["to_lane"], "to_lane")
        if not isinstance(event_id, str) or not event_id:
            raise ValueError(f"event_id must be a non-empty string, got {event_id!r}")
        if not isinstance(data["at"], str) or not data["at"]:
            raise ValueError(f"at must be a non-empty string, got {data['at']!r}")
        return cls(
            event_id=event_id,
            mission_slug=mission_slug,
            wp_id=wp_id,
            from_lane=from_lane,
            to_lane=to_lane,
            at=data["at"],
            # Preserve a structured (dict) resolved-binding actor on read-back;
            # a scalar is coerced to ``str`` (decode_actor guards the trap).
            actor=decode_actor(data["actor"]),
            force=data["force"],
            execution_mode=data["execution_mode"],
            reason=data.get("reason"),
            review_ref=data.get("review_ref"),
            evidence=DoneEvidence.from_dict(evidence_data) if evidence_data else None,
            review_result=(
                ReviewResult.from_dict(review_result_data) if review_result_data else None
            ),
            policy_metadata=data.get("policy_metadata"),
            mission_id=data.get("mission_id"),
            idempotency_key=_idempotency_key(data),
            definition=definition,
        )


@dataclass(frozen=True)
class ReviewOverride:
    """Review-cycle override slot carried by an :class:`InnerStateChanged` delta.

    Pinned shape (do NOT reuse the review-result shape near the review-result
    slot and do NOT invent ``review_artifact_override_*`` fields): reference
    implementations pin these exact four fields and the :meth:`complete`
    predicate verbatim.
    """

    at: str
    actor: str
    wp_id: str
    reason: str

    @property
    def complete(self) -> bool:
        """True only when all four fields are non-empty."""
        return bool(self.at and self.actor and self.wp_id and self.reason)

    @property
    def is_release_sentinel(self) -> bool:
        """True only when ALL four fields are empty.

        This is the narrow "release" shape a ``--to planned`` rollback emits
        to explicitly clear a stale override (see the reducer's
        :func:`_apply_annotation_delta` docstring). It is deliberately
        narrower than ``not complete``: a *partially*-filled override (e.g.
        ``at``/``actor``/``wp_id`` present but a blank ``reason``) is
        incomplete but NOT a release sentinel -- it must still be persisted
        in the snapshot (so its non-completeness stays visible to gate
        consumers) rather than silently discarded as if no override attempt
        had ever been recorded.
        """
        return not (self.at or self.actor or self.wp_id or self.reason)

    def to_dict(self) -> dict[str, Any]:
        return {
            "at": self.at,
            "actor": self.actor,
            "wp_id": self.wp_id,
            "reason": self.reason,
        }

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> ReviewOverride:
        # Actor audit: the ``str(...)`` coercion is DELIBERATELY kept here.
        # ``ReviewOverride.actor`` is definitionally a scalar reviewer/agent
        # identity -- the resolved-binding dict actor is routed ONLY through
        # ``StatusEvent.actor`` (the transition) and the ``role``/
        # ``agent_profile``/``model``/``provider`` delta slots, NEVER through
        # a ``ReviewOverride``. A dict therefore never reaches this decoder,
        # so the coercion cannot flatten one.
        return cls(
            at=str(data["at"]),
            actor=str(data["actor"]),
            wp_id=str(data["wp_id"]),
            reason=str(data["reason"]),
        )


@dataclass(frozen=True)
class WPInnerStateDelta:
    """Typed partial runtime-state payload for an :class:`InnerStateChanged` event.

    Every field is optional; an absent (``None``) field leaves the
    corresponding reduced-snapshot slot untouched. This is deliberately a
    typed dataclass rather than a free ``dict[str, Any]``.

    ``tracker_refs`` is the *additive* channel (unions into the snapshot slot);
    ``tracker_refs_replace`` is the *replace* channel (wholesale-replaces the
    slot) so a replace does not resurrect stale refs. Both are delta inputs;
    the reduced snapshot exposes a single ``tracker_refs`` slot.

    **Resolved-binding group**: ``role``, ``agent_profile``,
    ``agent_profile_version``, ``model``, ``provider`` carry the *actual*
    runtime identity that resolved and ran a WP. They are event-sourced and
    folded latest-wins by the reducer -- a later pick-up/reassign replaces
    them. These are the **resolved actual**, deliberately distinct from the
    **authored recommendation** in frontmatter: never conflate "what ran"
    with "what was designed to run". Absence is valid -- a never-reclaimed WP
    leaves these slots ``None``.

    **Single-source-of-truth field list**: the plain ``str | None`` scalar
    fields are enumerated once in :data:`_SCALAR_FIELDS`, which backs both
    ``to_dict`` and ``from_dict``; ``is_empty`` iterates the dataclass fields
    directly. Adding a scalar slot is one field declaration plus one
    ``_SCALAR_FIELDS`` entry -- no method carries a hand-maintained field
    list. ``shell_pid`` (int coercion) and the container/typed fields
    (``subtasks``/``note``/``tracker_refs``/``tracker_refs_replace``/
    ``review``) are genuinely non-scalar and stay explicit.
    """

    shell_pid: int | None = None
    shell_pid_created_at: str | None = None
    # Subtask statuses are open names, recorded as written (13.0.0, #382).
    subtasks: Mapping[str, str] | None = None
    note: str | None = None
    tracker_refs: list[str] | None = None
    tracker_refs_replace: list[str] | None = None
    agent: str | None = None
    assignee: str | None = None
    review: ReviewOverride | None = None
    # Resolved-binding actuals -- pure ``str | None`` scalar slots folded
    # latest-wins by the reducer. Picked up automatically by _SCALAR_FIELDS /
    # is_empty.
    role: str | None = None
    agent_profile: str | None = None
    agent_profile_version: str | None = None
    model: str | None = None
    provider: str | None = None
    # Explicit claim-release marker. A bare ``agent=""`` (or any blank
    # scalar) is, by design, a NO-OP over the reducer's blank-protection
    # guard -- it must never clobber a real recorded value. But a legitimate
    # claim RELEASE (e.g. ``move-task --to planned``) needs a way to say
    # "clear the claim triple for real", which a per-field string sentinel
    # cannot express cleanly because the group is mixed-type (``shell_pid``
    # is ``int | None``, not ``str | None``). When ``True`` the reducer clears
    # ``agent``/``shell_pid``/``shell_pid_created_at`` (the claim triple) to
    # falsy, distinct from -- and unaffected by -- the bare empty-string
    # no-op guard. Not a member of ``_SCALAR_FIELDS`` (it is not a
    # ``str | None`` scalar) and not folded through ``_REPLACE_SLOTS`` -- it
    # is applied as its own explicit step in ``_apply_annotation_delta``.
    release_runtime_claim: bool = False

    #: Single authoritative list of the pure ``str | None`` scalar fields that
    #: round-trip trivially on the wire. Backs ``to_dict``/``from_dict`` (one
    #: source of truth). A new scalar slot is added here once; the two
    #: serializers pick it up as data. NOT a dataclass field (``ClassVar``).
    #: ``release_runtime_claim`` is deliberately EXCLUDED: it is a ``bool``,
    #: not a ``str | None`` scalar, and it must never be routed through the
    #: ``""`` -> ``None`` blank-protection normalization below (a ``bool``
    #: has no ``""`` state to normalize).
    _SCALAR_FIELDS: ClassVar[tuple[str, ...]] = (
        "shell_pid_created_at",
        "agent",
        "assignee",
        "role",
        "agent_profile",
        "agent_profile_version",
        "model",
        "provider",
    )

    def __post_init__(self) -> None:
        """Write-boundary normalization.

        An empty-string scalar runtime slot is meaningless -- it carries no
        attribution. Normalize ``""`` -> ``None`` for every ``str | None``
        scalar field so the append-only log **never records a blanking
        delta**: a stray ``agent: ""`` (or any blank scalar) can no longer
        clobber a real recorded value when the reducer folds it. This is the
        durable net; the reducer's empty-string no-op guard is the read-side
        belt-and-braces for logs written before this normalization existed.
        """
        for name in self._SCALAR_FIELDS:
            if getattr(self, name) == "":
                object.__setattr__(self, name, None)

    def is_empty(self) -> bool:
        """True when the delta touches no slot (all fields ``None``).

        Iterates the dataclass fields directly, so a newly-added optional
        field is covered automatically with no hand-maintained list to keep
        in sync.

        ``release_runtime_claim`` is the one field this scan does NOT apply
        the ``is None`` check to: it is a ``bool`` (default ``False``, never
        ``None``), so it is checked separately -- ``True`` alone makes the
        delta non-empty (a real claim-release request must actually be
        emitted); the default ``False`` never manufactures a non-empty delta
        on its own.
        """
        if self.release_runtime_claim:
            return False
        return all(
            getattr(self, f.name) is None for f in fields(self) if f.name != "release_runtime_claim"
        )

    def to_dict(self) -> dict[str, Any]:
        """Emit only present fields so the reducer's "absent leaves slot
        untouched" rule is unambiguous on the wire.

        Scalar fields are emitted by iterating the single ``_SCALAR_FIELDS``
        list; the non-scalar fields (``shell_pid`` int, ``subtasks``,
        ``note``, ``tracker_refs*``, ``review``) are handled explicitly.
        """
        d: dict[str, Any] = {}
        if self.shell_pid is not None:
            d["shell_pid"] = self.shell_pid
        if self.subtasks is not None:
            d["subtasks"] = dict(self.subtasks)
        if self.note is not None:
            d["note"] = self.note
        if self.tracker_refs is not None:
            d["tracker_refs"] = list(self.tracker_refs)
        if self.tracker_refs_replace is not None:
            d["tracker_refs_replace"] = list(self.tracker_refs_replace)
        if self.review is not None:
            d["review"] = self.review.to_dict()
        for name in self._SCALAR_FIELDS:
            value = getattr(self, name)
            if value is not None:
                d[name] = value
        if self.release_runtime_claim:
            d["release_runtime_claim"] = True
        return d

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> WPInnerStateDelta:
        subtasks_raw = data.get("subtasks")
        subtasks: dict[str, str] | None = None
        if subtasks_raw is not None:
            # Open names, recorded as written (13.0.0, #382): the form rule of a state
            # name, no vocabulary and no alias.
            subtasks = {
                str(sid): open_state_name(value, f"subtasks[{sid!r}]")
                for sid, value in subtasks_raw.items()
            }
        review_raw = data.get("review")
        review = ReviewOverride.from_dict(review_raw) if review_raw is not None else None
        shell_pid_raw = data.get("shell_pid")
        tracker_refs_raw = data.get("tracker_refs")
        tracker_refs_replace_raw = data.get("tracker_refs_replace")
        scalars: dict[str, Any] = {name: data.get(name) for name in cls._SCALAR_FIELDS}
        return cls(
            shell_pid=int(shell_pid_raw) if shell_pid_raw is not None else None,
            subtasks=subtasks,
            note=data.get("note"),
            tracker_refs=list(tracker_refs_raw) if tracker_refs_raw is not None else None,
            tracker_refs_replace=(
                list(tracker_refs_replace_raw) if tracker_refs_replace_raw is not None else None
            ),
            review=review,
            release_runtime_claim=_release_flag(data.get("release_runtime_claim")),
            **scalars,
        )


@dataclass(frozen=True)
class InnerStateChanged:
    """Off-axis (non-transition) runtime-state annotation event.

    Shares the append-only ``status.events.jsonl`` file with
    :class:`StatusEvent` but carries **no** ``from_lane``/``to_lane`` and can
    never traverse the FSM: it bypasses transition validation and never
    increments ``force_count``. The reducer folds its typed
    :class:`WPInnerStateDelta` into the per-WP runtime slots in a dedicated
    post-transition pass (its claim-triple writes alone are ordered against
    the claims, see :func:`reduce_parsed` step 4).
    """

    event_id: str  # ULID
    wp_id: str
    at: str  # ISO 8601 UTC
    # Widened to accept a structured resolved-binding actor for parity with
    # ``StatusEvent.actor``; ``decode_actor`` guards the ``from_dict``
    # round-trip against the ``str(dict)`` flattening trap.
    actor: ActorField
    delta: WPInnerStateDelta
    kind: str = ANNOTATION_KIND
    # The client's idempotency key of the write that produced the row (#418); None when it sent none.
    idempotency_key: str | None = None

    def __post_init__(self) -> None:
        object.__setattr__(self, "actor", decode_actor(self.actor))

    def to_dict(self) -> dict[str, Any]:
        d: dict[str, Any] = {
            "event_id": self.event_id,
            "kind": self.kind,
            "wp_id": self.wp_id,
            "at": self.at,
            "actor": self.actor,
            "delta": self.delta.to_dict(),
        }
        if self.idempotency_key is not None:
            d["idempotency_key"] = self.idempotency_key
        return d

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> InnerStateChanged:
        """Decode an annotation dict.

        Distinct from :meth:`StatusEvent.from_dict` (which hard-requires the
        ``from_lane``/``to_lane`` keys). Validates ``event_id`` against
        ``ULID_PATTERN`` and requires ``kind == "annotation"``.
        """
        event_id = data["event_id"]
        if not isinstance(event_id, str) or not ULID_PATTERN.match(event_id):
            raise ValueError(f"InnerStateChanged.event_id is not a valid ULID: {event_id!r}")
        kind = data.get("kind")
        if kind != ANNOTATION_KIND:
            raise ValueError(
                f"InnerStateChanged requires kind == '{ANNOTATION_KIND}', got {kind!r}"
            )
        _refuse_float(data, ("wp_id", "at"), "InnerStateChanged")
        delta_raw = data["delta"]
        return cls(
            event_id=event_id,
            kind=kind,
            wp_id=_wp_id(data, "InnerStateChanged"),
            at=str(data["at"]),
            # decode_actor: a dict resolved-binding actor round-trips
            # uncorrupted; a scalar is ``str``-coerced.
            actor=decode_actor(data["actor"]),
            delta=WPInnerStateDelta.from_dict(delta_raw),
            idempotency_key=_idempotency_key(data),
        )


@dataclass(frozen=True)
class EventStream:
    """Read-shape container partitioning the event log by kind.

    :func:`parse_diary` surfaces both lane ``transitions`` and off-axis
    ``annotations`` to the reducer without changing the on-disk file.
    """

    transitions: list[StatusEvent] = field(default_factory=list)
    annotations: list[InnerStateChanged] = field(default_factory=list)
    #: Operational-fact rows (13.0.0, #379) as read: unknown members dropped.
    facts: list[dict[str, Any]] = field(default_factory=list)
    #: What tolerant reading of the fact rows reported (unknown ``fact_type`` or value).
    fact_anomalies: list[dict[str, Any]] = field(default_factory=list)


# ---------------------------------------------------------------------------
# Mission slug safety (moved from specify_cli.core.paths)
# ---------------------------------------------------------------------------

# Grammar decision: interior-dot-allowed form so real mission-slug values
# (full 26-char ULIDs, ``<slug>-<mid8>`` directory names, numeric-prefix slugs,
# bare mid8, mission_id/mid8 values) survive without change.
#
# Rejects: empty/whitespace, ".", "..", any "/" or "\", non-ASCII, leading
# ".", and any value whose stripped form contains ".." as a substring.
_SAFE_PATH_SEGMENT_RE: re.Pattern[str] = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]*$")


def assert_safe_path_segment(value: str) -> str:
    """Return ``value`` if it is a single safe path segment; else raise ValueError.

    Rejects empty/whitespace-only, ``"."``, ``".."``, any ``"/"`` or ``"\\"``
    (path separators), non-ASCII input, values beginning with ``"."``
    (hidden-file style -- leading-dot rejected as traversal risk), and any
    value whose stripped form contains ``".."`` as a substring (dotted-
    traversal guard: ``"..foo"``, ``"foo.."``, ``"a..b"`` -- a grammar that
    only special-cases the two literal tokens would wrongly accept these).

    This is a **general safe-segment validator** (not slug-only): it also
    validates ``mission_id`` and ``mid8`` values, which carry the same format
    constraints.

    Raises:
        ValueError: When ``value`` is not a safe single path segment.
    """
    stripped = value.strip() if value else value

    # Reject empty or whitespace-only
    if not stripped:
        raise ValueError(
            f"Not a safe path segment: {value!r} — value must not be empty or whitespace-only."
        )

    # Reject leading or trailing whitespace — a value that differs from its
    # stripped form is ambiguous and would silently produce wrong path segments.
    if value != stripped:
        raise ValueError(
            f"Not a safe path segment: {value!r} — value must not contain leading or trailing whitespace."
        )

    # Reject any ".." substring (covers ..foo, foo.., a..b, and literal ..)
    if ".." in stripped:
        raise ValueError(
            f"Not a safe path segment: {value!r} — value must not contain '..' (traversal guard)."
        )

    # Reject leading dot (covers .hidden, .dot-only, etc.)
    if stripped.startswith("."):
        raise ValueError(
            f"Not a safe path segment: {value!r} — value must not begin with '.' (traversal guard)."
        )

    # Reject path separators (/ and \) — catches a/b, a\b, /absolute, trailing/
    if "/" in stripped or "\\" in stripped:
        raise ValueError(
            f"Not a safe path segment: {value!r} — value must not contain path separators."
        )

    # Reject non-ASCII and enforce the segment grammar
    if not _SAFE_PATH_SEGMENT_RE.fullmatch(stripped):
        raise ValueError(
            f"Not a safe path segment: {value!r} — value must match the canonical segment grammar "
            f"(ASCII alphanumerics, hyphens, underscores, and interior dots only; "
            f"must begin with an alphanumeric character)."
        )

    return value


def safe_mission_slug(slug: str | None, fallback: str) -> str:
    """Return *slug* when it is a safe single path segment, else *fallback*.

    The mission slug carried on a status snapshot originates from UNTRUSTED
    event-record content (``StatusEvent.mission_slug``, copied verbatim from a
    ``status.events.jsonl`` row). Any sink that joins that slug into a path
    and creates/writes a directory (the ``derived/<slug>/`` view writers)
    must never let a crafted ``"../../../../tmp/evil"`` slug escape the
    derived root.

    This is the fail-closed chokepoint: an unsafe slug downgrades to
    *fallback*, logging a warning. The downgrade is display-only -- the slug
    is used solely as a path segment and a display label, so substituting
    the trusted directory name has no correctness cost.

    Args:
        slug: The candidate slug (may be ``None`` or empty).
        fallback: The trusted replacement (e.g. ``feature_dir.name``).

    Returns:
        ``slug`` when valid; otherwise ``fallback``.
    """
    if not slug:
        return fallback
    try:
        assert_safe_path_segment(slug)
    except ValueError as exc:
        logger.warning(
            "Refusing to use unsafe mission_slug %r as a path segment (traversal guard); "
            "falling back to trusted %r: %s",
            slug,
            fallback,
            exc,
        )
        return fallback
    return slug


# ---------------------------------------------------------------------------
# Mission identity fields (moved from specify_cli.mission_metadata /
# specify_cli.identity.aliases)
# ---------------------------------------------------------------------------

_MISSION_NUMBER_PATTERN = re.compile(r"^(?P<number>\d+)-")


def mission_number_from_slug(mission_slug: str) -> int | None:
    """Extract the numeric mission prefix from a mission slug when present.

    Returns the prefix as an ``int`` if the slug starts with ``NNN-``,
    or ``None`` if no numeric prefix is found.

    Examples:
        "083-foo-bar" -> 83
        "foo-bar"     -> None
    """
    match = _MISSION_NUMBER_PATTERN.match(str(mission_slug).strip())
    if match is None:
        return None
    return int(match.group("number"))


def mission_identity_fields(
    mission_slug: str,
    mission_number: int | str | None = None,
    mission_type: str | None = None,
) -> dict[str, str]:
    """Normalize canonical mission identity fields for machine-facing payloads.

    Converts ``mission_number`` to a display string at the payload boundary.
    ``None`` becomes ``""``; integers are formatted as their decimal string
    representation (no leading-zero padding -- that is display-layer choice).
    """
    resolved_slug = str(mission_slug).strip()
    # Stringify mission_number at the display boundary
    if isinstance(mission_number, int):
        resolved_number: str = str(mission_number)
    else:
        resolved_number = str(mission_number or "").strip()
    # Fall back to slug-derived prefix if no number provided
    if not resolved_number:
        slug_number = mission_number_from_slug(resolved_slug)
        resolved_number = str(slug_number) if slug_number is not None else ""
    resolved_type = str(mission_type or "").strip() or "software-dev"
    return {
        "mission_slug": resolved_slug,
        "mission_number": resolved_number,
        "mission_type": resolved_type,
    }


def with_tracked_mission_slug_aliases(payload: dict[str, Any]) -> dict[str, Any]:
    """Backfill ``mission_slug`` from legacy ``feature_slug`` if missing.

    Read-compat only: ensures payloads originating from old serialised data
    (which used ``feature_slug``) are normalised to the canonical
    ``mission_slug`` key before use. The legacy ``feature_slug`` key is
    intentionally *not* re-injected into output payloads -- callers that
    serialise to disk produce ``mission_slug``-only output going forward.
    """

    enriched = dict(payload)

    if enriched.get("mission_slug") is None and enriched.get("feature_slug") is not None:
        enriched["mission_slug"] = enriched["feature_slug"]

    return enriched


# ---------------------------------------------------------------------------
# Reducer
# ---------------------------------------------------------------------------

#: Per-WP runtime slots carried forward across lane transitions (per-field
#: independence). A transition updates ``lane``/``actor``/… and MUST preserve
#: these -- the pre-mission reducer rebuilt the dict carrying forward only
#: ``force_count``, which would erase runtime state on the next transition
#: (the reducer replace-dict hazard).
#:
#: The resolved-binding actuals (``role``/``agent_profile``/
#: ``agent_profile_version``/``model``/``provider``) are runtime slots too: an
#: implement-claim annotation's binding survives every later lane transition
#: until a review-claim annotation replaces it (latest-wins).
_RUNTIME_SLOTS: tuple[str, ...] = (
    "shell_pid",
    "shell_pid_created_at",
    "subtasks",
    "notes",
    "tracker_refs",
    "agent",
    "assignee",
    "review",
    "role",
    "agent_profile",
    "agent_profile_version",
    "model",
    "provider",
)

#: Data-driven **replace slots** for :func:`_apply_annotation_delta`: fields
#: whose fold rule is exactly "if the delta field is present, replace the
#: snapshot slot of the same name". Iterating this table (instead of a flat
#: if-chain) keeps the annotation fold under the complexity ceiling as
#: resolved-binding slots are added -- the five resolved actuals are pure
#: replace slots, so they are data here, not new branches. The non-replace
#: fields (``subtasks`` per-subtask merge, ``note`` -> ``notes`` append,
#: ``tracker_refs``/``tracker_refs_replace`` union/replace, ``review``) are
#: handled explicitly and are NOT members of this table.
_REPLACE_SLOTS: tuple[str, ...] = (
    "shell_pid",
    "shell_pid_created_at",
    "agent",
    "assignee",
    "role",
    "agent_profile",
    "agent_profile_version",
    "model",
    "provider",
)

#: The "claim triple" released by an explicit
#: ``WPInnerStateDelta.release_runtime_claim`` marker. Deliberately narrower
#: than :data:`_REPLACE_SLOTS`: ``assignee`` and the resolved-binding actuals
#: (``role``/``agent_profile``/``agent_profile_version``/``model``/
#: ``provider``) are NOT part of "the claim" and are left untouched by a
#: release -- only the runtime-claim identity (who/what process holds the WP)
#: is cleared. See :func:`_apply_annotation_delta`.
_CLAIM_RELEASE_SLOTS: tuple[str, ...] = ("agent", "shell_pid", "shell_pid_created_at")


_VERDICT_SLOT = "review_result"


def _apply_annotation_delta(state: dict[str, Any], delta: WPInnerStateDelta) -> None:
    """Fold a typed :class:`WPInnerStateDelta` into a per-WP snapshot dict.

    **Claim release (``release_runtime_claim``) is applied FIRST, before the
    replace-slot loop below.** A corrupted/blanking delta can never clobber a
    real recorded value (blank scalars normalize away at the write boundary
    and the replace-slot loop no-ops on a stray blank), but that protection is
    correctly indiscriminate: it cannot tell a corruption-shaped blank from a
    *legitimate* claim release, because both look identical on the wire (an
    absent/empty scalar). ``release_runtime_claim`` is the explicit signal that
    disambiguates the two: when ``True`` it clears :data:`_CLAIM_RELEASE_SLOTS`
    (``agent``/``shell_pid``/``shell_pid_created_at``) to ``None`` -- a REAL
    clear, not a no-op -- while a bare ``agent=""`` with
    ``release_runtime_claim`` absent/``False`` remains a no-op. Applying the
    release BEFORE the replace-slot loop lets a concrete value carried in the
    SAME delta win over the release.

    Per-field merge rules (only present delta fields are applied; absent
    fields leave the slot untouched):

    - **Replace slots** (:data:`_REPLACE_SLOTS`, data-driven): ``shell_pid`` /
      ``shell_pid_created_at`` / ``agent`` / ``assignee`` and the resolved-
      binding actuals ``role`` / ``agent_profile`` / ``agent_profile_version``
      / ``model`` / ``provider``. Each folds **latest-wins**.
    - ``subtasks``: **per-subtask replace** (merge by subtask id).
    - ``note``: **append** to the ``notes`` list (delta ``note`` -> snapshot
      ``notes``, so it is NOT a replace slot).
    - ``tracker_refs`` (additive) **unions** into the ``tracker_refs`` slot;
      ``tracker_refs_replace`` (present) **wholesale-replaces** the slot
      (dedup-preserving order) and takes precedence when both are present.
    - ``review``: **replace** with ``ReviewOverride.to_dict()``, UNLESS the
      delta is the all-empty **release sentinel**
      (:attr:`ReviewOverride.is_release_sentinel`), in which case the slot is
      cleared to ``None``. A *partially*-filled override is still persisted.

    ``review`` (this slot) and ``review_result`` (written by a transition row
    that carries one) are two different recorded facts and are never collapsed.

    Never increments ``force_count``.
    """
    if delta.release_runtime_claim:
        for name in _CLAIM_RELEASE_SLOTS:
            state[name] = None
    for name in _REPLACE_SLOTS:
        value = getattr(delta, name)
        # Empty strings are a no-op for string replace-slots: ``""`` must
        # never clobber a real recorded value. ``value != ""`` keeps the
        # non-string slots intact (e.g. ``shell_pid == 0`` still folds).
        if value is not None and value != "":
            state[name] = value
    if delta.subtasks is not None:
        current_subtasks: dict[str, str] = dict(state.get("subtasks") or {})
        for subtask_id, status in delta.subtasks.items():
            current_subtasks[subtask_id] = status
        state["subtasks"] = current_subtasks
    if delta.note is not None:
        notes: list[str] = list(state.get("notes") or [])
        notes.append(delta.note)
        state["notes"] = notes
    if delta.tracker_refs_replace is not None:
        state["tracker_refs"] = _dedup_preserve_order(delta.tracker_refs_replace)
    elif delta.tracker_refs is not None:
        merged: list[str] = list(state.get("tracker_refs") or [])
        for ref in delta.tracker_refs:
            if ref not in merged:
                merged.append(ref)
        state["tracker_refs"] = merged
    if delta.review is not None:
        state["review"] = None if delta.review.is_release_sentinel else delta.review.to_dict()


def _dedup_preserve_order(refs: list[str]) -> list[str]:
    """Return ``refs`` with duplicates removed, preserving first-seen order."""
    seen: set[str] = set()
    result: list[str] = []
    for ref in refs:
        if ref not in seen:
            seen.add(ref)
            result.append(ref)
    return result


# ---------------------------------------------------------------------------
# Record-level continuity fold (spec-kitty-events#377, #396)
# ---------------------------------------------------------------------------

#: ``State.anomalies`` reasons. A row whose ``from_lane`` is not the state the
#: record holds is not applied.
ANOMALY_DISCONTINUOUS = "discontinuous"
#: Two rows share an ``event_id`` but not their content: the canonical-minimum
#: row is kept (order-independent) and the others reported.
ANOMALY_DUPLICATE_DISAGREES = "duplicate_event_id_disagrees"


def _record_key(event: StatusEvent) -> tuple[str, str]:
    """The record's ``(at, event_id)`` order."""
    return (event.at, event.event_id)


def _canonical_key(event: StatusEvent) -> str:
    """Order-independent content key used to pick between rows sharing an ``event_id``."""
    return json.dumps(event.to_dict(), sort_keys=True, default=str)


def _anomaly(event: StatusEvent, lane_in_force: str | None, reason: str) -> dict[str, Any]:
    return {
        "event_id": event.event_id,
        "wp_id": event.wp_id,
        "from_lane": event.from_lane,
        "to_lane": event.to_lane,
        "lane_in_force": lane_in_force,
        "reason": reason,
    }


def _dedup(transitions: list[StatusEvent]) -> tuple[list[StatusEvent], list[dict[str, Any]]]:
    """Deduplicate rows by ``event_id``, independently of input order.

    A group of rows sharing an ``event_id`` keeps its canonical-minimum row; rows
    that agree with it are the same event, and each other row is reported
    (:data:`ANOMALY_DUPLICATE_DISAGREES`). The anomalies are ordered by
    ``event_id`` and content, never by input order.
    """
    groups: dict[str, list[StatusEvent]] = {}
    for event in transitions:
        groups.setdefault(event.event_id, []).append(event)
    unique: list[StatusEvent] = []
    anomalies: list[tuple[str, str, dict[str, Any]]] = []
    for event_id, rows in groups.items():
        kept = min(rows, key=_canonical_key)
        unique.append(kept)
        seen = {_canonical_key(kept)}
        for row in sorted(rows, key=_canonical_key):
            content = _canonical_key(row)
            if content not in seen:
                seen.add(content)
                anomalies.append(
                    (event_id, content, _anomaly(row, None, ANOMALY_DUPLICATE_DISAGREES))
                )
    anomalies.sort(key=lambda item: (item[0], item[1]))
    return unique, [anomaly for _, _, anomaly in anomalies]


def _continuity_wp_state(event: StatusEvent, previous: dict[str, Any] | None) -> dict[str, Any]:
    """The per-WP slot after an applied row: the state as written.

    No slot rule keyed on a state name runs here. A row that carries a
    ``review_result`` lands it; otherwise the slot, and every runtime slot,
    carries forward. ``definition`` is the reference the row was made under.
    """
    state: dict[str, Any] = {
        "lane": event.to_lane,
        "actor": actor_identity_str(event.actor),
        "last_transition_at": event.at,
        "last_event_id": event.event_id,
        "force_count": (previous or {}).get("force_count", 0) + (1 if event.force else 0),
    }
    if previous is not None:
        for slot in _RUNTIME_SLOTS:
            if slot in previous:
                state[slot] = previous[slot]
    if event.review_result is not None:
        state[_VERDICT_SLOT] = event.review_result.to_dict()
    elif previous is not None and _VERDICT_SLOT in previous:
        state[_VERDICT_SLOT] = previous[_VERDICT_SLOT]
    state["definition"] = event.definition.to_dict()
    return state


def _fold_continuity(
    ordered: list[StatusEvent],
    wp_states: dict[str, dict[str, Any]],
    anomalies: list[dict[str, Any]],
) -> None:
    """Fold rows, already in ``(at, event_id)`` order, by record-level continuity only.

    A row applies when its ``from_lane`` names the state the record holds for
    its WP, ``None`` standing for no state held (a WP's first row). Otherwise it
    is not applied and is reported (:data:`ANOMALY_DISCONTINUOUS`): a ``None``
    ``from_lane`` on a WP that holds a state, and a named one on a WP that holds
    none, alike. Nothing else is judged: no terminal set, rollback family,
    approval lift, seed authority or ``force`` exemption (wayfinder ADR-0008
    §3). A change of ``definition`` is recorded as it is.
    """
    for event in ordered:
        current = wp_states.get(event.wp_id)
        held = None if current is None else current.get("lane")
        if held == event.from_lane:
            wp_states[event.wp_id] = _continuity_wp_state(event, current)
        else:
            anomalies.append(_anomaly(event, held, ANOMALY_DISCONTINUOUS))


def _runtime_only_wp_state(actor: ActorField) -> dict[str, Any]:
    """Seed a per-WP snapshot entry for an annotation with no prior transition.

    Such a WP holds no recorded state: its ``lane`` is ``None`` and it is not
    counted in the summary. The annotation delta then folds its runtime slots on
    top. The ``actor`` is projected to its string identity for the snapshot slot.
    """
    return {
        "lane": None,
        "actor": actor_identity_str(actor),
        "last_transition_at": None,
        "last_event_id": None,
        "force_count": 0,
    }


# ---------------------------------------------------------------------------
# Operational facts (spec-kitty-events#379, 13.0.0)
# ---------------------------------------------------------------------------

#: ``State.anomalies`` reasons for operational facts (13.0.0, #379).
#: A fact's ``payload.lane_event_id`` names no lane row in the log.
ANOMALY_LANE_EVENT_UNKNOWN = "lane_event_id_unknown"
#: A ``taken`` progression outcome names no lane row (``lane_event_id`` absent).
ANOMALY_TAKEN_WITHOUT_LANE_EVENT = "taken_without_lane_event_id"
#: A ``refused`` progression outcome names a lane row, though a refused move writes none.
ANOMALY_REFUSED_WITH_LANE_EVENT = "refused_with_lane_event_id"
#: A fact's ``event_id`` is also a lane row's, so a ``lane_event_id`` naming it is ambiguous.
ANOMALY_EVENT_ID_SHARED = "event_id_shared_with_lane_row"


def _decode_fact(row: dict[str, Any]) -> tuple[dict[str, Any] | None, list[dict[str, Any]]]:
    """Read an operational-fact row tolerantly (:func:`spec_kitty_events.operational_fact.read_fact`)."""
    from pydantic import ValidationError

    from spec_kitty_events.operational_fact import read_fact

    try:
        return read_fact(row)
    except ValidationError as exc:
        raise DiaryError(f"Invalid operational_fact row: {exc}") from exc


def _fact_anomaly(fact: dict[str, Any], reason: str) -> dict[str, Any]:
    anomaly: dict[str, Any] = {
        "event_id": fact["event_id"],
        "wp_id": fact["wp_id"],
        "fact_type": fact["fact_type"],
        "reason": reason,
    }
    if fact["payload"].get("lane_event_id") is not None:
        anomaly["lane_event_id"] = fact["payload"]["lane_event_id"]
    if reason == ANOMALY_DUPLICATE_DISAGREES:
        # Which row was not kept, as written, so the reports of several are told apart.
        anomaly["row"] = fact
    return anomaly


def _fold_facts(
    facts: list[dict[str, Any]], transitions: list[StatusEvent]
) -> tuple[dict[str, list[dict[str, Any]]], list[dict[str, Any]]]:
    """Record operational facts per WP in ``(at, event_id)`` order; report what is inconsistent.

    Rows sharing an ``event_id`` that agree are one fact; rows that disagree keep the
    canonical-minimum row and report the others, each with its content. Reported,
    never refused: a ``payload.lane_event_id`` that names no lane row in the log; a
    ``taken`` progression that names none, or a ``refused`` one that names one; a
    fact sharing its ``event_id`` with a lane row. Nothing else is judged:
    no fact supersedes, validates or authorises another (wayfinder ADR-0008 §3).
    """
    groups: dict[str, list[dict[str, Any]]] = {}
    for row in facts:
        groups.setdefault(row["event_id"], []).append(row)
    kept: list[dict[str, Any]] = []
    anomalies: list[dict[str, Any]] = []
    for event_id in sorted(groups):
        rows = sorted(groups[event_id], key=lambda r: json.dumps(r, sort_keys=True))
        kept.append(rows[0])
        seen = {json.dumps(rows[0], sort_keys=True)}
        for row in rows[1:]:
            key = json.dumps(row, sort_keys=True)
            if key not in seen:
                seen.add(key)
                anomalies.append(_fact_anomaly(row, ANOMALY_DUPLICATE_DISAGREES))
    kept.sort(key=lambda r: (r["at"], r["event_id"]))
    lane_ids = {event.event_id for event in transitions}
    by_wp: dict[str, list[dict[str, Any]]] = {}
    for row in kept:
        by_wp.setdefault(row["wp_id"], []).append(row)
        payload = row["payload"]
        lane_event_id = payload.get("lane_event_id")
        if row["event_id"] in lane_ids:
            anomalies.append(_fact_anomaly(row, ANOMALY_EVENT_ID_SHARED))
        if row["fact_type"] == "progression_outcome":
            if payload["result"] == "taken" and lane_event_id is None:
                anomalies.append(_fact_anomaly(row, ANOMALY_TAKEN_WITHOUT_LANE_EVENT))
            if payload["result"] == "refused" and lane_event_id is not None:
                anomalies.append(_fact_anomaly(row, ANOMALY_REFUSED_WITH_LANE_EVENT))
        if lane_event_id is not None and lane_event_id not in lane_ids:
            anomalies.append(_fact_anomaly(row, ANOMALY_LANE_EVENT_UNKNOWN))
    return by_wp, anomalies


# ---------------------------------------------------------------------------
# Reduced state + public entry points
# ---------------------------------------------------------------------------


@dataclass
class State:
    """Materialized kanban state of all WPs in a mission (derived from the diary).

    Produced by :func:`reduce` / :func:`reduce_parsed`. Serializes with
    :meth:`to_dict` to exactly the shape the CLI writes as ``status.json``
    (minus the CLI-side ``retrospective`` attachment, which is computed after
    reduction by the CLI's materialize step).
    """

    mission_slug: str
    materialized_at: str  # ISO 8601 UTC
    event_count: int
    last_event_id: str | None
    work_packages: dict[str, dict[str, Any]]  # WP ID -> WP state
    summary: dict[str, int]  # lane -> count
    mission_number: str | None = None
    mission_type: str | None = None
    #: Referenced rows the record did not apply, and operational facts it could
    #: not keep consistent, with why (13.0.0, #377, #379). Serialized only when
    #: non-empty, so a 12.x log's snapshot is unchanged.
    anomalies: list[dict[str, Any]] = field(default_factory=list)
    #: Operational facts per WP, in record order, as written (13.0.0, #379).
    #: Serialized only when non-empty.
    operational_facts: dict[str, list[dict[str, Any]]] = field(default_factory=dict)

    def to_dict(self) -> dict[str, Any]:
        d: dict[str, Any] = {
            **mission_identity_fields(
                self.mission_slug,
                self.mission_number,
                self.mission_type,
            ),
            "materialized_at": self.materialized_at,
            "event_count": self.event_count,
            "last_event_id": self.last_event_id,
            "work_packages": self.work_packages,
            "summary": self.summary,
        }
        if self.anomalies:
            d["anomalies"] = self.anomalies
        if self.operational_facts:
            d["operational_facts"] = self.operational_facts
        result: dict[str, Any] = with_tracked_mission_slug_aliases(d)
        return result

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> State:
        feature_slug = data.get("mission_slug") or data.get("feature_slug")
        if feature_slug is None:
            raise KeyError("mission_slug")
        return cls(
            mission_slug=feature_slug,
            materialized_at=data["materialized_at"],
            event_count=data["event_count"],
            last_event_id=data.get("last_event_id"),
            work_packages=data["work_packages"],
            summary=data["summary"],
            mission_number=data.get("mission_number"),
            mission_type=data.get("mission_type"),
            anomalies=data.get("anomalies", []),
            operational_facts=data.get("operational_facts", {}),
        )


_RETROSPECTIVE_EVENT_NAME_PREFIX = "retrospective."

# Registration point: any new non-lane lifecycle event that uses the "type"
# envelope shape MUST be added here, or this row will hit StatusEvent.from_dict
# and raise as a malformed lane-transition row. Ported from the CLI's
# `_RETROSPECTIVE_LIFECYCLE_EVENT_TYPES` (specify_cli/status/store.py).
_RETROSPECTIVE_LIFECYCLE_EVENT_TYPES: frozenset[str] = frozenset(
    {
        "RetrospectiveCaptured",
        "RetrospectiveCaptureFailed",
        "RetrospectiveSkipped",
    }
)


def _is_retrospective_lifecycle_event(obj: dict[str, Any]) -> bool:
    """Return True for retrospective lifecycle rows using the ``type`` envelope.

    These rows are written to status.events.jsonl by design and read back by
    retrospective consumers; they are descriptive lifecycle events, not lane
    transitions, and must be skipped in place — never removed.
    """
    event_type = obj.get("type")
    return isinstance(event_type, str) and event_type in _RETROSPECTIVE_LIFECYCLE_EVENT_TYPES


def _is_non_lane_row(obj: dict[str, Any]) -> bool:
    """Return True for diary rows that are ignored in place, never fatal.

    These are rows written into ``status.events.jsonl`` by subsystems other
    than the status emitter:

    - retrospective.* diary entries (``event_name`` key);
    - the three canonical retrospective lifecycle events which use a ``type``
      field instead of ``event_name`` (RetrospectiveCaptured/CaptureFailed/
      Skipped);
    - mission-level events carrying a top-level ``event_type`` key
      (DecisionPointOpened/Resolved/Deferred/Canceled/Widened and any future
      event-type written by a non-status-emitter subsystem). Two cooperating
      subsystems write to this file with incompatible schemas: the status
      emitter writes lane-transition events (carrying wp_id, from_lane,
      to_lane), while mission-level protocols write events with a top-level
      ``event_type`` field instead. Discriminating on event_type PRESENCE
      (not a specific value allowlist) is future-proof AND preserves the
      fail-loud contract for malformed lane events: a corrupted lane event
      missing wp_id but ALSO missing event_type still hits
      :meth:`StatusEvent.from_dict` below and raises as today.

    InnerStateChanged annotations are NOT skip-and-dropped: they are surfaced
    to the reducer via the annotation read path (handled before this check).
    """
    event_name = obj.get("event_name")
    if isinstance(event_name, str) and event_name.startswith(_RETROSPECTIVE_EVENT_NAME_PREFIX):
        return True
    if _is_retrospective_lifecycle_event(obj):
        return True
    return "event_type" in obj


def parse_diary(rows: Iterable[dict[str, Any]]) -> EventStream:
    """Partition raw diary rows into lane transitions and annotations.

    Pure function over already-decoded rows (one JSON object per
    ``status.events.jsonl`` line). See the module docstring for the exact
    partition rules. Raises :class:`DiaryError` for a non-object row, a
    malformed lane/annotation row, or an unknown ``kind`` discriminator, and
    :class:`Events12LogError` (a :class:`DiaryError`) when any lane row carries
    no ``definition``.
    """
    transitions: list[StatusEvent] = []
    annotations: list[InnerStateChanged] = []
    facts: list[dict[str, Any]] = []
    fact_anomalies: list[dict[str, Any]] = []
    events_12_rows: list[dict[str, Any]] = []
    for row in rows:
        if not isinstance(row, dict):
            raise DiaryError(f"Invalid diary row: expected JSON object, got {type(row).__name__}")

        kind = row.get("kind")
        if kind is not None:
            if kind == ANNOTATION_KIND:
                try:
                    annotations.append(InnerStateChanged.from_dict(row))
                except (KeyError, ValueError, TypeError) as exc:
                    raise DiaryError(f"Invalid annotation row: {exc}") from exc
                continue
            if kind == OPERATIONAL_FACT_KIND:
                fact, reported = _decode_fact(row)
                if fact is not None:
                    facts.append(fact)
                fact_anomalies.extend(reported)
                continue
            # An unknown kind is never silently skipped — fail loud.
            raise DiaryError(f"Unknown event kind {kind!r}")

        if _is_non_lane_row(row):
            continue

        if row.get("definition") is None:
            events_12_rows.append(row)
            continue
        try:
            transitions.append(StatusEvent.from_dict(row))
        except (KeyError, ValueError, TypeError) as exc:
            raise DiaryError(f"Invalid lane-transition row: {exc}") from exc
    refuse_events_12_rows(events_12_rows)
    return EventStream(
        transitions=transitions, annotations=annotations, facts=facts, fact_anomalies=fact_anomalies
    )


def reduce_parsed(
    transitions: list[StatusEvent],
    annotations: list[InnerStateChanged] | None = None,
    facts: list[dict[str, Any]] | None = None,
    fact_anomalies: list[dict[str, Any]] | None = None,
) -> State:
    """Deterministically reduce parsed events (+ annotations) into a :class:`State`.

    The fold itself, for callers that already hold parsed
    :class:`StatusEvent`/:class:`InnerStateChanged` records. Most consumers want
    :func:`reduce`.

    Event-kind partition fold (NOT a timestamp-interleaved single pass):

    1. Refuse the log with :class:`Events12LogError` if any transition carries
       no ``definition`` (an Events 12 row)
    2. Deduplicate transitions by ``event_id`` (canonical-minimum row kept;
       disagreeing rows reported)
    3. Sort transitions by ``(at, event_id)`` ascending
    4. Fold them by record-level continuity (:func:`_fold_continuity`),
       preserving each WP's untouched runtime slots
    5. Fold **all annotations** in a dedicated post-transition pass, applying
       the per-field ``WPInnerStateDelta`` merge, in ``(at, event_id)`` order;
       annotations never bump ``force_count``
    6. Count the WPs per state held (``summary``): only the states the record
       holds appear; a WP that holds none (annotation-only) is not counted

    An empty stream returns a state with ``mission_slug=""``, zero counts, an
    empty ``summary`` and no work packages.
    """
    annotations = annotations or []
    facts = facts or []
    refuse_events_12_rows(transitions)
    if not transitions and not annotations and not facts and not fact_anomalies:
        return State(
            mission_slug="",
            materialized_at="",  # No events → no last-event timestamp; stable empty string
            event_count=0,
            last_event_id=None,
            work_packages={},
            summary={},
        )

    unique_events, anomalies = _dedup(transitions)
    ordered = sorted(unique_events, key=_record_key)
    first_transition = ordered[0] if ordered else None
    last_transition = ordered[-1] if ordered else None

    # The event's mission_slug is UNTRUSTED (verbatim from a status.events.jsonl
    # row). Sanitize it HERE -- the single seam where the snapshot's slug is set --
    # so a crafted traversal slug (e.g. "../../../../tmp/evil") is downgraded to
    # "" at the source. An annotation-only stream has no transition to source the
    # slug from.
    mission_slug = (
        safe_mission_slug(first_transition.mission_slug, "") if first_transition is not None else ""
    )

    wp_states: dict[str, dict[str, Any]] = {}
    _fold_continuity(ordered, wp_states, anomalies)

    # Annotation post-pass (event-kind partition -- folded AFTER every
    # transition, never interleaved by timestamp). An annotation for a wp_id
    # with no prior transition materialises a runtime-only WP entry. Sorted by
    # ``(at, event_id)`` so two annotations touching the same field resolve by
    # timestamp, not by merge/file order (#2684 determinism).
    for annotation in sorted(annotations, key=lambda a: (a.at, a.event_id)):
        wp_state = wp_states.get(annotation.wp_id)
        if wp_state is None:
            wp_state = _runtime_only_wp_state(annotation.actor)
            wp_states[annotation.wp_id] = wp_state
        _apply_annotation_delta(wp_state, annotation.delta)

    # Summary: the WPs per state held, under the state's own name.
    summary: dict[str, int] = {}
    for wp_state in wp_states.values():
        lane_val = wp_state["lane"]
        if lane_val is not None:
            summary[lane_val] = summary.get(lane_val, 0) + 1

    # Operational facts (13.0.0, #379): off-axis like annotations; they move no
    # lane and no marker.
    operational_facts, folded_fact_anomalies = _fold_facts(facts, unique_events)
    # Reading reports are ordered by id and content; a row read twice (a duplicate) reports once.
    read_reports = {json.dumps(a, sort_keys=True): a for a in fact_anomalies or []}
    fact_anomalies = [
        read_reports[key]
        for key in sorted(read_reports, key=lambda k: (read_reports[k]["event_id"], k))
    ] + folded_fact_anomalies

    # ``materialized_at``/``last_event_id`` derive from the last transition
    # (deterministic). Annotations are off-axis and do not move these markers.
    return State(
        mission_slug=mission_slug,
        materialized_at=last_transition.at if last_transition is not None else "",
        event_count=len(unique_events),
        last_event_id=last_transition.event_id if last_transition is not None else None,
        work_packages=wp_states,
        summary=summary,
        anomalies=anomalies + fact_anomalies,
        operational_facts=operational_facts,
    )


def reduce(events: Iterable[dict[str, Any]]) -> State:
    """Reduce raw status-diary rows into the kanban :class:`State`.

    Args:
        events: Raw ``status.events.jsonl`` rows -- one decoded JSON object
            per log line, in any order. Accepts any iterable (a generator is
            consumed once).

    Returns:
        The deterministic reduced :class:`State`. Deterministic for any
        permutation of the same row multiset.

    Raises:
        Events12LogError: When any lane row carries no ``definition``: the log
            was written for Events 12 (code :data:`EVENTS_12_LOG`).
        DiaryError: On a malformed lane/annotation row or an unknown ``kind``
            discriminator. Non-lane rows (unknown ``event_type`` writers,
            ``retrospective.*`` entries) are ignored, not fatal.
    """
    stream = parse_diary(events)
    return reduce_parsed(
        stream.transitions, stream.annotations, stream.facts, stream.fact_anomalies
    )
