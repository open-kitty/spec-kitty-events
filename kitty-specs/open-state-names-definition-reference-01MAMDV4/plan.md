# Implementation Plan: Open state names with a definition reference (Events 13.0.0)

**Branch**: `issue-377-open-state-names` | **Date**: 2026-12-24 | **Spec**: [spec.md](./spec.md)
**Input**: open-kitty/spec-kitty-events#377

## Summary

A lane-transition row may carry `definition: {lifecycle_id, definition_ref, revision}`. A row that
carries it is *referenced*: its state names are open, form-checked only, and it folds by
record-level continuity alone, with a discontinuous row reported, not applied. A row without it is
a 12.x row, read under the fixed implicit reference and folded by the frozen legacy rules, so every
existing log, golden and fixture reads byte-identically. A Work Package switches from the legacy
fold to the continuity fold at its first referenced row.

## Technical Context

**Language/Version**: Python ≥3.10 (package), pydantic 2.
**Testing**: pytest, the packaged conformance gate (`--pyargs spec_kitty_events.conformance`), the
fold-differential and upcast generators' `--check`.
**Constraints**: no Java change (Operator, 24 Dec 2026); no Charter dependency; no extension of
command-cli's `LaneMachine`/guards (wayfinder ADR-0008 §8); 12.x outputs byte-identical.

## Charter Check

Schema, envelope and fixture change: the charter's deliberate compatibility review is mandatory and
is carried out on the PR. Major (13.0.0, already the version on `main`): COMPATIBILITY.md entry,
`Breaking` changelog fragment, regenerated schemas, fixtures covering the new boundary.

## Design

### Diary (`spec_kitty_events.diary`)

- `DefinitionRef` (frozen dataclass) with `IMPLICIT_DEFINITION`. Strict decode: a closed object of
  three non-empty strings on an explicit row; `definition: null` is refused (13 writers write it).
- `StatusEvent.definition`; `from_lane`/`to_lane` are `Lane` on a 12.x row and `str` (an open state
  name: non-empty, no whitespace or control characters) on a referenced row. `to_dict` emits
  `definition` only when set, so 12.x round trips are unchanged.
- `reduce_parsed`: dedupe as today (a disagreeing referenced duplicate keeps the canonical-minimum
  row and is reported); per WP, rows before the first referenced row (stored `(at, event_id)`) go to
  the unchanged legacy fold; the rest fold by continuity only. Slot of a continuity-folded row:
  `lane` (as written), `actor`, `last_transition_at`, `last_event_id`, `force_count`, carried runtime
  slots, `review_result` when the row carries one (else carried), and `definition`.
- `State.anomalies` (emitted only when non-empty); `summary` adds a key for a referenced state name
  outside the nine.

### Status (`spec_kitty_events.status`)

- `StatusTransitionPayload.definition`; open names when present, closed `Lane` (with aliases) when
  absent. The evidence rule (`approved`/`done` need evidence) is name-keyed and does not apply to a
  referenced payload; the force-needs-reason rule is form and stays.
- `validate_transition`: valid for a referenced payload. `reduce_status_events`: per WP, continuity
  only from the first referenced payload (no bootstrap rule, rollback ordering or validation; a
  mismatch is an anomaly even when forced).
- Schemas regenerated; the generated `status_transition_payload.schema.json` keeps the closed enum
  when `definition` is absent.

### Producer contract

Not changed (spec, "Scope decisions"): Core emits no `lane.transitioned.v1`. The published
persisted-row schema, composed from its data schema, therefore refuses a referenced row; the gap is
recorded in COMPATIBILITY.md.

## Work packages

| WP | Scope |
|---|---|
| WP01 | Diary: definition, open names, continuity fold, mixed logs, anomalies; replay goldens |
| WP02 | Status: payload, validator, reducer, schemas, fixtures |
| WP03 | Dropped: producer contract out of scope (see spec, "Scope decisions") |
| WP04 | COMPATIBILITY.md 13.0.0, lane-vocabulary contract, changelog fragment, conformance README |

Sequential, one implementer; review on the PR.

### Scope widened by the Operator (24 Dec 2026)

Three rulings, relayed by the Root Dispatcher: "Yes, in this work" (open state names in the service
contracts), "Recorder only" (the write service) and "Operational facts in Events 13". One release
cycle: package `v13.0.0` and one service release, shipped together, each released only with the
Operator's confirmation.

| Unit | Issue / PR | Scope |
|---|---|---|
| P1 | #377 / #378 | This plan's WP01, WP02, WP04 |
| P2 | #379 | Typed operational facts in the diary: models, schema, fold, golden |
| S1 | #380 | Service contracts: open names, referenced-row read fold, recorder-only write service, operational facts, the per-WP history route |
| D | (in #380) | Demonstration through the real service boundary, with the Core rebuild session |
| W | (Wayfinder lander) | A note on ADR-0008 §8: `LaneMachine` is not extended, it stops applying to referenced writes |

Deferred to the backlog: `coordination_ref_commit` before migration step 4 (D-E3), `/events` stream
enrichment and the other #957 routes (rest of D-E2), and read-service fault isolation.

## Complexity Tracking

Two folds coexist in `diary` until the Operator retires the implicit reference; the legacy one is
left exactly as it is, the continuity one is a short separate function.
