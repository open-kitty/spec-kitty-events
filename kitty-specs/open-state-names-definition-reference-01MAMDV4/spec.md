# Feature Specification: Open state names with a definition reference (Events 13.0.0)

**Feature Branch**: `issue-377-open-state-names`
**Created**: 2026-12-24
**Status**: Draft
**Input**: open-kitty/spec-kitty-events#377, commissioned by the Operator on 24 Dec 2026. #377 is the scope, nothing more.

## Context

Core is being rebuilt to execute a Work Package lifecycle authored by the Mission Type
(open-kitty/wayfinder ADR-0008, Proposed; §3 Events records, §4 the vocabulary belongs to the
definition, §5 history is interpreted, §7 no Charter lookup by Events, §8 no extension into Java).
Events 12 records only the incumbent nine-lane lifecycle: `diary.Lane` and `status.Lane` are closed
and the folds hold name-keyed legality. A research-inquiry row (`open -> investigating`) fails with
`DiaryError`.

**Baseline.** "The 12.x rules frozen exactly as they are" means the fold on `main` at the start of
this mission (unreleased 13.0.0, which already carries #331's continuity change). Every case of the
current corpus is a 12.x case.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Core records an authored lifecycle (Priority: P1)

Core writes research-inquiry rows, each carrying `definition`. `diary.reduce` parses them and
reduces each Work Package to the state as written.

**Acceptance Scenarios**:

1. **Given** referenced rows `open -> investigating -> challenged -> investigating -> accepted` (the
   back-edge included), **When** reduced, **Then** the WP's lane is `accepted`, its slot carries the
   row's `definition`, and no anomaly is reported.
2. **Given** a second WP that ends `-> rejected`, **Then** its lane is `rejected`; Events applies no
   terminal set to either.
3. **Given** any permutation of the rows, **Then** the reduced state is the same.

### User Story 2 - A discontinuous referenced row is reported (Priority: P1)

**Acceptance Scenarios**:

1. **Given** a referenced row whose `from_lane` is not the state the record holds, **When** reduced,
   **Then** the state in force is kept and the row is reported in `State.anomalies` (event id, WP,
   from, to, the state held).
2. `force` and a `migration:` actor give a referenced row no exemption.

### User Story 3 - 12.x logs read exactly as before (Priority: P1)

**Acceptance Scenarios**:

1. Every replay golden, fold-differential case, upcast case and fixture of the corpus is unchanged,
   byte for byte; the generators' `--check` modes report no drift.
2. A row without `definition` keeps the closed `Lane`: `open -> investigating` without `definition`
   still raises `DiaryError`.
3. **Mixed log:** a WP with 12.x rows followed by referenced rows folds with the legacy rules up to
   its first referenced row and by continuity only from it.
4. A change of `definition` within a WP's history is recorded (the slot carries the definition of
   the row in force), never re-adjudicated.

### Edge Cases

- `definition` malformed (missing key, extra key, empty, non-string or surrounding-whitespace value,
  a `null` `definition_ref`) → refused (`DiaryError`; `ValidationError` for the payload model).
  `definition: null` reads as absent (a 12.x row).
- A WP's first referenced row starts from no state: `from_lane: null` (agreed with Core,
  24 Dec 2026); a named `from_lane` on a WP that holds no state, or `null` on one that holds a
  state, is reported as discontinuous.
- An empty or whitespace-bearing state name on a referenced row → refused.
- Duplicate ids with agreeing payloads → one event; disagreeing, where any row is referenced or in
  the WP's continuity region → the canonical-minimum row, the others reported.
- An unreferenced row after the WP's first referenced row → folded by continuity only, read under
  the implicit reference.

## Requirements *(mandatory)*

### Functional Requirements

| ID | Requirement | Status | Delivery | No-op passable? |
|---|---|---|---|---|
| FR-001 | A lane-transition row (diary row, `WPStatusChanged` payload) may carry `definition: {lifecycle_id, definition_ref, revision}`. Present: states are any non-empty identifier. Absent: the row is a 12.x row under the implicit reference `{lifecycle_id: "spec-kitty-incumbent-lanes", definition_ref: null, revision: "events-12"}` and keeps the closed `Lane`. | Proposed | [build] | no |
| FR-002 | Events checks the form only. No module checks a name against a lifecycle, and no module imports or calls Charter. | Proposed | [build] | no |
| FR-003 | Referenced rows fold by record-level continuity only: order `(at, event_id)`; duplicate ids are one event; a discontinuous row is reported. No terminal set, rollback family, approval lift, seed authority, force exemption, claim sidecar rule or in_review verdict rule. | Proposed | [build] | no |
| FR-004 | 12.x rows fold with the frozen legacy rules; a mixed WP switches at its first referenced row. | Proposed | [build] | no |
| FR-005 | `validate_transition` applies no legality to a referenced payload; `reduce_status_events` applies continuity only to referenced payloads. | Proposed | [build] | no |
| FR-006 | The snapshot's per-WP slot carries the state as written. `State.to_dict()` adds the `anomalies` key only when there is one, and the per-WP `definition` key only for a referenced WP, so every 12.x output is byte-identical. | Proposed | [build] | no |
| FR-007 | No Java change (Operator, 24 Dec 2026: "No ports"). No change to command-cli's `LaneMachine` or guards. | Proposed | [build] | no |

### Key Entities

- **Definition reference**: `{lifecycle_id, definition_ref, revision}`, all non-empty strings on an
  explicit row; `definition_ref` names the Mission Type definition Core recorded at create, and
  `revision` is its fingerprint.
- **Implicit reference**: the fixed reference under which a 12.x row is read.
- **Anomaly**: a referenced row the record does not apply, with why.

## Success Criteria *(mandatory)*

- **SC-001** #377's four acceptance statements hold, each pinned by a packaged conformance case.
- **SC-002** `generate_fold_differential.py --check`, `generate_upcast_corpus.py --check` and every
  existing golden pass unchanged.
- **SC-003** The packaged conformance gate and the blast-radius suites pass.

## Scope decisions during the mission

- The CloudEvents producer contract (`lane.transitioned.v1`) and the upcaster stay unchanged: Core
  emits no `lane.transitioned.v1` (rebuild session, 24 Dec 2026), and the Root Dispatcher agreed to
  record it as a known gap. Plan WP03 is dropped.
- "Parity corpus" is read as the packaged status-diary replay goldens: referenced cases are added
  there. The status-transition parity corpus (`conformance/status_transition_parity/`) is the write
  service's legality corpus; adding referenced cases to it would extend command-cli's
  `LaneMachine` (ADR-0008 §8), so it is unchanged.

## Out of scope

Lifecycle evaluation in Events; any mapping from authored states to the nine lanes; a shared terminal
or outcome vocabulary; override representation (ADR-0008 §6); Java services and the Java binding's
code; whether the write service stays a legality writer (the Operator's).
