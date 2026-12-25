# Contract: Canonical Lane Vocabulary

**Status**: durable · **Applies to**: every release of `spec-kitty-events` (no `Lane` enum since `13.0.0`)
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
read and write services follow the same rule and refuse with the same code (#380).

### No `Lane` enum (13.0.0)

The package carries no closed lane vocabulary. #396 removed `Lane` from the status row and the
diary, #382 removed every recordable use (the sync-lane mappings `SyncLaneV1`/`V2` and
`CANONICAL_TO_SYNC_V1`/`V2`; `HarnessObservationPayload.lane`, the subtask statuses of
`WPInnerStateDelta` and the producer contract's `lane.transitioned.v2` carry open state names with
the form rule above), and #380 removed the enum itself, with its generated `lane.schema.json`,
once its last user, the 12.x status-transition parity corpus, was removed.
`DISPLAY_LANES`, `NON_DISPLAY_LANES`, `TERMINAL_LANES`, `LANE_ALIASES` and `normalize_lane` went
with #396: which names display, end a lifecycle or alias another is the lifecycle definition's,
not this package's.

For a reader of Events 12 data, the incumbent Spec Kitty lane names up to 12.x were `genesis`
(not displayed), `planned`, `claimed`, `in_progress`, `for_review`, `in_review`, `approved`,
`done`, `blocked` and `canceled`; a 12.x release of the package still exports them as `Lane`.

The producer contract (`src/spec_kitty_events/producer_contract/`) carries the same open names
(`tests/test_producer_contract.py::test_state_names_are_open_and_have_a_form`).

## Versioning

Up to 12.x, adding or removing a `Lane` member was a breaking change that needed a major package
bump (precedent: `6.0.0` added `genesis`), because a consumer on the previous major failed closed
on the new value. Since 13.0.0 the package fixes no state name, so a lifecycle definition adding
or renaming a state changes nothing here. Changing the form rule above, or what a row must carry,
is still breaking ([versioning-and-compatibility.md](./versioning-and-compatibility.md)).

Not every consumer is typed: `spec-kitty-go` carries the work-package lane as a bare `string` by
deliberate design (`domaincore/operation/runtime_port.go`, `adapters/orchestratorapi/read.go`).

## Validation

- A `WPStatusChanged` payload without `definition` is refused (`validate_event`: a missing
  `definition`). Its state names are checked for form only; there is no `UNKNOWN_LANE` for them.

## Forbidden patterns

- Emitting a host-internal state or sentinel as a recorded state name that the lifecycle
  definition does not hold.
- Reading a status row's state as a closed vocabulary, or inferring lifecycle meaning (display,
  terminal, progress) from a state name in this package.

## Enforcement

[`tests/test_lane_vocabulary.py`](../tests/test_lane_vocabulary.py) checks that no module a
consumer imports (the package, `status`, `diary`) declares a `Lane`; the form rule is checked by
`diary.open_state_name` and the producer contract's tests.

## History

| Release | Change |
|---|---|
| `5.0.0` | `in_review` became canonical; contract first written, as a mission artifact |
| `6.0.0` | `genesis` added; `NON_DISPLAY_LANES` / `DISPLAY_LANES` introduced |
| `13.0.0` | Open state names on a row that carries `definition` (#377); `definition` required and Events 12 logs refused (`EVENTS_12_LOG`), `Lane` no longer a status-row type, the display/terminal/alias constants removed (#396); the sync-lane mappings removed, and the harness `lane`, the subtask statuses and the producer contract's `lane.transitioned.v2` open (#382); the `Lane` enum and `lane.schema.json` removed with the parity corpus (#380) |
