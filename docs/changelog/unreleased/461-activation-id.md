---
section: Added
---

- Ledgers record the project they belong to (#461): a write may carry an `Activation-Id` header, the id of the Charter
  activation the writer's project works under, and the service stores it as the optional `activation_id` of every line
  the write appends, in both of a Mission's ledgers. Both histories and the event stream serve it as sent, so ledgers
  can be aggregated per project. Events never resolves it; a line without it says only that its writer named no
  activation, as in a project without Charter.
  - Upgrade the clients and both services together: a `13.0.0-rc.1` client refuses a line that carries
    `activation_id`, and a `13.0.0-rc.1` service finds a ledger holding one unparseable.
