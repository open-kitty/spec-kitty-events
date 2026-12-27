# `status-read/` promises

Each row maps a `@promise:` id to the guarantee its scenario asserts, the requirement that states
it, and the binding that runs it.

JVM binding: full

| Promise | Guarantee | Requirement | Binding |
|---------|-----------|-------------|---------|
| `PR-EVENTS-STATUS-READ-001` | A Mission's overview counts its work packages and transitions as its work-package ledger folds, each work package in the state it holds, and serves the ledger's last `event_id` as its `streamCursor`. | FR-013, Q-6; #436 | jvm |
| `PR-EVENTS-STATUS-READ-002` | A work package's history, paged by its `next` cursor, serves every record of the work package once, in `event_id` order, no page over its limit. | FR-021, SC-011; #436 | jvm |
| `PR-EVENTS-STATUS-READ-003` | The event stream resumed from the all-zero ULID serves every row of the ledger once, from the first, in ledger order, and nothing more. | Q-6, Q-7; #436 | jvm |
