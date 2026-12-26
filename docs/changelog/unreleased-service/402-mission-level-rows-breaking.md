---
section: Breaking
---

- The Mission route of #402 widens response enums every `mission-write` route shares, so a client generated from an earlier `mission-write` contract meets values it was not generated with (a change to a closed response):
  - **`WriteRefusalReason` (the `WriteRefusal.type` URNs) gains `stale_from_step`** (`409 TRANSITION_REJECTED`: a `NextStepIssued` or `MissionRunCompleted` whose `from_step` is not the Mission's recorded position; the detail is fixed text and deliberately names no step, a leak-scan rule: the body never echoes row content) **and `stale_previous_event`** (`409 TRANSITION_REJECTED`: an `expectedPreviousEventId` that is not the Mission ledger's last `event_id`).
  - **`WriteRefusalCode` gains `LEDGER_UNPARSEABLE`** (`409`, protocol-only): the Mission's own ledger holds a complete line that is no Mission-level row of the Mission (not JSON, `{}`, a row of another `event_type`, without its Mission, or an unreadable move); nothing is written and the detail echoes no line. The read service refuses the same ledger by the same rule (`ledger_unparseable`).
  - **`StatusLogRepairAck.quarantinedFile`** takes `mission.events.jsonl.torn` beside `status.events.jsonl.torn`.
