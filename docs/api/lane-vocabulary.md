---
title: State names
description: A work package's state is an open StateName of its definition, 1 to 64 code points, compared by code point; Events keeps no lane vocabulary.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: API
kind: Reference
related:
  - api/versioning-and-compatibility
---

# State names

A transition row records a work package's move between two states: `from_lane`, the state it leaves (`null` when
no state is held), and `to_lane`, the state it enters. Both are names of the lifecycle definition the row carries in
`definition`. Events names no state and keeps no vocabulary of them: what a state means, which may follow which,
which one ends a lifecycle and how a screen groups them are the definition's and Core's.

> **This page summarises. The governing schema is**
> [`contracts/mission-write/schemas/StateName.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/schemas/StateName.yaml).

## The rule

- A `StateName` is 1 to 64 Unicode code points with no whitespace and no control character, kept as written.
  The length counts code points, as JSON Schema does, not UTF-16 units.
- Two names are the same name exactly when their code points are the same. There is no Unicode normalisation and
  no case folding: an NFC and an NFD spelling of one name are two states (Operator ruling Q-10, #386 item 2).
- The same rule covers a subtask's status and an operational fact's progression states (`from_state`,
  `transition.to`).
- The write service refuses a name not of the form (`400 REQUEST_MALFORMED`); the read service reads a stored line
  holding one as unparseable.

## What Events does with a state

It records it and folds it: a transition applies when its `from_lane` names the state the record holds for the work
package, and the state a work package holds is the `to_lane` of the last transition that applied, in `event_id`
order. A transition that does not continue the record is refused on write (`409 TRANSITION_REJECTED`,
`stale_from_lane`) and, should a ledger hold one, reported on read as an anomaly. Neither `force` nor any actor is
exempt. Nothing else about a state is checked
([record order and projections](/architecture/ordering-and-reduction/)).

## The lane names of 12.x

Up to 12.x the package fixed a closed `Lane` enum: `planned`, `claimed`, `in_progress`, `for_review`, `in_review`,
`approved`, `done`, `blocked`, `canceled`, with `genesis` not displayed. Events 13 carries no such list, and a state
spelt like one of those lanes is no more than a name of its definition. The 12.x package still exports `Lane` for a
reader of Events 12 data.
