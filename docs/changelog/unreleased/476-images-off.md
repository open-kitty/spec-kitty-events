---
section: Changed
---

- Releases no longer publish container images to ghcr.io, until #476 is revisited (the Operator's decision of
  2026-12-29). The `v13.0.0` release published its Maven packages and then failed to create the images'
  multi-architecture index: on GitHub's runner the per-architecture images had Docker media types, which take no
  index annotations. So 13.0.0 shipped no images, although its notes name them. The `packages` job now publishes
  to the Maven registry only, and its token holds `packages: write` alone. The read-only `assemble` job still
  builds the images, so a fix can be rehearsed.
