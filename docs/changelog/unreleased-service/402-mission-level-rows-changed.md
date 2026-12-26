---
section: Changed
---

- One rule for a definition string in both services, the package's (#402; `DefinitionString`, `domain-model`), a widening: both services take the strings of a `definition` (a lane row's, an operational fact's) by `diary.definition_string`, exactly `DEFINITION_STRING_PATTERN` (13.0.0): non-empty, no surrounding `str.isspace` whitespace, no C0 or C1 control, DEL or line or paragraph separator. A soft hyphen, a NO-BREAK SPACE or another format character inside one is now recorded by the write service and read by the read service, where the former `str.isprintable` rule refused it.
