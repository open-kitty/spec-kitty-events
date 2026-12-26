# `status/` promises

Each row maps a `@promise:` id to the guarantee its scenario asserts, the requirement that states
it, and the binding that runs it. The fixtures stay the single source of truth.

JVM binding: none

The services no longer bind the status-append promises: since #436 (WP03) the write service writes
every ledger line as the JCS form (RFC 8785) of its own contract's stored row and is tested against
that contract in its own tests, not against the Python package's `status_append` bytes, so the
`:event-log` runner of [`../jvm-runners.json`](../jvm-runners.json) is retired (parity tests are
retired, FR-046). The write service
(`service/command-cli`) no longer judges transitions: by the Operator's ruling "Ledger checks only"
(25 December 2026, #380) it checks record form and continuity of Events 13 rows only, and Core
decides legality. The `TRANSITION-001` to `-003` and `-007` promises, which bound the bindings to
the 12.x status-transition parity corpus, are retired with the corpus (#380); `-004` to `-006`,
which pinned `validate_transition`'s edge graph, went with it in 13.0.0 (#394). No `status/`
promise is `@manual`.

| Promise | Guarantee | Requirement | Binding |
|---------|-----------|-------------|---------|
| `PR-EVENTS-STATUS-APPEND-001` | Every valid `status_append` row is appended as exactly the bytes its fixture pins (`expected_line`). | `spec_kitty_events.status_log.encode_status_row`; `conformance/fixtures/status_append/README.md`; #160, #270 | python |
| `PR-EVENTS-STATUS-APPEND-002` | Every invalid `status_append` row is refused with the refusal class its fixture pins (`expected_error`), and nothing is written. | `status_log.NonFiniteNumber`, `status_log.SessionTimesNotSubtractable`; #160, #270 | python |
| `PR-EVENTS-STATUS-APPEND-003` | Every binding appends every `status_append` row as its fixture pins: the bytes, or the refusal. Python's `encode_status_row` only: the service writes JCS lines (RFC 8785) of its own contract's rows since #436, and is no longer held to the Python bytes (parity retired, WP03 T019). | `status_log.encode_status_row`; #160, #270, #436 | python |
| `PR-EVENTS-STATUS-REPLAY-001` | Every `status_diary/referenced` stream reduces to its recorded `-output` golden. | `spec_kitty_events.diary.reduce`; #270 | python |
| `PR-EVENTS-STATUS-REPLAY-002` | A replay stream reduced in reverse or shuffled order gives the same recorded output. | `diary.reduce` is order-independent; #270 | python |
| `PR-EVENTS-STATUS-ACTOR-001` | Every four-key structured status actor a fixture accepts decodes to itself, and the `actorbinding` schema accepts it too. | `diary.decode_actor`; producer contract `actorbinding`; #263, #270 | python |
| `PR-EVENTS-STATUS-ACTOR-002` | Every five-key structured status actor (`profile_source`) a fixture accepts decodes to itself, and the schema accepts it too. | `diary.decode_actor`; #263, #270 | python |
| `PR-EVENTS-STATUS-ACTOR-003` | A `profile_source` that is null while `profile` is set, or set while `profile` is null, is refused by the decoder and the schema. | `diary.decode_actor`; fixtures with `violation: profile_source_nullness`; #263, #270 | python |
| `PR-EVENTS-STATUS-ACTOR-004` | A `profile_source` outside `invocation`, `flag`, `agent_string`, `wp_frontmatter` is refused by the decoder and the schema. | `diary.decode_actor`; fixtures with `violation: enum_violation`; #263, #270 | python |
