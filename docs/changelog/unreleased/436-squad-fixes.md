---
section: Fixed
---

- **A write can no longer leave a ledger its own reader refuses** (#436, Operator ruling Q-23). A number that is no integer literal but whose magnitude lies above 2^53−1 and below 1e21 (`1e16`, `9007199254740992.0`, `-1e20`), in any member of a write, an open one included, is now refused with `400 REQUEST_MALFORMED`. Before, the write was acknowledged with 201, JCS stored the number as an integer literal outside ±(2^53−1), and every later read and write of that ledger answered 409. Both services read a stored line by the same rule.
- **One Mission folder the service cannot search no longer fails the whole listing** (#384, Q-19). A folder of mode `000`, or readable without execute, failed the stat by which `GET /api/v1/missions` finds its ledgers, and the listing answered `500 mission_dir_unreadable`; it is now listed with both ledgers `unreadable` and the other Missions are served. Only a storage directory that cannot be listed still refuses the listing.
- A stream resumed from a kept position now passes over a JCS-equal copy of the resumed line appended later, as a resume that scans the ledger does, so a client is not sent the same `id` twice (#436).
