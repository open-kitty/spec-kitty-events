---
title: Shared event-model types
description: "Shared event-model types: the sub-model schemas the event payloads compose (identities, refs, enums and records), each with diagram, properties and source."
doc_status: active
updated: 2026-11-03T00:00:00Z
type: Integration
kind: Hub
okf_version: "0.2"
related:
  - events/mission-lifecycle
  - events/work-and-status
  - api/envelope
---

# Shared event-model types

The event payloads of the five families compose a set of shared building blocks:
identity records (`participant_identity`, `runtime_actor_identity`, …),
references (`content_hash_ref`, `provenance_ref`, …) and value sets such
as `retrospective_mode`. They are not event types themselves and carry no
payload of their own; validators and consumers reach them from the payload that
embeds them.

The pages below are generated from `src/spec_kitty_events/schemas/` by
`scripts/schema_pages.py` (one page per schema, with a rendered diagram); never
hand-edit them (C-001). The family hubs that consume them are listed on the
[event families](/events/) index.

<!-- BEGIN GENERATED: schemas -->
## Schemas

- [Schema: artifact_identity](/events/shared/artifact_identity/) — Canonical identity for one artifact instance.
- [Schema: content_hash_ref](/events/shared/content_hash_ref/) — Content fingerprint with optional size and encoding metadata.
- [Schema: local_namespace_tuple](/events/shared/local_namespace_tuple/) — Minimum collision-safe key for parity baseline scoping.
- [Schema: participant_identity](/events/shared/participant_identity/) — A participant in a decision, scoped to its Mission.
- [Schema: provenance_ref](/events/shared/provenance_ref/) — Source trace connecting an artifact or event to its authoritative origin.
- [Schema: raci_role_binding](/events/shared/raci_role_binding/) — Single actor-role binding; ``actor_id`` is optional and may be null, as core emits it.
- [Schema: resolved_raci_snapshot](/events/shared/resolved_raci_snapshot/) — Fully resolved RACI binding with provenance (core ``ResolvedRACIBinding``).
- [Schema: retrospective_actor_ref](/events/shared/retrospective_actor_ref/) — Actor reference embedded in runtime retrospective events.
- [Schema: retrospective_mode](/events/shared/retrospective_mode/) — Resolved retrospective execution mode.
- [Schema: retrospective_mode_source_signal](/events/shared/retrospective_mode_source_signal/) — How retrospective execution mode was resolved.
- [Schema: runtime_actor_identity](/events/shared/runtime_actor_identity/) — Identity of a runtime actor (human, LLM, or service).
- [Schema: summary_block](/events/shared/summary_block/) — Structured summary of a resolved decision with provenance.
<!-- END GENERATED: schemas -->
