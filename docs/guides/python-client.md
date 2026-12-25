---
title: Python client of the services
description: 'Install the Python client each service-v* release publishes for the mission-status and mission-write contracts: pin, verify, install offline, call the service.'
doc_status: active
updated: 2026-12-25T00:00:00Z
type: Guide
kind: How-To
related:
  - guides/service-protocol-and-releases
  - adr/0002-events-domain-owns-its-services
  - adr/0003-gradle-build-and-service-release-line
---

# Python client of the services

Each `service-v*` release publishes a Python client generated from each service contract
(#388, the Operator's decision of 2026-12-24,
[ADR-0002](../adr/0002-events-domain-owns-its-services.md) amended on that date). Core installs
them in place of its own client shapes. Any other Python consumer can use them too.

| Contract | Wheel | Distribution | Import package |
|---|---|---|---|
| `mission-status` (the read service) | `openkitty_events_mission_status_client-<version>-py3-none-any.whl` | `openkitty-events-mission-status-client` | `openkitty_events_mission_status_client` |
| `mission-write` (the write service, `command-cli`) | `openkitty_events_mission_write_client-<version>-py3-none-any.whl` | `openkitty-events-mission-write-client` | `openkitty_events_mission_write_client` |

- **Version.** A wheel carries its contract's released `info.version` in PEP 440 form, not the
  service release's version: `1.0.2` stays `1.0.2`, and `-rc.N`, `-alpha.N` and `-beta.N` are
  `rcN`, `aN` and `bN`. A service release never ships a `-SNAPSHOT` contract (Operator decision of
  2026-12-24, "Finalise contracts on release"): its gate refuses one with `SNAPSHOT_RELEASE_REFUSED`
  before anything is built, so every release pull request gives each contract a release version
  (a `-rc.N` candidate until the Operator finalises the contract). Only the wheels CI builds on
  pull requests and `main` carry a snapshot's `.dev0` version, and those are never published. The
  asset list of a release (`scripts/release/service-release-assets.sh --list-assets <ver>` at its
  tag) names both.
- **Identity.** A client is identified by the service release tag and the wheel's sha256
  (`SHA256SUMS`, the attestation), not by its file name. The bytes depend on the contract and also
  on the generator pin, the template patch and model view in `contracts/build.gradle`, the
  generator options, the packer and `LICENSE`. A contract unchanged since the last release keeps
  its version, so a later release can ship a wheel with different bytes under the same name when
  that toolchain changed. Pin by sha256, and when the pin moves, reinstall
  (`pip install --force-reinstall`, or a fresh virtual environment): pip may keep an installed
  wheel whose name and version have not changed. Within one commit the build is reproducible: CI
  generates and packs the wheels twice on Linux and requires the same bytes, and two development
  machines gave the same bytes too. That is not guaranteed across generator versions.
- **Python 3.10 or later.** The runtime requirements are `urllib3`, `python-dateutil`, `pydantic`
  and `typing-extensions`. The hashed pins below are compiled for CPython 3.12 on x86_64 manylinux only.
- **No package index lists them, and they are never on PyPI.** The release asset is the
  distribution. Each wheel has its `.sha256` beside it, a line in `SHA256SUMS`, and a
  build-provenance attestation like every other asset
  ([ADR-0003](../adr/0003-gradle-build-and-service-release-line.md), "Release assets").

## Pin and install

Pin the release tag and the wheel's sha256, as core pins the binaries. Then verify the download:

```bash
tag=service-v0.2.0-rc.1
wheel=openkitty_events_mission_write_client-1.0.2rc1-py3-none-any.whl  # mission-write 1.0.2-rc.1
gh release download "$tag" --repo open-kitty/spec-kitty-events --pattern "$wheel" --pattern "$wheel.sha256"
sha256sum --check "$wheel.sha256"
gh attestation verify "$wheel" --repo open-kitty/spec-kitty-events \
  --signer-workflow open-kitty/spec-kitty-events/.github/workflows/service-release.yml --source-ref "refs/tags/$tag"
```

`pip install ./$wheel` resolves the four runtime requirements from an index, unpinned. To pin
them too, install the set CI checks the wheels with first: `scripts/ci/python-client/requirements.txt`
at the release's tag, hashed and compiled for CPython 3.12 on x86_64 manylinux (what CI runs). On
another interpreter or platform its hashes may not match the wheels pip picks: compile your own
pins there (for example with `uv pip compile --generate-hashes`). Then install the wheel without an
index:

```bash
pip install --require-hashes --only-binary :all: -r requirements.txt
pip install --no-index "./$wheel"
```

