"""Connector Lifecycle Event Contracts domain module.

Provides enums, event type constants and payload models for the Connector
Lifecycle contract.

Covers FR-001, FR-002, FR-003.

13.0.0 (#397) retired the connector reducer (``reduce_connector_events``,
``ReducedConnectorState``, ``ConnectorAnomaly``, ``UserConnectionStatus``) with
its ``_ALLOWED_TRANSITIONS`` state machine (FR-006): it judged which connector
transitions were legal and dropped the rest. No consumer found in this repository or core at ``8ac64c4e`` folded connector
events through it. ``ConnectorState`` stays as the vocabulary of the recorded
``ConnectorReconnectedPayload.previous_state`` field.
"""

from __future__ import annotations

from datetime import datetime
from enum import Enum
from typing import FrozenSet, Optional, Union
from uuid import UUID

from pydantic import AnyHttpUrl, BaseModel, ConfigDict, Field

# ── Section 1: Schema Version ─────────────────────────────────────────────────

CONNECTOR_SCHEMA_VERSION: str = "2.8.0"

# ── Section 2: Event Type Constants (FR-001) ─────────────────────────────────

CONNECTOR_PROVISIONED: str = "ConnectorProvisioned"
CONNECTOR_HEALTH_CHECKED: str = "ConnectorHealthChecked"
CONNECTOR_DEGRADED: str = "ConnectorDegraded"
CONNECTOR_REVOKED: str = "ConnectorRevoked"
CONNECTOR_RECONNECTED: str = "ConnectorReconnected"
USER_CONNECTED: str = "UserConnected"
USER_DISCONNECTED: str = "UserDisconnected"

CONNECTOR_EVENT_TYPES: FrozenSet[str] = frozenset(
    {
        CONNECTOR_PROVISIONED,
        CONNECTOR_HEALTH_CHECKED,
        CONNECTOR_DEGRADED,
        CONNECTOR_REVOKED,
        CONNECTOR_RECONNECTED,
        USER_CONNECTED,
        USER_DISCONNECTED,
    }
)

# ── Section 3: Enums (FR-001) ────────────────────────────────────────────────


class ConnectorState(str, Enum):
    PROVISIONED = "provisioned"
    HEALTHY = "healthy"
    DEGRADED = "degraded"
    REVOKED = "revoked"
    RECONNECTED = "reconnected"


class HealthStatus(str, Enum):
    HEALTHY = "healthy"
    DEGRADED = "degraded"
    UNREACHABLE = "unreachable"


class ReconnectStrategy(str, Enum):
    AUTOMATIC = "automatic"
    MANUAL = "manual"
    BACKOFF = "backoff"


# ── Section 4: Payload Models (FR-002) ───────────────────────────────────────


class ConnectorProvisionedPayload(BaseModel):
    """Payload for ConnectorProvisioned events."""

    model_config = ConfigDict(frozen=True)

    connector_id: str = Field(..., min_length=1)
    connector_type: str = Field(..., min_length=1)
    provider: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    project_uuid: UUID
    actor_id: str = Field(..., min_length=1)
    actor_type: str = Field(..., pattern=r"^(human|service|system)$")
    endpoint_url: AnyHttpUrl
    recorded_at: datetime
    credentials_ref: str = Field(..., min_length=1)
    config_hash: str = Field(..., min_length=1)
    user_id: Optional[str] = None


class ConnectorHealthCheckedPayload(BaseModel):
    """Payload for ConnectorHealthChecked events."""

    model_config = ConfigDict(frozen=True)

    connector_id: str = Field(..., min_length=1)
    connector_type: str = Field(..., min_length=1)
    provider: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    project_uuid: UUID
    actor_id: str = Field(..., min_length=1)
    actor_type: str = Field(..., pattern=r"^(human|service|system)$")
    endpoint_url: AnyHttpUrl
    recorded_at: datetime
    health_status: HealthStatus
    latency_ms: float = Field(..., ge=0)
    user_id: Optional[str] = None


class ConnectorDegradedPayload(BaseModel):
    """Payload for ConnectorDegraded events."""

    model_config = ConfigDict(frozen=True)

    connector_id: str = Field(..., min_length=1)
    connector_type: str = Field(..., min_length=1)
    provider: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    project_uuid: UUID
    actor_id: str = Field(..., min_length=1)
    actor_type: str = Field(..., pattern=r"^(human|service|system)$")
    endpoint_url: AnyHttpUrl
    recorded_at: datetime
    degradation_reason: str = Field(..., min_length=1)
    last_healthy_at: datetime
    user_id: Optional[str] = None


class ConnectorRevokedPayload(BaseModel):
    """Payload for ConnectorRevoked events."""

    model_config = ConfigDict(frozen=True)

    connector_id: str = Field(..., min_length=1)
    connector_type: str = Field(..., min_length=1)
    provider: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    project_uuid: UUID
    actor_id: str = Field(..., min_length=1)
    actor_type: str = Field(..., pattern=r"^(human|service|system)$")
    endpoint_url: AnyHttpUrl
    recorded_at: datetime
    revocation_reason: str = Field(..., min_length=1)
    user_id: Optional[str] = None


class ConnectorReconnectedPayload(BaseModel):
    """Payload for ConnectorReconnected events."""

    model_config = ConfigDict(frozen=True)

    connector_id: str = Field(..., min_length=1)
    connector_type: str = Field(..., min_length=1)
    provider: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    project_uuid: UUID
    actor_id: str = Field(..., min_length=1)
    actor_type: str = Field(..., pattern=r"^(human|service|system)$")
    endpoint_url: AnyHttpUrl
    recorded_at: datetime
    previous_state: ConnectorState
    reconnect_strategy: ReconnectStrategy
    user_id: Optional[str] = None


class UserConnectedPayload(BaseModel):
    """Payload for UserConnected events."""

    model_config = ConfigDict(frozen=True)

    connector_id: str = Field(..., min_length=1)
    connector_type: str = Field(..., min_length=1)
    provider: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    project_uuid: UUID
    actor_id: str = Field(..., min_length=1)
    actor_type: str = Field(..., pattern=r"^(human|service|system)$")
    endpoint_url: AnyHttpUrl
    recorded_at: datetime
    user_id: str = Field(..., min_length=1)


class UserDisconnectedPayload(BaseModel):
    """Payload for UserDisconnected events."""

    model_config = ConfigDict(frozen=True)

    connector_id: str = Field(..., min_length=1)
    connector_type: str = Field(..., min_length=1)
    provider: str = Field(..., min_length=1)
    mission_id: str = Field(..., min_length=1)
    project_uuid: UUID
    actor_id: str = Field(..., min_length=1)
    actor_type: str = Field(..., pattern=r"^(human|service|system)$")
    endpoint_url: AnyHttpUrl
    recorded_at: datetime
    user_id: str = Field(..., min_length=1)
    reason: str = ""


# Union of all connector payload types
ConnectorPayload = Union[
    ConnectorProvisionedPayload,
    ConnectorHealthCheckedPayload,
    ConnectorDegradedPayload,
    ConnectorRevokedPayload,
    ConnectorReconnectedPayload,
    UserConnectedPayload,
    UserDisconnectedPayload,
]
