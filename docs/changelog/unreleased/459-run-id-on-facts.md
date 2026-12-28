---
section: Breaking
---

- Every operational fact names its run: `run_id`, required on `OperationalFactRow` (#459). It pairs the facts of one
  attempt, an emission with the same attempt's progression outcome included, across a refusal and a retry. It is in
  the form of the Mission-level rows' `run_id`; Events records it and links nothing by it. A writer adds it to every
  fact type; a fact without it is refused (`REQUEST_MALFORMED`), and a 13.0.0 client refuses a
  served fact line stored without it, such as one written under `13.0.0-rc.1`.
