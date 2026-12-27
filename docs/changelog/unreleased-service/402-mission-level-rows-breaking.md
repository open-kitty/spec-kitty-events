---
section: Breaking
---

- The Mission route of #402 widens response enums every `mission-write` route shares, so a client generated from an
  earlier `mission-write` contract meets values it was not generated with (a change to a closed response):
  - **`WriteRefusalReason` gains `stale_from_step`** (`409 TRANSITION_REJECTED`: a `NextStepIssued` or
    `MissionRunCompleted` whose `from_step` is not the Mission's recorded position; the detail is fixed text and
    deliberately names no step: the body never echoes row content) **and `stale_previous_event`**
    (`409 TRANSITION_REJECTED`: an `expectedPreviousEventId` that is not the Mission ledger's last `event_id`).
  - **`WriteRefusalCode` gains `LEDGER_UNPARSEABLE`** (`409`): the Mission's own ledger holds a complete line that
    is no Mission-level row of the Mission; nothing is written and the detail echoes no line. The read service
    reads the same ledger by the same rule (`ledger_unparseable`). A client routes a `409` on its `code`, never its
    status (Operator ruling of 26 December 2026): `TRANSITION_REJECTED` means re-read and decide again,
    `LEDGER_UNPARSEABLE` needs a correction by hand. The work-package routes follow in #431.
  - **`StatusLogRepairAck.quarantinedFile`** takes `mission.events.jsonl.torn` beside `status.events.jsonl.torn`,
    and **`StatusLogRepairAck.ledger`** (new, required: `status` or `mission`) echoes the ledger the repair acted on
    (Operator ruling of 26 December 2026), `status` when the request named none; the ack is closed, so a client
    that validates it must accept the member.
- A row of another Mission in either of a Mission's ledgers refuses every write and repair of it with
  `404 MISSION_NOT_FOUND` (#402; Operator ruling of 26 December 2026, "Write routes too"), as the read service
  answers 404 for the Mission on every route; such a write or repair was accepted before. One in the status ledger
  refuses a `mission-rows` write and a repair of the Mission's own ledger; one in the Mission's own ledger refuses
  every work-package write (unit, batch, annotation, fact) and a repair of the status ledger. The other ledger is
  read without its lock, before the ledger written is locked or read (a torn tail of that one does not hide the
  row); an absent or unreadable other ledger has nothing to contradict.
