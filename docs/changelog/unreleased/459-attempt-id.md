---
section: Breaking
---

- An emission and a progression outcome name their attempt: `attempt_id`, required on both payloads (#459). It pairs
  an attempt's emissions with its progression outcome, taken or refused, across a refusal and a retry. Core names the
  attempt (a ULID per attempt, or the consolidation id); Events records it and links nothing by it. A writer adds it
  to every progression outcome; one without it is refused (`REQUEST_MALFORMED`), and a 13.0.0 client refuses a served
  progression outcome stored without it, such as one written under `13.0.0-rc.1`.
