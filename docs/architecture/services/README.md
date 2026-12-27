---
title: Services
description: The two services of Events, the write service (command-cli) and the read service (mission-status-api), how they write and read the ledgers, and the records that chose their design.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: Architecture
kind: Hub
okf_version: "0.2"
---

# Services

Events is a write service, `command-cli`, and a read service, `mission-status-api`, that implement the OpenAPI
contracts under `contracts/` ([ADR-0011](../../adr/0011-events-becomes-java-only.md)). The write service validates
and appends rows; the read service serves the stored lines and the factual projections. They share the
`domain-model` library, so they read a ledger line by one rule and fold a ledger by one fold. Their code lives
under `service/`, imported from core at `512567eee71e31bb39f580c4f7acf8b865e9d1b2` with its history
([ADR-0002](../../adr/0002-events-domain-owns-its-services.md)).

- [Services overview](./overview.md): the context and container views, the modules, the onion layering and the
  ArchUnit rules that enforce it. **Read this first.**
- [The read-write split](./read-write-split.md): the read-only Mission Status Read API and the write service as the
  one writer of the ledgers.
- [Event-log lock and append](./event-log-lock-and-append.md): the ledger's own lock, the one-write-one-sync append,
  rollback, and torn-tail quarantine.
- [Write-service protocol](./write-service-protocol.md): loopback HTTP, the bearer token, the handshake, the write
  path, retries decided from the ledger, refusal codes and the launcher contract.

Historical records, kept as the reasoning behind the design, not as current documentation:

- [Lock-interop spike](./lock-interop-spike.md): which Java lock excluded the CLI's lock on each OS (#6193).
- [Event ledger writers and readers](./event-ledger-writers-and-readers.md): core's October 2026 map of every log it
  wrote and read, and the gap table (G-1 to G-19).
- [command-cli research note](./command-cli-research.md): the research for the write service (#156).

Build and release: [ADR-0003](../../adr/0003-gradle-build-and-service-release-line.md).
