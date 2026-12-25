"""Mission lifecycle event contracts for the canonical event schema.

This module defines typed payload models for all mission-level lifecycle
events, event type constants, and the SCHEMA_VERSION constant. It is part of
the canonical event contract (Feature 004).

Sections:
    1. Constants (SCHEMA_VERSION, event type strings)
    2. Lifecycle Payload Models

13.0.0 (#397) retired the mission lifecycle reducer (``reduce_lifecycle_events``,
``ReducedMissionState``, ``LifecycleAnomaly``) and the derived ``MissionStatus`` /
``TERMINAL_MISSION_STATUSES``. They decided what a mission's status was and
which recorded events counted (drop-after-terminal, re-open and follow-up only
after completion, cancel beats re-open): lifecycle legality that belongs to the
applicable definition and its executor, not to the record. No consumer found in this repository or core at ``8ac64c4e`` folded
missions through it. The events themselves are recorded and read as written.
"""

from __future__ import annotations

from typing import Any, Dict, FrozenSet, List, Literal, Optional

from pydantic import BaseModel, ConfigDict, Field, model_validator

# ── Section 1: Constants ─────────────────────────────────────────────────────

SCHEMA_VERSION: str = "3.0.0"

# Event type string constants
MISSION_CREATED: str = "MissionCreated"
MISSION_CLOSED: str = "MissionClosed"
MISSION_STARTED: str = "MissionStarted"
MISSION_COMPLETED: str = "MissionCompleted"
MISSION_CANCELLED: str = "MissionCancelled"
MISSION_ORIGIN_BOUND: str = "MissionOriginBound"
PHASE_ENTERED: str = "PhaseEntered"
REVIEW_ROLLBACK: str = "ReviewRollback"

# Post-mission lifecycle events. These record facts about a mission *after* it
# has merged/closed: a re-open returning it to an actionable state, and a
# follow-up commit/PR attributed to it. Producer call site:
# spec-kitty/src/specify_cli/status/lifecycle_events.py
# (emit_mission_reopened / emit_follow_up_recorded). Field shapes mirror the
# producer payloads and the mission data-model
# (kitty-specs/mission-lifecycle-dispatch-drg-closeout-01KV0S99/data-model.md).
MISSION_REOPENED: str = "MissionReopened"
FOLLOW_UP_RECORDED: str = "FollowUpRecorded"

MISSION_EVENT_TYPES: FrozenSet[str] = frozenset(
    {
        MISSION_CREATED,
        MISSION_CLOSED,
        MISSION_STARTED,
        MISSION_COMPLETED,
        MISSION_CANCELLED,
        PHASE_ENTERED,
        REVIEW_ROLLBACK,
        MISSION_REOPENED,
        FOLLOW_UP_RECORDED,
    }
)

# ── Section 2: Lifecycle Payload Models ──────────────────────────────────────


class MissionStartedPayload(BaseModel):
    """Typed payload for MissionStarted events.

    Hardened by F1-T1 (7.0.0, strict journal profile): ``extra="forbid"``.
    ``mission_slug`` is added *before* strictness (draft §3.3 step 1) because
    the live spec-kitty producer (``emitter.py`` ``emit_mission_started``)
    always builds this payload and sets ``payload["mission_slug"] = ...``
    when a slug is known — display/back-compat only, ``mission_id`` is the
    identity (``emitter.py:11-22``).
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(..., min_length=1, description="Mission identifier")
    mission_type: str = Field(
        ...,
        min_length=1,
        description="Mission type (e.g., 'software-dev', 'research', 'plan')",
    )
    initial_phase: str = Field(..., min_length=1, description="First phase of the mission")
    actor: str = Field(..., min_length=1, description="Actor who started the mission")
    mission_slug: Optional[str] = Field(
        None,
        min_length=1,
        description="Canonical mission slug (display/back-compat; mission_id is the identity)",
    )


class MissionCreatedPayload(BaseModel):
    """Typed payload for MissionCreated catalog events.

    ``actor`` (8.0.0) carries the opaque identifier of whoever created the
    mission so the broadcast moment can say WHO (E2E-MVP §1.1 renders
    "<actor> created mission <slug>"). Optional — not required — because the
    live producer built these payloads without it before 8.0.0; requiring it
    would fail every in-flight emission at upgrade instead of enriching the
    moment once producers catch up.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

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
    mission_slug: str = Field(..., min_length=1, description="Canonical mission slug")
    mission_number: Optional[int] = Field(..., ge=1, description="Canonical mission number")
    mission_type: str = Field(
        ..., min_length=1, description="Canonical mission workflow/template type"
    )
    target_branch: str = Field(
        ..., min_length=1, description="Target branch for the mission planning artifacts"
    )
    wp_count: int = Field(..., ge=0, description="Work-package count at mission creation time")
    actor: str | None = Field(
        None,
        min_length=1,
        description=(
            "Opaque actor identifier of who created the mission "
            "(broadcast under the moment's ``actor`` key)"
        ),
    )
    friendly_name: str = Field(..., min_length=1, description="Human-friendly mission title")
    purpose_tldr: str = Field(
        ..., min_length=1, description="One-line stakeholder-facing mission summary"
    )
    purpose_context: str = Field(
        ..., min_length=1, description="Short stakeholder-facing context paragraph"
    )
    created_at: Optional[str] = Field(None, min_length=1, description="Mission creation timestamp")


