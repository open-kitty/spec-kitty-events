---
title: Services overview
description: The write and read services at C4 levels 1 and 2, their modules, the onion layering the ArchUnit tests enforce, and where the code came from.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: Architecture
kind: Explanation
---

# Services overview

> **Where this code lives.** The code described here lives in this repository, under
> [`service/`](https://github.com/open-kitty/spec-kitty-events/tree/main/service) and
> [`contracts/`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts), imported from core at
> `512567eee71e31bb39f580c4f7acf8b865e9d1b2` with its history
> ([ADR-0002](../../adr/0002-events-domain-owns-its-services.md)). Core's counterpart record is ADR 2026-10-29-1,
> [the events domain and its Java services live in spec-kitty-events](https://github.com/open-kitty/spec-kitty/blob/main/docs/adr/4.x/2026-10-29-1-the-events-domain-and-its-java-services-live-in-spec-kitty-events.md).

Events has two services, one per side of a CQRS split ([read-write split](./read-write-split.md)), and from 13.0.0
they are its only implementation ([ADR-0011](../../adr/0011-events-becomes-java-only.md)):

- **The write service** (`command-cli`) validates each request against
  [`contracts/mission-write`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/mission-write),
  mints every `event_id` and appends JCS lines under the ledger's own lock
  ([`service/command-cli/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/command-cli/README.md),
  [write-service protocol](./write-service-protocol.md)). It checks the record only (form and continuity) and runs
  no lane machine, guard, claim rule or dependency gate (#380). Charter defines which moves are allowed and who may make them, and Core executes those definitions and evaluates the guards they declare (spec C-008).
- **The read service** (`mission-status-api`) serves the stored lines and the factual projections of
  [`contracts/mission-status`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/mission-status)
  ([`service/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/README.md)).

Both serve the handshake, health and shutdown of
[`contracts/service-launch`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts/service-launch) and
run the shared launcher module.

## C4 level 1: context

```mermaid
flowchart LR
  core["Spec Kitty Core<br/>(launcher + generated clients)"]
  ui["Other readers<br/>(dashboards, desktop)"]
  write["command-cli<br/>write service, one per repository"]
  read["mission-status-api<br/>read service, one per repository"]
  ledgers[("ledgers<br/>in the services' storage")]
  core -->|"starts, writes (loopback HTTP + bearer)"| write
  core -->|"starts, reads (loopback HTTP + bearer)"| read
  ui -->|"reads (loopback HTTP + bearer)"| read
  write -->|appends| ledgers
  read -->|reads| ledgers
```

Core's launcher starts one instance of each per repository, on its main working tree, each with its own state
directory and the same storage directory
([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md)).

## C4 level 2: containers

```mermaid
flowchart TB
  subgraph build["One Gradle build (this repository)"]
    contracts["contracts/<br/>mission-write, mission-status, service-launch<br/>(OpenAPI 3.1)"]
    msa["mission-status-api<br/>read deployable"]
    cmd["command-cli<br/>write deployable"]
    launcher["service-launcher<br/>(library)"]
    dm["domain-model<br/>(library: wire, fold)"]
    el["event-log<br/>(library: lock, append)"]
  end
  msa --> el --> dm
  msa --> dm
  cmd --> el
  cmd --> dm
  msa --> launcher
  cmd --> launcher
  contracts -. constrains .-> msa
  contracts -. constrains .-> cmd
```

| Container | What it is |
|---|---|
| `mission-status-api` (`service/`) | The read deployable: Spring Boot 4 (Spring MVC on virtual threads), Java 25, a GraalVM native binary for three targets (no macOS since ADR-0009) plus a JVM jar. |
| `command-cli` (`service/command-cli/`) | The write deployable, built the same way. |
| `service-launcher` (`service/launcher/`) | The launcher contract both services run: the command line, the state directory and its binding, the single-instance lock, the endpoint file, the drain, the idle watch and the exit codes (#434). |
| `domain-model` (`service/domain-model/`) | What both services share, with no I/O: the wire (I-JSON reading, RFC 8785 writing, `StoredLine`, `EventIds`) and the one fold (`LineDecoder`, `LedgerFold`, F0–F14). `DomainModelBoundaryTest` holds it to the JDK. |
| `event-log` (`service/event-log/`) | The ledger file mechanics: the line splitter, the ledger lock (`LedgerLocks`) and the appender (`StatusLogAppender`, `LockedStatusLogSession`). |
| contracts (`contracts/`) | The three OpenAPI modules, at one lockstep version, and the CloudEvents convention. |

## Onion layering

```mermaid
flowchart LR
  adapters["adapters<br/>adapter.in.http · adapter.out.filesystem"] --> app["application<br/>application.query + ports"] --> domain["domain<br/>domain.readmodel · domain-model"]
```

Dependencies point inward only. The domain is pure, the application holds the query services and their ports, and
the adapters hold HTTP in and the file system out. The read service's package layout:

- `domain.readmodel` (`overview`, `paging`, `cursor`), over the `domain-model` library.
- `application.query` (`MissionStatusQueryService`, `ProjectionCache`, `stream`), with
  `application.query.port.in` and `application.query.port.out` holding interfaces only.
  `application.command` is reserved and empty.
- `adapter.in.http`, `adapter.out.filesystem` (with its `codec`), and `config`.

### The rules, and the tests that enforce them

[`ArchitectureRulesTest`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/src/test/java/org/speckitty/missionstatus/architecture/ArchitectureRulesTest.java)
runs the fourteen rules defined in
[`ArchitectureRules`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/src/test/java/org/speckitty/missionstatus/architecture/ArchitectureRules.java).
It also fails when the number of rules run differs from the number defined, and every rule
has a positive control in `ArchitectureControlsTest`. The rule texts, shortened:

1. The domain is free of frameworks, JSON, file APIs and concurrency, and creates no thread.
2. The application depends only on itself, the domain and the JDK, and creates no thread
   (the executor is injected).
3. `adapter.in.http` reaches, among project packages, only `application.query.port.in`, the
   domain and itself.
4. `adapter.out.filesystem` reaches only `application.query.port.out`, the domain and itself.
5. No adapter depends on an adapter of the other direction.
6. Nothing outside `config` depends on `config`.
7. File APIs are used only in `adapter.out.filesystem` (not its codec) and in `event-log`'s
   `adapter.out.ledger`.
8. JSON libraries and Spring are used only in adapters and `config`.
9. Contract DTO packages are used only in `adapter.in.http`.
10. No `ProcessBuilder` and no `Runtime.exec`.
11. The port-level conformance subset is source-neutral (a test-scope rule).
12. The codec is pure decoding: no file API, used only by `adapter.out.filesystem` and test
    support.
13. A class directly in a query port package is an interface.
14. Nothing in `application.query` depends on `application.command`.

The libraries carry their own boundary tests, because they build on their own:

- [`DomainModelBoundaryTest`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/domain-model/src/test/java/org/speckitty/missionstatus/architecture/DomainModelBoundaryTest.java):
  `domain-model` depends only on itself and the rule 1b JDK packages.
- [`EventLogBoundaryTest`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/event-log/src/test/java/org/speckitty/missionstatus/architecture/EventLogBoundaryTest.java):
  each package of `event-log` is held to its own allowlist, and the module to its packages.
- The write service's `AuthorityPurityTest` keeps `domain.authority` free of I/O and frameworks, and
  `WriteOwnershipRulesTest` and the launcher's `LauncherBoundaryTest` say which package may write which file.
