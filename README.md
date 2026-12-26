<p align="center"><img src=".github/assets/readme-banner.png" alt="Events: a trustworthy record of what happened. Two bespectacled cats read the paper tape of a brass recording machine." width="100%"></p>

# spec-kitty-events

> [!WARNING]
> **The unreleased package no longer describes the services' wire** (#436, FR-060). From Events 13.0.0 the
> OpenAPI contracts under [`contracts/`](contracts/) are the single source of truth: the services read and write
> JCS ledger lines of the stored rows those contracts define, ordered by `event_id`, and the Python models,
> schemas and fixtures of this package describe the earlier flat rows. Generate a client from the contracts, or
> install the generated clients a service release ships. The package itself retires in 13.0.0
> ([ADR-0011](docs/adr/0011-events-becomes-java-only.md)); this notice goes with it.

**Package Version**: `13.0.0` | **Envelope Schema Version**: `3.0.0` | **Python**: `>=3.10`

The **event contracts** of Spec Kitty: the canonical vocabulary the Spec Kitty CLI and
runtime emit as a Mission moves through its lifecycle — **and the home of the events-domain
services** that read and write those events. This repository is the
event-contract surface of the [Build Kitty](https://github.com/open-kitty/spec-kitty)
product line — the free CLI and its extension surface.

`spec-kitty-events` owns the CloudEvents-shaped **envelope**, the **payload schemas** for
every event family, the pure **reducers** that fold an event stream into state, the packaged
**conformance fixtures**, and the **compatibility policy**. It is a small, dependency-light
Python package with no runtime dependency on the CLI, so any system — a dashboard, an
analytics job, the Events read service — can validate, order and reduce
Spec Kitty events **orthogonally**, without coupling to the CLI's internals.

```mermaid
flowchart LR
  cli["spec-kitty CLI / runtime<br/>(producer)"]
  subgraph repo["This repository — two release lines"]
    pkg["Contract package<br/>(GitHub releases v*)"]
    contracts["contracts/<br/>OpenAPI bundles"]
    read["mission-status-api<br/>read service"]
    write["command-cli<br/>write service"]
  end
  log[("status.events.jsonl<br/>per-mission event log")]
  dash["dashboards / analytics"]

  cli -->|emits per the contract| log
  contracts --> read
  contracts --> write
  write -->|appends — fail-closed<br/>until the write core lands| log
  log -->|read| read
  read -->|status over loopback HTTP| cli
  pkg --> dash
```

## What this package gives you

- **One envelope.** `Event` is the single top-level envelope every family rides in: a
  stable set of context fields (identity, ordering clock, project, schema version) carrying
  an opaque, per-family `payload`.
- **Event families.** Typed Pydantic payload models and event-type constants for mission
  lifecycle, work-package status, review and audit, runtime observation, and semantics and
  analytics. See [Event families](docs/events/README.md).
- **Deterministic reducers.** Pure functions that fold an ordered event stream into a frozen
  state snapshot (work-package lanes, the mission run's record, the mission dossier, …).
- **Conformance fixtures.** Valid/invalid payloads, replay streams and golden reducer
  outputs, shipped in the package so every consumer validates against one corpus.

## Documentation

The documentation site follows the [doc-kitty](https://github.com/open-kitty/doc-kitty)
convention and is published from `main` to
<https://open-kitty.github.io/spec-kitty-events/>. Start at
[`docs/README.md`](docs/README.md):

- [Context](docs/context/README.md) — what the package is and how it is produced and consumed.
- [Event families](docs/events/README.md) — the families grouped by concern.
- [API & Contracts](docs/api/README.md) — the envelope, the Python package, the lane
  vocabulary and the versioning policy.
- [Service APIs](docs/api/services.md) — the read and write services and their `service-v*`
  release line.
- [Architecture](docs/architecture/README.md) — the envelope design, ordering and
  reduction, the journal-versus-volatile durability split, and the services.
- [Glossary](docs/glossary/README.md) · [Decision Records](docs/adr/README.md) ·
  [Guides](docs/guides/README.md) · [Changelog](docs/changelog/README.md)

The durable, governing contracts live in [`contracts/`](contracts/README.md);
[`COMPATIBILITY.md`](COMPATIBILITY.md) is the public compatibility policy and the
authoritative version-and-compatibility reference.

## Services

Two **events-domain services** (Java, under [`service/`](service/README.md)) live here and
ship on their own `service-v*` release line, versioned and released apart from the package
([ADR 0003](docs/adr/0003-gradle-build-and-service-release-line.md),
[ADR 0004](docs/adr/0004-dual-artifact-line.md)). Both are loopback-only: they bind
`127.0.0.1` and answer to no other address.

- **Read: `mission-status-api`** — a read-only HTTP service that reads the Mission ledgers in
  the write service's storage directory and serves what they record (`GET /api/v1/missions`,
  one Mission, one work package and their histories, and the `GET /api/v1/events` change
  stream; see [`service/README.md`](service/README.md)).
  Core's launcher starts it beside the write service, with the same launcher contract
  ([`contracts/service-launch/LAUNCHER.md`](contracts/service-launch/LAUNCHER.md), #434). To start it by hand from a
  checkout, after building the jar against the contract bundle
  ([run from source](https://open-kitty.github.io/spec-kitty-events/guides/running-the-service/#run-from-source)):

  ```bash
  java -jar service/build/libs/mission-status-api.jar serve --root <absolute repository root> --state-dir <absolute state directory>
  ```

  It binds a port the operating system picks and publishes the port and its bearer token in
  `<state-dir>/endpoint.json`; every route takes `Authorization: Bearer <token>`.

  How to run it from a release or from source:
  [Running the Mission Status Read API](https://open-kitty.github.io/spec-kitty-events/guides/running-the-service/);
  details in [`service/README.md`](service/README.md).

- **Write: `command-cli`** — the canonical event writer the CLI's launcher starts, checks
  ready and drives per git common dir; it publishes its port and bearer token in
  `endpoint.json` for the launcher alone. Until the write core lands
  ([#160](https://github.com/open-kitty/spec-kitty-events/issues/160),
  [#161](https://github.com/open-kitty/spec-kitty-events/issues/161)) every write **refuses
  fail-closed**. From a checkout, after building the jar the same way
  (`./gradlew :command-cli:bootJar`):

  ```bash
  java -jar service/command-cli/build/libs/command-cli.jar serve --root <absolute repository root> --state-dir <absolute state directory>
  ```

  Details in [`service/command-cli/README.md`](service/command-cli/README.md) and the
  [write-service protocol](https://open-kitty.github.io/spec-kitty-events/architecture/services/write-service-protocol/).

## Contracts and API reference

The normative contracts for both services live under `contracts/`
([`contracts/mission-status`](contracts/mission-status),
[`contracts/mission-write`](contracts/mission-write)); `contracts/tools/bundle.py` resolves
each module to a single self-contained OpenAPI file, and the docs site renders them with the
raw bundle and its sha256 alongside:

- [mission-status API reference](https://open-kitty.github.io/spec-kitty-events/reference/api/mission-status/) — the read contract, which is wider than the routes the service serves today ([which routes](https://open-kitty.github.io/spec-kitty-events/guides/running-the-service/#routes)).
- [mission-write API reference](https://open-kitty.github.io/spec-kitty-events/reference/api/mission-write/) — the write service's endpoints.
- [Service APIs](https://open-kitty.github.io/spec-kitty-events/api/services/) — the hub for both.
- [Event envelope schema](https://open-kitty.github.io/spec-kitty-events/api/envelope/event-envelope/) — the normative envelope the Python payloads ride in.

## Installation

Pin a **released version** (a `v<version>` tag), not a mainline commit — a package version
is frozen only when it is tagged, so `main` may still move an unreleased version
([versioning policy](contracts/versioning-and-compatibility.md)).

From a GitHub release. Pin an explicit version: replace `<version>` below with a released
version from the [Releases](https://github.com/open-kitty/spec-kitty-events/releases) page
(`main` can declare a version that is not released yet), and see
[`COMPATIBILITY.md`](COMPATIBILITY.md) for what a major bump means. The package is no longer
published to PyPI (#339); each `v<version>` release carries the wheel and sdist, a `SHA256SUMS`
and build provenance:

```bash
pip install "spec-kitty-events @ https://github.com/open-kitty/spec-kitty-events/releases/download/v<version>/spec_kitty_events-<version>-py3-none-any.whl"
# with conformance-validation support:
pip install "spec-kitty-events[conformance] @ https://github.com/open-kitty/spec-kitty-events/releases/download/v<version>/spec_kitty_events-<version>-py3-none-any.whl"
```

The same release files are also served from the open-kitty package index. Its dependencies
(pydantic and the like) still come from PyPI, so add the index rather than replace PyPI, and keep
the exact pin: PyPI still holds the earlier releases under the same name.

```bash
pip install --extra-index-url https://open-kitty.github.io/spec-kitty/simple/ "spec-kitty-events==<version>"
```

With [uv](https://docs.astral.sh/uv/), install the exact versions pinned by the committed
`uv.lock` — what CI and `make test-fast` / `make test-full` resolve against:

```bash
uv sync --locked --extra dev --extra conformance
```

## Quick start

### Emit a canonical envelope

```python
import uuid
from datetime import datetime, timezone

from spec_kitty_events import Event

event = Event(
    event_id="01ARZ3NDEKTSV4RRFFQ69G5FAV",
    event_type="WPStatusChanged",
    aggregate_id="mission/WP01",
    payload={
        "mission_slug": "mission-001",
        "wp_id": "WP01",
        "from_lane": "planned",
        "to_lane": "claimed",
        "actor": "ci-bot",
        "execution_mode": "worktree",
    },
    timestamp=datetime.now(timezone.utc),
    build_id="build-2026-04-05",
    node_id="runner-01",
    lamport_clock=1,
    project_uuid=uuid.uuid4(),
    correlation_id="01ARZ3NDEKTSV4RRFFQ69G5FAV",
    schema_version="3.0.0",
)
```

### Validate a payload against the canonical contract

```python
from spec_kitty_events.conformance import validate_event

result = validate_event(event.payload, "WPStatusChanged")
assert result.valid
```

More, including reducing a stream into state, is in
[API & Contracts](docs/api/README.md).

## Versioning: two release lines

The repository releases on **two independent lines**:

- The **package line** — `v*` tags, published as GitHub releases — carries the Python contract package (current
  version at the top of this file). Two version numbers move independently on it: the
  **package version** (contract behaviour) and the on-wire envelope `schema_version`
  (`3.0.0`, held stable across package majors).
- The **service line** — `service-v*` tags, current release `service-v0.1.0-rc.2` — ships
  the events-domain services as attested native binaries and JVM jars with the contract
  bundles attached. See
  [service protocol and releases](docs/guides/service-protocol-and-releases.md).

A change is major if it flips the accept/reject boundary for any producer or consumer. The
rules and the required artifacts on a bump are in
[`contracts/versioning-and-compatibility.md`](contracts/versioning-and-compatibility.md).

## Development

```bash
make test-fast     # implementer blast-radius baseline
make test-full     # whole suite with coverage (ci.yml's `suite` runs it)
uv run pytest --pyargs spec_kitty_events.conformance   # packaged conformance gate — every PR
ruff check . && ruff format --check .                  # lint
make test-java     # the Java binding check alone (JDK 25, provisioned if absent)
make test-gradle   # the whole Gradle build — ./gradlew verifyAll over the binding, the services and the contracts
```

The Gradle build is `./gradlew verifyAll` (run through [`scripts/verify_all.sh`](scripts/verify_all.sh),
which stages the contract bundle); it needs JDK 25, which
[`scripts/ensure_jdk25.sh`](scripts/ensure_jdk25.sh) finds or provisions.

See [`AGENTS.md`](AGENTS.md) for the programme process and
[`docs/guides/contributing.md`](docs/guides/contributing.md).

## License

[MIT](LICENSE) © 2026 Open Kitty Community and contributors.
