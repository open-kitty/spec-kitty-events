<p align="center"><img src=".github/assets/readme-banner.png" alt="Events: a trustworthy record of what happened. Two bespectacled cats read the paper tape of a brass recording machine." width="100%"></p>

# spec-kitty-events

The **Events domain** of Spec Kitty: the services that record and serve what happened to a Mission and its work
packages, the **OpenAPI contracts** they implement, and the **Python clients** generated from those contracts. This
repository is the event surface of the [Build Kitty](https://github.com/open-kitty/spec-kitty) product line.

From Events 13.0.0 the OpenAPI contracts under [`contracts/`](contracts/README.md) are the single source of truth
([ADR-0011](docs/adr/0011-events-becomes-java-only.md)). The services store each row as one JCS ledger line of the
stored form those contracts define, ordered by the `event_id` they mint, and serve the rows as stored and the factual
projections folded from them. The Python Events domain package that earlier releases shipped (Pydantic models,
generated schemas, conformance fixtures, reducers and an upcaster) is retired, and so are the Java binding and the
upcasters; [`COMPATIBILITY.md`](COMPATIBILITY.md) lists each break and its reason.

```mermaid
flowchart LR
  core["Spec Kitty Core<br/>(writer and reader)"]
  subgraph repo["This repository"]
    contracts["contracts/<br/>OpenAPI modules"]
    clients["generated Python clients"]
    read["mission-status-api<br/>read service"]
    write["command-cli<br/>write service"]
  end
  ledgers[("Mission ledgers<br/>in the services' storage")]

  contracts --> clients
  contracts --> read
  contracts --> write
  core -->|writes through a client| write
  write -->|appends JCS lines| ledgers
  ledgers -->|read| read
  read -->|state and history through a client| core
```

## What this repository gives you

- **The contracts.** Three OpenAPI modules, `mission-write` (the write routes and every row form, request and
  stored), `mission-status` (the read routes, the history and the projections) and `service-launch` (the launcher
  contract both services run under), each released at one lockstep version
  ([versioning policy](contracts/versioning-and-compatibility.md)).
- **The services.** The write service records rows and refuses a malformed one; the read service serves what the
  ledgers record. Both are Java 25, ship as native binaries and a JVM jar, and listen on loopback only.
- **The generated clients.** Each service release carries one Python client wheel per contract module, generated
  from its bundle ([Python client of the services](docs/guides/python-client.md)).
- **The CloudEvents convention.** [`contracts/cloudevents/`](contracts/cloudevents/) holds the CloudEvents 1.0
  envelope of a stored row and the type registry of the 36 stored row forms
  ([ADR-0001](docs/adr/0001-cloudevents-envelope.md), amended). No route speaks CloudEvents.

## Services

Two services under [`service/`](service/README.md) implement the contracts. Both are loopback-only (they bind
`127.0.0.1` and answer to no other address), take a bearer token on every route, and are started by Core's launcher
with one command line and one launcher contract
([`contracts/service-launch/LAUNCHER.md`](contracts/service-launch/LAUNCHER.md)). Both keep to the record: they
judge no lifecycle, legality or readiness. Charter defines which moves are allowed and who may make them, and Core
executes those definitions and evaluates the guards they declare (spec C-008 of Mission `events-13-full-cut-01MASNQX`).

- **Write: `command-cli`** ([`service/command-cli/README.md`](service/command-cli/README.md)) validates each request
  against `mission-write`, mints every row's `event_id` and appends the rows as JCS lines to the Mission's ledgers in
  its storage directory, under the ledger's own lock. It records any row that continues the record; a keyed retry is
  decided from the ledger. It runs no git and commits nothing.
- **Read: `mission-status-api`** ([`service/README.md`](service/README.md)) reads those ledgers and serves what they
  record: the Mission overviews, one Mission, one work package, the histories (the stored lines, in `event_id`
  order, unredacted) and a change stream that resumes from an `event_id`. It never writes.

From a checkout, after building the jars against the contract bundle
([run from source](https://open-kitty.github.io/spec-kitty-events/guides/running-the-service/#run-from-source)):

```bash
java -jar service/command-cli/build/libs/command-cli.jar serve --root <absolute repository root> --state-dir <absolute state directory> --storage-dir <absolute ledger directory>
java -jar service/build/libs/mission-status-api.jar serve --root <absolute repository root> --state-dir <another absolute state directory> --storage-dir <the same ledger directory>
```

Each publishes its port and bearer token in `<state-dir>/endpoint.json`. The ledgers record what writers send,
host values included, unredacted: **do not publish event ledgers**, or what the read service serves from them.

## Contracts and API reference

The normative contracts live under `contracts/` ([`contracts/README.md`](contracts/README.md));
`contracts/tools/bundle.py` resolves each module to a single self-contained OpenAPI file, and the docs site renders
them with the raw bundle and its sha256 alongside:

- [mission-status API reference](https://open-kitty.github.io/spec-kitty-events/reference/api/mission-status/) — the read contract.
- [mission-write API reference](https://open-kitty.github.io/spec-kitty-events/reference/api/mission-write/) — the write contract.
- [service-launch API reference](https://open-kitty.github.io/spec-kitty-events/reference/api/service-launch/) — the handshake, health and shutdown both services serve.
- [Service APIs](https://open-kitty.github.io/spec-kitty-events/api/services/) — the hub for all three.
- [The envelope](https://open-kitty.github.io/spec-kitty-events/api/envelope/) — the CloudEvents convention and its schema.

## Installation

Consumers install what a release ships, pinned by tag and sha256: the services (a native binary per platform, or
the JVM jar on Java 25), the contract bundles and the three generated Python client wheels. See
[service protocol and releases](docs/guides/service-protocol-and-releases.md) for the assets and
[Running the Mission Status Read API](https://open-kitty.github.io/spec-kitty-events/guides/running-the-service/)
for running a service. No Python Events domain package is published from 13.0.0; earlier releases of it stay where
they were published.

## Documentation

The documentation site follows the [doc-kitty](https://github.com/open-kitty/doc-kitty)
convention and is published from `main` to
<https://open-kitty.github.io/spec-kitty-events/>. Start at
[`docs/README.md`](docs/README.md): [Context](docs/context/README.md),
[API & Contracts](docs/api/README.md), [Service APIs](docs/api/services.md),
[Architecture](docs/architecture/README.md), [Glossary](docs/glossary/README.md),
[Decision Records](docs/adr/README.md), [Guides](docs/guides/README.md) and
[Changelog](docs/changelog/README.md).

## Development

The Python in this repository is development tooling: the contract tools under `contracts/tools/`, the docs,
changelog and release scripts under `scripts/`, and their tests.

```bash
make test-fast     # the tooling tests (implementer blast-radius baseline)
make test-full     # everything ci.yml's `suite` runs: tooling tests on 3.10 and the default Python, lint, Gradle
ruff check . && ruff format --check .                  # lint
make test-gradle   # the whole Gradle build: ./gradlew verifyAll over the services, the contracts and the @jvm scenarios
./gradlew scenarios                                    # the @jvm BDD scenarios alone (what `acceptance` runs)
```

The Gradle build is `./gradlew verifyAll` (run through [`scripts/verify_all.sh`](scripts/verify_all.sh),
which stages the contract bundle); it needs JDK 25, which
[`scripts/ensure_jdk25.sh`](scripts/ensure_jdk25.sh) finds or provisions.

See [`AGENTS.md`](AGENTS.md) for the programme process and
[`docs/guides/contributing.md`](docs/guides/contributing.md).

## License

[EUPL-1.2](LICENSE) or later © 2026 Open Kitty Community and contributors.

Releases made before the switch to the EUPL-1.2 remain available under the [MIT License](LICENSE-MIT).
Files the tools generate or copy into your project may be used on any terms, and some components keep
their own licences; [NOTICE](NOTICE) says which. Contributions are signed off under the [DCO](DCO).
