---
title: Guides
description: Task-oriented how-tos for contributors to and consumers of spec-kitty-events — contributing, the docsite, the generated clients, and running and releasing the services.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: Guide
kind: Hub
okf_version: "0.2"
---

# Guides

- [Contributing](/guides/contributing/) — how a change lands in this repository, which tests
  to run, and the review gate.
- [Building the docsite](/guides/docsite/) — building and checking the doc-kitty site
  locally, and what CI publishes.

Services ([ADR-0002](../adr/0002-events-domain-owns-its-services.md)):

- [Python client of the services](./python-client.md) — install and use the three generated clients every
  release ships (`mission-write`, `mission-status`, `service-launch`): what they refuse and keep, retries with an
  `Idempotency-Key`, reading, and Missions in flight at the upgrade.
- [Running the Mission Status Read API](./running-the-service.md) — from a verified release or from source, its
  configuration and its routes.
- [Service protocol and releases](./service-protocol-and-releases.md) — the write-service protocol in practice,
  the release assets, how core pins them and how to cut a release.
- [Service cutover runbook](./service-cutover-runbook.md) — the maintainer procedure that
  imported the services from core with their history: executed 2026-10-31 and kept as the
  record of the cutover.

The Python Events domain package retired in 13.0.0 (#436): consume the contracts through the generated clients.
The ledgers the services keep are unredacted; do not publish event ledgers.
