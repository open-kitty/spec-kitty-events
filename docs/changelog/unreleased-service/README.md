# Fragments filed for the ended service line

The `service-v*` line has ended (#436; [ADR-0003](../../adr/0003-gradle-build-and-service-release-line.md), amendment
of 2026-12-27): the services, the contract bundles and the client wheels ship on the one `v*` line. This folder holds
the fragments filed for the `service-v*` line before it ended, and those filed since by work that started under it:
such work may still file here until 13.0.0's release pull request collects the folder.
`scripts/changelog.py collect` folds them, with those of [`../unreleased/`](../unreleased/README.md), into one section
of `CHANGELOG.md`; none needs a move. All other new work files its entries in [`../unreleased/`](../unreleased/README.md). Once a release
pull request has collected this folder empty, it can be removed.

The format, the naming and the rules are those of [`../unreleased/README.md`](../unreleased/README.md). This folder
holds entries, not pages: the docs site and its local gates leave it out.
