---
section: Removed
---

- `service.yml` no longer compares core and the services byte for byte (#389). The Operator retired byte-level
  core-vs-Java parity on 2026-12-23 and confirmed on 2026-12-24 that this covers the read-side compare too: each
  component's contract is the authority.
  - **`nightly-corpus` is gone.** It ran core's Python oracle at the pinned SHA against the read service's jar
    over core's `kitty-specs/` corpus, on the schedule and on dispatch. Core retires its
    `mission_status_corpus_compare.py` on the same basis.
  - **`write-core-parity` is gone.** Its three core drift checks (`status_append`, the status-transition parity
    corpus and the ack bytes) no longer run.
  - #436 retires the rest of the core coupling in CI (its `lock-interop` entry).
