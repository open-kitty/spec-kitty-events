---
section: Removed
---

- `service.yml` no longer compares core and the services byte for byte (#389). The Operator retired byte-level core-vs-Java parity on 2026-12-23 and confirmed on 2026-12-24 that this covers the read-side compare too: each component's contract table is the authority.
  - **`nightly-corpus` is gone.** It ran core's Python oracle at the pinned SHA against the read service's jar over core's `kitty-specs/` corpus, on the schedule and on dispatch. Core retires its `mission_status_corpus_compare.py` on the same basis.
  - **`write-core-parity` is gone.** Its three core drift checks (`status_append`, the status-transition parity corpus and the ack bytes) no longer run in CI. The committed fixtures stay: the services' and the package's own tests read them, and they are now this repository's contract. The generators keep their `--check` mode for a manual run against core.
  - **The `fromisoformat` vector check moves to a new `fromisoformat-vectors` job.** It proves that `service/domain-model/src/test/resources/pyisodatetime/vectors.json` is what CPython 3.11's `fromisoformat` produces, with a uv-managed 3.11 and no core checkout. It is a need of `service-gate`, like the job it came from.
  - `service-gate` no longer needs the retired jobs. `lock-interop` is unchanged and is the only job that checks out core. `service/core-pin.json` and the nightly cron stay for it; the pin's `purpose` now names lock interop alone.
