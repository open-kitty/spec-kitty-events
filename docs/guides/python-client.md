---
title: Python client of the services
description: 'Install and use the three generated Python clients every release ships (mission-write, mission-status, service-launch): what they refuse and keep, retries, Missions in flight.'
doc_status: active
updated: 2026-12-29T00:00:00Z
type: Guide
kind: How-To
related:
  - guides/service-protocol-and-releases
  - api/versioning-and-compatibility
  - adr/0011-events-becomes-java-only
---

# Python client of the services

Every release publishes a Python client generated from each of the three contracts (#388; the Operator's decision
of 2026-12-24; [ADR-0011](../adr/0011-events-becomes-java-only.md)). They are how Core, and any other Python
consumer, talks to the services: there is no Events domain package to import from 13.0.0.

| Contract | Distribution | Import package | For |
|---|---|---|---|
| `mission-write` | `openkitty-events-mission-write-client` | `openkitty_events_mission_write_client` | recording rows with the write service |
| `mission-status` | `openkitty-events-mission-status-client` | `openkitty_events_mission_status_client` | reading records and projections from the read service |
| `service-launch` | `openkitty-events-service-launch-client` | `openkitty_events_service_launch_client` | the handshake, health and shutdown of either service |

- **Version.** Every wheel carries the release version in PEP 440 form (full lockstep): `13.0.0-rc.1` is
  `13.0.0rc1`, `13.0.0` is `13.0.0`. The wheels CI builds on pull requests and `main` carry the version of `main`'s contracts in PEP 440 form
  (`<next>.dev0` for the development version `<next>-SNAPSHOT` between tags) and are
  never published. **Install the three clients and the services at the same version**: the "adds only in a major"
  rule ([versioning](/api/versioning-and-compatibility/)) rests on it.
- **Python 3.10 or later.** The runtime requirements are `urllib3`, `python-dateutil`, `pydantic` and
  `typing-extensions`.
- **No package index lists them, and they are never on PyPI.** The release asset is the distribution. Each wheel has
  its `.sha256` beside it, a line in `SHA256SUMS`, and a build-provenance attestation like every other asset
  ([ADR-0003](../adr/0003-gradle-build-and-service-release-line.md), "Release assets").
- **Identity.** A client is identified by the release tag and the wheel's sha256, not by its file name: the bytes
  also depend on the generator pin, the templates and the model view in `contracts/build.gradle`, the packer and
  `LICENSE` and `NOTICE`. Within one commit the build is reproducible (CI packs the wheels twice and requires the same bytes);
  across generator versions it is not guaranteed.

## Pin and install

Pin the release tag and each wheel's sha256, then verify the download:

```bash
tag=<the release tag>
wheel=openkitty_events_mission_write_client-13.0.0rc1-py3-none-any.whl
gh release download "$tag" --repo open-kitty/spec-kitty-events --pattern "$wheel" --pattern "$wheel.sha256"
sha256sum --check "$wheel.sha256"
gh attestation verify "$wheel" --repo open-kitty/spec-kitty-events \
  --signer-workflow open-kitty/spec-kitty-events/.github/workflows/service-release.yml --source-ref "refs/tags/$tag"
```

`pip install ./$wheel` resolves the four runtime requirements from an index, unpinned. To pin them too, install the
set CI checks the wheels with first: `scripts/ci/python-client/requirements.txt` at the release's tag, hashed and
compiled for CPython 3.12 on x86_64 manylinux. On another interpreter or platform, compile your own pins there (for
example with `uv pip compile --generate-hashes`). Then install the wheels without an index:

```bash
pip install --require-hashes --only-binary :all: -r requirements.txt
pip install --no-index ./openkitty_events_*_client-*.whl
```

When a pin moves to a wheel of the same name and version, reinstall (`pip install --force-reinstall`, or a fresh
virtual environment): pip may keep the installed one.

## What the clients refuse and what they keep

The clients are strict on purpose (FR-039), so that a contract change shows up as a client error instead of data
quietly lost:

- **A closed form refuses a member it does not declare**, on decoding and on building a model. Every object is
  closed except the declared open objects (`x-open: writer-vocabulary`: `policy_metadata`, `evidence`,
  `review_result`, `review`, `cleared_merge`, `significance_score`, the items of `actual_participants`,
  `policy_source`), which keep every member.
