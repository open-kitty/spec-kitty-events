# `status-read/` scenarios

How the read service serves a Mission (#436, landing review): its overview, a work package's history paged by its cursor,
and the event stream resumed from the point before every row. Each scenario starts the read service over a storage
directory holding one Mission whose work-package ledger holds stored transition lines. Promises:
[`PROMISES.md`](PROMISES.md).

| Behaviour | Covers |
|-----------|--------|
| `overview/` | The overview's work-package and transition counts, the states held and the stream cursor |
| `history/` | A work package's history paged by its `next` cursor |
| `stream/` | The event stream resumed from the all-zero ULID |

Every scenario is `@jvm-only`: the read service is Java, bound by Cucumber-JVM through `StatusReadSteps.java` (`service/`,
the `:mission-status-api` runner of [`../jvm-runners.json`](../jvm-runners.json)), which reads through a running service
over HTTP and validates every answer against the read contract.

## Available steps

| Group | Step |
|-------|------|
| Arrange | `Given a Mission whose work-package ledger holds <n> transitions of <m> work packages` |
| Act | `When the Mission's overview is read` |
| Act | `When the history of "<wpId>" is read <n> records a page` |
| Act | `When the Mission's event stream is resumed from the all-zero ULID` |
| Assert | `Then the overview counts <n> work packages and <m> transitions` |
| Assert | `Then its stream cursor is the event_id of the ledger's last line` |
| Assert | `Then every record of "<wpId>" is served once, in event_id order, over <n> pages` |
| Assert | `Then every row of the ledger is served once, from the first, in ledger order` |

A transition line moves its work package from the state it holds to the next (entering from none); the work packages
take turns, so `WP01` holds the first, third and every other odd transition of two work packages.
