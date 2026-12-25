---
section: Changed
---

- `lock-interop` no longer runs a macOS leg on any event. An interim cadence for that leg (per
  change on the macOS lock surface, nightly, and a release-qualification dispatch; Operator
  decision of 2026-12-19, #337) was superseded before any release by the removal of the macOS
  jobs (#407): see that entry. The Linux and Windows legs are unchanged, and a change unrelated
  to cross-platform locking no longer waits for a hosted macOS runner. Recorded in
  [ADR-0009](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0009-macos-runs-the-service-jars.md).