An enum value the client does not know, such as a refusal code or a ledger state a later
contract version adds, is kept as written, never refused: `MissionOverview.from_dict({...,
"ledger": "archived"}).ledger` is `"archived"`. The contract asks clients for that tolerance
(`LedgerState`: "a consumer that meets another value treats it as unknown and does not fail"), and
Events reads an unknown value the same way. Compare such a field with the values you know, and
treat any other as unknown. The client checks no enum at all, so it does not refuse a wrong value
either: the service is the authority on what it sends and accepts.

A member the client does not know is never refused either. Where the contract leaves a schema open,
it is kept in the model's `additional_properties`; where the contract closes it
(`additionalProperties: false`, as on every response object), it is dropped when the answer is
decoded.

## Call the write service

The write service publishes its port and bearer token in `endpoint.json` in the state directory
its launcher names with `--state-dir` (`contracts/mission-write/LAUNCHER.md`; Core's launcher names
`<git common dir>/spec-kitty-write-service`). Operations that change state take the
`Spec-Kitty-Write-Protocol` header as their first argument after the path parameters:

```python
import json

import openkitty_events_mission_write_client as client
from openkitty_events_mission_write_client.models.transition_unit import TransitionUnit

endpoint = json.load(open("<state directory>/endpoint.json"))
# Each transition row carries the definition it was made under (Events 13); a row without one is refused.
configuration = client.Configuration(
    host=f"http://127.0.0.1:{endpoint['port']}/api/v1", access_token=endpoint["token"]
)
with client.ApiClient(configuration) as api_client:
    handshake = client.ServiceApi(api_client).handshake()
    unit = TransitionUnit.from_dict({"wpId": "WP01", "rows": [...], "context": {...}})
    ack = client.WorkPackagesApi(api_client).record_work_package_transition(mission_id, 1, unit)
```

