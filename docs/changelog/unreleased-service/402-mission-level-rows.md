---
section: Added
---

- The write service records Mission-level rows (#402; Operator rulings of 25 December 2026: Events is a ledger,
  continuity is by state and per Mission, the expected tail is optional). `POST /api/v1/missions/{missionId}/mission-rows`
  (`recordMissionRows`, contract `mission-write`) takes `MissionRowsRequest` (`rows`: 1 to 64 Mission-level rows,
  written together or not at all; `context`; optional `expectedPreviousEventId`) and appends them to the Mission's
  own ledger, `<storage>/<mission_id>/mission.events.jsonl`, with its own lock `mission.events.jsonl.lock`, beside
  and independent of the work-package ledger. The answer is one `DurabilityAck` with the minted `eventIds` in row
  order; `Idempotency-Key` and `Sent-At` work as on the other routes. The row forms are #436's `MissionRow` entry;
  the refusals and enum values the route adds are listed under Breaking.
  - **Mission continuity.** Only `NextStepIssued` and `MissionRunCompleted` move the Mission. The ledger's last
    `NextStepIssued` (at its `step_id`) or `MissionRunCompleted` (ended, from its `from_step`) in record order is
    the Mission's recorded position; a new move's `from_step` must equal it: a `NextStepIssued`'s null only when
    none is held; an ended position counts as its step (ruled semantics, Operator, 25 and 26 December 2026). Within
    one write each move is checked against the position the earlier moves leave. A back-edge and a move after the
    end are recorded; no step graph is known. The other rows are checked on form only: no phase order, decision
    ordering, resolve-once rule or finality, and none moves the position.
  - **One rule for a ledger line, shared with the read service:** a complete line that is no Mission-level row of
    the Mission refuses the write (`409 LEDGER_UNPARSEABLE`) and appends nothing; a row of another Mission is
    `404 MISSION_NOT_FOUND`, in this ledger or in the Mission's work-package ledger (Operator ruling of 26 December
    2026, "Write routes too"; listed under Breaking).
  - **Repair of the Mission's own ledger.** A torn last line of `mission.events.jsonl` refuses every Mission-level
    write (`500`, nothing written), as a torn work-package ledger refuses a work-package write.
    `POST /missions/{missionId}/status-log-repairs` takes an optional `ledger` (`status`, the default, or
    `mission`), and with `mission` completes a tail that is one Mission-level row of the Mission or quarantines any
    other to `mission.events.jsonl.torn`. A complete line that is no row is not repaired: the repair reports
    `readableAfterRepair: false` and the line is corrected by hand.
