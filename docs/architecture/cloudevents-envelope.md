---
title: The CloudEvents convention
description: 'CloudEvents 1.0 as a convention of the Events contract from 13.0.0: the envelope of a stored row, the registry of 36 types, what retired and why.'
doc_status: active
updated: 2026-12-28T00:00:00Z
type: Architecture
kind: Explanation
related:
  - adr/0001-cloudevents-envelope
---

# The CloudEvents convention

From 13.0.0 CloudEvents 1.0 is a **convention** of the Events contract, not a wire format
([ADR-0001](../adr/0001-cloudevents-envelope.md), amended 2026-12-27, on the Architect's ruling that the convention
stays and the upcasters go). No route of the services speaks CloudEvents, and nothing in Events reads, writes or
upcasts one. The convention says how a stored row is written as a CloudEvent, for any consumer that wants to carry
Events records in that form.

## The envelope of a stored row

[`contracts/cloudevents/envelope.schema.json`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/cloudevents/envelope.schema.json)
(`$id` `urn:org.open-kitty:schema:envelope.v2`) is the structured-JSON envelope:

| Attribute | Value |
|---|---|
| `specversion` | `1.0` |
| `id` | the stored row's `event_id` (a ULID) |
| `source` | `/spec-kitty/missions/<mission_id>`: every registered type is a row of a Mission's ledger |
| `type` | a type of the registry, `org.open-kitty.<name>.v<N>` |
| `subject` | the row's `wp_id`, where the registry entry names one |
| `time` | an RFC 3339 instant |
| `datacontenttype` | `application/json` |
| `dataschema` | the registry entry's `$ref` to the stored-row component |
| `data` | the stored row, `{event_id, idempotency_key?, sent_at, activation_id?, row}`, as the ledger holds it |
| `missionid`, `missionslug`, `actor`, `executionmode` | optional extensions |

The envelope is closed. Record order is the `event_id`, carried as `id`.

## The registry

[`contracts/cloudevents/registry.json`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/cloudevents/registry.json)
is written by hand and holds one type per stored row form, 36 in all: the three work-package kinds
(`lane.transitioned.v2`, `wp.innerstate.changed.v1`, `wp.fact.recorded.v1`) and the 33 Mission-level variants
(`run.step.refused.v2`, for `StepTransitionRefused`, new in 13.0.0). Each entry's `dataschema` is a `$ref` to its
stored-row component in `mission-write` (`StoredWorkPackageRow`, `StoredMissionRow`) and its `row` a `$ref` to the
variant, so the row schemas have one representation and nothing is copied.
`contracts/tools/cloudevents_check.py`, run with the contract tools and by `./gradlew :contracts:check`, proves that
every `$ref` resolves and that every stored row form has exactly one type.

## What retired, and why

The 11.3.0 design of this page (field mappings from the `3.0.0` `Event` envelope and the status-diary row, envelope
profiles, an upcaster and its corpus, a Java binding, a phased rollout to a `12.0.0` cutover) is history; git history
and ADR-0001 keep it.

- **The upcasters (Python and Java), the Java binding and the 347-case corpus.** 13.0.0 reads no Events 12 data, so
  there is nothing to upcast, and migration machinery was not commissioned.
- **The per-type `data` schemas, the `composed/` rows, the read profile and the legacy shapes.** They were the
  Python package's producer contract; the stored-row components of `mission-write` replace them by `$ref`.
- **`schemaversion`, `lamportclock` and `nodeid`.** The first versioned the retired `3.0.0` envelope; the other two
  gave meaning to the retired total order. Record order is the ULID `event_id` (Operator ruling Q-17, 27 December
  2026).
- **The project scope** (`project.initialized.v1`) and `wp.review.rolledback.v1`. `ProjectInitialized` is a
  project-level row, not a Mission's, and a rolled-back review is no stored form.
