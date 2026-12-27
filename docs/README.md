---
title: spec-kitty-events documentation
description: Documentation home for Events — the OpenAPI contracts, the write and read services that implement them, and the Python clients generated from them.
doc_status: active
updated: 2026-12-27T00:00:00Z
kind: Hub
okf_version: "0.2"
---

# spec-kitty-events documentation

`spec-kitty-events` is the **Events domain** of Spec Kitty. It records what happened to a Mission and its work
packages, keeps those records, and serves them back with factual projections. It is the event surface of the
[Build Kitty](/context/#the-build-kitty-product-line) product line, the free Spec Kitty CLI and its extension
surface.

From 13.0.0 the repository holds three things
([ADR-0011](/adr/0011-events-becomes-java-only/)):

- **The OpenAPI contracts** under
  [`contracts/`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/README.md), the single source of
  truth: `mission-write` (the write routes and every row form), `mission-status` (the read routes and projections)
  and `service-launch` (the handshake, health and shutdown both services serve).
- **The two services** that implement them: the write service `command-cli` and the read service
  `mission-status-api`, in Java, loopback-only.
- **The generated Python clients**, one wheel per contract, which Core and any other consumer use to talk to the
  services.

Spec Kitty Core **writes** through the write service and **reads** through the read service. It imports nothing
of Events': it couples to the published contracts, never to the services' internals, and the services couple to
nothing of Core's. [How Events sits beside Core](/context/system-context/).

The Python Events domain package that earlier releases shipped (models, schemas, conformance fixtures, reducers and
an upcaster) retired in 13.0.0;
[`COMPATIBILITY.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/COMPATIBILITY.md) lists every break
and its reason.

This tree follows the [doc-kitty](https://github.com/open-kitty/doc-kitty) convention: each
section's `README.md` is its index and carries frontmatter, and the sections are registered
in [`_meta/sections.yaml`](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/_meta/sections.yaml).

## Start here

- **New to Events?** Read [Context](/context/) for what it is, where it sits, and the
  writer → service → reader model.
- **Calling the services?** [API & Contracts](/api/) introduces the contracts and the
  [Service APIs](/api/services/) their reference pages;
  [the Python client of the services](/guides/python-client/) is how to install and use the generated clients.
- **Running the services?** [Running the Mission Status Read API](/guides/running-the-service/) and
  [service protocol and releases](/guides/service-protocol-and-releases/).
- **Upgrading from 12.x?** Read the 13.0.0 section of `COMPATIBILITY.md` first, then
  [Missions in flight](/guides/python-client/#missions-in-flight-at-the-upgrade).

## Sections

| Section | What it holds |
|---|---|
| [Context](/context/) | What Events is, the Build Kitty line, and who writes and reads the records. |
| [API & Contracts](/api/) | The contracts, the service APIs, the CloudEvents convention, state names and the versioning policy. |
| [Architecture](/architecture/) | The record order and projections, the services, the CloudEvents convention and the scenario suite. |
| [Glossary](/glossary/) | The vocabulary of the contracts and the services. |
| [Decision Records](/adr/) | Architectural decisions, numbered `NNNN-title`. |
| [Guides](/guides/) | How to contribute, build the docsite, run, call and release the services. |
| [Changelog](/changelog/) | Dated pages for notable changes, newest first. |

## Do not publish event ledgers

The services record what a writer sends and serve it as sent: host paths, account names and anything else in a row
are neither stripped nor redacted, and the authority sources a row names are identifiable. Treat the storage
directory, and everything the read service serves from it, as private to the machine and the people who run it
([ADR-0012](/adr/0012-events-13-wire-semantics-record-order-and-factual-projections/), D-1).

## Authoritative sources outside this tree

The docs explain and link; the normative contract lives in the repository:

- The contracts: [`contracts/`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/README.md), with
  each module's `CHANGELOG.md`.
- The versioning policy:
  [`contracts/versioning-and-compatibility.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/versioning-and-compatibility.md).
- Every break of a release and its reason:
  [`COMPATIBILITY.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/COMPATIBILITY.md).
- The full release history: [`CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/CHANGELOG.md)
  and [`service/CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/CHANGELOG.md).
- The services: [`service/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/README.md)
  and [`service/command-cli/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/command-cli/README.md).
