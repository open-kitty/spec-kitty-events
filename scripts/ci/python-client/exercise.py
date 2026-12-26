"""The probes of the published Python clients (#388), run by check.sh against the services the build produced.

  exercise.py write <endpoint.json> <mission-id>   the write service (openkitty_events_mission_write_client)
  exercise.py status <endpoint.json> <mission-id> <storage-dir>
                                                   the read service (openkitty_events_mission_status_client)

Each probe makes real calls through the installed wheels and decodes the answers into the generated models, so a
client that cannot reach, authenticate to or decode the service it ships with fails here. Each probe finds, checks and
stops its service through the launch client (openkitty_events_service_launch_client, #436: the handshake, the health and
the shutdown both services serve), and does the rest through the service's own ledger client. The write probe negotiates
the protocol and appends one transition row carrying its definition and no event_id, under an Idempotency-Key: the
service mints the row's id and answers it in the DurabilityAck (the shape the template change in
contracts/build.gradle fixes); the retry under the same key is answered with the same id and appends nothing, and
the key reused for another row is refused IDEMPOTENCY_KEY_REUSED (#418). It then stops the service. The read probe
(#434: the read service runs beside the write service on the same root and storage) reads its endpoint file, which has
the write service's keys and the contract and storage it bound, is refused without the token the client sends from
that file, checks the handshake and the health, lists the Mission with that row as its latest transition, reads the
Mission and the work package by their ids alone (#418: no location parameter), finds the row in the work package's
history with the members #411 serves, and stops the service. Each
probe also decodes an answer carrying an enum value the client does not know (a WriteRefusal code, a Mission's ledger
state): the client must keep it as written, not refuse it (the contract's tolerance, which the template change
provides). Exit 0 when every probe answers as expected, 1 when one does not.
"""

from __future__ import annotations

import json
import re
import sys

# The event_id of the row check.sh seeds; the service mints the id of the row the write probe appends.
SEEDED = "00000000000000000000000001"
ULID = re.compile(r"[0-9A-HJKMNP-TV-Z]{26}")
KEY = "python-client-check.claim-1"
# The definition both rows are made under, as check.sh seeds it.
DEFINITION = {
    "lifecycle_id": "python-client-check",
    "definition_ref": "kitty-specs/mission/mission-type/",
    "revision": "sha256:0",
}
# The protocol major the write probe negotiates and sends in Spec-Kitty-Write-Protocol.
WRITE_PROTOCOL = 1
# Enum values no contract version defines.
UNKNOWN_CODE = "A_CODE_FROM_A_LATER_CONTRACT"
UNKNOWN_LEDGER = "a_ledger_state_from_a_later_contract"


def check(condition: bool, message: str) -> None:
    if not condition:
        print(f"probe failed: {message}", file=sys.stderr)
        sys.exit(1)


def ready(endpoint: dict[str, object], major: int, name: str) -> None:
    """LAUNCHER.md "Ready", through the launch client: the handshake names the endpoint's instance and speaks ``major``."""
    import openkitty_events_service_launch_client as launch

    configuration = launch.Configuration(
        host=f"http://127.0.0.1:{endpoint['port']}/api/v1", access_token=endpoint["token"]
    )
    with launch.ApiClient(configuration) as api_client:
        service = launch.ServiceApi(api_client)
        handshake = service.handshake()
        check(
            handshake.instance_id == endpoint["instance_id"],
            f"{name} handshake instance {handshake}",
        )
        check(
            major in handshake.protocol_versions,
            f"{name}: protocol {major} not offered: {handshake.protocol_versions}",
        )
        check(service.get_health().status == "ready", f"the {name} service is not ready")


def stop(endpoint: dict[str, object], protocol: int | None) -> None:
    """LAUNCHER.md "Stop", through the launch client: the write service takes its protocol header, the read service none."""
    import openkitty_events_service_launch_client as launch

    configuration = launch.Configuration(
        host=f"http://127.0.0.1:{endpoint['port']}/api/v1", access_token=endpoint["token"]
    )
    with launch.ApiClient(configuration) as api_client:
        launch.ServiceApi(api_client).shutdown(spec_kitty_write_protocol=protocol)


