---
section: Changed
---

- `lock-interop (macos)` no longer runs on every pull request that touches the build, or on pushes
  to `main`. A change unrelated to cross-platform locking is no longer blocked when no hosted macOS
  runner is free.
  - **Per change.** The leg runs on a pull request that touches the macOS lock surface, for
    example the services' main code, the toolchain, `service/core-pin.json` or the interop tests.
  - **Periodically.** It runs on the nightly schedule.
  - **At release.** It runs on a dispatch on the commit to tag. The release guide requires that
    dispatch before tagging. A leg that gets no macOS runner is rerun at most twice. If it still
    cannot run, the release is deferred and the limitation reported; the qualification is never
    waived.
  - The Linux and Windows legs are unchanged.

  Operator decision of 2026-12-19, recorded in
  [ADR-0009](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0009-macos-runs-the-service-jars.md)
  (#337).
