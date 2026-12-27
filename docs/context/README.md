---
title: Context
description: Why Events exists, where it sits in the Build Kitty product line, and the writer-service-reader model that keeps Core and Events apart.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: Context
kind: Hub
okf_version: "0.2"
---

# Context

Events is the **record** of Spec Kitty. When Spec Kitty Core does something worth recording (a Mission starts, a
work package moves to another state, a review returns a verdict, a step is taken) it sends a row to the Events write
service, which keeps it. Anyone who needs to know what happened asks the Events read service, which serves the rows
as they were recorded and the factual projections folded from them.

Events carries **records, not decisions**. Charter provides authored definitions, governance and authorisation
semantics; Core executes those definitions, evaluates declared guards and interprets recorded facts against the
requirements that apply; Events records, persists and serves operational facts and factual projections
([ADR-0011](/adr/0011-events-becomes-java-only/), decision 3). The services judge no lifecycle, legality, readiness
or completion.

## The Build Kitty product line

Spec Kitty is organised into product-line brands. **Build Kitty** is the free CLI and
its extension surface — the tool that specifies, plans, builds and reviews. **Brain Kitty**
is the knowledge-and-specification side (the charter and its packs). The hosted, team-facing
**Team Kitty** surfaces are discontinued, and nothing here serves them.

Events sits in **Build Kitty**. Where [`spec-kitty-charter`](https://github.com/open-kitty/spec-kitty-charter)
(Brain Kitty) *answers questions* about governance, Events *records what happened* and hands it to whoever needs to
observe or reconstruct it.

## Writer, contract, reader

```mermaid
flowchart LR
  core["Spec Kitty Core<br/>(writer and reader)"]
  contracts["contracts/<br/>mission-write · mission-status · service-launch"]
  write["command-cli<br/>write service"]
  read["mission-status-api<br/>read service"]
  ledgers[("ledgers<br/>(the services' storage)")]
  contracts -. generated clients .-> core
  contracts -. implemented by .-> write
  contracts -. implemented by .-> read
  core -->|writes| write
  write -->|appends| ledgers
  ledgers -->|reads| read
  read -->|records and projections| core
```

- **The contract is the only coupling.** Core talks to the services through clients generated from the OpenAPI
  contracts; it imports no Events code, and the services read nothing of Core's (no `kitty-specs/`, no
  `meta.json`, no git).
- **One writer per ledger.** The write service is the only writer of the ledgers it keeps, under each ledger's own
  lock ([ADR-0010](/adr/0010-events-services-keep-ledgers-in-their-own-storage/)).
- **Strict on write, faithful on read.** The write service refuses a row that is not of its contract's form and
  records any row that is; the read service serves every stored line as written and reports what it cannot read
  instead of hiding it.

## In this section

- [System context](/context/system-context/) — the systems around Events: Core, the services, their storage and
  the clients.

## Where to go next

- [API & Contracts](/api/) — the contracts and the [Service APIs](/api/services/).
- [Architecture](/architecture/) — the record order and projections and [the services](/architecture/services/).
