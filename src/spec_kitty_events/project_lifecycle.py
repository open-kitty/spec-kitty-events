"""Canonical project / mission / artifact / WP lifecycle event contracts.

This module defines the additional typed payload models needed by Spec Kitty
to record the full canonical lifecycle:

* Project initialization (``ProjectInitialized``)
* Specify / plan / tasks artifact lifecycle (``SpecifyStarted`` /
  ``SpecifyCompleted`` / ``PlanStarted`` / ``PlanCompleted`` / ``TasksStarted`` /
  ``TasksCompleted``)
* Work-package creation (``WPCreated``)

The existing :mod:`spec_kitty_events.lifecycle` module already covers
mission-level lifecycle (``MissionCreated``, ``MissionStarted``, ...). This
module fills the gap below the mission level (project boot) and the gap
between *mission creation* and *first WP status* (per-artifact lifecycle and
WP creation).

Ordering, idempotency, and replay
---------------------------------

* Every event in this module carries either ``mission_slug`` (the canonical
  mission handle) or ``project_uuid`` (the canonical project handle). Consumers
  group and order events by those handles plus the standard envelope
  ``lamport_clock`` and ``event_id`` keys (see :mod:`spec_kitty_events.status`).
* Each contract is *idempotent on replay*: re-applying the same event by
  ``event_id`` is a no-op for consumers that keep an ``event_id`` ledger. The
  payloads are intentionally minimal and additive; they never carry derived
  state that conflicts with later events.
* Producers typically emit these events in this order, which Events records but
  does not enforce or judge (13.0.0, #397; the order and its meaning belong to
  the applicable definition and its executor, not to the record):

  1. ``ProjectInitialized`` for the project, before the module's other events
     for the same ``project_uuid``.
  2. ``MissionCreated`` (from :mod:`spec_kitty_events.lifecycle`), then the
     ``SpecifyStarted``/``PlanStarted``/``TasksStarted`` events of that mission.
  3. Per artifact phase, ``<Phase>Started`` then ``<Phase>Completed``. A re-run
     phase records a fresh ``<Phase>Started`` with a higher ``lamport_clock``,
     so every run stays in the record in order.
  4. ``WPCreated`` before the first ``WPStatusChanged`` for the same ``wp_id``.
     How a reader treats a status row for a WP it has no ``WPCreated`` for is
     the reader's decision.

* How the status fold treats ``WPStatusChanged`` rows is described in
  :mod:`spec_kitty_events.status`.
"""

from __future__ import annotations

from datetime import datetime
from enum import Enum
from typing import FrozenSet, List, Optional

from pydantic import BaseModel, ConfigDict, Field

from spec_kitty_events.definition_reference import MISSION_ID_PATTERN, MissionDefinition


# Event type string constants

PROJECT_INITIALIZED: str = "ProjectInitialized"

SPECIFY_STARTED: str = "SpecifyStarted"
SPECIFY_COMPLETED: str = "SpecifyCompleted"

PLAN_STARTED: str = "PlanStarted"
PLAN_COMPLETED: str = "PlanCompleted"

TASKS_STARTED: str = "TasksStarted"
TASKS_COMPLETED: str = "TasksCompleted"

WP_CREATED: str = "WPCreated"
REVIEWER_SELF_APPROVAL: str = "ReviewerSelfApproval"


PROJECT_LIFECYCLE_EVENT_TYPES: FrozenSet[str] = frozenset(
    {
        PROJECT_INITIALIZED,
    }
)

ARTIFACT_LIFECYCLE_EVENT_TYPES: FrozenSet[str] = frozenset(
    {
        SPECIFY_STARTED,
        SPECIFY_COMPLETED,
        PLAN_STARTED,
        PLAN_COMPLETED,
        TASKS_STARTED,
        TASKS_COMPLETED,
    }
)

WP_LIFECYCLE_EVENT_TYPES: FrozenSet[str] = frozenset(
    {
        WP_CREATED,
        REVIEWER_SELF_APPROVAL,
    }
)

CANONICAL_LIFECYCLE_EVENT_TYPES: FrozenSet[str] = (
    PROJECT_LIFECYCLE_EVENT_TYPES | ARTIFACT_LIFECYCLE_EVENT_TYPES | WP_LIFECYCLE_EVENT_TYPES
)


# Enums


