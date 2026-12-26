---
title: System context
description: The systems around the event contract — the CLI core that produces events, the local log they are kept in, the consumers that reduce them, and the loopback read and write services.
doc_status: active
updated: 2026-12-25T00:00:00Z
type: Context
kind: Explanation
related:
  - api/python-package
---

# System context

This page places `spec-kitty-events` between the Spec Kitty CLI that produces events and the
systems that consume them. It explains where an event is kept and why consumers stay decoupled
from the producer.

## The neighbours

```mermaid
flowchart TB
  subgraph build["Build Kitty"]
    cli["spec-kitty CLI / runtime<br/>central event emitter"]
    events["spec-kitty-events<br/>contract package"]
    cli -->|imports + emits| events
  end
  diary[("status.events.jsonl<br/>local append-only log")]
  cli -->|append| diary

  subgraph services["Events-domain services<br/>(loopback-only)"]
    readsvc["mission-status-api<br/>read service"]
    writesvc["command-cli<br/>write service"]
  end
  cli -->|launcher starts and drives| writesvc
  writesvc -->|append — durable status appends| diary
  diary -->|reads| readsvc
  readsvc -->|status over loopback HTTP| cli

  go["spec-kitty-go<br/>(untyped consumer)"]
  dash["dashboards / analytics"]
  diary --> go
  diary --> dash
  events -. validates / reduces .-> dash
```

## How the CLI core produces events

The CLI holds a single sanctioned path for emitting canonical events. Centralising it means
one place enforces the envelope shape, the Lamport clock (optional for local ledgers since
11.0.0) and the forbidden-key rules, so no corner of the CLI invents its own vocabulary.
The local-only classification (`LOCAL_ONLY_EVENT_TYPES`) is removed in 11.0.0: every
modelled event type is canonical.

Identity on every envelope is build-scoped, not team-scoped: `build_id` is the checkout that
produced the event and `node_id` is the causal emitter. Routing, sharing and approval are
not part of this contract.

## Where events are kept

Events are kept in the project's local, append-only status diary, `status.events.jsonl`.
The CLI reads it permissively so users never lose their own history; the write service
appends to it and the read service serves it. The hosted Zeitgeist relay and
SaaS durable journal that once carried events off the machine were retired with the hosted
product (13.0.0, #421).

## The loopback services

The repository also ships two events-domain services on its own `service-v*` release line
([ADR-0003](/adr/0003-gradle-build-and-service-release-line/)). Both are strictly local:
each binds `127.0.0.1`, guards the `Host` and `Origin` headers, and answers to no other
address.

- **The read service, `mission-status-api`**, is detached and read-only: nothing starts it,
  and it never writes to the project. Run against one project directory, it serves the
  project header, the mission page, a change stream and two capped artifact reads from that
  project's event logs — the diary transport lifted to HTTP. See
  [Running the Mission Status Read API](/guides/running-the-service/).
- **The write service, `command-cli`**, is the canonical event writer. The CLI's launcher
  starts one process per repository (on its main working tree, with its state directory in the git
  common dir) and drives it; the service publishes its host, its
  OS-picked port and its bearer token to the launcher alone in `endpoint.json`. Its write core
  is built (#160, #161): a write that passes every check is appended to the Mission's ledger in the
  service's own storage and synced, or replayed under its `Idempotency-Key`, and the service answers a
  `DurabilityAck` with the `event_id`s it minted; it commits nothing
  ([ADR-0010](/adr/0010-events-services-keep-ledgers-in-their-own-storage/), #418). The protocol is in
  [write-service protocol](/architecture/services/write-service-protocol/); both services
  are mapped in [Services](/architecture/services/).

## Why consumers stay orthogonal

A consumer depends on `spec_kitty_events` — a small Pydantic package — and nothing else of
Spec Kitty's. It validates a payload with `validate_event` and folds the status diary with the very same reducer the CLI
uses, so producer and consumer agree by construction rather than by convention.

Not every consumer is Python. `spec-kitty-go` carries the work-package lane as a bare string
by design; since 13.0.0 the package has no `Lane` enum either: state names are open names of
the row's lifecycle definition, checked for form only. See [lane vocabulary](/api/lane-vocabulary/) and
[versioning](/api/versioning-and-compatibility/).

## See also

- [Services](/architecture/services/) — the architecture of the read and write services.
- [The Python package](/api/python-package/) — the import surface a consumer uses.
