---
section: Breaking
---

- The read service serves the Mission's own ledger of Mission-level rows (#402; Operator rulings of 25 December 2026: factual projections only), `<storage>/<mission_id>/mission.events.jsonl`, which the write service's `mission-rows` route appends. Contract `mission-status` (still `1.0.1-SNAPSHOT`):
  - **`missionPosition` (new, required, nullable, on `MissionHead`, so on every `GET /missions` item and on `GET /missions/{missionId}`; schema `MissionPosition`).** `{state: at|ended, step, event, eventId, at}` from the last `NextStepIssued` (at its `step_id`) or `MissionRunCompleted` (ended, from its `from_step`) of that ledger, as written; null when none is recorded or the ledger cannot be read (with a diagnostic). Nothing else is folded and no work-package state is read for it. A client that validates the closed `MissionOverview` must accept the member.
  - **`GET /missions/{missionId}/history`** serves the Mission ledger's rows, as recorded and in ledger order, after the status log's Mission-level rows; a line of it that is no row refuses the read (`500 ledger_unparseable`), and an unterminated last line is not yet written.
  - **A Mission is a storage folder that holds either ledger:** one recorded only through its own ledger is listed and served, its status log read as empty (`ledger: read`, no work package). The read allowlist gains `<storage>/<mission_id>/mission.events.jsonl`.
  - **Not yet:** `GET /events` does not carry the Mission ledger's rows: a stream cursor is a position in one log, so carrying a second ledger is a cursor decision, left open.
