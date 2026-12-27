---
title: API & Contracts
description: The consumable surface of Events — the OpenAPI contracts, the service APIs, the CloudEvents convention, state names and the versioning policy.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: API
kind: Hub
okf_version: "0.2"
---

# API & Contracts

This section is the surface a **consumer** depends on: what the services accept and serve, how a row is stored and
ordered, and what a version number promises.

The normative contracts are the OpenAPI modules under
[`contracts/`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/README.md), each with its
`CHANGELOG.md`. These pages explain and link to them; where a page summarises a contract, the contract governs.

## Pages

- [Service APIs](/api/services/) — the write service and the read service, their three contract modules
  (`mission-write`, `mission-status`, `service-launch`) and their OpenAPI reference pages.
- [The envelope](/api/envelope/) — the stored row, and the CloudEvents 1.0 envelope it can be written in, a
  convention of the contract with its type registry.
- [State names](/api/lane-vocabulary/) — the open `StateName` a work package's state is recorded as, and the lane
  names of 12.x.
- [Versioning & compatibility](/api/versioning-and-compatibility/) — the one lockstep version of the contracts,
  what makes a change major, and what a client may rely on.

## The operations a consumer uses

| Operation | Contract and client | When |
|---|---|---|
| Record rows | `mission-write`, `openkitty_events_mission_write_client` | a work package moves, is annotated or a fact is recorded; a Mission-level row |
| Read records and projections | `mission-status`, `openkitty_events_mission_status_client` | the state of a Mission or work package, its history, the change stream |
| Find, check and stop a service | `service-launch`, `openkitty_events_service_launch_client` | the launcher, or any client before its first call |

See [the Python client of the services](/guides/python-client/). The Python Events domain package retired in 13.0.0
(#436); `COMPATIBILITY.md` says what replaced each of its parts.
