---
section: Breaking
---

- The write service mints every row's `event_id`, and a retry names an `Idempotency-Key` (#418; Operator rulings of
  25 December 2026 relayed on #402 and #418: "IDs aren't minted by the client, but by the events service and are
  returned on accepting a PUT / POST call", "All routes, in #418", "Yes, key on all routes", the key kept "In the
  row").
  - A request row carrying `event_id` or `idempotency_key` is `400 REQUEST_MALFORMED`. Under the ledger lock each
    row gets a ULID greater than every id of the ledger (the clock's millisecond and random bits, or the last id
    plus one), so a ledger's ids increase in append order; the acknowledgement's `eventIds` are the minted ids, per
    unit. Ids are capped at the 128-bit ULID range, and an `event_id` at or above 2^128 in a hand-edited ledger is
    ignored when the next id is minted.
  - The optional `Idempotency-Key` header on the five write routes (the four work-package routes and #402's Mission
    route) (1 to 128 of `A-Z a-z 0-9 . _ : -`) is stored as the `idempotency_key` of every line the write appends.
    How a keyed retry is answered is #436's entry ("Retries (FR-037)"): decided from the ledger, a write cut short
    completed once, other rows under the key `422 IDEMPOTENCY_KEY_REUSED` (new). The key names a whole batch.
  - `EVENT_ID_CONFLICT` and `BOOKKEEPING_DOUBLE_EVENT_ID` are removed with replay by `event_id`.
  - The write benchmark (10,000-row ledger, 50 acknowledged units, each under its own key) holds NFR-001: p95 106
    to 121 ms against 104 to 112 ms before the change, on the same host, budget 1 s.
