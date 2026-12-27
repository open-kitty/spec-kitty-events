---
section: Added
---

- The release workflow checks the release notes and the contract versions before it builds (#314): on a `v*` tag
  push, `service-release.yml` refuses the tag unless `scripts/changelog.py release-check --version <ver>` and
  `contracts/tools/release_check.py --release-version <ver>` pass (the version's `CHANGELOG.md` section, no pending
  fragment, every contract module at exactly the tag's version with its heading). A rehearsal only warns.
- `service.yml` runs the contract checks on every pull request that touches `contracts/` (#151, the runner part):
  `breaking_check.py` against the latest final `v13` or later release tag (a release candidate is never a baseline,
  the Operator's ruling Q-27; before the first final one every module reports its initial line) and `release_check.py`. The job is advisory: `service-gate` does not need it. The rest of #151 stays open.
- `breaking_check.py` prints every finding, with no cap of 20 lines per kind (#403), and takes its baseline from the
  latest final `vX.Y.Z` tag of the release line instead of a per-module `contract-<module>-v*` tag.
