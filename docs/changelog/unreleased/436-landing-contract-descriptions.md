---
section: Changed
---

- The contracts now state what the services do where the landing review found them silent or inaccurate (#436): an
  `Idempotency-Key` names one logical write, and reusing it for a different, longer request is the client's error,
  which the service completes as a retry and cannot tell apart; `IDEMPOTENCY_KEY_REUSED` also covers two lines stored
  under the key that share an `event_id` and differ; a unit's, a batch's or a Mission write's rows are appended in one
  write, and only a keyed retry completes one cut short (no longer "together or not at all"); a stream resume relies
  on the ledger's file order being its `event_id` order; a `duplicate_event_id_disagrees` conflict is reported, not
  decided, and writes to its work package stay accepted (the Operator's ruling Q-30); the read side serves a line the
  fold reads as stored, without validating it against the schema (Q-29). `WorkPackageHistoryItem` and
  `MissionHistoryItem` take the stored-row forms by reference. `getMission`'s `WorkPackageHistoryRefusal` 404 body and
  its declared 500 are recorded in the `mission-status` changelog.
