---
section: Breaking
---

- The read service serves the Mission's own ledger of Mission-level rows (#402; Operator rulings of 25 December
  2026: factual projections only), `<storage>/<mission_id>/mission.events.jsonl`, which the write service's
  `mission-rows` route appends. The served shapes are those of the
  [`mission-status` contract](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-status/CHANGELOG.md):
  - **`missionPosition`** (on every `GET /missions` item and on `GET /missions/{missionId}`; schema
    `MissionPosition`): `{state: at|ended, step, event, eventId, at}` from the last `NextStepIssued` (at its
    `step_id`) or `MissionRunCompleted` (ended, from its `from_step`) of that ledger in record order, as written
    (an ended position counts as the step it ended from: ruled semantics, Operator, 25 and 26 December 2026); null
    when none is recorded, or when the ledger was not read, which `missionLedger` says. Nothing else is folded and
    no work-package state is read for it. A record, not a status: Events derives no next action, legality or
    completion from it.
  - **`missionLedger`** (`MissionLedgerState`: `read`, `unreadable`, `unparseable`): whether `missionPosition` was
    read from that ledger, so that a ledger that could not be read or holds a line that is no row never looks like
    one that records no move.
  - **A fault of the Mission's own ledger is its own.** It does not take the work-package ledger's routes with it:
    the overview, the work packages, their history and the stream are served, and only
    `GET /missions/{missionId}/history` refuses.
  - **A row of another Mission in either ledger makes the Mission unknown on every route** (Operator ruling of 26
    December 2026): the overview, the history, a work package and its history answer 404, the listing leaves the
    Mission out, and a stream stops carrying it, each with `mission_id_mismatch`. The write service refuses every
    write and repair of such a Mission (`404 MISSION_NOT_FOUND`; "Write routes too").
  - **`GET /missions/{missionId}/history`** serves the Mission ledger's rows as recorded, in record order; an
    unterminated last line is not yet written.
  - **A Mission is a storage folder that holds either ledger:** one recorded only through its own ledger is listed
    and served, its work-package ledger read as empty.
  - **Not yet:** `GET /events` does not carry the Mission ledger's rows: carrying a second ledger is a cursor
    decision, deferred to #425.
