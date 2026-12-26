---
title: Runtime Observation Events
description: The profile-invocation family that observes the governance profiles invoked around a mission.
doc_status: active
updated: 2026-12-25T00:00:00Z
type: Integration
kind: Reference
related:
  - events/semantics-and-analytics
---

# Runtime Observation Events

Runtime-observation families describe what the Spec Kitty runtime is doing around a
mission: which governance profiles are invoked. They are emitted by the CLI and runtime.

13.0.0 (#421) removed the families that served only the discontinued hosted product and its
Zeitgeist relay: harness observation, work observation and replay, ops invocations,
connectors, and the build lifecycle (`BuildRegistered`, `BuildHeartbeat`). An old row of one of those types is still read as written: the upcaster passes
it through unmapped and the log readers skip it.

## Profile invocation — `profile_invocation.py`

| Event type | Payload model | Meaning |
|---|---|---|
| `ProfileInvocationStarted` | `ProfileInvocationStartedPayload` | A governance profile invocation starts. |

Only `ProfileInvocationStarted` is validatable
(`PROFILE_INVOCATION_EVENT_TYPES`; `PROFILE_INVOCATION_SCHEMA_VERSION` `3.1.0`).
`ProfileInvocationCompleted` and `ProfileInvocationFailed` are **reserved**
name-only types (`PROFILE_INVOCATION_RESERVED_TYPES`) with deferred payload
contracts — not yet validatable. No reducer.

## See also

- [Semantics and analytics events](/events/semantics-and-analytics/) — the
  token-usage and diff-summary analytics that observe runtime cost.
- [The Python package](/api/python-package/) — how to import, validate and
  reduce these events.

<!-- BEGIN GENERATED: schemas -->
## Schemas

- [Schema: profile_invocation_started_payload](/events/runtime-observation/profile_invocation_started_payload/) — Payload for ProfileInvocationStarted events.
<!-- END GENERATED: schemas -->
