# `mission-rows/` scenarios

How the write service records a Mission's own rows (#436, WP08): every variant of the write contract's `MissionRow`
recorded as sent and every row of no variant refused, and a keyed write recorded once however often it is retried.
Driven by the contract's own examples, `contracts/mission-write/examples/<Type>Row.*.yaml`. Promises:
[`PROMISES.md`](PROMISES.md).

| Behaviour | Covers |
|-----------|--------|
| `variants/` | Every variant's valid example recorded unchanged, every invalid one refused, a retired type refused |
| `retry/` | A keyed write retried after a lost response, and a key reused for other rows |

Every scenario is `@jvm-only`: the Mission route is the Java write service's, bound by Cucumber-JVM through
`MissionRowSteps.java` (`service/command-cli`, the `:command-cli` runner of [`../jvm-runners.json`](../jvm-runners.json)),
which writes through a running service over HTTP. pytest-bdd skips them.

## Available steps

| Group | Step |
|-------|------|
| Arrange | `Given every valid example of a Mission row variant` |
| Arrange | `Given every invalid example of a Mission row variant` |
| Arrange | `Given a valid Mission row whose event_type is "<type>"` |
| Arrange | `Given a Mission write of two rows acknowledged under an Idempotency-Key` |
| Act | `When each is written to its own new Mission through the Mission route` |
| Act | `When the same rows are written again under the same key` |
| Act | `When other rows are written under the same key` |
| Assert | `Then every write is acknowledged with one minted event_id` |
| Assert | `Then every Mission ledger holds the row unchanged under row, beside that event_id` |
| Assert | `Then every write is refused as malformed, naming its row` |
| Assert | `Then no Mission ledger is created` |
| Assert | `Then the answer is the first acknowledgement, byte for byte` |
| Assert | `Then the write is refused with IDEMPOTENCY_KEY_REUSED` |
| Assert | `Then nothing is appended to the Mission's ledger` |

Every selection fails when it is empty, so a scenario never passes on nothing.