class ArtifactPhase(str, Enum):
    """The three canonical planning-phase artifacts on a mission."""

    SPECIFY = "specify"
    PLAN = "plan"
    TASKS = "tasks"


# Payload models


class ProjectInitializedPayload(BaseModel):
    """Typed payload for ``ProjectInitialized`` events.

    Emitted exactly once when a project is first initialized via
    ``spec-kitty init`` (or equivalent). Establishes the project aggregate
    that subsequent mission/artifact/WP events join.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    project_uuid: str = Field(
        ...,
        min_length=1,
        description="Canonical machine identity for the project (UUID string).",
    )
    project_slug: Optional[str] = Field(
        None,
        min_length=1,
        description="Human-readable project slug, if any.",
    )
    actor: str = Field(
        ...,
        min_length=1,
        description="Actor that initialized the project (e.g. CLI user or agent).",
    )
    runtime_version: Optional[str] = Field(
        None,
        min_length=1,
        description="CLI / runtime version recorded at init time.",
    )
    initialized_at: Optional[datetime] = Field(
        None,
        description="Wall-clock timestamp when the project was initialized.",
    )


class _ArtifactPhasePayloadBase(BaseModel):
    """Shared fields for artifact-phase lifecycle payloads.

    Since 13.0.0 (#402) the row names its Mission (``mission_id``, a ULID) and carries
    ``definition``; a row without them was written for Events 12.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description=(
            "Canonical machine-facing mission identity (ULID): the Mission the row "
            "is addressed to (required since 13.0.0, #402)"
        ),
    )
    mission_slug: str = Field(
        ...,
        min_length=1,
        description="Canonical mission slug.",
    )
    definition: MissionDefinition = Field(
        ...,
        description="The definition the row was made under: a reference or a marker (13.0.0, #402)",
    )
    mission_number: Optional[int] = Field(
        None,
        ge=1,
        description="Canonical mission number; ``None`` pre-merge.",
    )
    actor: str = Field(
        ...,
        min_length=1,
        description="Actor driving the phase transition.",
    )
    at: Optional[datetime] = Field(
        None,
        description="Wall-clock timestamp for the phase transition.",
    )


class SpecifyStartedPayload(_ArtifactPhasePayloadBase):
    """Specify phase started for a mission."""


class SpecifyCompletedPayload(_ArtifactPhasePayloadBase):
    """Specify phase completed for a mission."""

    artifact_path: str = Field(
        ...,
        min_length=1,
        description="Repo-relative path to the spec artifact (e.g. spec.md).",
    )
    summary: Optional[str] = Field(
        None,
        description="Optional one-line summary of the completed spec.",
    )


class PlanStartedPayload(_ArtifactPhasePayloadBase):
    """Plan phase started for a mission."""


class PlanCompletedPayload(_ArtifactPhasePayloadBase):
    """Plan phase completed for a mission."""

    artifact_path: str = Field(
        ...,
        min_length=1,
        description="Repo-relative path to the plan artifact (e.g. plan.md).",
    )
    summary: Optional[str] = Field(
        None,
        description="Optional one-line summary of the completed plan.",
    )


class TasksStartedPayload(_ArtifactPhasePayloadBase):
    """Tasks phase started for a mission."""


class TasksCompletedPayload(_ArtifactPhasePayloadBase):
    """Tasks phase completed for a mission.

    The last event of the planning trio. Consumers MAY treat the next
    ``WPCreated`` events for this mission as part of the same lamport window.
    """

    artifact_path: str = Field(
        ...,
        min_length=1,
        description="Repo-relative path to the tasks artifact (e.g. tasks.md).",
    )
    wp_count: int = Field(
        ...,
        ge=0,
        description="Number of work-packages produced by the tasks phase.",
    )
    summary: Optional[str] = Field(
        None,
        description="Optional one-line summary of the tasks manifest.",
    )


