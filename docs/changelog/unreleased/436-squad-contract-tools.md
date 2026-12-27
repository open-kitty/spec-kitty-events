---
section: Changed
---

- `contracts/tools/breaking_check.py` no longer reports a value added to an open enum (`x-enum-open: true`) as breaking; the module's version must still move (#436, #151). A value added to a closed enum still is.
- `breaking_check.py` reports an optional member added to a closed request form as breaking, as `contracts/versioning-and-compatibility.md` makes a form that accepts what it refused a major change; it was reported only when the member also surfaced in a response (#436). A new optional parameter is not raised, and the other request widenings are named in that document as not reported.
- `contracts/tools/release_check.py` no longer prints a `gh release create contract-<module>-v<ver>` command (`GH_RELEASE_ARGS`) or takes `--args-file`: the one `v*` release publishes the bundles as its assets, and no per-module tag or release is made (#436). It still builds, checksums and verifies each bundle under its version, lockstep and CHANGELOG rules.
