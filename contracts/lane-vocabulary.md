# Contract: Canonical Lane Vocabulary

**Status**: durable · **Applies to**: every release of `spec-kitty-events`
**Enforced by**: [`tests/test_lane_vocabulary.py`](../tests/test_lane_vocabulary.py)

> This is the repo-level, durable home for the lane-vocabulary contract. It was
> promoted here from
> [`kitty-specs/teamspace-event-contract-foundation-01KQHDE4/contracts/lane-vocabulary.md`](../kitty-specs/teamspace-event-contract-foundation-01KQHDE4/contracts/lane-vocabulary.md),
> which remains in place as that mission's historical artifact. Where the two
> differ, **this document governs** — the mission copy is scoped to the
> vocabulary as it stood at the `5.0.0` release and does not know about
> `genesis`.

## Rule

Since `13.0.0` (#377, #396) a lane-transition row (a status-diary row or a `WPStatusChanged`
payload) **must** carry `definition: {lifecycle_id, definition_ref, revision}`. Its `from_lane`
and `to_lane` are open state names, owned by the authored lifecycle definition and not by this
package (open-kitty/wayfinder ADR-0008 §4, proposed):

- this package checks the name's form only: a non-empty string without whitespace or control
  characters (`diary.open_state_name`); `from_lane: null` means no state held (a work package's
  first row);
- it never checks a name against a lifecycle, maps it to a `Lane`, or consults Charter;
- `genesis`, `doing` and the other incumbent names are names like any other.

A row without `definition` was written for Events 12. Package `13.0.0` refuses a log holding one,
mixed logs included, with `diary.Events12LogError`, stable code `EVENTS_12_LOG` (Operator ruling,
2026-12-25); a 12.x release of the package still reads it, and the log on disk is not changed. The
read and write services will follow the same rule (#387); until then they accept and write rows
without `definition`.

### The `Lane` enum

`Lane` is no longer the vocabulary of a status row, and since `13.0.0` (#382) no recordable
payload names it: the sync-lane mappings (`SyncLaneV1`/`V2`, `CANONICAL_TO_SYNC_V1`/`V2`) are
removed, and `HarnessObservationPayload.lane`, the subtask statuses of `WPInnerStateDelta` and the
producer contract's `lane.transitioned.v2` carry open state names with the form rule above. It
stays as the incumbent Spec Kitty lane names for its one remaining user, the coverage target of the
status-transition parity corpus (`conformance.parity_corpus`). The rules below apply to that enum.

## Authoritative location

[`src/spec_kitty_events/status.py`](../src/spec_kitty_events/status.py) — the
`Lane` enum is the single source of truth. Consumers import from
`spec_kitty_events`.

The producer contract (`src/spec_kitty_events/producer_contract/`) no longer mirrors this enum
(13.0.0, #382): its state names are open and share the form rule above
(`tests/test_producer_contract.py::test_state_names_are_open_and_have_a_form`).

## Vocabulary

Ten canonical lanes, in enum order:

| Lane | Value | Display (up to 12.x) |
|---|---|---|
| `Lane.GENESIS` | `genesis` | **no** — pre-finalize origin state |
| `Lane.PLANNED` | `planned` | yes |
| `Lane.CLAIMED` | `claimed` | yes |
| `Lane.IN_PROGRESS` | `in_progress` | yes |
| `Lane.FOR_REVIEW` | `for_review` | yes |
| `Lane.IN_REVIEW` | `in_review` | yes |
| `Lane.APPROVED` | `approved` | yes |
| `Lane.DONE` | `done` | yes |
| `Lane.BLOCKED` | `blocked` | yes |
| `Lane.CANCELED` | `canceled` | yes |

`DISPLAY_LANES`, `NON_DISPLAY_LANES`, `TERMINAL_LANES`, `LANE_ALIASES` and `normalize_lane` were
removed in `13.0.0` (#396): which names display, end a lifecycle or alias another is the
lifecycle definition's, not this package's.

## Versioning

**Adding or removing a canonical lane is a breaking contract change and requires
a major package-version bump.** See
[versioning-and-compatibility.md](./versioning-and-compatibility.md).

This holds even when the on-wire envelope shape is unchanged. Widening the
accepted lane value set is breaking because consumers on the previous major
**fail closed** on the new value: a consumer pinned `<6.0.0` rejects
`from_lane="genesis"` as `UNKNOWN_LANE`. Producers must therefore gate fan-out
of a newly added lane on the installed package's lane capability until every
consumer has rolled forward.

Precedent: `6.0.0` added `genesis` and took a major bump while leaving the
envelope `schema_version` at `3.0.0`.

### Consumers cannot be assumed to be typed

Not every consumer of this vocabulary is Python with an imported enum.
`spec-kitty-go` carries the work-package lane as a bare `string`
(`domaincore/operation/runtime_port.go`, `adapters/orchestratorapi/read.go`) by
deliberate design — its domain core is lane-agnostic and host-owned vocabulary
is kept out of it. An untyped consumer will accept an unknown lane value
silently rather than failing closed, which is a further reason the major-bump
signal is the only reliable coordination mechanism here.

## Validation

- A `WPStatusChanged` payload without `definition` is refused (`validate_event`: a missing
  `definition`). Its state names are checked for form only; there is no `UNKNOWN_LANE` for them.
- Where `Lane` is still the type (above), values are matched exactly, with no case folding and no
  alias resolution.

## Forbidden patterns

- Defining an independent wire/event lane vocabulary instead of importing this
  package or validating a consumer translation against it.
- Emitting a host-internal state or sentinel as a canonical event lane.
- Reading a status row's state as a `Lane`, or inferring lifecycle meaning (display, terminal,
  progress) from a state name in this package.

## Enforcement

[`tests/test_lane_vocabulary.py`](../tests/test_lane_vocabulary.py) is the gate,
not this document. It must contain:

1. `test_in_review_is_canonical` — membership and round-trip via `Lane(value)`.
2. `test_canonical_lane_set_is_pinned` — compares the live enum against a
   committed `EXPECTED_CANONICAL_LANES` frozenset and fails on any drift. This
   is what makes a silent lane addition impossible; changing it is a deliberate
   edit that a reviewer sees.
3. `test_lane_vocabulary_is_single_source_of_truth` — scans
   `src/spec_kitty_events/` for canonical lane string literals outside
   `status.py`, catching a parallel vocabulary before it ships.

`EXPECTED_CANONICAL_LANES` is an in-repository test constant, not a public
cross-repo API. Downstream consumers enforce boundary parity through their own
consumer/compatibility tests against the exported `Lane` enum. Their internal
state sets may be supersets, provided every persisted or wire value is either a
canonical `Lane` value or is translated before the event boundary.

## History

| Release | Change |
|---|---|
| `5.0.0` | `in_review` became canonical; contract first written, as a mission artifact |
| `6.0.0` | `genesis` added; `NON_DISPLAY_LANES` / `DISPLAY_LANES` introduced |
| `13.0.0` | Open state names on a row that carries `definition` (#377); `definition` required and Events 12 logs refused (`EVENTS_12_LOG`), `Lane` no longer a status-row type, the display/terminal/alias constants removed (#396); the sync-lane mappings removed, and the harness `lane`, the subtask statuses and the producer contract's `lane.transitioned.v2` open (#382) |