class WPCreatedPayload(BaseModel):
    """Typed payload for ``WPCreated`` events.

    Emitted once per work-package, immediately after the WP task file is
    materialized on disk. Establishes the WP aggregate so that subsequent
    ``WPStatusChanged`` events have a known parent. Producers emit it before
    the first status event for the same ``mission_slug`` / ``wp_id`` pair;
    Events records the order and does not enforce it.

    Since 13.0.0 (#402) the row names its Mission (``mission_id``, a ULID) and carries
    ``definition``; a row without them was written for Events 12. Its subject stays the
    work package (``wp_id``).
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description=(
            "Canonical machine-facing mission identity (ULID): the Mission the row "
            "is addressed to (required since 13.0.0, #402)"
        ),
    )
    mission_slug: str = Field(
        ...,
        min_length=1,
        description="Canonical mission slug owning this WP.",
    )
    definition: MissionDefinition = Field(
        ...,
        description="The definition the row was made under: a reference or a marker (13.0.0, #402)",
    )
    mission_number: Optional[int] = Field(
        None,
        ge=1,
        description="Canonical mission number; ``None`` pre-merge.",
    )
    wp_id: str = Field(
        ...,
        min_length=1,
        description="Work-package identifier (e.g. ``WP01``).",
    )
    wp_title: str = Field(
        ...,
        min_length=1,
        description="Human-readable WP title.",
    )
    wp_path: Optional[str] = Field(
        None,
        min_length=1,
        description="Repo-relative path to the WP task file, if persisted on disk.",
    )
    depends_on: List[str] = Field(
        default_factory=list,
        description="IDs of work-packages this WP depends on.",
    )
    actor: str = Field(
        ...,
        min_length=1,
        description="Actor that created the WP.",
    )
    created_at: Optional[datetime] = Field(
        None,
        description="Wall-clock timestamp of WP creation.",
    )


class ReviewerSelfApprovalPayload(BaseModel):
    """Typed payload for ``ReviewerSelfApproval`` events.

    Records that a work-package's implementing actor fell back to
    self-approving their own work because the intended reviewer was
    unavailable. The event is an auditable fact about the review-gate
    fallback; ``fallback_approved`` captures whether the self-approval was
    actually taken.

    This mirrors the already-committed producer-contract row
    (``producer_contract/fixtures/rows/valid/wp.reviewer.selfapproved.v1.json``
    ``data`` object) and core's ``emit`` site
    (``spec-kitty/src/specify_cli/status/lifecycle_events.py``). The field set
    is read from core, never imported (mirror-not-depend); the lifecycle model
    stays self-contained, ``frozen`` and ``extra="forbid"`` like its peers.

    Since 13.0.0 (#402) the row names its Mission (``mission_id``, a ULID) and carries
    ``definition``; a row without them was written for Events 12. Its subject stays the
    work package (``wp_id``).
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(
        ...,
        min_length=1,
        pattern=MISSION_ID_PATTERN,
        description=(
            "Canonical machine-facing mission identity (ULID): the Mission the row "
            "is addressed to (required since 13.0.0, #402)"
        ),
    )
    mission_slug: str = Field(..., min_length=1, description="Human handle for the mission.")
    definition: MissionDefinition = Field(
        ...,
        description="The definition the row was made under: a reference or a marker (13.0.0, #402)",
    )
    wp_id: str = Field(..., min_length=1, description="Work-package identifier (e.g. ``WP01``).")
    implementing_actor: str = Field(
        ..., min_length=1, description="Actor who implemented the work-package."
    )
    intended_reviewer: str = Field(
        ..., min_length=1, description="Reviewer who was unavailable to review."
    )
    failure_reason: str = Field(
        ..., min_length=1, description="Why the review fell back to self-approval."
    )
    fallback_approved: bool = Field(
        ..., description="Whether the fallback self-approval was taken."
    )
    timestamp: str = Field(..., min_length=1, description="Event time (ISO-8601 UTC).")


__all__ = [
    "PROJECT_INITIALIZED",
    "SPECIFY_STARTED",
    "SPECIFY_COMPLETED",
    "PLAN_STARTED",
    "PLAN_COMPLETED",
    "TASKS_STARTED",
    "TASKS_COMPLETED",
    "WP_CREATED",
    "REVIEWER_SELF_APPROVAL",
    "PROJECT_LIFECYCLE_EVENT_TYPES",
    "ARTIFACT_LIFECYCLE_EVENT_TYPES",
    "WP_LIFECYCLE_EVENT_TYPES",
    "CANONICAL_LIFECYCLE_EVENT_TYPES",
    "ArtifactPhase",
    "ProjectInitializedPayload",
    "SpecifyStartedPayload",
    "SpecifyCompletedPayload",
    "PlanStartedPayload",
    "PlanCompletedPayload",
    "TasksStartedPayload",
    "TasksCompletedPayload",
    "WPCreatedPayload",
    "ReviewerSelfApprovalPayload",
]
