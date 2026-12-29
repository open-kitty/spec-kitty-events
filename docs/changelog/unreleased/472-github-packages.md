---
section: Added
---

- Every release now also publishes to GitHub Packages (#472). The read service's and write service's jars and the
  contract bundles go to the Maven registry as `org.open-kitty.events:<name>:<ver>`. One container image per service,
  built from its linux natives for `linux/amd64` and `linux/arm64`, goes to
  `ghcr.io/open-kitty/spec-kitty-events/<service>:<ver>`, with a build-provenance attestation in the registry.
  - Nothing is rebuilt: each package is published from the release's own files, after the release exists. A Maven
    artifact therefore has its release asset's sha256 and is covered by the release's attestations.
  - The GitHub release is still the canonical distribution. The client wheels are only there, since GitHub Packages
    has no Python registry.
  - Recorded as ADR-0003's amendment of 2026-12-29 and in the release guide, "GitHub Packages".
