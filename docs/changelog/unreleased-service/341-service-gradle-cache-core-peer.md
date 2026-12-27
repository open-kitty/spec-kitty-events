---
section: Fixed
---

- `service.yml`'s `native` and `native-command-cli` legs restore the Gradle cache as the `gradle`
  job does. Before this, every leg resolved its dependencies cold from Maven Central and failed
  on its 429 responses (#337, #341). A release run still neither restores nor saves the cache.
- On a pull request, `native` and `native-command-cli` run on linux-x64 only; a push to `main`,
  a dispatch and the `service-release` build (tag push or rehearsal) run every release target, so
  every release stays gated on every platform. A regression specific to linux-arm64 or windows-x64
  is now caught on `main` after the merge instead of on the PR (Captain's ruling of 2026-12-17, #341).