- **A closed enum refuses a value it does not know**, and so does a discriminator (`kind`, `event_type`,
  `fact_type`): a row type a later release adds is a new variant your client does not have.
- **An open enum keeps a value it does not know** (`x-enum-open`: `WriteRefusalCode`, `WriteRefusalReason`,
  `ReadRefusalCode`, `FoldAnomalyReason`), as a member named `UNKNOWN` that holds the raw value and is written back
  as it came. Compare such a field with the values you know and send anything else to generic handling.
- **Absent and `null` stay apart.** A model built with `from_dict` carries exactly the members given, and sends
  exactly those: in an annotation's delta an absent member means no change and `null` clears the slot, so a claim
  release sends its members as `null` and the client sends them.
- **A value with a trailing line break is refused** wherever the contract has a pattern (a Mission id, a state name,
  a time, an idempotency key): every pattern ends with `(?![\s\S])` (Q-15).

Because of the first two, **a member is added to a served closed form only in a major release** (unless it goes into
a declared open object), and a client of one release is safe against a service of the same release only.

### Why the generator is set up this way

`contracts/build.gradle` generates each client from a model view of the released bundle, with the openapi-generator
the root build pins and its `python` generator. Each setting is there for a reason (FR-036, as the spike settled
them):

- **The model view.** The bundle inlines every schema, and the generator numbers a title it meets in two forms
  (`Actor1`) or names a schema after its place. The view moves each titled object schema, titled enum and titled
  `oneOf` to `components/schemas` under its title, once, and derives each `oneOf`'s `discriminator` and `mapping`
  from its variants' `const` tags (C-009). Two occurrences of a title that differ in anything but their annotations
  fail the build. No class name is numbered, so a name cannot silently come to mean another type; the packer refuses
  one that is (`NUMBERED_MODEL_NAME`).
- **`useOneOfDiscriminatorLookup=true`.** A row is decoded by looking up its tag (`kind`, `event_type`,
  `fact_type`), not by trying every variant.
- **`disallowAdditionalPropertiesIfNotPresent=true`.** A closed form refuses an undeclared member instead of
  dropping it (above).
- **No normalizer, and no `enumUnknownDefaultCase`.** The stock enum check stays, so a variant's `const` tag is a
  checked one-value enum and a closed enum refuses an unknown value; `model_enum.mustache` adds a `_missing_` to the
  open enums only.
- **`model_generic.mustache`'s `from_dict`** passes only the members the input holds, so absent stays absent and
  `null` stays `null`. Every kept shape round-trips as identical JCS bytes.
- **`hideGenerationTimestamp=true`.** The same bundle gives the same files.

## Find, check and stop a service

Both services answer `/handshake`, `/health` and `/shutdown` in the shapes of the `service-launch` contract; the
ledger clients have no `ServiceApi`. Each service publishes its port and bearer token in `endpoint.json` in the state
directory its launcher names with `--state-dir`
([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md)):

```python
import json

import openkitty_events_service_launch_client as launch

endpoint = json.load(open("<state directory>/endpoint.json"))
configuration = launch.Configuration(
    host=f"http://127.0.0.1:{endpoint['port']}/api/v1", access_token=endpoint["token"]
)
with launch.ApiClient(configuration) as api_client:
    service = launch.ServiceApi(api_client)
    # protocol_versions, service_version, instance_id, repository_id
    handshake = service.handshake()
    assert service.get_health().status == "ready"
    service.shutdown(spec_kitty_write_protocol=2)  # the read service: service.shutdown()
```

The write service speaks protocol major `2` only; negotiate it from the handshake.

## Record rows

