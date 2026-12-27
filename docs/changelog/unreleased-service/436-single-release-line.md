---
section: Breaking
---

- **One release line, `v*`** (#436 WP07; the Operator's ruling "One v13.0.0 line"; ADR-0003, amendment of
  2026-12-27). A `vX.Y.Z[-pre]` tag publishes, on GitHub only and never on PyPI, the natives of both services for
  linux-x64, linux-arm64 and windows-x64 (no macOS: a Mac runs the jar, not qualified there), their JVM jars, the
  contract bundles, the contract tools and the three client wheels, each with its `.sha256` and a provenance
  attestation, all at one version: every contract module's `info.version` is the release version. The order is
  `v13.0.0-rc.1`, Core's integration, further release candidates if needed, then `v13.0.0`.
  - The `service-v*` line has ended; its releases stay as published and its notes stay in `service/CHANGELOG.md`.
    ADR-0004 (two independent lines) is superseded. Pin a `v*` tag and each asset's sha256 instead of a `service-v*`
    tag; the asset names are unchanged apart from the version.
  - `conformance-fixtures-<ver>.tar.gz` is no longer an asset: what it staged retired with the Python package.
  - The release notes are one section of `CHANGELOG.md`: `scripts/changelog.py collect --version` folds both
    fragment folders into it; `--service-version` is gone.
  - The release environment admits `v*` tags and a tag ruleset protects them, once the Operator has applied both
    settings (before the first `v13` tag); the daily release-protection audit expects them, and it audits the `v13`
    and later releases as it audited the `service-v*` ones.
