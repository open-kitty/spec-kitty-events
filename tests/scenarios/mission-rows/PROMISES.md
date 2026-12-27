# `mission-rows/` promises

Each row maps a `@promise:` id to the guarantee its scenario asserts, the requirement that states
it, and the binding that runs it. The contract's examples stay the single source of truth.

JVM binding: full

| Promise | Guarantee | Requirement | Binding |
|---------|-----------|-------------|---------|
| `PR-EVENTS-MISSION-ROWS-001` | Every valid example of each of the 33 `MissionRow` variants is acknowledged with one minted `event_id` and stored unchanged under `row`. | FR-004, FR-006, FR-033; #436 | jvm |
| `PR-EVENTS-MISSION-ROWS-002` | Every invalid example of a `MissionRow` variant is refused `400 REQUEST_MALFORMED` naming `#/rows/0`, and no ledger is created. | FR-004, FR-005, FR-007; #432, #436 | jvm |
| `PR-EVENTS-MISSION-ROWS-003` | A row of the retired `MissionNextInvoked` or of the project-level `ProjectInitialized` is refused as of no Mission-level type. | FR-045, FR-047; #436 | jvm |
| `PR-EVENTS-MISSION-ROWS-004` | A keyed Mission write retried with the same rows is answered with the first acknowledgement, byte for byte, and appends nothing. | FR-037, SC-012; #436 | jvm |
| `PR-EVENTS-MISSION-ROWS-005` | A keyed Mission write's key reused for other rows is refused `422 IDEMPOTENCY_KEY_REUSED`, and nothing is appended. | FR-037, SC-012; #436 | jvm |
