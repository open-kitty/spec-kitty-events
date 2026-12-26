# `envelope/` promises

Each row maps a `@promise:` id to the guarantee its scenario asserts, the requirement that states
it, and the binding that runs it. The fixtures and schemas stay the single source of truth.

JVM binding: none

`PR-EVENTS-ENVELOPE-007`, the strict journal profile refusing an envelope of an unregistered
event type, is retired with the strict profile in 13.0.0 (#421, Operator decision 2026-12-26:
"Accept and document"); `validate_event` still raises on an unknown event type and
`persistence.append_event` still refuses one.

| Promise | Guarantee | Requirement | Binding |
|---------|-----------|-------------|---------|
| `PR-EVENTS-ENVELOPE-001` | Every canonical envelope is accepted. | Class `envelope_valid_canonical` (`conformance/README.md`, class taxonomy); #197 | python |
| `PR-EVENTS-ENVELOPE-002` | Every envelope synthesized from a historical row is accepted. | Class `envelope_valid_historical_synthesized`; #197 | python |
| `PR-EVENTS-ENVELOPE-003` | An envelope carrying a forbidden legacy key is refused with `FORBIDDEN_KEY`. | `spec_kitty_events.forbidden_keys`; class `envelope_invalid_forbidden_key`; #197 | python |
| `PR-EVENTS-ENVELOPE-005` | An envelope whose payload fails its schema is refused with `PAYLOAD_SCHEMA_FAIL`. | Typed payload models; class `envelope_invalid_payload_schema`; #197 | python |
| `PR-EVENTS-ENVELOPE-006` | An envelope of the wrong shape is refused with `ENVELOPE_SHAPE_INVALID`. | `spec_kitty_events.models.Event`; class `envelope_invalid_shape`; #197 | python |