def claim(mission_id: str, reason: str | None) -> dict[str, object]:
    """The transition row the write probe sends: no event_id, which the service mints (#418)."""
    return {
        "mission_id": mission_id,
        "wp_id": "WP01",
        "from_lane": "planned",
        "to_lane": "claimed",
        "at": "2026-11-07T10:00:00+00:00",
        "actor": "python-client-check",
        "force": False,
        "execution_mode": "direct_repo",
        "reason": reason,
        "review_ref": None,
        "evidence": None,
        "policy_metadata": None,
        "definition": DEFINITION,
    }


def write(endpoint_file: str, mission_id: str) -> None:
    import openkitty_events_mission_write_client as client
    from openkitty_events_mission_write_client.models.transition_unit import TransitionUnit
    from openkitty_events_mission_write_client.models.write_refusal import WriteRefusal

    with open(endpoint_file, encoding="utf-8") as handle:
        endpoint = json.load(handle)
    configuration = client.Configuration(
        host=f"http://127.0.0.1:{endpoint['port']}/api/v1", access_token=endpoint["token"]
    )
    context = {"actor": "python-client-check"}
    ready(endpoint, WRITE_PROTOCOL, "write")
    with client.ApiClient(configuration) as api_client:
        unit = TransitionUnit.from_dict(
            {"wpId": "WP01", "rows": [claim(mission_id, None)], "context": context}
        )
        work_packages = client.WorkPackagesApi(api_client)
        ack = work_packages.record_work_package_transition(
            mission_id, WRITE_PROTOCOL, unit, idempotency_key=KEY
        )
        check(
            ack.fsynced is True and ack.appended_lines == 1 and ack.replayed is False,
            f"the write was not acknowledged: {ack}",
        )
        check(
            len(ack.event_ids) == 1 and ULID.fullmatch(ack.event_ids[0]) is not None,
            f"the service minted {ack.event_ids}",
        )
        check(
            ack.event_ids[0] > SEEDED, f"the minted id {ack.event_ids[0]} is not after the ledger's"
        )

        # The retry under the same key answers the first acknowledgement and appends nothing.
        again = work_packages.record_work_package_transition(
            mission_id, WRITE_PROTOCOL, unit, idempotency_key=KEY
        )
        check(
            again.replayed is True
            and again.appended_lines == 0
            and again.event_ids == ack.event_ids,
            f"the retry under the same key answered {again}",
        )

        # The key reused for another row is a real refusal, decoded as a WriteRefusal; the same answer with a code the
        # client does not know is kept.
        other = TransitionUnit.from_dict(
            {"wpId": "WP01", "rows": [claim(mission_id, "another row")], "context": context}
        )
        try:
            work_packages.record_work_package_transition(
                mission_id, WRITE_PROTOCOL, other, idempotency_key=KEY
            )
            check(False, "a reused Idempotency-Key with another row was acknowledged")
        except client.ApiException as refused:
            check(refused.status == 422, f"the reused key answered {refused.status}")
            refusal = WriteRefusal.from_json(refused.body)
        check(refusal.code == "IDEMPOTENCY_KEY_REUSED", f"the refusal reads {refusal}")
        later = WriteRefusal.from_dict({**refusal.to_dict(), "code": UNKNOWN_CODE})
        check(later.code == UNKNOWN_CODE, f"an unknown refusal code reads {later.code!r}")
    stop(endpoint, WRITE_PROTOCOL)
    print(
        f"write probe: handshake, health, one transition with its definition, minted {ack.event_ids[0]}, its retry"
        " under the same Idempotency-Key replayed, the key reused for another row refused 422 and shutdown answered;"
        " an unknown refusal code is kept as written"
    )


# The keys both services' endpoint files carry (#434), so one reader parses both.
ENDPOINT_KEYS = [
    "schema_version",
    "host",
    "port",
    "token",
    "instance_id",
    "pid",
    "protocol_versions",
    "started_at",
    "contract",
    "storage_dir",
]


