---
section: Removed
---

- **The 12.x status-transition parity corpus is removed** ([#380](https://github.com/open-kitty/spec-kitty-events/issues/380);
  Operator rulings "Ledger checks only" and "Require definition, we will not support 12.x versions
  anymore", 25 December 2026). Its 266 cases pinned Core's 12.x lane machine over Events 12 logs,
  and nothing reads them any more: the events write service judges no legality and reads no Events
  12 log, and the package no longer carries `validate_transition`. Removed from the package:
  `conformance/status_transition_parity/` (the cases, `case.schema.json`, `unreachable.json`, its
  README), the loader `spec_kitty_events.conformance.parity_corpus` (with `LEGAL_EDGES`, the 12.x lane edge
  set, and `WRITE_REFUSAL_CODES`, `REASON_URNS`) and the packaged runner
  `conformance/test_status_transition_parity.py`. Removed from the repository: the
  `status/transition` scenarios (`PR-EVENTS-STATUS-TRANSITION-001` to `-007`; `-007`, which bound the
  write service to the corpus, went first with its Cucumber-JVM runner),
  `scripts/conformance/generate_transition_parity.py` and its test, and the corpus path in
  `service.yml`'s path filters. `scripts/conformance/extract_ack_bytes.py` and its test, which
  produced a service test resource from the corpus, are removed too. A consumer that imported
  `parity_corpus` or read the corpus files must drop that use; there is no replacement, because
  Events no longer pins transition legality.
- **`Lane` is removed** ([#380](https://github.com/open-kitty/spec-kitty-events/issues/380)):
  `spec_kitty_events.Lane` and `status.Lane`, with the generated `schemas/lane.schema.json` and its
  schema page. The parity corpus was its last user; the package now carries no closed lane
  vocabulary. Core's `status.Lane` imports (`status_lanes.py:17`, `tasks_transition_core.py:274`)
  go with its rebuild onto 13 (S1b).