class MissionClosedPayload(BaseModel):
    """Typed payload for MissionClosed catalog events.

    ``actor`` (8.0.0) mirrors ``MissionCreatedPayload.actor`` — the opaque
    identifier of whoever closed the mission — optional for the same
    back-compat reason.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_slug: str = Field(..., min_length=1, description="Canonical mission slug")
    mission_number: int = Field(..., ge=1, description="Canonical mission number")
    mission_type: str = Field(
        ..., min_length=1, description="Canonical mission workflow/template type"
    )
    actor: str | None = Field(
        None,
        min_length=1,
        description=(
            "Opaque actor identifier of who closed the mission "
            "(broadcast under the moment's ``actor`` key)"
        ),
    )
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


class MissionCompletedPayload(BaseModel):
    """Typed payload for MissionCompleted events.

    Hardened by F1-T1 (7.0.0, strict journal profile): ``extra="forbid"``;
    ``mission_slug`` added for the same reason as ``MissionStartedPayload``
    (live producer: ``emitter.py`` ``emit_mission_completed``).
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(..., min_length=1, description="Mission identifier")
    mission_type: str = Field(..., min_length=1, description="Mission type")
    final_phase: str = Field(..., min_length=1, description="Last phase before completion")
    actor: str = Field(..., min_length=1, description="Actor who completed the mission")
    mission_slug: Optional[str] = Field(
        None,
        min_length=1,
        description="Canonical mission slug (display/back-compat; mission_id is the identity)",
    )


class MissionCancelledPayload(BaseModel):
    """Typed payload for MissionCancelled events.

    Hardened by F1-T1 (7.0.0, strict journal profile): ``extra="forbid"``.
    No ``mission_slug`` field is added — no live producer exists in
    spec-kitty/src (grep, F1 draft §2.2); spec-kitty-saas only consumes it.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(..., min_length=1, description="Mission identifier")
    reason: str = Field(..., min_length=1, description="Reason for cancellation (required)")
    actor: str = Field(..., min_length=1, description="Actor who cancelled the mission")
    cancelled_wp_ids: List[str] = Field(
        default_factory=list,
        description="WP IDs affected by cancellation",
    )


class MissionOriginBoundPayload(BaseModel):
    """Typed payload for ``MissionOriginBound`` events.

    Records that a mission is bound to an external tracker issue (GitHub,
    Linear, Jira, etc.). Observational telemetry: the binding is a
    correlation hint, not an authority for mission state.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_slug: str = Field(..., min_length=1, description="Canonical mission slug.")
    provider: str = Field(
        ..., min_length=1, description="External tracker provider (e.g. 'github', 'linear')."
    )
    external_issue_id: str = Field(
        ..., min_length=1, description="Provider-native issue identifier."
    )
    external_issue_key: str = Field(..., min_length=1, description="Display key (e.g. 'PROJ-123').")
    external_issue_url: str = Field(
        ..., min_length=1, description="Browser URL to the external issue."
    )
    title: str = Field(..., min_length=1, description="External issue title.")
    mission_id: Optional[str] = Field(
        None, min_length=1, description="Canonical mission ULID (when known)."
    )


