---
section: Fixed
---

- One Mission folder that cannot be read no longer fails the whole Mission listing: `GET /api/v1/missions`
  lists that Mission with `ledger: unreadable` and `missionLedger: unreadable`, nothing of its ledgers served, and
  serves the other Missions (#384, the Operator's ruling Q-19 of 27 December 2026). The diagnostic
  `mission_dir_unreadable` names its short id. Only a storage directory that cannot be listed still answers
  `500 mission_dir_unreadable`, and `GET /api/v1/missions/{missionId}` for that one Mission still refuses with it.
