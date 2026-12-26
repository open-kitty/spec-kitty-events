---
section: Migration
---

- Missions in flight at the upgrade (#402, #427, #428; Operator ruling of 26 December 2026: "both, the default being: 'finish your open work before upgrading'. The 'log them again' path being documented, as consumer guidance, but not automated"). 13.0.0 reads no Mission-level row written for Events 12 (`EVENTS_12_LOG`).
  - **The default: finish open Missions before upgrading.** Their pre-13 history stays readable with a 12.x release.
  - **The alternative, as consumer guidance only: log a pre-13 Mission again** through the Mission route: its first move is a `NextStepIssued` with `from_step: null` and `step_id` the step the Mission is at, carrying the Mission's frozen definition reference if it has one, otherwise a `user-defined` marker whose `label` says it was re-logged. The pre-13 rows are not copied.
  - Nothing automates either: the package ships no migration of pre-13 Mission rows. See `COMPATIBILITY.md`, 13.0.0, "Mission-level rows name their Mission", Migration.
