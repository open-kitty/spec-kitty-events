---
section: Added
---

- `MissionDefinition`, the `definition` of a Mission-level row (#402, FR-002): exactly one of two closed forms, a `MissionDefinitionReference` (`definition_ref`, `revision`, optional `lifecycle_id`: the Mission Type as frozen at creation) or a `MissionDefinitionMarker` (`marker` `ungoverned` or `user-defined`, optional free `label`) for a row with no executable definition. Events checks the form only (non-empty strings, no surrounding whitespace, no non-printable character, no unknown member, an optional member absent rather than `null`) and never interprets `definition_ref`, `revision` or `label`. Exported from `spec_kitty_events` with `MISSION_DEFINITION_MARKERS`; the string rule `DefinitionRef.from_dict` applies is now `diary.definition_string`, shared by both definition forms.
