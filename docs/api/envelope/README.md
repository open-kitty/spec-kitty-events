---
title: The envelope
description: The CloudEvents 1.0 envelope of a stored Events row, a convention of the contract, and its type registry in contracts/cloudevents/.
doc_status: active
updated: 2026-12-28T00:00:00Z
type: API
kind: Hub
okf_version: "0.2"
related:
  - architecture/cloudevents-envelope
---

# The envelope

The services store and serve rows in the forms the OpenAPI contracts define: a work-package row
as a `StoredWorkPackageRow`, a Mission-level row as a `StoredMissionRow` (`event_id`, the
optional `idempotency_key` and `activation_id`, `sent_at` and the `row` as the writer sent it). No route speaks
CloudEvents.

CloudEvents 1.0 stays the contract's envelope **convention** (ADR-0001, amended for 13.0.0): a
stored row can be written as a CloudEvent whose `type` is a type of the registry, whose
`dataschema` is that registry entry's `$ref` and whose `data` is the stored row. Nothing in
Events reads or upcasts CloudEvents.

- **Envelope schema:** [`contracts/cloudevents/envelope.schema.json`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/cloudevents/envelope.schema.json).
- **Type registry:** [`contracts/cloudevents/registry.json`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/cloudevents/registry.json),
  written by hand: one type per stored row form, the three work-package kinds and the 33
  Mission-level variants. Each entry's `dataschema` is a `$ref` to its stored-row component and
  its `row` a `$ref` to the variant, so no schema is copied.
- **The check:** `contracts/tools/cloudevents_check.py`, run by the contract tools and by
  `./gradlew :contracts:check`, proves that every `$ref` resolves and that every stored row form
  has exactly one type.

<!-- BEGIN GENERATED: schemas -->
## Schemas

- [Schema: CloudEvents envelope](/api/envelope/cloudevents-envelope/) — The CloudEvents 1.0 structured-JSON envelope of a stored Events row (ADR-0001, amended 2026-12-27; spec-kitty-events#436, FR-031): a convention of the contract, not a wire format.
<!-- END GENERATED: schemas -->
