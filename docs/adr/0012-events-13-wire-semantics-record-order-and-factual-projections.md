---
title: 'ADR-0012: Events 13 wire semantics, record order and factual projections'
description: 'Accepted: I-JSON requests, JCS ledger lines, nested stored rows, event_id as the record order, at as occurrence time, host values as sent, projections that state facts.'
doc_status: active
updated: 2026-12-29T00:00:00Z
type: ADR
kind: ADR
authors:
  - human:stijn
related:
  - adr/0010-events-services-keep-ledgers-in-their-own-storage
  - adr/0011-events-becomes-java-only
---

# ADR-0012: Events 13 wire semantics, record order and factual projections

**Status:** Accepted. The wire rules and the record order are in force from #436's WP03 on; the one fold that
implements the projections below, the duplicate rule and the history cursor land with #436's WP04.

**Date:** 2026-12-26

**Deciders:** operator stijn-dejongh, on the Architect's direction "Events 13.0.0 as a full architectural cut"
([wayfinder `612f2bf`](https://github.com/open-kitty/wayfinder/blob/612f2bf/docs/context/architect-ruling-2026-12-26-events-full-cut.md),
wayfinder#169), its appendix rulings "By event_id" and "host values", and the Operator's rulings of
26 December 2026 recorded in the Mission's spec (`kitty-specs/events-13-full-cut-01MASNQX/spec.md`). Written for
[#436](https://github.com/open-kitty/spec-kitty-events/issues/436).

## Context

[ADR-0011](./0011-events-becomes-java-only.md) makes the OpenAPI contracts authoritative and the Java services
the only implementation. The rules of the wire, until now, were the Python package's: rows encoded as its
`json.dumps` wrote them, a canonical key that normalised rows before comparing them, records ordered by
`(at, event_id)`, a write refused when its `at` ran ahead of the service clock or behind the work package's last
row, and host values redacted or refused for what they were. None of those is stated in a contract a client can
be generated from, and several of them made the record depend on line position or on a clock.

## Decision

### D-1: the wire

- **Requests are I-JSON** (RFC 7493): a duplicate member name, a non-finite number, an unpaired surrogate, an
  integer beyond ±(2^53−1) or bytes that are not UTF-8 are `400 REQUEST_MALFORMED`. So is a number not written as an
  integer (`1e16`, `1.0e16`) whose magnitude lies above 2^53−1 and below 1e21: its JCS form is an integer literal beyond the I-JSON range,
  which the reader refuses, so the write edge refuses it and no accepted write stores a line its own reader refuses
  (the Operator's ruling Q-23 of 27 December 2026, "Refuse at write"; the reader stays strict I-JSON). Every request
  is validated against the contract's schemas before the ledger is touched.
- **Every form is closed** (`additionalProperties: false`) except the named open objects
  (`x-open: writer-vocabulary`), which hold the writer's own vocabulary: on the work-package rows
  `policy_metadata`, `evidence`, `review_result` and `review`; on the Mission rows `cleared_merge`,
  `significance_score`, the items of `actual_participants` and the Retrospective rows' `policy_source`
  (the `contracts/README.md` list is the authority). A closed form refuses an undeclared member whatever its name; the generated clients
  refuse one too, so a member added to a served closed form waits for a major release.
- **A ledger line is JCS** (RFC 8785) of a stored row. A work-package line is
  `{event_id, idempotency_key?, sent_at, activation_id?, row}`, where `row` is the request's `WorkPackageRow` (a transition, an
  annotation or an operational fact, discriminated by `kind`) unchanged; a Mission line is the same envelope
  around a `MissionRow`. Both services read a line by one rule
  (`domain-model`'s `StoredLine`): a valid line that is not in JCS form is read, and lines are compared by
  their JCS form.
- **`event_id` is a ULID** the service mints (ADR-0010 D-4); a request carries none. It records the order the
  service received the rows in.
- **`sent_at` is the client's claim of when it sent the write** (Operator ruling Q-5, 27 December 2026): one
  required `Sent-At` header per write request, an `Instant` of the form of `at`, stored as the `sent_at` of every
  line the write appends. A missing or malformed value is `400 REQUEST_MALFORMED`. It answers "when was this
  sent, allegedly?", beside `at` (when the fact occurred) and `event_id` (receipt order). It is served as sent,
  never compared with the service clock or with `at`, and used by no projection. It is no part of a retry's
  equivalence: under an `Idempotency-Key`, the lines a retry finds stored keep the first attempt's `sent_at`,
  and the lines appended to complete a prefix carry the retry's own. The per-row writer record times
  (`recorded_at` on the DecisionPoint and FollowUpRecorded rows) are folded into it and removed.
- **`activation_id` names the project a line belongs to** (added 28 December 2026,
  [#461](https://github.com/open-kitty/spec-kitty-events/issues/461), which the Operator requires for 13.0.0 "so
  ledgers can be aggregated per project"). It is the id of the Charter activation the writer's project works under.
  Six points were decided:
  - **Where: on every line, beside the row.** One optional `Activation-Id` header per write is stored as the
    `activation_id` of each line the write appends, as `Sent-At` is. A Mission has two ledger files written by
    different routes, either may exist without the other, and no row type is certain to come first, so an id on the
    first row alone would leave a ledger that does not name its project. A project can also be established, or
    established anew, while a Mission is under way; a line then says what held when it was written, and nothing
    earlier is reinterpreted. Ledger metadata would be a second, mutable record beside an append-only one. As an
    envelope member it is stated once for both ledgers and every row form, so a new row variant needs nothing.
  - **Who: the writer.** Core knows the activation it consults Charter under. The service has no configured value and
    derives none: it knows a storage directory, not a project.
  - **Form: opaque text**, 1 to 128 of `A-Z a-z 0-9 . _ : -` (the form of an `Idempotency-Key`, which keeps it safe in
    a header). Served as sent, never parsed and never resolved against Charter, whose own rule for the id is narrower
    and stays Charter's. A value not of the form is `400 REQUEST_MALFORMED`.
  - **Optional.** A project without Charter has no activation, and Core runs without one, so a required id would have
    to be invented. A line without it says only that its writer named no activation: Events infers nothing from other
    lines, from the storage or from its own configuration.
  - **Recorded, not judged.** Lines of one ledger that differ in it, or lack it, are served as they are, with no
    anomaly, and no projection reads it. It takes no part in a retry's equivalence: the lines a retry finds stored
    keep the first attempt's, and the lines appended to complete a prefix carry the retry's own.
  - **Not in the Mission listing** (`MissionOverview`; Operator ruling of 29 December 2026). An aggregator reads it
    from a ledger's lines. No consumer requirement was identified, rc.1 read clients would refuse every overview,
    and which id to serve is ambiguous when a Mission's lines name different ones. That the closed form makes a later
    addition wait for a major does not by itself justify adding it now.

  Charter leaves it to the client what one activation stands for (its ADR-0020 D2), so aggregating by it gives one
  group per project only while a project keeps one activation of its own. An aggregator that must follow a project
  across activations, or tell apart projects sharing one, needs that mapping from whoever owns it.
- **A state name is compared by code point** (Operator ruling Q-10, 27 December 2026, #386 item 2). A
  `StateName` (and `TransitionRow`'s `from_lane`, of its form) is 1 to 64 Unicode code points with no whitespace
  or control character; two names are the same exactly when their code points are, with no Unicode
  normalisation and no case folding, so an NFC and an NFD spelling are two states. Every fold compares names so,
  and both services count a name's length in code points: the write service refuses a longer name
  (`400 REQUEST_MALFORMED`) and the one line rule (F0, `LineDecoder`) reads a stored line holding one as
  unparseable.
- **A pattern means the same in every engine** (Operator ruling Q-15, 27 December 2026, #386 item (b)). Every
  `pattern` of the contracts ends with `(?![\s\S])` ("no character follows"), never a bare `$`, which Python's
  `re` and Java's `Matcher.find` also match before a final line break: a value with a trailing line break is of
  no form, for the services, the generated clients and any other validator. Hand-written checks that repeat a
  pattern match the whole text (`Matcher.matches`).
- **Host values are accepted and served as sent.** Events strips, redacts or refuses no host or developer value
  for what it is, at any depth; an actor's `profile_source` and its pairing with `profile` are the writer's own
  rules. The documentation warns that a ledger is not for publishing. (The read service's redaction is removed
  by #436's WP04; ADR-0010 D-8 is amended to match.)

### D-2: record order and time

- **The record order is ascending `event_id`**, the order the service recorded the rows in. Every fold, the
  write service's continuity check included, folds in that order; no rule depends on line position, so the same
  lines in any order give the same result. Lines that share an `event_id` and are JCS-equal are one row; lines
  that share one and differ are a conflicting identity, of which none folds and none is chosen by position. The
  conflict is reported once (`duplicate_event_id_disagrees`, naming the `event_id`,
  and `event_id_shared_with_lane_row` beside it when a transition and a fact share the id), and the projection
  it touches carries a marker listing the conflicting ids: `conflicts` on the work package's state and on the
  Mission overview, `missionPositionConflicts` beside the Mission position.
- **`at` is the occurrence time the writer asserts.** It is checked for its form (RFC 3339 with an offset) and
  never compared with another row's `at` or with the service clock: a delayed observation (an earlier `at`
  reported later) is recorded, and folds in `event_id` order. `at_regressed` and the clock-ahead check are
  gone.

### D-3: projections state facts

The read projections report what the record holds and judge nothing: F0–F14 of the Mission's interface design
(§4.1), as the spec restates them (FR-010 to FR-021), implemented once in `domain-model` by #436's WP04 and
used by the write service's continuity check and every read route alike. In short: one line reader (F0);
`event_id` order (F1); duplicates fold once and disagreements are reported (F2); a transition applies when its
`from_lane` names the state held, else it is reported as discontinuous (F3); the applied transition, force
count, review result, claim slots, subtasks and review are projected from rows in record order (F4–F9) in one
pass (F10); facts are kept as written and their consistency is reported, never refused (F11–F13); the Mission
aggregates count what was recorded (F14). The members the Operator ruled into 13.0.0 on 27 December 2026 (Q-8,
Q-9, Q-11: `agent` and `model` on the lifecycle rows, `guard_outcomes` and `authority` on the step rows) are
recorded and served as written and feed no projection: the Mission position reads a step row's `from_step`,
target and `event` alone. So does the row the Operator ruled in for a refused step transition (Q-13,
`StepTransitionRefused`, #393): it names the `from_step` and `event` of a transition that was not taken, and moves
no position and has no continuity check; only `NextStepIssued` and `MissionRunCompleted` move it.

### D-4: no line positions; the history cursor and the stream's resume point are the `event_id`

Amended by Operator ruling Q-4 (27 December 2026): no projection, history item, page, cursor, stream event or
anomaly carries a line position (the former `seq`). With it gone, the same lines in any order fold to the same
state exactly (FR-010).

- **History serves records**, in record order (`event_id`): JCS-equal lines that share an `event_id` are served
  as one record, and lines that share one and differ are served as none and reported by their `event_id` (D-2).
- **The history cursor is the last served record's `event_id`**, opaque to clients (`next`, passed back as
  `after`). The Mission history pages the same way in either order (`order=asc|desc`).
- **A line no row can be read from has no `event_id`**: a read reports such lines by count alone
  (`unparseableLines`, `missionLedgerUnparseableLines` on the overview); a write to that ledger stays
  `409 LEDGER_UNPARSEABLE`.
- **The event stream resumes from an `event_id`** (Operator ruling Q-6, 27 December 2026, "event_id outward").
  Clients see and send only `event_id`s on `GET /events`: a row event's SSE `id` is its `event_id`, a client
  resumes with it as `Last-Event-ID` or `streamCursor`, and the overview's `streamCursor` is the `event_id` of
  the last line of the work-package ledger. A resume delivers the rows appended after
  the line holding that `event_id` (after the last of them when JCS-equal duplicates share it); the service
  mints each id above the ledger's greatest, so the append order is the `event_id` order. An `event_id` the
  ledger does not hold is no refusal: the stream opens with a `log-truncated` event (reason
  `unknown_event_id`, reset cursor null), as when the ledger shrinks or is rewritten under an open stream.
  A cursor that is no `event_id` is `400 invalid_stream_cursor`. The byte offset and the digest of the last
  consumed line (the former `offset:digest` cursor) stay an internal detail of the read service and are never
  served: the service keeps the position after recently served lines by their `event_id` (the overview's last
  line, each streamed row) and reads from it when that line still hashes to it, and scans the ledger otherwise.
- **An empty ledger's resume point is the all-zero ULID** (Operator ruling Q-7, 27 December 2026, "Zero ULID").
  The overview of a work-package ledger with no row serves `streamCursor` as `00000000000000000000000000`, not
  null, so a client that reads that overview and then connects misses no row appended in between. The stream
  takes that id, as `Last-Event-ID` or `streamCursor`, as the point before every row: it delivers every row of
  the ledger from the start, whatever the ledger holds by then, and never answers it with `log-truncated`. The
  id stays a valid `EventId` but is never a row's: the write service mints every id strictly above it, so even
  a clock at the epoch drawing zero random bits mints `...0001`. `streamCursor` stays nullable on the overview
  only where every member read from the ledger is null (the ledger unreadable or unparseable); the reset
  cursor of a `log-truncated` event stays null, no position, and the client resumes from the overview's.

## Consequences

- The ledger's bytes change: lines written by 12.x and the flat lines of earlier 13.0.0 snapshots are not read
  as work-package rows; no upcaster is provided (ADR-0011).
- A retry is decided from the ledger alone (ADR-0010 D-4, amended): the acknowledgement carries the row ids and
  nothing that tells a first answer from a replay.
- Two services that disagree about a line are impossible by construction: both read it by `StoredLine`.
- Core's projections that ordered by `(at, event_id)` read `event_id` order from 13.0.0 on; the ids follow append
  order (ADR-0010 D-4), so an append-order reader is unaffected.

## Confirmation

The write service's tests over HTTP (`WorkPackageJourneysHttpTest`: a delayed observation, a ledger out of
`event_id` order, #438's two lines that only JCS tells apart, the keyed retry, the write cut short), the RFC 8785
vectors on the JVM and in the native image (`JcsTest`, `WireInImageTest`), and the tolerance check
(`ToleranceAgreementTest`) confirm D-1 and D-2. #436's WP04 confirms D-2's duplicate rule, D-3 and D-4: the fold's
own tests (`LedgerFoldTest`, every permutation of the lines of each duplicate case giving the same folded ledger)
and the golden ledgers served over HTTP (`service/event-log/src/test/resources/ledger-goldens`,
`LedgerGoldenTest`, with a page boundary at every position of a run of duplicates and a conflicting identity
served from two orders of its lines). The stream tests over HTTP (`StreamDeliveryTest`, `StreamTruncationTest`,
`StreamRefusalTest`), the port legs `Ac3ResumeAndBatchTest` and `SubscribeConnectTest` and the Python client check
confirm D-4's resume from an `event_id`; `StreamStartTest`, `SubscribeConnectTest`, the `stream-start/empty-ledger`
golden and the Python client check confirm the resume from the all-zero ULID, a row appended between the overview
and the connect included, and `LedgerAppendTest` that the zero id is never minted. The write service's `SentAtHttpTest` and the Python client check
(`scripts/ci/python-client/exercise.py`) confirm D-1's `sent_at`: a missing or malformed `Sent-At` is refused,
and a keyed retry with a fresh one is recognised and appends nothing. `ActivationIdHttpTest`, `LedgerAppendTest`,
`ActivationIdServedTest`, `StreamDeliveryTest` and the Python client check confirm its `activation_id`. `LineDecoderTest`, `WriteBodiesTest` and the
Python client check confirm D-1's state names: 64 code points accepted, astral ones included, and 65 refused on
both sides; `WriteBodiesTest`, `LineDecoderTest`, the two `TransitionUnitRequest` trailing-newline examples
(`example_check`, Python's `re`) and the Python client check that a trailing line break is refused. `MissionRowAdditionsTest`, the `mission/step-additions` golden and the Python client check confirm
that the 27 December additions are accepted on exactly the rows ruled, served as written and read by no
projection; `MissionPositionTest`, `MissionContinuityTest` and `MissionLedgerRoutesTest` that a
`StepTransitionRefused` moves no position.
