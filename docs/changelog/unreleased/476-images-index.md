---
section: Fixed
---

- Releases publish their container images again (#476). The `v13.0.0` run published its Maven packages, then
  failed to create the images' multi-architecture index: on GitHub's runner the images had Docker media types, which
  take no index annotations. So 13.0.0 has no images, although its notes name them. The images are now built as the
  Charter's are, by a BuildKit builder created for the run and pinned by digest, which writes OCI images on any
  machine, so each index keeps its source, description and licence annotations. Each service has one tag per release,
  `<ver>`, for `linux/amd64` and `linux/arm64`; the per-architecture tags are gone. The read-only `assemble` job now
  pushes the images to a throwaway registry on the runner, so a rehearsal exercises the push. Images publish from the
  next release.