def status(endpoint_file: str, mission_id: str, storage_dir: str) -> None:
    import os

    import openkitty_events_mission_status_client as client

    with open(endpoint_file, encoding="utf-8") as handle:
        endpoint = json.load(handle)
    check(list(endpoint) == ENDPOINT_KEYS, f"the read endpoint's keys are {list(endpoint)}")
    check(endpoint["contract"]["name"] == "mission-status", f"contract {endpoint['contract']}")
    check(
        endpoint["storage_dir"] == os.path.realpath(storage_dir).replace(os.sep, "/"),
        f"storage {endpoint['storage_dir']}",
    )
    host = f"http://127.0.0.1:{endpoint['port']}/api/v1"

    # The client sends the token from the endpoint file; without it the service refuses every route (#434).
    with client.ApiClient(client.Configuration(host=host)) as anonymous:
        try:
            client.MissionsApi(anonymous).list_missions()
            check(False, "the read service answered a call without its token")
        except client.ApiException as refused:
            check(refused.status == 401, f"a call without the token answered {refused.status}")

    ready(endpoint, 1, "read")
    configuration = client.Configuration(host=host, access_token=endpoint["token"])
    with client.ApiClient(configuration) as api_client:
        missions = client.MissionsApi(api_client)
        page = missions.list_missions()
        one = missions.get_mission(mission_id)
        work_package = missions.get_work_package(mission_id, "WP01")
        history = missions.get_work_package_history(mission_id, "WP01")
    stop(endpoint, None)

    listed = {mission.mission_id: mission for mission in page.items}
    check(mission_id in listed, f"the Mission {mission_id} is not listed: {sorted(listed)}")
    mission = listed[mission_id]
    check(one == mission, f"the Mission read by its id differs from its item of the listing: {one}")
    check(mission.ledger == "read", f"the Mission's ledger reads {mission.ledger!r}")
    # The row the write probe appended (once: its retry appended nothing) is the Mission's latest lane transition, as
    # the read service sees it, and the log records two: the seeded row and the written one.
    written_id = mission.last_transition_event_id
    check(
        written_id is not None and ULID.fullmatch(written_id) is not None and written_id > SEEDED,
        f"latest transition {written_id}",
    )
    check(
        mission.transition_count == 2, f"the Mission counts {mission.transition_count} transitions"
    )
    check(
        work_package.state == "claimed" and work_package.last_event_id == written_id,
        f"the work package reads {work_package}",
    )
    # LedgerState: "A consumer that meets another value treats it as unknown and does not fail."
    later = client.MissionOverview.from_dict({**mission.to_dict(), "ledger": UNKNOWN_LEDGER})
    check(later.ledger == UNKNOWN_LEDGER, f"an unknown ledger state reads {later.ledger!r}")

    # The work package's history holds the seeded row and the written one, as recorded.
    records = [record.actual_instance for record in history.records]
    check(
        [record.event_id for record in records] == [SEEDED, written_id],
        f"the work package history holds {[record.event_id for record in records]}",
    )
    written = records[-1]
    check(
        (written.from_state, written.to_state) == ("planned", "claimed"),
        f"the written row reads {written.from_state} -> {written.to_state}",
    )
    # #411: the history serves what the row records, as written.
    check(
        written.execution_mode == "direct_repo"
        and written.evidence is None
        and written.review_ref is None
        and written.review_result is None,
        f"the written row's recorded members read {written}",
    )
    served = written.definition
    check(
        (served.lifecycle_id, served.definition_ref, served.revision)
        == (DEFINITION["lifecycle_id"], DEFINITION["definition_ref"], DEFINITION["revision"]),
        f"the written row's definition reads {served}",
    )
    check(history.anomalies == [], f"the history reports anomalies: {history.anomalies}")
    print(
        f"status probe: the endpoint has both services' keys, a call without the token is refused 401, handshake and"
        f" health; Mission {mission_id} listed and read by its id with {written_id} as latest transition, WP01"
        " read by its id, and WP01's history holds the row with its definition and executionMode; an unknown ledger"
        " state is kept as written; shutdown answered"
    )


def main(argv: list[str]) -> None:
    if argv[:1] == ["write"] and len(argv) == 3:
        write(argv[1], argv[2])
    elif argv[:1] == ["status"] and len(argv) == 4:
        status(argv[1], argv[2], argv[3])
    else:
        print(__doc__, file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main(sys.argv[1:])
