---
title: Service APIs
description: 'The write service and the read service, their three contract modules (mission-write, mission-status, service-launch) and their OpenAPI reference pages, released with v13.0.0.'
doc_status: active
updated: 2026-12-29T00:00:00Z
type: API
kind: Hub
related:
  - guides/running-the-service
  - guides/service-protocol-and-releases
  - guides/python-client
---

# Service APIs

Events is two services and the three OpenAPI contracts they implement. Every release carries the services, the
contract bundles and a generated Python client per contract, all at one version
([versioning & compatibility](/api/versioning-and-compatibility/)).

## The two services

- The **write service**, `command-cli` (contract `mission-write`), validates each request against the contract,
  mints every row's `event_id`, and appends the rows as JCS lines to the Mission's ledgers in its own storage
  (`<storage>/<mission_id>/`, the required `--storage-dir`), under each ledger's own lock and with a sync; it
  commits nothing ([ADR-0010](/adr/0010-events-services-keep-ledgers-in-their-own-storage/)). It records any row
  that continues the record and decides nothing else.
- The **read service**, `mission-status-api` (contract `mission-status`), reads those ledgers and serves the stored
  lines in `event_id` order and the factual projections folded from them; it never writes.

Both live under [`service/`](https://github.com/open-kitty/spec-kitty-events/tree/main/service), bind `127.0.0.1`
only, and take a bearer token on every route. The ledgers they write and serve are unredacted: **do not publish
event ledgers**.

## Running them

Core's launcher starts both services with one launcher contract
([`service-launch`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md),
#434, #436): one command line, the endpoint file, and the handshake, health and shutdown routes both services serve.
See [Running the Mission Status Read API](/guides/running-the-service/) for the read service, and
[`service/command-cli/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/command-cli/README.md)
for the write service.

## Contracts

- [`contracts/mission-write`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/mission-write) —
  the write routes and every row form, request and stored.
- [`contracts/mission-status`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/mission-status) —
  the read routes, the history items and the projections.
- [`contracts/service-launch`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/service-launch) —
  the handshake, health and shutdown, the endpoint file and `LAUNCHER.md`, shared by both services.

`contracts/tools/bundle.py` resolves each module to a single self-contained OpenAPI file; the docs site publishes
those files byte for byte (CI compares digests), so the reference pages always match the resolver output.

## API reference

- [mission-write API reference](/reference/api/mission-write/) — the write contract, from the bundle, with the raw
  `openapi.yaml` and its sha256 available for download.
- [mission-status API reference](/reference/api/mission-status/) — the read contract. The service serves every route
  of it ([Routes](/guides/running-the-service/#routes)).
- [service-launch API reference](/reference/api/service-launch/) — the handshake, health and shutdown both services
  serve.

**The references are released** since `v13.0.0`, the first final tag of the one `v*` release line. Until it
existed, no tag meant no released contract for a consumer to pin, and a release candidate (`v13.0.0-rc.N`) did not
count. The flip rule (#194): the release pull request of `v13.0.0` set `released: true` for every spec in `site/astro.config.mjs`
(the three of `mission-status`, `mission-write` and `service-launch`). The pages follow `main`'s contracts,
not a tag: their `info.version` shows whether that is a release (`13.0.0`) or the development version between tags
(`-SNAPSHOT`). Pin a release from its `contract-bundles` asset. The same rule is recorded in
[Service protocol and releases](/guides/service-protocol-and-releases/).
