---
title: Work and Status Events
description: The work-package lane-transition family and the append-only status diary reducer that together track where every work package sits on the kanban board.
doc_status: active
updated: 2026-12-25T00:00:00Z
type: Integration
kind: Reference
related:
  - events/mission-lifecycle
  - events/review-audit-decisions
---

# Work and Status Events

Work-and-status events record where each work package sits on the mission's
kanban board and how it got there. They are emitted by the Spec Kitty CLI as a
work package is claimed, worked, reviewed and finished, and are consumed by the
status snapshot (`status.json`), the mission dashboard, and the lifecycle
reducer.

Two modules cover this concern. `status.py` defines the single
`WPStatusChanged` event, the sync-lane mappings and a reference reducer. `diary.py` is the deterministic reducer over the
append-only `status.events.jsonl` diary — the on-disk log the CLI actually
writes and merges.

## Lane transitions — `status.py`

One event type carries every work-package lane change.

| Event type | Payload model | Meaning |
|---|---|---|
| `WPStatusChanged` | `StatusTransitionPayload` | A work package moves from one lane to another (`from_lane` → `to_lane`), with actor, optional force/reason and done-evidence. |

Every payload carries `definition` (`lifecycle_id`, `definition_ref`,
`revision`), and `from_lane`/`to_lane` are open state names of that definition,
checked for form only (13.0.0, #377, #396). A payload without `definition` was
written for Events 12 and is refused. The incumbent `Lane` enum (`genesis`,
`planned`, `claimed`, `in_progress`, `for_review`, `in_review`, `approved`,
`done`, `blocked`, `canceled`) is not a payload type; it remains the domain of
two narrower sync projections — `SyncLaneV1` (`planned`, `doing`, `for_review`,
`done`) and `SyncLaneV2` (adds `approved`), reached through
`canonical_to_sync_v1` / `canonical_to_sync_v2`. `ExecutionMode` records
whether the transition happened in a `worktree` or `direct_repo`.
`StatusTransitionPayload`'s `actor` may be a plain string or a structured
`{role, profile, tool, model}` dict, optionally with a fifth key `profile_source`
(`invocation`, `flag`, `agent_string`, `wp_frontmatter`, or null exactly when
`profile` is null; #263). Use `actor_label` for the canonical string form. See the [lane vocabulary](/api/lane-vocabulary/).

**No lane legality.** The package does not judge whether a move is
permitted: since 13.0.0 `validate_transition` and the 12.x lane rules (core's
edge graph, the terminal-lane, review-rejection, `review_ref` and `reason`
guards) are removed, and `conformance.validate_event` checks a `WPStatusChanged`
payload's form only (spec-kitty-events#394). Lifecycle legality belongs to core
and the Charter-defined lifecycles. The form rules stay: `definition` is
required. `force` and `reason` are recorded as written: a forced payload
without a `reason` is not refused (whether one is needed is Core's write
policy).

**Reducer.** `reduce_status_events` filters to `WPStatusChanged`, refuses a
stream holding a payload without `definition` (`Events12LogError`, code
`EVENTS_12_LOG`), deduplicates and folds into a frozen `ReducedStatus`. A
record applies when its `from_lane` names the state held, forced or not; no
move is judged. The result is a `wp_states` map of `wp_id` → `WPState` (current
state, its `definition`, last event id, last transition time, optional
`DoneEvidence`), a list of `TransitionAnomaly`, an
`event_count` and `last_processed_event_id`. This is the reducer the mission
[lifecycle reducer](/events/mission-lifecycle/) delegates WP events to.

**Durability.** Journaled and reduced into durable work-package state.
`WPStatusChanged` is also projected onto the volatile Zeitgeist relay
(`VOLATILE_EVENT_TYPES` in `zeitgeist_attrs.py`) as a live lane moment.

## The status diary — `diary.py`

The diary reducer is the on-disk counterpart to `status.py`: it reads the
append-only `status.events.jsonl` log, one JSON object per line, and
materializes the state the CLI writes as `status.json`.

A diary file mixes two row shapes plus pass-through rows:

| Row shape | Discriminator | Parsed as | Meaning |
|---|---|---|---|
| Lane transition | no `kind`, no top-level `event_type` | `StatusEvent` | A work-package lane change (the diary form of `WPStatusChanged`). |
| Annotation | `kind: "annotation"` (`ANNOTATION_KIND`) | `InnerStateChanged` | A runtime-slot delta (`WPInnerStateDelta`) that does not move the lane. |
| Non-lane row | top-level `event_type`, or a retrospective lifecycle type | passed through | Protocol rows (e.g. `RetrospectiveCaptured`) carried unchanged, never folded. |

`parse_diary(rows)` partitions decoded rows into an `EventStream`
(`transitions` + `annotations`), raising `DiaryError` on a malformed row or an
unknown `kind`, and `Events12LogError` (code `EVENTS_12_LOG`) when any lane row
carries no `definition`: such a log was written for Events 12 and is read with a
12.x release. `reduce(events)` is the entry point most consumers want; it
decodes, parses and folds in one call. `reduce_parsed(transitions, annotations)`
is the lower-level fold for callers that already hold parsed records (for
example a reader that resolves a legacy `mission_id` against `meta.json` first).

The fold is kind-partitioned, not a single timestamp-interleaved pass:
transitions are deduplicated by `event_id`, sorted by `(at, event_id)`, folded
by record-level continuity, and annotations are then applied as runtime-slot
deltas. The result is a `State` — `mission_slug`, `materialized_at`,
`event_count`, `last_event_id`, a `work_packages` map, a `summary` of the states
held, `anomalies` and `operational_facts` — which serializes via `to_dict()` to the exact `status.json` shape
(minus the CLI-side `retrospective` attachment).

The fold reads only contract-typed scalars. A `wp_id` must be a JSON string on a transition and on an annotation. A `delta.release_runtime_claim` must be a JSON boolean or `null`: `true` releases the claim, and `false` or `null` does not. A JSON float in an `event_id`, `wp_id` or `at` is refused. Any other value makes the whole log unreducible (`DiaryError`) (#298).

Continuity, not lifecycle (13.0.0, spec-kitty#8177, #377, #396). A transition applies when its `from_lane` names the state the record holds (`null`: none); one that does not is not applied and is reported in `State.anomalies` (the row stays in the diary). No kind of move, no `force` and no `migration:` actor is exempt, and no rule keyed on a state name runs: a claim's `policy_metadata` fills no slot, and only a row carrying a `review_result` writes the verdict. Events records and keeps the record consistent, and does not decide which transitions are legitimate.

**Durability.** The diary is the durable, append-only source of truth for
work-package state; it is never rewritten, and rows for event types the reducer
does not know are passed through unchanged.

## See also

- [Lane vocabulary](/api/lane-vocabulary/) — open state names, the Events 12 refusal and
  the incumbent `Lane` enum.
- [Mission lifecycle events](/events/mission-lifecycle/) — the reducer that
  delegates WP reduction here.
- [Review, audit and decision events](/events/review-audit-decisions/) — the
  review events that drive backward lane transitions.
- [The Python package](/api/python-package/) — how to import, validate and
  reduce these events.
- [Ordering and reduction](/architecture/ordering-and-reduction/) — the ordering
  and dedup rules the reducers apply.

<!-- BEGIN GENERATED: schemas -->
## Schemas

- [Schema: operational_fact_row](/events/work-and-status/operational_fact_row/) — A status-diary row of kind operational_fact (13.0.0): an attributed fact Core produces about its operation, typed by fact_type.
- [Schema: status_transition_payload](/events/work-and-status/status_transition_payload/) — Payload for a WPStatusChanged event describing a lane transition.
<!-- END GENERATED: schemas -->
