---
title: Lane vocabulary
description: Open state names under a definition on every status row since 13.0.0, the refusal of Events 12 logs, and the incumbent Lane enum that no payload names.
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

The `Lane` enum in [`status.py`](https://github.com/open-kitty/spec-kitty-events/blob/main/src/spec_kitty_events/status.py)
stays as the incumbent Spec Kitty lane names, used only as the coverage target of the
status-transition parity corpus. It is no longer the type of a status row's state, and since #382
no recordable payload or producer-contract schema names it: the sync-lane mappings are removed,
and the harness observation's `lane`, the subtask statuses and the producer contract's
`lane.transitioned.v2` carry open state names.

> **This page summarises. The governing contract is**
> [`contracts/lane-vocabulary.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/lane-vocabulary.md),
> enforced by `tests/test_lane_vocabulary.py`.

## The incumbent `Lane` names

| Lane | Value | Display (up to 12.x) |
|---|---|---|
| `Lane.GENESIS` | `genesis` | no — pre-finalize origin state |
| `Lane.PLANNED` | `planned` | yes |
| `Lane.CLAIMED` | `claimed` | yes |
| `Lane.IN_PROGRESS` | `in_progress` | yes |
| `Lane.FOR_REVIEW` | `for_review` | yes |
| `Lane.IN_REVIEW` | `in_review` | yes |
| `Lane.APPROVED` | `approved` | yes |
| `Lane.DONE` | `done` | yes |
| `Lane.BLOCKED` | `blocked` | yes |
| `Lane.CANCELED` | `canceled` | yes |

Which names display, end a lifecycle or alias another is the lifecycle definition's: since
13.0.0 the package keeps no `DISPLAY_LANES`, `NON_DISPLAY_LANES`, `TERMINAL_LANES`,
`LANE_ALIASES` or `normalize_lane` (#396), and enforces no edge (#394).

## Validation and forbidden patterns

- A `WPStatusChanged` payload without `definition` is refused. Its state names are checked for
  form only; no state is "outside the vocabulary".
- Where `Lane` is still the type, values match exactly — no case folding, no aliases.

## Why a `Lane` change is always major

Adding or removing a `Lane` member is a breaking contract change requiring a major **package** bump,
even when the on-wire `schema_version` is unchanged. Consumers on the previous major **fail
closed** on a new value, and untyped consumers (for example `spec-kitty-go`, which carries
the lane as a bare string) accept an unknown value silently — so the version number is the
only reliable cross-language coordination signal. Precedent: `6.0.0` added `genesis` and took
a major bump while leaving the envelope at `3.0.0`. See
[versioning & compatibility](/api/versioning-and-compatibility/).