class MissionReopenedPayload(BaseModel):
    """Typed payload for ``MissionReopened`` events.

    Records that a merged/closed mission was returned to an actionable state.
    Appended *each* time (every re-open is a distinct fact — NOT deduped).
    Attribution is via ``mission_id`` (ULID); ``cleared_merge`` is an optional
    snapshot of the ``merged_*`` fields removed from ``meta.json`` by the
    re-open command, retained for audit / reversibility.

    Producer: ``spec-kitty/src/specify_cli/status/lifecycle_events.py``
    ``emit_mission_reopened``. Data-model:
    ``mission-lifecycle-dispatch-drg-closeout-01KV0S99/data-model.md``.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(
        ..., min_length=1, description="Canonical machine identity (ULID); lookup key."
    )
    mission_slug: str = Field(..., min_length=1, description="Human handle (display).")
    reason: str = Field(..., min_length=1, description="Audit reason for the re-open (non-empty).")
    reopened_by: str = Field(
        ..., min_length=1, description="Detected actor who re-opened the mission."
    )
    reopened_at: str = Field(..., min_length=1, description="Event time (ISO-8601 UTC).")
    cleared_merge: Optional[Dict[str, Any]] = Field(
        None,
        description="Snapshot of the merged_* fields cleared from meta.json "
        "(for reversibility/audit); null when no merge metadata was cleared.",
    )


class FollowUpRecordedPayload(BaseModel):
    """Typed payload for ``FollowUpRecorded`` events.

    Records a follow-up commit or PR against an already-merged (or any-state)
    mission. ``follow_up_type`` is the discriminator: ``"commit"`` requires
    ``commit_sha``; ``"pr"`` requires ``pr_number``. Attribution is via
    ``mission_id``. A commit and the PR that contains it are recorded as
    distinct facts (no resolved-commit-of-PR lookup).

    Producer: ``spec-kitty/src/specify_cli/status/lifecycle_events.py``
    ``emit_follow_up_recorded``. Data-model:
    ``mission-lifecycle-dispatch-drg-closeout-01KV0S99/data-model.md``.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(
        ..., min_length=1, description="Canonical machine identity (ULID); attribution key."
    )
    mission_slug: str = Field(..., min_length=1, description="Human handle (display).")
    follow_up_type: Literal["commit", "pr"] = Field(
        ...,
        description="Discriminator: 'commit' (requires commit_sha) or 'pr' (requires pr_number).",
    )
    commit_sha: Optional[str] = Field(
        None, min_length=1, description="Commit SHA; required iff follow_up_type == 'commit'."
    )
    pr_number: Optional[int] = Field(
        None, ge=1, description="PR number; required iff follow_up_type == 'pr'."
    )
    recorded_by: str = Field(
        ..., min_length=1, description="Detected actor who recorded the follow-up."
    )
    recorded_at: str = Field(..., min_length=1, description="Event time (ISO-8601 UTC).")

    @model_validator(mode="after")
    def _check_discriminator(self) -> "FollowUpRecordedPayload":
        """Enforce the commit-vs-pr conditional-required contract."""
        if self.follow_up_type == "commit":
            if not self.commit_sha:
                raise ValueError("commit_sha is required when follow_up_type == 'commit'")
        elif self.follow_up_type == "pr":
            if self.pr_number is None:
                raise ValueError("pr_number is required when follow_up_type == 'pr'")
        return self


class PhaseEnteredPayload(BaseModel):
    """Typed payload for PhaseEntered events.

    Hardened by F1-T1 (7.0.0, strict journal profile): ``extra="forbid"``;
    ``mission_slug`` added for the same reason as ``MissionStartedPayload``
    (live producer: ``emitter.py`` ``emit_phase_entered``).
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(..., min_length=1, description="Mission identifier")
    phase_name: str = Field(..., min_length=1, description="Phase being entered")
    previous_phase: Optional[str] = Field(
        None, min_length=1, description="Phase being exited (None for initial)"
    )
    actor: str = Field(..., min_length=1, description="Actor triggering phase transition")
    mission_slug: Optional[str] = Field(
        None,
        min_length=1,
        description="Canonical mission slug (display/back-compat; mission_id is the identity)",
    )


class ReviewRollbackPayload(BaseModel):
    """Typed payload for ReviewRollback events.

    Hardened by F1-T1 (7.0.0, strict journal profile): ``extra="forbid"``.
    No ``mission_slug`` field is added — no live producer exists in
    spec-kitty/src (grep, F1 draft §2.2); spec-kitty-saas only consumes it.
    """

    model_config = ConfigDict(frozen=True, extra="forbid")

    mission_id: str = Field(..., min_length=1, description="Mission identifier")
    review_ref: str = Field(
        ...,
        min_length=1,
        description="Reference to the review that triggered rollback",
    )
    target_phase: str = Field(..., min_length=1, description="Phase to roll back to")
    affected_wp_ids: List[str] = Field(
        default_factory=list,
        description="WP IDs affected by rollback",
    )
    actor: str = Field(..., min_length=1, description="Actor triggering rollback")
