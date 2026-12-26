---
title: Architectural Decision Records
description: Index of architectural decision records for the spec-kitty-events contract package, with the naming convention and status vocabulary.
doc_status: active
updated: 2026-11-01T00:00:00Z
type: ADR
kind: Hub
okf_version: "0.2"
---

# Architectural Decision Records

Architectural decisions for `spec-kitty-events`, the package that owns the Spec Kitty
event envelope, payload schemas, conformance fixtures and compatibility policy. This
folder was opened by the CloudEvents envelope ADR below; the package had no ADR folder
before it.

## Naming

ADRs are flat and sequentially numbered: `NNNN-descriptive-title-with-dashes.md`
(`0001`, `0002`, ...), with no date in the filename. Each ADR carries its status in a
`**Status:**` line and its date in a `**Date:**` line in the body; the generated table
below reads both. This `README.md` is the section index.

## Status vocabulary

- `Proposed`: written, direction not yet confirmed.
- `Accepted`: the decision is current policy.
- `Superseded`: a newer ADR replaced it; keep the file for history.
- `Deprecated`: being retired; take no new work from it.

## Records

The table below is generated from each record's file name, title and `**Status:**` and
`**Date:**` lines when the docsite builds (`scripts/docs_index.py`,
[#176](https://github.com/open-kitty/spec-kitty-events/issues/176)), so a new record needs no edit here. On GitHub, the records in this folder are
numbered in order.

<!-- BEGIN GENERATED: index -->
| ID | Title | Status | Date |
|----|-------|--------|------|
| [0001](./0001-cloudevents-envelope.md) | ADR-0001: Adopt CloudEvents 1.0 as the event envelope | Accepted | 2026-10-27 |
| [0002](./0002-events-domain-owns-its-services.md) | ADR-0002: spec-kitty-events is canonical for the events domain and its services | Accepted | 2026-10-29 |
| [0003](./0003-gradle-build-and-service-release-line.md) | ADR-0003: one Gradle build and the service-v* release line | Accepted | 2026-10-29 |
| [0004](./0004-dual-artifact-line.md) | ADR-0004: two independent release lines, the PyPI package and the services | Accepted | 2026-10-29 |
| [0005](./0005-parallel-landing.md) | ADR-0005: land pull requests in parallel: changelog fragments, generated indexes, required checks | Accepted | 2026-11-01 |
| [0006](./0006-build-time-diagram-rendering.md) | ADR-0006: the docs site renders diagrams at build time in a pinned container | Accepted | 2026-11-03 |
| [0007](./0007-write-service-commits-coordination-status-by-ref.md) | ADR-0007: the write service commits coordination status onto the branch ref by compare-and-swap | Superseded | 2026-11-06 |
| [0008](./0008-read-service-reads-coordination-ledger-from-git-objects.md) | ADR-0008 (D-1 withdrawn): the read service reads a coordination ledger from git objects | Accepted | 2026-11-06 |
| [0009](./0009-macos-runs-the-service-jars.md) | ADR-0009: macOS runs the service jars; no native macOS distribution | Accepted | 2026-12-18 |
| [0010](./0010-events-services-keep-ledgers-in-their-own-storage.md) | ADR-0010: the Events services keep the status ledgers in their own storage, addressed by mission_id | Accepted | 2026-12-25 |
<!-- END GENERATED: index -->

Design detail for the records above lives under [`docs/architecture/`](../architecture/).
