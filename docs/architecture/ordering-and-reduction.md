---
title: Record order and projections
description: Why a ledger is ordered by the event_id the service mints, what at and sent_at mean, how duplicates fold, and the factual projections one fold serves to both services.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: Architecture
kind: Explanation
related:
  - adr/0012-events-13-wire-semantics-record-order-and-factual-projections
---

# Record order and projections

A ledger has to fold to the same state whatever order its lines are in: copied, merged or rewritten ledgers must
not change what the record says. That needs an order that depends on neither a clock nor line position, and a fold
that judges nothing. This page explains both. The decision is
[ADR-0012](/adr/0012-events-13-wire-semantics-record-order-and-factual-projections/); the fold is `LedgerFold` in
`service/domain-model`, used by the write service's continuity check and by every read route alike.

## Three times, one order

A stored line carries three answers to "when?":

| Member | Who sets it | What it answers | Used to order? |
|---|---|---|---|
| `event_id` | the write service, a ULID minted above every id the ledger holds | in what order the service received the rows | **yes**, ascending: the record order |
| `at` (in the row) | the writer | when the fact occurred, as the writer asserts it | no; checked for its form only |
| `sent_at` | the client, from its `Sent-At` header | when the write was sent, allegedly | no; served as sent, used by no projection |

So a delayed observation (an earlier `at` reported later) is recorded, and folds where it was received. Nothing
compares `at` with another row's `at` or with the service clock. Up to 12.x the package ordered rows by
`(at, event_id)`, and earlier by a Lamport clock and node id (the total order of `contracts/total-order.md`); both
retired in 13.0.0, with the `lamportclock` and `nodeid` CloudEvents attributes.

## Duplicates and conflicting identities

Lines that share an `event_id` and are equal as JCS (from a copied or merged ledger) are one row: they fold once,
and history serves them as one record. Lines that share an `event_id` and differ are a **conflicting identity**:
none of them is chosen by its position, none folds, history serves none of them, and the conflict is reported
(`duplicate_event_id_disagrees`, naming the `event_id`) and marked on the projection it touches (`conflicts` on the
work package and the Mission overview, `missionPositionConflicts` beside the Mission's position). No line position is
served anywhere; an unparseable line, which has no `event_id`, is reported only by count.

## The fold (F0–F14)

In short, as ADR-0012 D-3 states it:

- **F0, one line rule.** A blank line is skipped and counted; a line that is no stored row of its ledger makes the
  ledger unparseable (`409 LEDGER_UNPARSEABLE` on a write, `409 ledger_unparseable` on a work-package read,
  `ledger: unparseable` in the listing). Both services read a line by this one rule.
- **F1, record order** (above), and **F2, duplicates** (above).
- **F3, continuity.** A transition applies when its `from_lane` names the state the record holds for the work
  package (`null` when none is held); otherwise it is reported as discontinuous. The write service refuses such a
  transition before it is stored (`409 TRANSITION_REJECTED`, `stale_from_lane`); neither `force` nor any actor is
  exempt.
- **F4–F10, the work package's projection**, in one pass in record order: the state held and the last applied
  transition, the force count, the recorded review result with where it came from, the claim slots (from
  annotations only), the subtasks and the review.
- **F11–F13, facts.** Operational facts are kept as written. Their consistency (a `lane_event_id` that names no
  earlier transition of the work package, a fact of an unknown type) is reported as an anomaly, never refused on
  read.
- **F14, the Mission aggregates**: `stateCounts`, `wpTotal`, `transitionCount`, `lastTransition` and the stream
  cursor, counting what was recorded. The Mission's position is the last `NextStepIssued` or `MissionRunCompleted`
  in its own ledger; no other row moves it.

## Projections, not judgements

Every projection states a fact the record holds. None says whether a work package is done, ready, legally placed or
approved, whether a review was independent or evidence sufficient, or which step comes next. Those are Core's,
under the definitions Charter provides.

The rules up to 12.x that did judge (an approval lift; review-state behaviour, including clearing a verdict on a
forced exit from review; approval bounds and evidence windows; claim sidecars and special transition rules;
cancellation and review-independence assumptions) are no longer applied by Events, and the contract names none of
them. **That does not commission Core to reproduce them.** Charter provides authored definitions, governance and
authorisation semantics; Core executes those definitions, evaluates declared guards and interprets recorded facts
against applicable requirements; Events records, persists and serves operational facts and factual projections.
A guarantee behind a retired mechanism is kept only if it is necessary, and then through definition-driven
execution in Charter and Core (spec C-008, the Operator's revision 2,
[`operator-steer-revision-2.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/kitty-specs/events-13-full-cut-01MASNQX/research/operator-steer-revision-2.md)).

## How it is verified

`LedgerFoldTest` folds every permutation of the lines of each duplicate case and requires the same result; the golden
ledgers under `service/event-log/src/test/resources/ledger-goldens` (one per fold rule and refusal) are served over
HTTP by `LedgerGoldenTest`, with a page boundary at every position of a run of duplicates; the write journeys over
HTTP cover a delayed observation and a ledger out of `event_id` order.
