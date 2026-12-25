---
section: Changed
---

- macOS behaviour of the write service is covered by new tests and documentation (#359). The
  `jar-journey (macos)` gating set by the same decision (Operator, 2026-12-19, option B, recorded in
  [ADR-0009](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0009-macos-runs-the-service-jars.md))
  does not ship: the job was removed before this release (#407).
  - A new process test checks that, on a case-insensitive volume (macOS's default APFS), the
    Mission status lock held under another spelling of the directory name excludes the service's
    write. It skips on a case-sensitive volume, so on CI's Linux runners; on a Mac, run it by hand
    with `SPEC_KITTY_EXPECT_CASE_INSENSITIVE_FS=true` so that it must run.
  - The power-loss durability limitation on macOS is documented: `fsync` without
    `F_FULLFSYNC`, at parity with core.
