"""Decision Moment V1 shared models and enums (spec-kitty-events 4.0.0).

13.0.0 (#421) retired the hosted widening vocabulary: ``WideningChannel``,
``TeamspaceRef``, ``DefaultChannelRef``, ``ThreadRef``, ``ClosureMessageRef``,
``WideningProjection`` and the ``slack_extraction`` summary source. They
described decisions widened to a Slack-connected teamspace through the
discontinued hosted product, which no maintained system produces or reads.
``ParticipantIdentity`` moved here from the retired ``collaboration`` module: a
resolved interview decision still names its participants.
"""

from __future__ import annotations

from datetime import datetime
from enum import Enum
from typing import Literal, Optional

from pydantic import BaseModel, ConfigDict, Field

__all__ = [
    "OriginSurface",
    "OriginFlow",
    "TerminalOutcome",
    "SummarySource",
    "DiscussingSnapshotKind",
    "SummaryBlock",
    "ParticipantIdentity",
]


# ── Enums ─────────────────────────────────────────────────────────────────────


class OriginSurface(str, Enum):
    """Surface that originated the decision point."""

    ADR = "adr"
    PLANNING_INTERVIEW = "planning_interview"


class OriginFlow(str, Enum):
    """Spec-kitty flow that originated the decision point."""

    CHARTER = "charter"
    SPECIFY = "specify"
    PLAN = "plan"


class TerminalOutcome(str, Enum):
    """Terminal resolution outcome for a decision point."""

    RESOLVED = "resolved"
    DEFERRED = "deferred"
    CANCELED = "canceled"


class SummarySource(str, Enum):
    """Provenance of a SummaryBlock."""

    MANUAL = "manual"
    MISSION_OWNER_OVERRIDE = "mission_owner_override"


class DiscussingSnapshotKind(str, Enum):
    """Kind of contribution snapshot in a DecisionPointDiscussing event."""

    PARTICIPANT_CONTRIBUTION = "participant_contribution"
    DIGEST = "digest"
    OWNER_NOTE = "owner_note"


# ── Shared Models ─────────────────────────────────────────────────────────────


class SummaryBlock(BaseModel):
    """Structured summary of a resolved decision with provenance."""

    model_config = ConfigDict(frozen=True, extra="forbid")

    text: str = Field(..., min_length=1, description="Summary text (non-empty)")
    source: SummarySource = Field(..., description="Provenance of this summary")
    extracted_at: Optional[datetime] = Field(None, description="When the summary was extracted")
    candidate_answer: Optional[str] = Field(
        None, description="Candidate answer extracted from the summary"
    )


class ParticipantIdentity(BaseModel):
    """A participant in a decision, scoped to its Mission.

    Unknown members are ignored rather than refused, so a row that carries
    members this model no longer names still reads (13.0.0, #421).
    """

    model_config = ConfigDict(frozen=True)

    participant_id: str = Field(
        ..., min_length=1, description="Mission-scoped participant identifier"
    )
    participant_type: Literal["human", "llm_context"] = Field(
        ..., description="Participant category"
    )
    display_name: Optional[str] = Field(None, description="Human-readable name for display")
