---
title: System context
description: The systems around Events — Spec Kitty Core that writes and reads, the write and read services, the ledgers in their storage, and the generated clients between them.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: Context
kind: Explanation
---

# System context

This page places Events between Spec Kitty Core, which writes and reads the records, and the storage the records
are kept in. It explains where a row is kept and why Core and Events stay decoupled.

## The neighbours

```mermaid
flowchart TB
  subgraph core["Spec Kitty Core (Build Kitty)"]
    runtime["CLI and runtime"]
    launcher["service launcher"]
    clients["generated Python clients<br/>mission-write · mission-status · service-launch"]
    runtime --> clients
  end

  subgraph services["Events services (loopback only)"]
    writesvc["command-cli<br/>write service"]
    readsvc["mission-status-api<br/>read service"]
  end
  storage[("storage directory<br/>&lt;mission_id&gt;/status.events.jsonl<br/>&lt;mission_id&gt;/mission.events.jsonl")]

  launcher -->|starts, checks, stops| writesvc
  launcher -->|starts, checks, stops| readsvc
  clients -->|writes, HTTP + bearer token| writesvc
  clients -->|reads, HTTP + bearer token| readsvc
  writesvc -->|appends JCS lines under the ledger's lock| storage
  storage -->|reads| readsvc
```

## How Core writes

Core sends every row through the write service, using the `mission-write` client. A request names its Mission in
the path and carries typed, closed rows; the service validates the request against the contract, mints each row's
`event_id` (a ULID that records the order it received the rows in), checks that a transition continues the record,
appends the rows as JCS lines and syncs them, and answers the ids it minted. It records; it does not decide which
move is legal, who may make it or whether a review is needed: those are Core's, under the definitions Charter
provides ([write-service protocol](/architecture/services/write-service-protocol/)).

## Where the records are kept

Each Mission has two ledgers in the services' storage directory, which the launcher names (`--storage-dir`, #465; a dedicated ledger worktree is recommended): the
work-package ledger `<mission_id>/status.events.jsonl` (transitions, annotations and operational facts) and the
Mission's own ledger `<mission_id>/mission.events.jsonl` (the Mission-level rows). The write service is their only
writer ([ADR-0010](/adr/0010-events-services-keep-ledgers-in-their-own-storage/)). The ledgers under `kitty-specs/`
that earlier Core versions wrote are neither read nor moved.

The ledgers hold what writers sent, unredacted. **Do not publish them.**

## How Core reads

The read service serves the ledgers over HTTP: a page of Mission overviews, one Mission, one work package, the
histories (each stored line as written, in `event_id` order) and a server-sent change stream that resumes from an
`event_id`. Its projections state facts (the state a work package holds, its last transition, its claim slots, the
Mission's position) and judge nothing ([record order and projections](/architecture/ordering-and-reduction/)).

## The services are local

Both services bind `127.0.0.1`, guard the `Host` and `Origin` headers, publish their port and bearer token in an
`endpoint.json` in their own state directory, and answer to no other address. Core's launcher starts one of each per
repository, with one command line and one launcher contract
([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md)).

## Why Core and Events stay apart

Core couples to the contracts, not to Events' code: the clients are generated from the published OpenAPI modules,
and a contract change shows up as a client change (the clients refuse an unknown member of a closed form). Events
couples to nothing of Core's: the services read no Core file and run no git. Each side can change its internals as
long as the contract holds ([versioning & compatibility](/api/versioning-and-compatibility/)).

## See also

- [Services](/architecture/services/) — the architecture of the read and write services.
- [The Python client of the services](/guides/python-client/) — the clients Core uses.
