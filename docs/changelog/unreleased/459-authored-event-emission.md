---
section: Added
---

- An operational fact records an authored event: `fact_type: emission` (#459), the fifth variant of
  `OperationalFactPayload`. A writer executes a work-package lifecycle transition's `emit` action (Charter
  ADR-0096, `on_transition`) by recording it through `POST /missions/{missionId}/operational-facts`; the stored row
  is the event and its `event_id` the event's identity. Its closed payload names the event type
  (`event: {namespace, type}`), its attempt (`attempt_id`), its provenance (`transition`, `action_index` in authored order, `definition`) and,
  optionally, the `authority` the writer acts under; `at` and `actor` record when and by whom. An action runs before
  the progression is recorded, so the fact names no transition row and stands whatever follows it, a later action
  failing or the progression refused. Events checks the form only; the fold knows the type and moves no state. A client generated from `13.0.0-rc.1` does
  not know the variant and refuses a served row holding one: upgrade clients and services together.
