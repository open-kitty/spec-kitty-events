---
section: Removed
---

- The `service-v*` release no longer ships `mission-status-api-<ver>-macos-arm64` or
  `command-cli-<ver>-macos-arm64`, and `service.yml` builds the `native` and `native-command-cli`
  legs on linux-x64, linux-arm64 and windows-x64 only. macOS stays supported: on a Mac, each
  service runs as its jar on Java 25. Core's pin resolves a Mac to the jar, and
  `spec-kitty service vendor` reports `macos-arm64` as absent. This is the operator decision of
  2026-12-18 ([open-kitty/wayfinder#81](https://github.com/open-kitty/wayfinder/pull/81), option C),
  recorded with its rationale in
  [ADR-0009](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0009-macos-runs-the-service-jars.md),
  which amends ADR-0003 (#352).
  - No macOS job replaces the native in CI. A `jar-journey (macos)` job and the macOS
    `lock-interop` leg that qualified the jar on macOS were removed before this release (#407):
    the jars are expected to run on macOS, but CI does not qualify them there.
  - Releases already published keep their macOS assets.
