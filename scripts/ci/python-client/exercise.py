"""The probes of the published Python clients (#388), run by check.sh against the services the build produced.

  exercise.py write <endpoint.json> <mission-id>   the write service (openkitty_events_mission_write_client)
  exercise.py status <base-url> <mission-id>       the read service (openkitty_events_mission_status_client)

Each probe makes real calls through the installed wheel and decodes the answers into the generated models, so a
client that cannot reach, authenticate to or decode the service it ships with fails here. The write probe negotiates
the protocol, appends one transition row carrying its definition (whose answer, DurabilityAck, is the shape the
template change in contracts/build.gradle fixes), reads a real refusal and stops the service; the read probe then
lists the Mission with that row as its latest transition and finds the row in the work package's history, read from the
Mission directory the probe names (missionDirectory), and reads the 400 invalid_mission_directory refusal of the same
request without it. Each probe also
decodes an answer carrying an enum value the client does not know (a WriteRefusal code, a Mission's ledger state):
the client must keep it as written, not refuse it (the contract's tolerance, which the template change provides).
Exit 0 when every probe answers as expected, 1 when one does not.
"""

from __future__ import annotations

import json
import sys

# The event_ids of the row check.sh seeds and of the transition the write probe appends.
SEEDED = "00000000000000000000000001"
WRITTEN = "01J6XW9KQT7M0YB3N4R5CQZ2EY"
# The definition both rows are made under, as check.sh seeds it.
DEFINITION = {
    "lifecycle_id": "python-client-check",
    "definition_ref": "kitty-specs/mission/mission-type/",
    "revision": "sha256:0",
}
# The Mission directory check.sh seeds, relative to the project root: the write context's missionDirectory and the
# read routes' missionDirectory name the same ledger.
MISSION_DIRECTORY = "kitty-specs/mission"
# A Mission no repository of the check holds, and enum values no contract version defines.
ABSENT_MISSION = "01J6XW9KQT7M0YB3N4R5CQZ2F9"
UNKNOWN_CODE = "A_CODE_FROM_A_LATER_CONTRACT"
UNKNOWN_LEDGER = "a_ledger_state_from_a_later_contract"


def check(condition: bool, message: str) -> None:
    if not condition:
        print(f"probe failed: {message}", file=sys.stderr)
        sys.exit(1)


def write(endpoint_file: str, mission_id: str) -> None:
    import openkitty_events_mission_write_client as client
    from openkitty_events_mission_write_client.models.transition_unit import TransitionUnit
    from openkitty_events_mission_write_client.models.write_refusal import WriteRefusal

    with open(endpoint_file, encoding="utf-8") as handle:
        endpoint = json.load(handle)
    configuration = client.Configuration(
        host=f"http://127.0.0.1:{endpoint['port']}/api/v1", access_token=endpoint["token"]
    )
    with client.ApiClient(configuration) as api_client:
        service = client.ServiceApi(api_client)
        handshake = service.handshake()
        check(handshake.instance_id == endpoint["instance_id"], f"handshake instance {handshake}")
        check(
            1 in handshake.protocol_versions,
            f"protocol 1 not offered: {handshake.protocol_versions}",
        )
        check(service.get_health().status == "ready", "the service is not ready")

        unit = TransitionUnit.from_dict(
            {
                "wpId": "WP01",
                "rows": [
                    {
                        "event_id": WRITTEN,
                        "wp_id": "WP01",
                        "from_lane": "planned",
                        "to_lane": "claimed",
                        "at": "2026-11-07T10:00:00+00:00",
                        "actor": "python-client-check",
                        "force": False,
                        "execution_mode": "direct_repo",
                        "reason": None,
                        "review_ref": None,
                        "evidence": None,
                        "policy_metadata": None,
                        "definition": DEFINITION,
                    }
                ],
                "context": {
                    "actor": "python-client-check",
                    "missionDirectory": MISSION_DIRECTORY,
                },
            }
        )
        work_packages = client.WorkPackagesApi(api_client)
        ack = work_packages.record_work_package_transition(mission_id, 1, unit)
        check(
            ack.fsynced is True and ack.appended_lines == 1,
            f"the write was not acknowledged: {ack}",
        )
        check(ack.event_ids == [WRITTEN], f"acknowledged {ack.event_ids}")

        # A real refusal decodes as a WriteRefusal; the same answer with a code the client does not know is kept. The
        # ledger at MISSION_DIRECTORY holds rows of mission_id, so a write naming another Mission there is refused (#404:
        # identity from the rows, never meta.json).
        try:
            work_packages.record_work_package_transition(ABSENT_MISSION, 1, unit)
            check(False, f"a write to the absent Mission {ABSENT_MISSION} was acknowledged")
        except client.ApiException as refused:
            refusal = WriteRefusal.from_json(refused.body)
        check(refusal.code == "MISSION_NOT_FOUND", f"the refusal reads {refusal}")
        later = WriteRefusal.from_dict({**refusal.to_dict(), "code": UNKNOWN_CODE})
        check(later.code == UNKNOWN_CODE, f"an unknown refusal code reads {later.code!r}")
        service.shutdown(1)
    print(
        f"write probe: handshake, health, one transition with its definition ({ack.event_ids[0]}), a refusal and"
        " shutdown answered; an unknown refusal code is kept as written"
    )


