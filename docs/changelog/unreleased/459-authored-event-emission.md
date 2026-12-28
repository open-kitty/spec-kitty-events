---
section: Added
---

- An operational fact records an authored event: `fact_type: emission` (#459), the fifth variant of
  `OperationalFactPayload`. A writer executes a work-package lifecycle transition's `emit` action (Charter
  ADR-0096, `on_transition`) by recording it through `POST /missions/{missionId}/operational-facts`; the stored row
  is the event and its `event_id` the event's identity. Its closed payload names the event type
  (`event: {namespace, type}`), the declaration that produced it (`transition`, `action_index`, `definition`) and
  the transition row it belongs to (`lane_event_id`, required). Events checks the form only; the fold knows the type
  and reports a `lane_event_id` that names no earlier transition (F12). A client generated from `13.0.0-rc.1` does
  not know the variant and refuses a served row holding one: upgrade clients and services together.
