---
title: Lane vocabulary
description: Open state names under a definition on every status row since 13.0.0, the refusal of Events 12 logs, and the removal of the Lane enum.
doc_status: active
updated: 2026-12-25T00:00:00Z
type: API
kind: Reference
related:
  - api/versioning-and-compatibility
  - events/work-and-status
---

# Lane vocabulary

Since 13.0.0 a status row's states belong to its lifecycle definition, not to this package.
Every status-diary lane row and every `WPStatusChanged` payload carries
`definition: {lifecycle_id, definition_ref, revision}`, and its `from_lane`/`to_lane` are open
state names: any non-empty string without whitespace or control characters, checked for form
only (spec-kitty-events#377, #396). `from_lane: null` means no state held.

A row without `definition` was written for Events 12. The package refuses a log holding one,
mixed logs included, with `Events12LogError`, stable code `EVENTS_12_LOG`; read such a log with
a spec-kitty-events 12.x release. The log on disk is not changed.

The package carries no `Lane` enum since 13.0.0: #396 removed it from the status row and the
diary, #382 removed every recordable use (the sync-lane mappings; the harness observation's
`lane`, the subtask statuses and the producer contract's `lane.transitioned.v2` carry open state
names), and #380 removed the enum and its `lane.schema.json` with its last user, the 12.x
status-transition parity corpus. Which names display, end a lifecycle or alias another is the
lifecycle definition's: the package keeps no `DISPLAY_LANES`, `NON_DISPLAY_LANES`,
`TERMINAL_LANES`, `LANE_ALIASES` or `normalize_lane` (#396), and enforces no edge (#394).

> **This page summarises. The governing contract is**
> [`contracts/lane-vocabulary.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/lane-vocabulary.md),
> enforced by `tests/test_lane_vocabulary.py`.

## The incumbent names, up to 12.x

For a reader of Events 12 data: `genesis` (not displayed), `planned`, `claimed`, `in_progress`,
`for_review`, `in_review`, `approved`, `done`, `blocked` and `canceled`. A 12.x release of the
package still exports them as `Lane`.

## Validation and forbidden patterns

- A `WPStatusChanged` payload without `definition` is refused. Its state names are checked for
  form only; no state is "outside the vocabulary".

## Versioning

Up to 12.x a `Lane` change was always a major package bump (precedent: `6.0.0` added `genesis`
while the envelope stayed at `3.0.0`), because consumers on the previous major failed closed on a
new value and untyped consumers (for example `spec-kitty-go`, which carries the lane as a bare
string) accepted it silently. Since 13.0.0 the package fixes no state name; changing the form
rule or what a row must carry is still major. See
[versioning & compatibility](/api/versioning-and-compatibility/).
