---
section: Changed
---

- **An `event_id` is a ULID: its first character is `0` to `7`** (#436). Twenty-six characters of base 32 hold 130 bits and a ULID 128, so an id above `7ZZZ…` names no ULID; such an id sorted after every id the service mints and fixed a Mission's record order and position for good. `EventId`, `expectedPreviousEventId`, the stream cursor and the CloudEvents `id` now take the ULID form; a ledger line carrying another id is unparseable (409, corrected by hand), and a request or cursor naming one is refused with 400. The services never minted one.
- **The read refusal bodies carry the open `ReadRefusalCode`** (#436, FR-029, FR-039): `StreamRefusal`, `WorkPackageHistoryRefusal` and `PageCursorRefusal` no longer close their `code` to their own values, so a code a later release adds on those routes reaches a client's generic handling instead of failing its decoding. The values served today are unchanged.
- The write contract now states that a keyed retry is recognised before any ledger check: continuity judges only what the retry still appends, and `expectedPreviousEventId` only a write none of whose rows is stored, so an equal replay is never refused as stale (#436). The services already behaved so.
- The served counters (`wpTotal`, `transitionCount`, the `StateCounts` values, `forceCount`, `factCount`, `anomalyCount`) and `StatusLogRepairAck.movedBytes` carry the ±(2^53−1) bound the other served integers carry (#436, FR-023).
