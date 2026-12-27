---
title: Architecture
description: How Events is shaped — the record order and factual projections, the read and write services, the CloudEvents convention and the scenario suite.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: Architecture
kind: Hub
okf_version: "0.2"
---

# Architecture

How Events is shaped. These pages describe the design the contracts in [API & Contracts](/api/) sit on.
Decisions these documents support live in the [decision records](/adr/), above all
[ADR-0011](/adr/0011-events-becomes-java-only/) (the full cut) and
[ADR-0012](/adr/0012-events-13-wire-semantics-record-order-and-factual-projections/) (the wire, the record order and
the projections).

## The map

- [Overview](/architecture/overview/) — the three parts (contracts, services, generated clients) and the flow of a
  row. **Read this first.**
- [Record order and projections](/architecture/ordering-and-reduction/) — why a ledger is ordered by the `event_id`
  the service mints, how duplicates fold, and the factual projections one fold serves to both services.
- [Services](/architecture/services/) — the write service and the read service: their modules, the read-write
  split, the ledger lock and append, and the write-service protocol. The run recipes are in [Guides](/guides/), the
  rendered contracts in the [API reference](/api/services/).
- [The CloudEvents convention](/architecture/cloudevents-envelope/) — the envelope of a stored row and the type
  registry, a convention of the contract that no route speaks.
- [The BDD scenario suite](/architecture/bdd-scenario-suite/) — the black-box Gherkin suite over the contract, bound
  by Cucumber-JVM.

## Historical records

- [Lifecycle reconciliation](/architecture/lifecycle-reconciliation/) — the 11.1.0 reconciliation of the retired
  package's lifecycle modules with what core consumed (#119).