def status(base_url: str, mission_id: str) -> None:
    import openkitty_events_mission_status_client as client
    import pydantic
    from openkitty_events_mission_status_client.models.mission_directory_refusal import (
        MissionDirectoryRefusal,
    )

    configuration = client.Configuration(host=f"{base_url}/api/v1")
    with client.ApiClient(configuration) as api_client:
        missions = client.MissionsApi(api_client)
        page = missions.list_missions()
        history = missions.get_work_package_history(mission_id, MISSION_DIRECTORY, "WP01")

        # The client does not send the history request without its Mission directory: the parameter is required.
        try:
            missions.get_work_package_history(mission_id=mission_id, wp_id="WP01")  # type: ignore[call-arg]
            check(False, "the client sent a work package history request without missionDirectory")
        except pydantic.ValidationError:
            pass
        # Sent anyway, through the same client's transport, the service refuses it before reading any file, and the
        # refusal decodes as a MissionDirectoryRefusal.
        request = api_client.param_serialize(
            method="GET",
            resource_path="/missions/{missionId}/work-packages/{wpId}/history",
            path_params={"missionId": mission_id, "wpId": "WP01"},
            header_params={"Accept": "application/problem+json"},
        )
        answer = api_client.call_api(*request)
        answer.read()
    check(
        answer.status == 400,
        f"history without missionDirectory answered {answer.status}: {answer.data!r}",
    )
    refusal = MissionDirectoryRefusal.from_json(answer.data.decode("utf-8"))
    check(
        refusal.code == "invalid_mission_directory", f"the missionDirectory refusal reads {refusal}"
    )
    listed = {mission.mission_id: mission for mission in page.items}
    check(mission_id in listed, f"the Mission {mission_id} is not listed: {sorted(listed)}")
    mission = listed[mission_id]
    check(mission.ledger == "read", f"the Mission's ledger reads {mission.ledger!r}")
    # The row the write probe appended is the Mission's latest lane transition, as the read service sees it, and the
    # log records two: the seeded row and the written one.
    check(
        mission.last_transition_event_id == WRITTEN,
        f"latest transition {mission.last_transition_event_id}",
    )
    check(
        mission.transition_count == 2, f"the Mission counts {mission.transition_count} transitions"
    )
    # LedgerState: "A consumer that meets another value treats it as unknown and does not fail."
    later = client.MissionOverview.from_dict({**mission.to_dict(), "ledger": UNKNOWN_LEDGER})
    check(later.ledger == UNKNOWN_LEDGER, f"an unknown ledger state reads {later.ledger!r}")

    # The work package's history holds the seeded row and the written one, as recorded.
    records = [record.actual_instance for record in history.records]
    check(
        [record.event_id for record in records] == [SEEDED, WRITTEN],
        f"the work package history holds {[record.event_id for record in records]}",
    )
    written = records[-1]
    check(
        (written.from_state, written.to_state) == ("planned", "claimed"),
        f"the written row reads {written.from_state} -> {written.to_state}",
    )
    served = written.definition
    check(
        (served.lifecycle_id, served.definition_ref, served.revision)
        == (DEFINITION["lifecycle_id"], DEFINITION["definition_ref"], DEFINITION["revision"]),
        f"the written row's definition reads {served}",
    )
    check(history.anomalies == [], f"the history reports anomalies: {history.anomalies}")
    print(
        f"status probe: Mission {mission_id} listed with {WRITTEN} as latest transition, and WP01's history read from"
        f" {MISSION_DIRECTORY} holds it with its definition; without missionDirectory the history is refused 400"
        " invalid_mission_directory; an unknown ledger state is kept as written"
    )


def main(argv: list[str]) -> None:
    if len(argv) != 3 or argv[0] not in {"write", "status"}:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    (write if argv[0] == "write" else status)(argv[1], argv[2])


if __name__ == "__main__":
    main(sys.argv[1:])
