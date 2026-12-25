# `status/` scenarios

How a status row is written and read: appended as the bytes its fixture pins or refused, a
status diary replayed to its recorded state, and the structured status actor.
Driven by `conformance/fixtures/status_append/`, the manifest's `status_diary/referenced` entries
and the status producer-row fixtures. Promises:
[`PROMISES.md`](PROMISES.md).

| Behaviour | Covers |
|-----------|--------|
| `append/` | Every valid `status_append` fixture's bytes, every invalid one's refusal |
| `replay/` | Every status-diary replay stream reduces to its recorded output, in any order |
| `actor/` | The 4-key and 5-key structured status actor, and its invalid combinations |

The fixture listers are the test-only `tests/support/status_fixtures.py`. Cucumber-JVM binds
`APPEND-003` (`@jvm`, against `service/event-log`); its Java steps are `StatusAppendSteps.java`.
The `transition/` scenarios, which bound the bindings to the 12.x status-transition parity corpus,
are retired with the corpus (#380; `TRANSITION-004` to `-006` went with `validate_transition`, #394).

## Available steps

| Group | Step |
|-------|------|
| Arrange | `Given every status-append fixture` |
| Arrange | `Given every status-append fixture pinned as "<result>"` |
| Arrange | `Given every status-diary replay stream with its recorded output` |
| Arrange | `Given every structured status actor with <count> keys that its fixture accepts` |
| Arrange | `Given every structured status actor its fixture refuses for "<violation>"` |
| Act | `When each fixture's row is appended` |
| Act | `When each stream is reduced in its recorded order` |
| Act | `When each stream is reduced in reverse and in a shuffled order` |
| Act | `When each actor is decoded as a status actor` |
| Assert | `Then every line written is the exact bytes its fixture pins` |
| Assert | `Then every append is refused with the refusal its fixture pins` |
| Assert | `Then every append writes the bytes or raises the refusal its fixture pins` |
| Assert | `Then every stream reduces to its recorded output` |
| Assert | `Then every actor decodes to itself, every key kept` |
| Assert | `Then every actor is refused` |
| Assert | `Then the producer contract's actor schema gives the same verdict` |

Every selection fails when it is empty, so a scenario never passes on nothing.
