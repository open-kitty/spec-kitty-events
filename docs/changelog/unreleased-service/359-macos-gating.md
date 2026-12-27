---
section: Changed
---

- The power-loss durability limitation on macOS is documented: the write service's `fsync` is
  not `F_FULLFSYNC` (#359). The `jar-journey (macos)` gating set by the same decision (Operator,
  2026-12-19, option B, recorded in
  [ADR-0009](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0009-macos-runs-the-service-jars.md))
  does not ship: the job was removed before this release (#407).
