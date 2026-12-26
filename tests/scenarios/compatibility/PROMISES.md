# `compatibility/` promises

Each row maps a `@promise:` id to the guarantee its scenario asserts, the requirement that states
it, and the binding that runs it. The fixtures and the manifest stay the single source of truth.

JVM binding: none

`PR-EVENTS-COMPATIBILITY-002`, the strict journal profile refusing the rejected side of the
cutover boundary, is retired with the strict profile in 13.0.0 (#421).

| Promise | Guarantee | Requirement | Binding |
|---------|-----------|-------------|---------|
| `PR-EVENTS-COMPATIBILITY-001` | `validate_event` accepts every envelope on the accepted side of the cutover boundary (missing or pre-cutover `schema_version`, legacy `feature/` aggregate prefix, envelope-level legacy key): the cutover gate is gone from it. | `COMPATIBILITY.md` `8.0.0`; `cutover_boundary/accepted_by_validate_event/`; #199 | python |
