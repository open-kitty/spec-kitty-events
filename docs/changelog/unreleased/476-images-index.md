---
section: Fixed
---

- Releases publish their container images again (#476). The `v13.0.0` run published its Maven packages, then
  failed to create the images' multi-architecture index. On GitHub's runner the images have Docker media types,
  which take no index annotations. So 13.0.0 has no images, although its notes name them. The index now carries no
  annotations; each image's labels hold the same source, description and licence. The read-only `assemble` job now
  pushes the images to a throwaway registry on the runner and builds the index there, so a rehearsal exercises that
  step. Images publish from the next release.
