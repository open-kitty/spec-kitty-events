---
section: Changed
---

- CI no longer checks the packaged `status_append` fixtures and the `status_transition_parity` corpus for drift against core (#389). The Operator retired byte-level core-vs-Java parity on 2026-12-23 and 2026-12-24, so the committed documents are this package's contract. The documents themselves are unchanged. Their READMEs and `src/spec_kitty_events/conformance/README.md` say so.
