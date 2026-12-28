---
section: Changed
---

- `main` carries a development version between tags (#452). After each `v*` tag, a small pull request moves every
  contract module's `info.version`, and its `CHANGELOG.md` top heading, to the next `-SNAPSHOT`: `X.Y.Z-SNAPSHOT`
  after a release candidate `X.Y.Z-rc.N`, and `X.Y.(Z+1)-SNAPSHOT` after a final `X.Y.Z`. A change that needs a minor
  or a major raises it. This pull request reopens `13.0.0-SNAPSHOT` after `v13.0.0-rc.1`. Recorded in the release
  guide's "Cut a release" (step 8) and as an amendment of 2026-12-28 to ADR-0003.
