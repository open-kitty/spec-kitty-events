---
title: Overview
description: The shape of Events from 13.0.0 — three OpenAPI contracts, two Java services that implement them, and the Python clients generated from them.
doc_status: active
updated: 2026-12-28T00:00:00Z
type: Architecture
kind: Explanation
related:
  - architecture/ordering-and-reduction
  - context/system-context
---

# Overview

From 13.0.0 Events has one implementation, the Java services, and one source of truth, the OpenAPI contracts they
implement ([ADR-0011](../adr/0011-events-becomes-java-only.md)). Read this page first, then the page for the part
you care about.

## The three parts

```mermaid
flowchart TB
  contracts["contracts/<br/>mission-write · mission-status · service-launch<br/>(OpenAPI 3.1, one lockstep version)"]
  services["service/<br/>command-cli (write) · mission-status-api (read)<br/>Java 25, native and JVM"]
  clients["generated Python clients<br/>one wheel per contract"]
  contracts -->|implemented by| services
  contracts -->|generated into| clients
  clients -->|HTTP, loopback| services
```

1. **The contracts** ([`contracts/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/README.md)).
   Every row form, request and stored, every route and every projection is a schema there. Every form is closed
   except the named open objects, and every module carries the release version.
2. **The services** ([services](/architecture/services/)). The write service validates each request against
   `mission-write`, mints every `event_id` and appends JCS lines; the read service folds the ledgers with the same
   fold and serves the stored lines and the projections. Both share `domain-model`, so they read a line by one rule.
3. **The generated clients** ([Python client](/guides/python-client/)). Generated from the released bundles, strict
   on closed forms, tolerant only where the contract is open.

The CloudEvents envelope is a [convention of the contract](/architecture/cloudevents-envelope/), not a fourth part:
no route speaks it.

## The flow of a row

```mermaid
flowchart LR
  core["Core"]
  write["write service"]
  ledger[("ledger<br/>JCS lines in event_id order")]
  read["read service"]
  core -->|"row, Sent-At, Idempotency-Key?, Activation-Id?"| write
  write -->|"{event_id, idempotency_key?, sent_at, activation_id?, row}"| ledger
  write -->|"{eventIds}"| core
  ledger --> read
  read -->|"stored lines, projections"| core
```

A writer sends a typed row; the service checks its form and, for a transition, that it continues the state the
record holds, then stores it with the `event_id` it minted and the client's `sent_at`. A reader receives the stored
lines as written and the projections folded from them in `event_id` order
([record order and projections](/architecture/ordering-and-reduction/)).

## What Events deliberately does not own

- **No methodology.** Which state may follow which, who may move a work package, whether a review is needed and
  whether evidence satisfies a requirement are not Events' to decide. Charter provides the definitions and
  authorisation semantics; Core executes them and interprets the recorded facts. Retiring such a rule from Events
  does not move it to Core: a guarantee behind it is kept only if it is necessary, and then through
  definition-driven execution in Charter and Core (spec C-008).
- **No redaction.** Values are served as sent. Do not publish event ledgers.
- **No Core layout.** The services read no `kitty-specs/`, no `meta.json` and no git.
- **No migration.** Data written for Events 12 is read with a 12.x release; nothing converts it.

## See also

- [Record order and projections](/architecture/ordering-and-reduction/) — how a ledger becomes a state.
- [Services](/architecture/services/) — the two deployables, their modules and their rules.
