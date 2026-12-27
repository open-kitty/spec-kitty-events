---
section: Migration
---

- For Core's clients (#402, #427, #428): write every Mission-level row through
  `POST /missions/{missionId}/mission-rows` (`MissionsApi.record_mission_rows` with a `MissionRowsRequest` in the
  generated Python client), in the `MissionRow` forms of the `mission-write` contract, naming the Mission in each
  row's `mission_id`, sending no `event_id`, and sending an `Idempotency-Key` and `Sent-At`. The client changes are
  listed in `docs/guides/python-client.md`.
  - **On `409 stale_from_step`**, re-read the Mission's `missionPosition` (`GET /missions/{missionId}`): the
    refusal names no position. Decide again from it and write a new move; never retry the same row.
    `stale_previous_event` is answered only to a request that names an `expectedPreviousEventId`.
  - **On `409 LEDGER_UNPARSEABLE`**, the Mission's own ledger holds a line that is no Mission-level row of the
    Mission. No repair corrects it (`status-log-repairs` with `ledger: mission` handles a torn last line only):
    correct the line in `<storage>/<missionId>/mission.events.jsonl` by hand, with the services stopped.
  - **Missions in flight at the upgrade** (Operator ruling of 26 December 2026: "both, the default being: 'finish
    your open work before upgrading'. The 'log them again' path being documented, as consumer guidance, but not
    automated"): finish a Mission's open work before upgrading. A consumer that must carry a pre-13 Mission across
    may log it again through the Mission route: its first move is a `NextStepIssued` with `from_step: null` and
    `step_id` the step the Mission is at, with the frozen definition reference if it has one, otherwise a
    `user-defined` marker labelled as re-logged. The services re-log nothing
    ([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md#missions-in-flight-at-the-upgrade-their-mission-level-rows)).
