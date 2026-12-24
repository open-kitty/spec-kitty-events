---
section: Breaking
---

- The status diary records typed operational facts (#379, ruled into 13.0.0 by the Operator on 2026-12-24). See `COMPATIBILITY.md` 13.0.0, "typed operational facts".
  - **The row kind:** `kind: "operational_fact"` with `fact_type` `admission`, `contribution_boundary`, `landing` or `progression_outcome` and a typed `payload`. The models are `spec_kitty_events.operational_fact`; the generated schema is `operational_fact_row.schema.json`.
  - **What Events does:** it checks the structure, dedupes ids (a disagreeing duplicate keeps the canonical-minimum row and is reported), orders facts by `(at, event_id)` and returns them per WP in the new `State.operational_facts`, emitted only when non-empty. Record consistency is reported in `State.anomalies`, never refused: a `lane_event_id` naming no lane row, a taken progression naming none or a refused one naming one, and a fact sharing its id with a lane row. Attribution is kept as written, with no coercion of a non-string `actor`.
  - **What it does not do:** adjudicate legality, authorisation, reviewer independence or progression. Facts move no lane.
  - **Breaking for readers:** a 12.x reader refuses a log that holds a fact row, because the `kind` is unknown. Write facts only once every reader of the log is on 13.0.0.
  - Fixture: the replay golden `status-diary-referenced-operational-facts`.
