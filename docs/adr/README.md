---
title: Architectural Decision Records
description: Index of architectural decision records for the spec-kitty-events Events domain, with the naming convention and status vocabulary.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: ADR
kind: Hub
okf_version: "0.2"
---

# Architectural Decision Records

Architectural decisions for `spec-kitty-events`, the Events domain: its Java services, the
OpenAPI contracts that are the single source of truth for their wire (with the CloudEvents
convention), the Python clients generated from them, and the compatibility policy. Since
13.0.0 there is no Python package here (ADR-0011). This folder was opened by the CloudEvents
envelope ADR below; the repository had no ADR folder before it.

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
<!-- END GENERATED: index -->

Design detail for the records above lives under [`docs/architecture/`](../architecture/).
