---
title: Python client of the services
description: 'Install the Python client each service-v* release publishes for the mission-status and mission-write contracts: pin, verify, install offline, call the service.'
doc_status: active
updated: 2026-12-26T00:00:00Z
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
| `service-launch` (both services' handshake, health and shutdown, #436) | `openkitty_events_service_launch_client-<version>-py3-none-any.whl` | `openkitty-events-service-launch-client` | `openkitty_events_service_launch_client` |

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

## Find, check and stop a service

Both services answer `/handshake`, `/health` and `/shutdown` in the same shapes, which the
`service-launch` contract holds (#436); its client is the launch wheel, and the ledger clients have no
`ServiceApi`. The write service also takes its `Spec-Kitty-Write-Protocol` header on `/shutdown`; the
read service takes none:

```python
import json

import openkitty_events_service_launch_client as launch

endpoint = json.load(open("<state directory>/endpoint.json"))
configuration = launch.Configuration(
    host=f"http://127.0.0.1:{endpoint['port']}/api/v1", access_token=endpoint["token"]
)
with launch.ApiClient(configuration) as api_client:
    service = launch.ServiceApi(api_client)
    handshake = service.handshake()  # instance_id, repository_id, protocol_versions
    assert service.get_health().status == "ready"
    service.shutdown(spec_kitty_write_protocol=2)  # the read service: service.shutdown()
```

## Call the write service

The write service publishes its port and bearer token in `endpoint.json` in the state directory
its launcher names with `--state-dir` (`contracts/service-launch/LAUNCHER.md`; Core's launcher names
`<git common dir>/spec-kitty-write-service`). Operations that change state take the
`Spec-Kitty-Write-Protocol` header as their first argument after the path parameters:

```python
import json

import openkitty_events_mission_write_client as client
from openkitty_events_mission_write_client.models.transition_unit import TransitionUnit

endpoint = json.load(open("<state directory>/endpoint.json"))
# Each transition row carries the definition it was made under (Events 13) and the path's mission_id,
# and no event_id: the service mints it (#418).
configuration = client.Configuration(
    host=f"http://127.0.0.1:{endpoint['port']}/api/v1", access_token=endpoint["token"]
)
with client.ApiClient(configuration) as api_client:
    unit = TransitionUnit.from_dict({"wpId": "WP01", "rows": [...], "context": {"actor": "claude"}})
    ack = client.WorkPackagesApi(api_client).record_work_package_transition(
        mission_id, 2, unit, idempotency_key="<a key for this write>"
    )
    event_id = ack.event_ids[0]  # the id the service minted for the row
```

**Changed (#418).** The mission-write client Core generates from `1.0.2-SNAPSHOT` differs from the #404
one in these points, and nothing else:

- `RequestContext` has `actor` only: `mission_directory` is gone. The Mission is the path's `mission_id`,
  and every row must carry it as `mission_id`.
- `EventRow` and `OperationalFactRow` have no `event_id` field, and the contract refuses a row that carries
  `event_id` or `idempotency_key` (`400 REQUEST_MALFORMED`). Read each row's id from `DurabilityAck.event_ids`
  (per unit for a batch); an operational fact's `lane_event_id` is the id answered for that lane row.
- The five write methods (`record_work_package_transition`, `record_work_package_transition_batch`,
  `record_inner_state_annotation`, `record_operational_fact` and, since #402, `record_mission_rows`) take
  an optional keyword `idempotency_key` (the `Idempotency-Key` header). A retry with the same key and the same rows answers the first
  acknowledgement (`replayed` true, the same `event_ids`, nothing appended); the key with other rows raises a
  422 whose `WriteRefusal.code` is `IDEMPOTENCY_KEY_REUSED`. Without a key a retry appends again.
  **Send a key with every write to make retries safe**, and retry with byte-identical rows: a replay is
  recognised only when the rows are the same bytes, `at` included, so a client that re-stamps `at` on a
  retry gets the 422. A keyed request of which only the first rows are recorded under its key (a write cut
  short, or a key reused for a longer request) also answers `IDEMPOTENCY_KEY_REUSED`, with a detail that
  says so: send the rest under a new key. A replay answers `fsynced` true only after the service has forced
  the ledger as it stands.
- `WriteRefusal.code` no longer takes `WRITE_LOCATION_UNVERIFIED`, `EVENT_ID_CONFLICT` or
  `BOOKKEEPING_DOUBLE_EVENT_ID`, and takes `IDEMPOTENCY_KEY_REUSED`.

**Mission-level rows (#402, #427, #428).** `MissionsApi.record_mission_rows(mission_id, 1,
request, idempotency_key=...)` takes a `MissionRowsRequest`: `rows` (1 to 64 `MissionRow`s, written
together or not at all), `context` and an optional `expected_previous_event_id`. Each row is one of the 29
Mission-level row types in the package's `.v2` persisted-row form without `event_id` (`MissionCreated`,
the step-progression rows `MissionRunStarted`, `NextStepIssued`, `NextStepAutoCompleted`,
`DecisionInputRequested`, `DecisionInputAnswered` and `MissionRunCompleted`, and the further rows of a
Mission's history), and names the path's Mission in `payload.mission_id`. The rows go to the Mission's own
ledger, never the work-package status ledger; `DurabilityAck.event_ids` names the minted ids in row order.

```python
from openkitty_events_mission_write_client.models.mission_rows_request import MissionRowsRequest

request = MissionRowsRequest.from_dict(
    {"rows": [next_step_issued_row], "context": {"actor": "claude"}}
)
ack = client.MissionsApi(api_client).record_mission_rows(
    mission_id, 1, request, idempotency_key="<a key for this write>"
)
```

- **The position.** Only `NextStepIssued` (to its `step_id`) and `MissionRunCompleted` (ended, from its
  `from_step`) move the Mission; an ended position counts as the step it ended from. The read client
  serves it as `mission_position` on a Mission overview and listing item (`MissionPosition`: `state` `at` or
  `ended`, `step`, `event`, `event_id`, `at`; `None` when no move is recorded or the ledger cannot be read).
- **`stale_from_step` (409, `TRANSITION_REJECTED`).** A move whose `from_step` is not the Mission's recorded
  position. The detail is fixed text and deliberately names no step (a refusal never echoes row content), so
  re-read `mission_position` with the read client, decide again, and write a new move; never retry the same
  row.
- **`stale_previous_event` (409, `TRANSITION_REJECTED`).** An `expected_previous_event_id` that is not the
  Mission ledger's last `event_id`. The check is optional: a request without one is not checked.
- **`LEDGER_UNPARSEABLE` (409).** The Mission's own ledger holds a complete line that is no Mission-level row
  of the Mission; nothing is written. It is not repaired automatically: correct the line by hand.
- **The repair's `ledger`.** `WorkPackagesApi.repair_status_log` takes a `StatusLogRepairRequest` whose
  optional `ledger` is `status` (the default) or `mission`; with `mission` it completes or quarantines a torn
  last line of the Mission's own ledger (to `mission.events.jsonl.torn`). The answer, `StatusLogRepairAck`,
  has a required `ledger` that echoes the ledger repaired (`status` when the request named none), and its
  `quarantined_file` names that ledger's quarantine file; a client that validates the closed ack needs the
  contract of #402. A torn tail of that ledger refuses
  every Mission-level write until it is repaired.

**Missions in flight at the upgrade: their Mission-level rows.** The Operator ruled on 26 December 2026:
"both, the default being: 'finish your open work before upgrading'. The 'log them again' path being
documented, as consumer guidance, but not automated." So finish a Mission's open work before upgrading. A
consumer that must carry a pre-13 Mission across may log it again through `record_mission_rows`: its first
move is a `NextStepIssued` with `from_step: None` and `step_id` the step the Mission is at, with the
Mission's frozen definition reference if it has one, otherwise `{"marker": "user-defined", "label": ...}` with a
label saying it was re-logged. Neither path is automated
([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md#missions-in-flight-at-the-upgrade-their-mission-level-rows)).
Together, a Mission a consumer carries across the upgrade has its work packages seeded in its status ledger
(below) and its Mission-level rows logged again in its own ledger, both by the consumer, and a Mission that is
not carried across is closed and kept by Core ([open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)).
The limit: logging the Mission-level rows again does not help while the Mission's `status.events.jsonl` in
the storage still holds Events 12 rows, because its history then answers `EVENTS_12_LOG` whatever its own
ledger holds.

**Missions in progress at the upgrade: finish them first; Core does not seed.** There is no migration.
Events does not read or move the ledgers under `kitty-specs/`, and the read service does not serve them.
The default is to finish open Missions before upgrading (Operator, 26 December 2026, on #428); Core 4.0
closes and keeps a Mission made by an earlier Core (FR-010,
[open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)). Core does not seed:
only `agent mission create` writes a Mission's first row, and for a `mission_id` with no ledger Core
refuses with its own code (`MISSION_LEDGER_NOT_FOUND`) and writes nothing; Core's behaviour is as Core's plan states it ([open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)); it is not verified from this repository. (The decision of 25 December
2026, "No migration, Core seeds", is superseded where it describes Core's behaviour, by the Operator's
ruling of 26 December 2026, "Ask Events to reword".) After the upgrade, a Mission already in progress has
no rows in the storage, and the first transition of a work package that is already moving is refused (409,
`stale_from_lane`).

Seeding is consumer guidance only, never automated. A consumer that must carry such a Mission across,
outside Core, writes, through the write client, one seed row per work package in progress: a lane
transition from `from_lane: None` to the state the work package is in, which the service accepts for a
work package with no rows. The seed records a transition that did not happen as such; it marks where the
work package's record starts in the new storage.

- Seed every work package that should stay visible, settled ones (`done`) included. An unseeded work
  package is absent from the read service's model, and a later transition from the state it had (a reopen,
  say) raises the 409.
- Give the seed `at` the time of seeding (now), `actor` the actor performing the seeding, and `reason` a
  fixed text such as `seeded at the 13.0.0 upgrade`. A seed is indistinguishable from a real transition
  except by that `reason`.
- An operational fact's `lane_event_id` names the seed's id (from the seed's `DurabilityAck.event_ids`) or
  a later one. An id from the old ledger names no row in the storage, and the read service reports it as
  `lane_event_id_unknown`.

**Where the ledgers are.** The clients name no path: the services keep the ledgers in their storage
directory, by default `<main working tree>/kitty-events`. That default does not follow the standing rule
to keep the ledgers in a dedicated ledger worktree, since a checkout, reset, stash, pull or merge of the main
working tree rewrites them without a lock. The dedicated worktree is opt-in: set the services'
`--storage-dir` (the same for both, #434) to `<ledger worktree>/kitty-events` before their first start ([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md#the-storage-folder-in-git)).

**Removed (#404):** `RequestContext.write_surface`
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

The read service publishes its port and bearer token the same way, in `endpoint.json` in its own state
directory (`contracts/service-launch/LAUNCHER.md`, #434; Core's launcher names
`<git common dir>/spec-kitty-read-service`), and every route takes the token. Its operations take no
protocol header:

```python
import json

import openkitty_events_mission_status_client as client

endpoint = json.load(open("<state directory>/endpoint.json"))
configuration = client.Configuration(
    host=f"http://127.0.0.1:{endpoint['port']}/api/v1", access_token=endpoint["token"]
)
with client.ApiClient(configuration) as api_client:
    missions = client.MissionsApi(api_client)
    page = missions.list_missions()
    overview = missions.get_mission(mission_id)
    work_package = missions.get_work_package(mission_id, "WP01")
    history = missions.get_work_package_history(mission_id, "WP01")
    rows = [record.actual_instance for record in history.records]
```

Every per-Mission route takes the Mission's id alone (#418): the service reads the ledger its storage
keeps for that id. On a Mission overview, `transition_count` and `last_transition_event_id` count and
name lane-transition rows only, and every member read from the log is `None` unless `ledger` is `read`.

**Changed (#418, #411).** The mission-status client Core generates from `1.0.1-SNAPSHOT` differs from the
#404 one in these points, and nothing else:

- `MissionsApi.get_mission(mission_id)` and `MissionsApi.get_work_package(mission_id, wp_id)` are served
  (they answered 404 before). `get_mission_history`, `get_work_package_history` and `stream_events` no
  longer take `mission_directory`, so `get_work_package_history(mission_id, wp_id)` is positional again.
- `MissionOverview` has `mission_id` and `mid8` and the record members only: `slug`, `friendly_name`,
  `display_number`, `mission_type`, `target_branch` and `created_at` are gone (no `meta.json` is read). The
  listing is ordered by `mission_id` descending.
- The classes `MissionDetail` and `MissionDirectoryRefusal` are gone, and so is the `400
  invalid_mission_directory` refusal.
- `HistoryTransitionRecord` gains `evidence`, `review_ref`, `review_result` and `execution_mode`, the row's
  members as written (#411); a secret-shaped text value is `None`.
- `MissionDroppedEvent.code` and the diagnostics take `mission_id_mismatch` (a ledger holding a row of
  another Mission).

**Changed (#402).** The Mission's own ledger of Mission-level rows (`mission.events.jsonl`) is read too:

- `MissionOverview` (and each `list_missions` item) gains `mission_position` (nullable, above) and the
  required `mission_ledger` (`MissionLedgerState`: `read`, `unreadable`, `unparseable`), which says whether
  `mission_position` was read from that ledger. Read a `None` position as "no move recorded" only when
  `mission_ledger` is `read`; with `unreadable` or `unparseable` the ledger was not read and its fault is its
  own (the work-package members are served as before). A client that validates the closed overview needs
  the contract of #402.
- `MissionsApi.get_mission_history(mission_id)` serves the Mission ledger's rows after the status log's
  Mission-level rows, as recorded and in ledger order.
- A Mission with a row of another Mission in either ledger is unknown: every per-Mission route answers 404
  (it was served before), and the write client's calls answer `404 MISSION_NOT_FOUND`.

A work package's history holds lane-transition rows and operational facts, so each record is a
`oneOf` wrapper: `actual_instance` is a `HistoryTransitionRecord` or one of the four fact records
(`AdmissionFactRecord`, `ContributionBoundaryFactRecord`, `LandingFactRecord`,
`ProgressionOutcomeFactRecord`). The event stream (`EventsApi.stream_events`) answers
`text/event-stream`; read it as server-sent events and decode each event's data with the model its
`event` names (`TransitionEvent`, `OperationalFactEvent` and so on). To follow one Mission without missing
a row, read its overview and resume the stream from its `stream_cursor` (`streamCursor`, with `missionId`):
the `event_id` of the ledger's last line, or, for a ledger with no row, the all-zero ULID
`00000000000000000000000000`, from which the stream delivers every row from the start (Q-7).

## Type names

Every object schema with a title is one class named after that title, in both clients:
`EventRow`, `RequestContext` and `DefinitionReference` in the write client, `Actor`,
`HistoryTransitionRecord`, `WorkPackageState` and `LandingPayload` in the read client, and so on. No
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
  throwaway Events 13 repository whose storage (`kitty-events/`) holds one Mission: the write client
  negotiates, writes one transition row with its definition and no `event_id` under an
  `Idempotency-Key`, checks the minted id, retries under the key (a replay with the same id), decodes the
  422 refusal of the key reused for another row and shuts the service down; the read client lists the
  Mission with that row as its latest transition, reads the Mission and the work package by their ids,
  and finds the row, with its definition and execution mode, in the work package's history. Each client also decodes an answer with an enum value it does not know (a
  refusal code, a ledger state) and must keep it as written; a client generated with the stock
  template fails both, and fails the write before them. The release's assets script refuses a `-SNAPSHOT`
  contract and runs `python-client-wheel.py verify` on each wheel for the version of the bundle it
  ships with: its file name and version, METADATA and WHEEL, that RECORD is self-consistent, and
  that no class name is numbered. That does not show the wheel was generated from that bundle;
  its provenance rests on the release run's artifacts and attestation.