**Removed (#404):** `RequestContext` is `actor` and `mission_directory` (`missionDirectory` on the
wire), the Mission directory relative to the root the service was started on. `RequestContext.write_surface`
(`writeSurface`, and its `WriteSurface` enum class), `RequestContext.destination_ref` (`destinationRef`),
`RequestContext.checkout` and `DurabilityAck.status_commit` (`statusCommit`) are gone from the contract
and so from the mission-write client ([#404](https://github.com/open-kitty/spec-kitty-events/issues/404)):
the service models no Git commit or publication. A `TRANSITION_REJECTED` refusal (409, `type`
`urn:spec-kitty:write-refusal:stale_from_lane`) means the record moved on since you read it: re-read
it and decide again; never retry the same row.

A refusal raises `client.ApiException` (a subclass per status, such as `ConflictException`); its
`body` is the `WriteRefusal` problem document, which `WriteRefusal.from_json(error.body)` decodes.
Its `code` is a plain string, one of the codes the contract lists for `WriteRefusal.code`.

`DurabilityAck.fsynced` is typed `StrictBool`. The contract fixes it to `true` (`const: true`), but
the client does not check that constant: it checks only that the value is a boolean.

## Call the read service

```python
import openkitty_events_mission_status_client as client

with client.ApiClient(client.Configuration(host="http://127.0.0.1:8787/api/v1")) as api_client:
    missions = client.MissionsApi(api_client)
    page = missions.list_missions()
    history = missions.get_work_package_history(
        mission_id=mission_id,
        mission_directory="kitty-specs/042-research-inquiry-01JRSRCH",
        wp_id="WP01",
    )
    rows = [record.actual_instance for record in history.records]
```

The per-Mission routes (`get_mission_history`, `get_work_package_history`, and `stream_events` with a
`mission_id`) take `mission_directory`, second after `mission_id`, so pass arguments by keyword. What
it names, and the form it must have, is the contract's `missionDirectory` parameter and its
`MissionDirectory` schema (`contracts/mission-status/parameters/MissionDirectory.yaml`, and
`EventsMissionDirectory.yaml` for the stream); the generated method's docstring carries the
parameter's description. The client requires the argument on the
history routes; a request without it, or with a value not of the form, is answered 400 with a
`MissionDirectoryRefusal` whose `code` is `invalid_mission_directory`. On a Mission overview,
`transition_count` and `last_transition_event_id` count and name lane-transition rows only, and
every member read from the log is `None` unless `ledger` is `read`.

A work package's history holds lane-transition rows and operational facts, so each record is a
`oneOf` wrapper: `actual_instance` is a `HistoryTransitionRecord` or one of the four fact records
(`AdmissionFactRecord`, `ContributionBoundaryFactRecord`, `LandingFactRecord`,
`ProgressionOutcomeFactRecord`). The event stream (`EventsApi.stream_events`) answers
`text/event-stream`; read it as server-sent events and decode each event's data with the model its
`event` names (`TransitionEvent`, `OperationalFactEvent` and so on).

## Type names

Every object schema with a title is one class named after that title, in both clients:
`EventRow`, `RequestContext` and `DefinitionReference` in the write client, `Actor`,
`HistoryTransitionRecord`, `StreamCursor` and `LandingPayload` in the read client, and so on. No
class name is numbered (Core's request, #388): a numbered name such as `EventRow1` could stand for
another type after a contract change, and a consumer importing it would break silently. A schema
without a title is named after its place (`WorkPackageHistoryRecordsInner`,
`OperationalFactRowActor`), which changes only when that place does.

The same title can occur many times in a bundle, with the `description` or `x-source` its `$ref`
gives it at each place; all those occurrences are one type, as they are on the wire. Two
occurrences that differ in anything else would be two types under one name, so the build fails on
them (see below) until the contract gives one of them a distinct title.

## How the wheels are made

- **Generation.** `./gradlew :contracts:pythonClient_<module> -PoutDir=<dir>` generates the
  client from `<dir>/bundle/<module>/openapi.yaml`, the bundle `contracts/tools/bundle.py`
  writes and the release ships in `contract-bundles-<ver>.tar.gz`.
- **The model view.** The bundle inlines every schema, and the generator names an inline schema
  by its title only some of the time: it numbers a title it meets in two forms, and which form it
  meets depends on the route by which it reaches the schema, so in this bundle it numbered names
  even where the occurrences were the same (`Actor1`, `HistoryTransitionRecord1`), and it named the
  fact records after their position (`OperationalFactEventRecordOneOf2`). So
  `pythonClientView_<module>` first writes `<dir>/python-client-view/<module>/openapi.json`: the
  bundle with each titled object schema moved to `components/schemas` under its title, once, and
  referenced from every place it occurred. Occurrences that differ only in `description`,
  `examples`, `example` or an `x-` extension are one schema (the first is kept); two that differ in
  anything else fail the task, naming the title and both places. A part of an `allOf` stays inline,
  because the generator drops the nullability of a referenced part's members; a property typed
  `null` alone is written as `const: null`, the same constraint, which the generator can read. The
  view changes nothing a client sends or reads.
- **Generator options.** The generation runs the openapi-generator
  the root build pins (`gradle/libs.versions.toml`) with its `python` generator and the options of
  spec-kitty-charter's Python recipe: `enumUnknownDefaultCase=true`,
  `disallowAdditionalPropertiesIfNotPresent=false` (a member a later minor adds to an open schema is
  kept in `additional_properties`), `hideGenerationTimestamp=true` (the same bundle gives the same files),
  and the normalizer rule `REMOVE_ANYOF_ONEOF_AND_KEEP_PROPERTIES_ONLY=true`. Without that rule,
  `WpWindow` and `WpWindowGap`, which declare their members and add a `oneOf` that only says which
  of them are present, decode none of their members.
- **One template change.** The bundle inlines every enum, so the stock template writes a check
  for each enum property that refuses a value it does not know (`enumUnknownDefaultCase` does
  not change that). It also misreads a boolean `const` (`DurabilityAck.fsynced`) as the string
  `'true'`, so it refuses every real `true` and every acknowledged write fails to decode.
  `contracts/build.gradle` takes the pinned generator's own `python/model_generic.mustache` and
  drops that check, so each enum property keeps its base type (`StrictStr`, `StrictInt`,
  `StrictBool`), which pydantic checks, and an unknown value is kept as written. The build fails if
  the template no longer holds the block it removes exactly once, and the task is redone when the
  generator jar or the block changes.
- **Packing.** `scripts/release/python-client-wheel.py` packs each client with the standard
  library only: sorted entries, fixed times and modes, stored, not deflated. Two generations
  from the same bundle with the same toolchain give the same bytes, and `service.yml` checks
  that on Linux. It refuses a client with
  a model class whose name ends in a digit (`NUMBERED_MODEL_NAME`), and its `verify` reports one in
  a wheel: the check behind the model view's.
- **Checking.** `service.yml`'s `gradle` job installs both wheels offline over the hashed
  requirements and runs `scripts/ci/python-client/check.sh` against the jars it built, on a
  throwaway Events 13 repository: the write client negotiates, writes one transition row with its
  definition, decodes a real refusal and shuts the service down, and the read client lists the
  Mission with that row as its latest transition and finds the row, with its definition, in the work
  package's history read from the Mission directory it names; the same request without
  `missionDirectory` must be refused 400 `invalid_mission_directory`. Each client also decodes an answer with an enum value it does not know (a
  refusal code, a ledger state) and must keep it as written; a client generated with the stock
  template fails both, and fails the write before them. The release's assets script refuses a `-SNAPSHOT`
  contract and runs `python-client-wheel.py verify` on each wheel for the version of the bundle it
  ships with: its file name and version, METADATA and WHEEL, that RECORD is self-consistent, and
  that no class name is numbered. That does not show the wheel was generated from that bundle;
  its provenance rests on the release run's artifacts and attestation.