Every write takes, after the path's Mission id, the `Spec-Kitty-Write-Protocol` major and the `Sent-At` time (when
you send the write, in the form of `at`), then the body, and optionally an `Idempotency-Key` and an `Activation-Id`:
pass `activation_id=` the id of your project's Charter activation, if it has one, on every write, so that its ledgers
can be aggregated per project (#461). A row carries no
`event_id`: the service mints it and answers it.

```python
import openkitty_events_mission_write_client as client
from openkitty_events_mission_write_client.models.transition_unit_request import (
    TransitionUnitRequest,
)

configuration = client.Configuration(
    host=f"http://127.0.0.1:{endpoint['port']}/api/v1", access_token=endpoint["token"]
)
with client.ApiClient(configuration) as api_client:
    unit = TransitionUnitRequest.from_dict(
        {
            "transition": {
                "kind": "transition",
                "mission_id": mission_id,
                "wp_id": "WP01",
                "from_lane": "planned",
                "to_lane": "claimed",
                "at": "2026-12-27T10:00:00+00:00",
                "actor": "claude",
                "force": False,
                "execution_mode": "direct_repo",
                "reason": None,
                "review_ref": None,
                "evidence": None,
                "policy_metadata": None,
                "definition": definition,
            },
            # the claim, recorded only here
            "annotation": {"agent": "claude", "role": "implementer"},
        }
    )
    ack = client.WorkPackagesApi(api_client).record_work_package_transition(
        mission_id, 2, "2026-12-27T10:00:01+00:00", unit, idempotency_key="claim-WP01-1"
    )
    transition_id, annotation_id = ack.event_ids
```

- **The work-package routes** take `TransitionUnitRequest` (a transition and an optional annotation), its batch,
  a standalone `AnnotationRow` and an `OperationalFactRow` (`record_work_package_transition`,
  `record_work_package_transition_batch`, `record_inner_state_annotation`, `record_operational_fact`). Every row
  names the path's Mission in `mission_id`.
- **The Mission route** takes a `MissionRowsRequest` (`MissionsApi.record_mission_rows`): 1 to 64 `MissionRow`s,
  each one of 33 variants told apart by `event_type`, written together or not at all, with an optional
  `expected_previous_event_id`. Only `NextStepIssued` and `MissionRunCompleted` move the Mission's position, and a
  move must name the position it leaves as its `from_step`.
- **A refusal** raises `client.ApiException` (a subclass per status, such as `ConflictException`); its `body` is the
  `WriteRefusal` problem document (`WriteRefusal.from_json(error.body)`), with its `code` and, for a stale write,
  its `reason` (`stale_from_lane`, `stale_from_step`, `stale_previous_event`). Route a `409` on its `code`, never its
  status: `TRANSITION_REJECTED` means the record moved on since you read it (re-read and decide again; never retry
  the same row), `LEDGER_UNPARSEABLE` means a ledger line needs a fix by hand. `SERVICE_FAULT` (500) is a defect of
  the service.

### Retries: one key per logical write

`Idempotency-Key` is optional, and what a retry does depends on it (FR-037):

- **With the same key and the same rows**, a retry appends nothing and answers the first write's ids, byte for byte
  the same acknowledgement. A write that was cut short (the response lost, or the service stopped between rows) is
  completed: only the missing rows are appended, once. The `Sent-At` of a retry may differ; it takes no part in the
  comparison, and the lines already stored keep the first attempt's.
- **With the same key and other rows**, the write is refused, `422 IDEMPOTENCY_KEY_REUSED`, and nothing is appended.
  A retry that re-stamps `at` is other rows.
- **Without a key**, a retry is a new write and **appends again**, with new ids: an annotation or a fact is then
  recorded twice (a repeated transition is refused by continuity).

So send one key per logical write, keep it with the write until it is acknowledged, and retry with that key and
the same rows. The acknowledgement carries no flag that tells a first answer from a replay.

## Read records and projections

```python
import openkitty_events_mission_status_client as status

configuration = status.Configuration(
    host=f"http://127.0.0.1:{read_endpoint['port']}/api/v1", access_token=read_endpoint["token"]
)
with status.ApiClient(configuration) as api_client:
    missions = status.MissionsApi(api_client)
    page = missions.list_missions()  # overviews, without their work packages
    overview = missions.get_mission(mission_id)  # one Mission, with its work packages
    state = missions.get_work_package(mission_id, "WP01")  # WorkPackageState
    history = missions.get_work_package_history(mission_id, "WP01", limit=100)
    for item in history.rows:  # the stored lines, in event_id order
        row = item.row.actual_instance  # TransitionRow, AnnotationRow or OperationalFactRow
    later = missions.get_work_package_history(mission_id, "WP01", after=history.next)
```

- **History** is the stored lines as written (`event_id`, `idempotency_key`, `sent_at`, `activation_id`, `row`), in `event_id`
  order, unredacted, with the page's `anomalies`; `next` is the cursor for the following page. The Mission history
  (`get_mission_history`) serves the Mission's own ledger and takes `event_type` and `order`; the history of every
  work package is `get_work_packages_history`.
- **Projections state facts.** A work package's `state` is the `to_lane` of the last transition that applied;
  `conflicts` lists `event_id`s that two differing lines share, none of which was folded. Read a `None` member as
  "not recorded" only when the overview's `ledger` (or `mission_ledger`) is `read`.
- **The event stream** (`GET /events`, `text/event-stream`) sends one `row` event per appended line. Read it as
  server-sent events (the generated method does not stream). To follow one Mission without missing a row, read its
  overview, then connect with `missionId` and `streamCursor` set to the overview's `stream_cursor`: the `event_id` of
  the ledger's last line, or the all-zero ULID `00000000000000000000000000` for a ledger with no row, from which the
  stream delivers every row from the start (Q-7). Reconnect with the last SSE `id` you saw. A `log-truncated` event
  means the ledger no longer holds your cursor: read the overview again and resume from it.

## Missions in flight at the upgrade

Events builds no migration machinery, and Core does not seed (ADR-0010 D-6, amended on 26 December 2026). The
ledgers under `kitty-specs/` that earlier Core versions wrote are neither read nor moved by either service.

- **The default: finish open Missions before upgrading.** A Mission completed under 12.x stays readable with a 12.x
  release of the package.
- **The alternative, consumer guidance only: log the Mission again with the write client.** Write its Mission-level
  rows anew through `record_mission_rows`: the first move is a `NextStepIssued` with `from_step: None` and `step_id`
  the step the Mission is at, with the Mission's frozen definition reference if it has one, otherwise
  `{"marker": "user-defined", "label": ...}` with a label saying it was logged again. Write one transition per work
  package that should stay visible, settled ones included, from `from_lane: None` to the state it is in, with `at`
  the time you log it and a fixed `reason` such as `logged again at the 13.0.0 upgrade`. Such a row records a move
  that did not happen as such; it marks where the record starts in the new storage. An operational fact's
  `lane_event_id` names an id from these acknowledgements, never one from the old ledger.
- **Nothing automates either**, in Events or in Core.

[`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md#missions-in-progress-at-the-upgrade-finish-them-first-core-does-not-seed)
gives the details.

## Where the ledgers are, and who may see them

The clients name no path: the services keep the ledgers in their storage directory, by default
`<main working tree>/kitty-events`. That default does not follow the standing rule to keep ledgers in a dedicated
ledger worktree; the worktree is opt-in, by giving both services the same `--storage-dir` before their first start
([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md#the-storage-folder-in-git)).

The ledgers hold what writers sent, unredacted, and the authority sources rows name are identifiable. **Do not
publish event ledgers**, or histories read from them.

## How the wheels are made and checked

- **Generation.** `./gradlew :contracts:pythonClient_<module> -PoutDir=<dir>` generates a client from
  `<dir>/bundle/<module>/openapi.yaml`, the bundle `contracts/tools/bundle.py` writes and the release ships, through
  its model view (`pythonClientView_<module>`).
- **Packing.** `scripts/release/python-client-wheel.py` packs each client with the standard library only (sorted
  entries, fixed times and modes, stored), and its `verify` checks a wheel's name, version, METADATA, WHEEL, RECORD
  and class names. The release refuses a `-SNAPSHOT` contract before it builds anything.
- **Checking.** `service.yml`'s `gradle` job installs the three wheels offline over the hashed requirements and runs
  `scripts/ci/python-client/check.sh` against the jars it built, on a throwaway project whose storage holds a
  Mission. Through the clients it writes a transition with its claim annotation under a key and `Sent-At`, retries it
  with a fresh `Sent-At` (answered byte for byte, nothing appended), is refused for a missing `Sent-At` and for a
  reused key, releases the claim with `null` members, writes and retries typed Mission rows, and checks what the
  clients refuse; then it reads the Mission, the work package and the histories back, pages by the `event_id`
  cursor, resumes the stream from an `event_id` and from the all-zero ULID, and checks that an open enum keeps an
  unknown value, a closed form refuses an unknown member, and every stored line round-trips as the same JCS bytes.
