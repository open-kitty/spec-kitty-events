"""The probes of the published Python clients (#388), run by check.sh against the services the build produced.

  exercise.py write <endpoint.json> <mission-id>   the write service (openkitty_events_mission_write_client)
  exercise.py status <endpoint.json> <mission-id> <storage-dir>
                                                   the read service (openkitty_events_mission_status_client)

Each probe makes real calls through the installed wheels and decodes the answers into the generated models, so a
client that cannot reach, authenticate to or decode the service it ships with fails here. Each probe finds, checks and
stops its service through the launch client (openkitty_events_service_launch_client, #436: the handshake, the health and
the shutdown both services serve), and does the rest through the service's own ledger client. The write probe negotiates
the protocol and writes one TransitionUnitRequest (#436): a transition carrying its definition and no event_id, with the
claim recorded by its annotation, under an Idempotency-Key and with its Sent-At (Q-5). The service mints both rows' ids
and answers them in the DurabilityAck; the retry under the same key, sent later with a fresh Sent-At, is answered byte
for byte as the first write and appends nothing (FR-037), a write without Sent-At is refused 400, the key reused for another request is refused IDEMPOTENCY_KEY_REUSED, and an annotation releasing the claim
sends its members as null, which the client must send, not drop (a null clear). Through the Mission route (#436, FR-004),
it then writes two typed Mission-level rows (a first NextStepIssued, with its authority and guard outcomes, and a
FollowUpRecorded pull request) under a key: its retry is answered byte for byte and appends nothing, the key reused for
other rows is refused, two further unkeyed rows (a WPCreated with agent and model beside its actor, and a
StepTransitionRefused from the step the Mission is at, with its guard outcomes) are appended, and a retired type
(MissionNextInvoked) is no row the client builds; the client refuses what the 13.0.0 additions refuse (a state name
over 64 code points, a guard result of no closed value, a verified authority without its source, agent on a step row,
a refused step transition with no guard outcome), and the stored-row forms StoredWorkPackageRow and StoredMissionRow,
which no operation reaches, refuse an undeclared member as every closed form does, and an optional member that is not
nullable refuses null (landing review M2, e). It then stops the service. The read probe
(#434: the read service runs beside the write service on the same root and storage) reads its endpoint file, which has
the write service's keys and the contract and storage it bound, is refused without the token the client sends from
that file, checks the handshake and the health, lists the Mission with that row as its latest transition, reads the
Mission and the work package by their ids alone (#418: no location parameter), finds the row in the work package's
history with the members #411 serves and the first attempt's sent_at, paged by its event_id cursor, resumes the event stream
from an event_id (Q-6: the overview's streamCursor is the last line's event_id, the SSE id of a row its event_id, a byte
cursor refused 400 invalid_stream_cursor) and from the all-zero ULID, which a Mission with an empty ledger serves as its
streamCursor and from which the stream serves every row from the start (Q-7), reads the Mission's position and history
from its own ledger (the refused step transition moving nothing), the 13.0.0 additions served as sent, and stops the
service; every line of that ledger then reads as a StoredMissionRow, keyed and unkeyed, and is written back by the
client as the same JCS bytes (FR-006, SC-010). Each
probe also decodes an answer carrying an enum value the client does not know: a WriteRefusal code, an open enum
(x-enum-open), is kept as written (the _missing_ of the template change); a Mission's ledger state, a closed enum, is
refused (FR-039, #436). Exit 0 when every probe answers as expected, 1 when one does not.
"""

from __future__ import annotations

import json
import re
import sys

# The event_id of the row check.sh seeds; the service mints the id of the row the write probe appends.
SEEDED = "00000000000000000000000001"
# The Mission check.sh seeds with an empty work-package ledger, and the all-zero ULID its overview serves as its
# streamCursor: the event stream's point before every row (Q-7).
EMPTY_MISSION = "01J6XW9KQT7M0YB3N4R5CQZ2EY"
ZERO_ULID = "0" * 26
ULID = re.compile(r"[0-9A-HJKMNP-TV-Z]{26}")
KEY = "python-client-check.claim-1"
MISSION_KEY = "python-client-check.advance-1"
# The Sent-At every write carries (Q-5), and the later one a retry sends: sent_at takes no part in a retry's equivalence.
SENT_AT = "2026-11-07T10:00:01+00:00"
RETRY_SENT_AT = "2026-11-07T10:03:00+00:00"
# The activation the first write names its project by (#461); its retry and the release send none.
ACTIVATION_ID = "python-client-check"
# The definition both rows are made under, as check.sh seeds it.
DEFINITION = {
    "lifecycle_id": "python-client-check",
    "definition_ref": "kitty-specs/mission/mission-type/",
    "revision": "sha256:0",
}
# The protocol major the write probe negotiates and sends in Spec-Kitty-Write-Protocol.
WRITE_PROTOCOL = 2
# Enum values no contract version defines.
UNKNOWN_CODE = "A_CODE_FROM_A_LATER_CONTRACT"
UNKNOWN_LEDGER = "a_ledger_state_from_a_later_contract"
UNKNOWN_REASON = "an_anomaly_from_a_later_contract"
UNKNOWN_READ_CODE = "a_read_code_from_a_later_contract"
# The 13.0.0 additions of 27 Dec (#436 WP09), which the write probe sends and the status probe reads back as sent: the
# authority and the guard outcomes of a step transition (#429, #393), and the harness and model beside a lifecycle row's
# actor (#261).
STEP_AUTHORITY = {
    "kind": "operator",
    "basis": "verified",
    "source": "https://example.org/authority/operator",
}
GUARD_OUTCOMES = [
    {"guard": "transition-context-complete", "result": "pass", "blocking": True},
    {
        "guard": "review-ref",
        "result": "fail",
        "blocking": False,
        "findings": [{"message": "no review reference", "path": "review_ref", "severity": "info"}],
    },
]
PROVENANCE = {"agent": "codex", "model": None}
# The guard outcomes of a step transition refused because no guard set passes (#393, Q-13): required and never empty.
REFUSED_OUTCOMES = [
    {
        "guard": "transition-context-complete",
        "result": "fail",
        "blocking": True,
        "findings": [{"message": "the actor was not named", "path": "actor", "severity": "error"}],
    },
]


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


def claim(mission_id: str, reason: str | None, to_lane: str = "claimed") -> dict[str, object]:
    """The transition the write probe sends: no event_id, which the service mints, and no claim member (FR-038)."""
    return {
        "kind": "transition",
        "mission_id": mission_id,
        "wp_id": "WP01",
        "from_lane": "planned",
        "to_lane": to_lane,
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


# The claim the unit's annotation records, and the release that clears it with nulls.
CLAIM = {"agent": "python-client-check", "shell_pid": 4242, "role": "implementer"}
RELEASE = {"agent": None, "shell_pid": None, "role": None}


def write(endpoint_file: str, mission_id: str) -> None:
    import openkitty_events_mission_write_client as client
    from openkitty_events_mission_write_client.models.annotation_row import AnnotationRow
    from openkitty_events_mission_write_client.models.durability_ack import DurabilityAck
    from openkitty_events_mission_write_client.models.transition_unit_request import (
        TransitionUnitRequest,
    )
    from openkitty_events_mission_write_client.models.write_refusal import WriteRefusal

    with open(endpoint_file, encoding="utf-8") as handle:
        endpoint = json.load(handle)
    configuration = client.Configuration(
        host=f"http://127.0.0.1:{endpoint['port']}/api/v1", access_token=endpoint["token"]
    )
    ready(endpoint, WRITE_PROTOCOL, "write")
    with client.ApiClient(configuration) as api_client:
        unit = TransitionUnitRequest.from_dict(
            {"transition": claim(mission_id, None), "annotation": CLAIM}
        )
        work_packages = client.WorkPackagesApi(api_client)
        first = work_packages.record_work_package_transition_without_preload_content(
            mission_id,
            WRITE_PROTOCOL,
            SENT_AT,
            unit,
            idempotency_key=KEY,
            activation_id=ACTIVATION_ID,
        )
        check(first.status == 201, f"the write answered {first.status}: {first.data!r}")
        first_bytes = first.data
        ack = DurabilityAck.from_json(first_bytes.decode("utf-8"))
        check(
            len(ack.event_ids) == 2
            and all(ULID.fullmatch(event_id) is not None for event_id in ack.event_ids),
            f"the service minted {ack.event_ids} for a transition and its annotation",
        )
        check(
            SEEDED < ack.event_ids[0] < ack.event_ids[1],
            f"the minted ids {ack.event_ids} are not after the ledger's, in row order",
        )

        # The retry under the same key (a lost response), sent later with a fresh Sent-At, appends nothing and is answered
        # byte for byte as the first write: sent_at is no part of a retry's equivalence (Q-5).
        again = work_packages.record_work_package_transition_without_preload_content(
            mission_id, WRITE_PROTOCOL, RETRY_SENT_AT, unit, idempotency_key=KEY
        )
        check(
            again.status == first.status and again.data == first_bytes,
            f"the retry under the same key answered {again.status}: {again.data!r}, not {first_bytes!r}",
        )

        # The key reused for another request is a real refusal, decoded as a WriteRefusal; the same answer with a code
        # the client does not know is kept.
        other = TransitionUnitRequest.from_dict({"transition": claim(mission_id, "another row")})
        try:
            work_packages.record_work_package_transition(
                mission_id, WRITE_PROTOCOL, SENT_AT, other, idempotency_key=KEY
            )
            check(False, "a reused Idempotency-Key with another request was acknowledged")
        except client.ApiException as refused:
            check(refused.status == 422, f"the reused key answered {refused.status}")
            refusal = WriteRefusal.from_json(refused.body)
        check(refusal.code == "IDEMPOTENCY_KEY_REUSED", f"the refusal reads {refusal}")
        later = WriteRefusal.from_dict({**refusal.to_dict(), "code": UNKNOWN_CODE})
        check(later.code == UNKNOWN_CODE, f"an unknown refusal code reads {later.code!r}")
        check(
            later.to_dict()["code"] == UNKNOWN_CODE,
            f"an unknown refusal code is written back as {later.to_dict()['code']!r}",
        )

        # A write without Sent-At is refused 400 and writes nothing (Q-5). The client requires the header, so the probe sends
        # this one by hand, with the client's own token and protocol header.
        unsent = without_sent_at(endpoint, mission_id, unit.to_json())
        check(unsent[0] == 400, f"a write without Sent-At answered {unsent[0]}: {unsent[1]!r}")
        check(
            WriteRefusal.from_json(unsent[1]).code == "REQUEST_MALFORMED",
            f"the refusal of a write without Sent-At reads {unsent[1]!r}",
        )

        # The release clears the claim: each member is sent as null, which the client must keep in the body.
        release = AnnotationRow.from_dict(
            {
                "kind": "annotation",
                "mission_id": mission_id,
                "wp_id": "WP01",
                "at": "2026-11-07T10:05:00+00:00",
                "actor": "python-client-check",
                "delta": RELEASE,
            }
        )
        check(
            release.to_dict()["delta"] == RELEASE,
            f"the release's nulls are not sent: {release.to_dict()['delta']}",
        )
        released = work_packages.record_inner_state_annotation(
            mission_id, WRITE_PROTOCOL, SENT_AT, release
        )
        check(
            len(released.event_ids) == 1 and released.event_ids[0] > ack.event_ids[1],
            f"the release was acknowledged as {released.event_ids}",
        )
        mission_ids = mission_rows(client, api_client, mission_id)
    stop(endpoint, WRITE_PROTOCOL)
    print(
        f"write probe: handshake, health, one transition with its definition and its claim annotation, minted"
        f" {ack.event_ids}, its retry under the same Idempotency-Key with a fresh Sent-At answered byte for byte and appended"
        " nothing, a write without Sent-At refused 400, the key reused for another request refused 422, the claim released with null members; Mission rows"
        f" {mission_ids} written (a step with its authority and guard outcomes, a lifecycle row with agent and model, a refused"
        " step transition), their"
        " keyed retry answered byte for byte, the key reused refused 422, MissionNextInvoked no row; a state name over 64"
        " code points, a guard result of no closed value, a verified authority without its source, agent on a step row and"
        " a refused step transition without guard outcomes refused by the client, and a state name and a Mission id with"
        " a trailing line break; StoredWorkPackageRow and StoredMissionRow refusing an undeclared member and a null"
        " idempotency_key, and a null authority or guard_outcomes refused; shutdown answered; an unknown refusal code is"
        " kept as written"
    )


def without_sent_at(endpoint: dict[str, object], mission_id: str, body: str) -> tuple[int, str]:
    """A transition unit sent with every header the client sends but Sent-At: (status, body)."""
    import urllib.error
    import urllib.request

    request = urllib.request.Request(
        f"http://127.0.0.1:{endpoint['port']}/api/v1/missions/{mission_id}/work-package-transitions",
        data=body.encode("utf-8"),
        method="POST",
        headers={
            "Authorization": f"Bearer {endpoint['token']}",
            "Spec-Kitty-Write-Protocol": str(WRITE_PROTOCOL),
            "Content-Type": "application/json",
            "Accept": "application/json",
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=30) as answer:
            return answer.status, answer.read().decode("utf-8")
    except urllib.error.HTTPError as refused:
        return refused.code, refused.read().decode("utf-8")


def mission_row(mission_id: str, event_type: str, payload: dict[str, object]) -> dict[str, object]:
    """A Mission-level row (FR-004): the envelope and the typed payload of its variant; no event_id, which the service mints."""
    return {
        "event_type": event_type,
        "mission_id": mission_id,
        "at": "2026-11-07T10:10:00+00:00",
        "definition": {"definition_ref": "python-client-check", "revision": "sha256:0"},
        "payload": payload,
    }


ACTOR = {"actor_id": "python-client-check", "actor_type": "service"}


def mission_rows(client, api_client, mission_id: str) -> list[str]:
    """The Mission route through the generated client (#436): typed rows, a keyed retry, a reused key, an unkeyed row."""
    from openkitty_events_mission_write_client.models.durability_ack import DurabilityAck
    from openkitty_events_mission_write_client.models.mission_row import MissionRow
    from openkitty_events_mission_write_client.models.mission_rows_request import MissionRowsRequest
    from openkitty_events_mission_write_client.models.write_refusal import WriteRefusal

    issued = mission_row(
        mission_id,
        "NextStepIssued",
        {
            "run_id": "run-1",
            "step_id": "assess",
            "agent_id": "python-client-check",
            "actor": ACTOR,
            "from_step": None,
            "event": "next",
            "authority": STEP_AUTHORITY,
            "guard_outcomes": GUARD_OUTCOMES,
        },
    )
    follow_up = mission_row(
        mission_id,
        "FollowUpRecorded",
        {
            "follow_up_type": "pr",
            "pr_number": 441,
            "mission_slug": "python-client-check",
            "recorded_by": "python-client-check",
        },
    )
    request = MissionRowsRequest.from_dict(
        {"rows": [issued, follow_up], "context": {"actor": "python-client-check"}}
    )
    check(
        request.to_dict()["rows"] == [issued, follow_up],
        f"the client changed the rows it sends: {request.to_dict()['rows']}",
    )
    missions = client.MissionsApi(api_client)
    first = missions.record_mission_rows_without_preload_content(
        mission_id, WRITE_PROTOCOL, SENT_AT, request, idempotency_key=MISSION_KEY
    )
    check(first.status == 201, f"the Mission write answered {first.status}: {first.data!r}")
    ids = DurabilityAck.from_json(first.data.decode("utf-8")).event_ids
    check(len(ids) == 2 and ids[0] < ids[1], f"the Mission rows were acknowledged as {ids}")
    again = missions.record_mission_rows_without_preload_content(
        mission_id, WRITE_PROTOCOL, RETRY_SENT_AT, request, idempotency_key=MISSION_KEY
    )
    check(
        again.status == 201 and again.data == first.data,
        f"the Mission retry answered {again.status}: {again.data!r}, not {first.data!r}",
    )
    other = MissionRowsRequest.from_dict(
        {"rows": [follow_up], "context": {"actor": "python-client-check"}}
    )
    try:
        missions.record_mission_rows(
            mission_id, WRITE_PROTOCOL, SENT_AT, other, idempotency_key=MISSION_KEY
        )
        check(False, "a reused Idempotency-Key with other Mission rows was acknowledged")
    except client.ApiException as refused:
        check(refused.status == 422, f"the reused Mission key answered {refused.status}")
        check(
            WriteRefusal.from_json(refused.body).code == "IDEMPOTENCY_KEY_REUSED",
            f"the Mission refusal reads {refused.body}",
        )
    # The unkeyed rows: a lifecycle row naming its harness and, as unknown, no model (#261): null is sent, not dropped; and
    # a step transition refused from the step the Mission is at (#393, Q-13), which moves nothing.
    unkeyed_rows = [work_package_created(mission_id), step_transition_refused(mission_id)]
    created = MissionRowsRequest.from_dict(
        {"rows": unkeyed_rows, "context": {"actor": "python-client-check"}}
    )
    check(
        created.to_dict()["rows"] == unkeyed_rows,
        f"the client changed the rows it sends: {created.to_dict()['rows']}",
    )
    unkeyed = missions.record_mission_rows(mission_id, WRITE_PROTOCOL, RETRY_SENT_AT, created)
    check(
        len(unkeyed.event_ids) == 2 and ids[1] < unkeyed.event_ids[0] < unkeyed.event_ids[1],
        f"the unkeyed rows were acknowledged as {unkeyed.event_ids}",
    )
    # FR-047: MissionNextInvoked is retired; the client builds no such row.
    try:
        MissionRow.from_dict(dict(issued, event_type="MissionNextInvoked"))
        check(False, "the client built a MissionNextInvoked row")
    except ValueError:
        pass
    mission_tolerance(mission_id)
    additions_refused(mission_id)
    stored_forms_closed(mission_id)
    return ids + unkeyed.event_ids


UNKNOWN_MEMBER = "a_member_no_contract_declares"


def work_package_created(mission_id: str) -> dict[str, object]:
    """A WPCreated row with agent and model beside its actor (#261)."""
    return mission_row(
        mission_id,
        "WPCreated",
        {
            "mission_slug": "python-client-check",
            "wp_id": "WP02",
            "wp_title": "Second package",
            "depends_on": [],
            "actor": "python-client-check",
            **PROVENANCE,
        },
    )


def step_transition_refused(mission_id: str) -> dict[str, object]:
    """A StepTransitionRefused row (#393, Q-13): the transition from the step the Mission is at, refused, with its outcomes."""
    return mission_row(
        mission_id,
        "StepTransitionRefused",
        {
            "run_id": "run-1",
            "from_step": "assess",
            "event": "next",
            "actor": ACTOR,
            "guard_outcomes": REFUSED_OUTCOMES,
        },
    )


def additions_refused(mission_id: str) -> None:
    """The client refuses what the 13.0.0 additions refuse: a state name over 64 code points (#386), a guard result of no
    closed value (#393), a verified authority without its source (#429), agent on a row with no actor handle (#261), a
    refused step transition without a guard outcome (#393, Q-13), and a value with a trailing line break where a pattern
    applies, a state name and a Mission id (#386 item (b), Q-15: every pattern ends with the anchor guard, not $, which
    Python's re also matches before a final line break)."""
    from openkitty_events_mission_write_client.models.mission_row import MissionRow
    from openkitty_events_mission_write_client.models.transition_unit_request import (
        TransitionUnitRequest,
    )

    longest = "\U0001f600" * 64
    accepted = TransitionUnitRequest.from_dict({"transition": claim(mission_id, None, longest)})
    check(
        accepted.to_dict()["transition"]["to_lane"] == longest,
        "a state name of 64 code points was not kept",
    )
    try:
        TransitionUnitRequest.from_dict({"transition": claim(mission_id, None, longest + "s")})
        check(False, "the client built a transition to a state name of 65 code points")
    except ValueError:
        pass
    for broken in (
        claim(mission_id, None, "claimed\n"),
        {**claim(mission_id, None), "mission_id": mission_id + "\n"},
    ):
        try:
            TransitionUnitRequest.from_dict({"transition": broken})
            check(False, f"the client built a transition with a trailing line break: {broken}")
        except ValueError:
            pass
    issued = mission_row(
        mission_id,
        "NextStepIssued",
        {
            "run_id": "run-1",
            "step_id": "assess",
            "agent_id": "python-client-check",
            "actor": ACTOR,
            "from_step": None,
            "event": "next",
        },
    )
    for name, value in (
        ("guard_outcomes", [{"guard": "g", "result": "passed"}]),
        ("authority", {"kind": "operator", "basis": "verified"}),
    ):
        try:
            MissionRow.from_dict({**issued, "payload": {**issued["payload"], name: value}})
            check(False, f"the client built a NextStepIssued with the {name} {value}")
        except ValueError:
            pass
    try:
        MissionRow.from_dict({**issued, "payload": {**issued["payload"], "agent": "codex"}})
        check(False, "the client built a NextStepIssued with agent")
    except ValueError:
        pass
    refused = step_transition_refused(mission_id)
    without = {
        name: value for name, value in refused["payload"].items() if name != "guard_outcomes"
    }
    for payload in (without, {**without, "guard_outcomes": []}):
        try:
            MissionRow.from_dict({**refused, "payload": payload})
            check(
                False,
                f"the client built a StepTransitionRefused with {payload.get('guard_outcomes', 'no')} guard outcomes",
            )
        except ValueError:
            pass


def expect_refused(build, what: str) -> None:
    """``build()`` must raise ValueError (pydantic's ValidationError is one): the client refuses ``what``."""
    try:
        build()
    except ValueError:
        return
    check(False, f"the client accepted {what}")


def stored_forms_closed(mission_id: str) -> None:
    """The stored-row forms no operation of the write contract reaches are closed like every other form (landing review
    M2): StoredWorkPackageRow and StoredMissionRow each read and write back a stored line and refuse an undeclared member
    (their models used to keep it in additional_properties). An optional member that is not nullable refuses an
    explicit null instead of taking it and dropping it on the way back (finding e): an annotation's authority, a
    step's authority and guard outcomes, a stored row's idempotency_key."""
    from openkitty_events_mission_write_client.models.annotation_row import AnnotationRow
    from openkitty_events_mission_write_client.models.mission_row import MissionRow
    from openkitty_events_mission_write_client.models.stored_mission_row import StoredMissionRow
    from openkitty_events_mission_write_client.models.stored_work_package_row import (
        StoredWorkPackageRow,
    )

    issued = mission_row(
        mission_id,
        "NextStepIssued",
        {
            "run_id": "run-1",
            "step_id": "assess",
            "agent_id": "python-client-check",
            "actor": ACTOR,
            "from_step": None,
            "event": "next",
        },
    )
    stored = {
        StoredWorkPackageRow: {
            "event_id": ZERO_ULID[:-1] + "1",
            "sent_at": SENT_AT,
            "row": claim(mission_id, None),
        },
        StoredMissionRow: {"event_id": ZERO_ULID[:-1] + "1", "sent_at": SENT_AT, "row": issued},
    }
    for model, line in stored.items():
        check(model.from_dict(line).to_dict() == line, f"a {model.__name__} does not round-trip")
        expect_refused(
            lambda: model.from_dict({**line, UNKNOWN_MEMBER: True}),
            f"an undeclared member of {model.__name__}",
        )
        expect_refused(
            lambda: model.from_dict({**line, "idempotency_key": None}),
            f"a null idempotency_key in {model.__name__}",
        )
    annotation = {
        "kind": "annotation",
        "mission_id": mission_id,
        "wp_id": "WP01",
        "at": "2026-11-07T10:05:00+00:00",
        "actor": "python-client-check",
        "delta": {"note": "n"},
    }
    check(
        AnnotationRow.from_dict(annotation).to_dict() == annotation,
        "an annotation does not round-trip",
    )
    expect_refused(
        lambda: AnnotationRow.from_dict({**annotation, "authority": None}),
        "a null annotation authority",
    )
    for name in ("authority", "guard_outcomes"):
        expect_refused(
            lambda: MissionRow.from_dict({**issued, "payload": {**issued["payload"], name: None}}),
            f"a null {name} on a NextStepIssued",
        )


def mission_tolerance(mission_id: str) -> None:
    """FR-039, SC-013, the client side of the Mission rows: an unknown member is kept in each open object and refused in a
    closed form (disallowAdditionalPropertiesIfNotPresent; the open objects declare their openness)."""
    from openkitty_events_mission_write_client.models.mission_row import MissionRow

    runtime = {"actor_type": "service", "actor_id": "runtime"}
    rows = {
        "cleared_merge": mission_row(
            mission_id,
            "MissionReopened",
            {
                "mission_slug": "python-client-check",
                "reason": "regression found",
                "reopened_by": "python-client-check",
                "reopened_at": "2026-11-07T10:10:00+00:00",
                "cleared_merge": {"merged_at": "2026-11-07T10:00:00+00:00"},
            },
        ),
        "significance_score": mission_row(
            mission_id,
            "SignificanceEvaluated",
            {
                "run_id": "run-1",
                "decision_id": "d1",
                "step_id": "assess",
                "significance_score": {"band": "medium"},
                "effective_band": "medium",
                "actor": runtime,
            },
        ),
        "actual_participants": mission_row(
            mission_id,
            "DecisionPointResolved",
            {
                "origin_surface": "planning_interview",
                "decision_point_id": "dp-1",
                "run_id": "run-1",
                "mission_slug": "python-client-check",
                "mission_type": "software-dev",
                "terminal_outcome": "resolved",
                "final_answer": "yes",
                "actual_participants": [{"participant_id": "p1", "participant_type": "human"}],
                "resolved_by": "python-client-check",
                "state_entered_at": "2026-11-07T10:10:00Z",
            },
        ),
        "policy_source": mission_row(
            mission_id,
            "RetrospectiveSkipped",
            {
                "skip_reason": "ci",
                "skip_reason_source": "ci_environment",
                "policy_source": {"timing": "default"},
                "bypassed_provenance_kind": "runtime_strict_gate",
                "would_have_attempted": False,
                "actor": {"kind": "runtime", "id": "python-client-check", "display": None},
            },
        ),
    }
    for location, row in rows.items():
        check(MissionRow.from_dict(row).to_dict() == row, f"the {location} row does not round-trip")
        opened = json.loads(json.dumps(row))
        target = opened["payload"][location]
        (target[0] if isinstance(target, list) else target)[UNKNOWN_MEMBER] = {"kept": True}
        check(
            MissionRow.from_dict(opened).to_dict() == opened,
            f"an unknown member of the open {location} was not kept",
        )
        closed = json.loads(json.dumps(row))
        closed["payload"][UNKNOWN_MEMBER] = True
        try:
            MissionRow.from_dict(closed)
            check(False, f"an unknown member of the closed payload beside {location} was accepted")
        except ValueError:
            pass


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
        first_page = missions.get_work_packages_history(mission_id, limit=1)
        second_page = missions.get_work_packages_history(
            mission_id, limit=500, after=first_page.next
        )
        mission_history = missions.get_mission_history(mission_id)
        try:
            missions.get_work_packages_history(mission_id, after="not-a-cursor")
            check(False, "an unusable history cursor was accepted")
        except client.ApiException as refused:
            check(refused.status == 400, f"an unusable history cursor answered {refused.status}")
            refusal = client.ReadRefusal.from_json(refused.body)
            check(refusal.code == "invalid_history_cursor", f"the cursor refusal reads {refusal}")
        # The event stream resumes from an event_id (Q-6): from the one before the last line, it serves the last.
        resumed = first_row_event(endpoint, mission_id, history.rows[-2].event_id)
        # Q-7: a Mission whose ledger holds no row serves the all-zero ULID, and a stream resumed from it starts at
        # the first row of the ledger.
        empty = missions.get_mission(EMPTY_MISSION)
        from_zero = first_row_event(endpoint, mission_id, ZERO_ULID)
        stream_refusal = stream_refused(endpoint, mission_id, "0:" + "0" * 64)
        check(
            stream_refusal[0] == 400,
            f"a byte cursor on the event stream answered {stream_refusal[0]}",
        )
        stream_problem = client.StreamRefusal.from_json(stream_refusal[1])
        check(
            stream_problem.code == "invalid_stream_cursor",
            f"the stream cursor refusal reads {stream_problem}",
        )
    stop(endpoint, None)

    listed = {mission.mission_id: mission for mission in page.items}
    check(mission_id in listed, f"the Mission {mission_id} is not listed: {sorted(listed)}")
    mission = listed[mission_id]
    check(mission.work_packages is None, "the listing serves an overview without its work packages")
    check(
        one.model_copy(update={"work_packages": None}) == mission,
        f"the Mission read by its id differs from its item of the listing: {one}",
    )
    check(mission.ledger == "read", f"the Mission's ledger reads {mission.ledger!r}")
    # The overview's streamCursor is the event_id of the last line of the work-package ledger (Q-6), and a stream
    # resumed from the line before it serves that line with its event_id as the SSE id.
    check(
        mission.stream_cursor == history.rows[-1].event_id,
        f"the overview's streamCursor reads {mission.stream_cursor!r}",
    )
    check(
        resumed == (history.rows[-1].event_id, history.rows[-1].event_id),
        f"the resumed stream served {resumed}",
    )
    check(
        empty.ledger == "read" and empty.stream_cursor == ZERO_ULID,
        f"the overview of a Mission with an empty ledger reads {empty.ledger!r}, streamCursor {empty.stream_cursor!r}",
    )
    check(
        EMPTY_MISSION in listed and listed[EMPTY_MISSION].stream_cursor == ZERO_ULID,
        "the listing serves the empty Mission with the all-zero ULID as its streamCursor",
    )
    check(
        from_zero == (SEEDED, SEEDED),
        f"the stream resumed from the all-zero ULID served first {from_zero}",
    )
    # The row the write probe appended (once: its retry appended nothing) is the Mission's latest transition in record
    # order (event_id), and the ledger records two: the seeded row and the written one.
    written_id = mission.last_transition.event_id if mission.last_transition else None
    check(
        written_id is not None and ULID.fullmatch(written_id) is not None and written_id > SEEDED,
        f"latest transition {written_id}",
    )
    check(
        mission.transition_count == 2, f"the Mission counts {mission.transition_count} transitions"
    )
    check(
        work_package.state == "claimed" and work_package.last_transition.event_id == written_id,
        f"the work package reads {work_package}",
    )
    # F7: the claim slots come from annotations only; the release's nulls cleared them.
    check(
        work_package.slots.agent is None and work_package.slots.shell_pid is None,
        f"the released claim reads {work_package.slots}",
    )
    # LedgerState is not one of FR-039's open enums (#436): the client refuses a value it does not know.
    try:
        client.MissionOverview.from_dict({**mission.to_dict(), "ledger": UNKNOWN_LEDGER})
        check(False, "an unknown ledger state was accepted by a closed enum")
    except ValueError:
        pass
    # A closed read form refuses a member it does not know (disallowAdditionalPropertiesIfNotPresent).
    try:
        client.WorkPackageState.from_dict({**work_package.to_dict(), "a_later_member": 1})
        check(False, "an unknown member of WorkPackageState was accepted")
    except ValueError:
        pass
    # An id with a trailing line break is of no form (#386 item (b), Q-15): the patterns end with (?![\s\S]), not $.
    for model, served in (
        (client.MissionOverview, {**mission.to_dict(), "missionId": mission_id + "\n"}),
        (client.WorkPackageState, {**work_package.to_dict(), "wpId": "WP01\n"}),
    ):
        try:
            model.from_dict(served)
            check(False, f"the client read {model.__name__} with an id ending in a line break")
        except ValueError:
            pass
    # FR-039's open enums of the read contract keep a value a later release adds, and write it back as read.
    anomaly = client.FoldAnomaly.from_dict(
        {
            "reason": UNKNOWN_REASON,
            "eventId": SEEDED,
            "wpId": None,
            "stateHeld": None,
            "path": None,
            "value": None,
        }
    )
    check(anomaly.reason == UNKNOWN_REASON, f"an unknown anomaly reason reads {anomaly.reason!r}")
    later = client.ReadRefusal.from_dict({**refusal.to_dict(), "code": UNKNOWN_READ_CODE})
    check(
        later.to_dict()["code"] == UNKNOWN_READ_CODE,
        f"an unknown read refusal code is written back as {later.to_dict()['code']!r}",
    )

    # The work package's history serves every line of its ledger as stored, in record order (event_id): the seeded
    # transition, the written one, its claim annotation and the release. The written rows carry the first attempt's
    # sent_at, not the retry's (Q-5).
    rows = history.rows
    check(
        len(rows) == 4
        and [item.event_id for item in rows] == sorted(item.event_id for item in rows)
        and rows[0].event_id == SEEDED
        and rows[1].event_id == written_id,
        f"the work package history holds {[item.event_id for item in rows]}",
    )
    check(
        [item.sent_at for item in rows[1:]] == [SENT_AT] * 3,
        f"the written lines were sent at {[item.sent_at for item in rows[1:]]}",
    )
    # The first attempt's activation_id, on both its lines; the release sent none (#461).
    check(
        [item.activation_id for item in rows] == [None, ACTIVATION_ID, ACTIVATION_ID, None],
        f"the lines carry the activation ids {[item.activation_id for item in rows]}",
    )
    written = rows[1].row.actual_instance
    check(
        (written.from_lane, written.to_lane) == (None, "claimed")
        or (written.from_lane, written.to_lane) == ("planned", "claimed"),
        f"the written row reads {written.from_lane} -> {written.to_lane}",
    )
    check(
        written.execution_mode == "direct_repo",
        f"the written row's recorded members read {written}",
    )
    served = written.definition
    check(
        (served.lifecycle_id, served.definition_ref, served.revision)
        == (DEFINITION["lifecycle_id"], DEFINITION["definition_ref"], DEFINITION["revision"]),
        f"the written row's definition reads {served}",
    )
    check(
        history.anomalies == [] and history.next is None,
        f"the history reports {history.anomalies}, next {history.next}",
    )
    # The event_id cursor (Q-4): one record, then the rest after its cursor, is the whole history once.
    paged = [item.event_id for item in first_page.rows + second_page.rows]
    check(paged == [item.event_id for item in rows], f"the paged history holds {paged}")
    # Each served item round-trips through the generated client unchanged: the stored row as the ledger holds it.
    ledger = os.path.join(storage_dir, mission_id, "status.events.jsonl")
    with open(ledger, encoding="utf-8") as handle:
        stored = [json.loads(line) for line in handle.read().split("\n") if line]
    for item, line in zip(rows, stored):
        written_back = item.to_dict()
        check(
            written_back == line, f"the history item {written_back} is not the stored line {line}"
        )

    # The Mission's own ledger (#436): the position the written NextStepIssued records (the StepTransitionRefused written
    # after it moves nothing, #393, Q-13), its four rows in the history,
    # and each stored line read and written back by the generated client as the same JCS bytes.
    position = one.mission_position
    check(
        position is not None and position.state == "at" and position.step == "assess",
        f"the Mission's position reads {position}",
    )
    served = [item.event_id for item in mission_history.rows]
    check(len(served) == 4, f"the Mission's history holds {served}")
    stored_round_trip(os.path.join(storage_dir, mission_id, "mission.events.jsonl"), served)
    # The 13.0.0 additions (#436 WP09) are served as the write probe sent them: the step's authority and guard outcomes
    # (#429, #393) and the lifecycle row's agent and model, the unknown model as null (#261).
    payloads = {
        item.row.to_dict()["event_type"]: item.row.to_dict()["payload"]
        for item in mission_history.rows
    }
    issued = payloads.get("NextStepIssued", {})
    check(
        issued.get("authority") == STEP_AUTHORITY
        and issued.get("guard_outcomes") == GUARD_OUTCOMES,
        f"the NextStepIssued is served as {issued}",
    )
    created = payloads.get("WPCreated", {})
    check(
        {name: created.get(name, "absent") for name in PROVENANCE} == PROVENANCE,
        f"the WPCreated is served as {created}",
    )
    refused = payloads.get("StepTransitionRefused", {})
    check(
        refused.get("from_step") == "assess" and refused.get("guard_outcomes") == REFUSED_OUTCOMES,
        f"the StepTransitionRefused is served as {refused}",
    )
    print(
        f"status probe: the endpoint has both services' keys, a call without the token is refused 401, handshake and"
        f" health; Mission {mission_id} listed and read by its id with {written_id} as latest transition, WP01"
        " read by its id with its claim released, and WP01's history serves each stored line with the first attempt's sent_at,"
        " paged by its event_id cursor and round-tripping through the generated items; an unusable cursor is refused 400;"
        " the overview's streamCursor is the last line's event_id, and the event stream resumed from an event_id serves"
        " the next line with its event_id as the SSE id, a byte cursor refused 400 invalid_stream_cursor;"
        " an empty ledger's streamCursor is the all-zero ULID, from which the stream serves the first row;"
        " the Mission's position and history read from its own ledger, whose stored rows round-trip through"
        " StoredMissionRow, a step's authority and guard outcomes, a lifecycle row's agent and model and a refused step"
        " transition served as sent, the refusal moving nothing;"
        " an unknown ledger state, an unknown member of a closed form and an id with a trailing line break are refused,"
        " an unknown"
        " anomaly reason and read refusal code are kept; shutdown answered"
    )


def _stream(endpoint: dict[str, object], query: str):
    import http.client

    connection = http.client.HTTPConnection("127.0.0.1", int(endpoint["port"]), timeout=30)
    connection.request(
        "GET",
        f"/api/v1/events?{query}",
        headers={"Authorization": f"Bearer {endpoint['token']}", "Accept": "text/event-stream"},
    )
    return connection, connection.getresponse()


def first_row_event(endpoint: dict[str, object], mission_id: str, after: str) -> tuple[str, str]:
    """The SSE id and the data's event_id of the first row event of a stream resumed after the event_id (Q-6)."""
    connection, response = _stream(endpoint, f"missionId={mission_id}&streamCursor={after}")
    try:
        check(response.status == 200, f"the resumed stream answered {response.status}")
        name = event_id = data = None
        while True:
            line = response.readline().decode("utf-8")
            check(line != "", "the resumed stream ended before a row event")
            line = line.rstrip("\n")
            if line == "":
                if name == "row":
                    return event_id, json.loads(data)["event_id"]
                name = event_id = data = None
            elif line.startswith("event:"):
                name = line[len("event:") :].strip()
            elif line.startswith("id:"):
                event_id = line[len("id:") :].strip()
            elif line.startswith("data:"):
                data = line[len("data:") :].strip()
    finally:
        connection.close()


def stream_refused(endpoint: dict[str, object], mission_id: str, cursor: str) -> tuple[int, str]:
    """The status and body of an event stream request with a cursor the service refuses."""
    connection, response = _stream(endpoint, f"missionId={mission_id}&streamCursor={cursor}")
    try:
        return response.status, response.read().decode("utf-8")
    finally:
        connection.close()


def stored_round_trip(ledger: str, served: list[str]) -> None:
    """Every stored Mission row reads as a StoredMissionRow and is written back unchanged (FR-006, SC-010)."""
    from openkitty_events_mission_write_client.models.stored_mission_row import StoredMissionRow

    with open(ledger, encoding="utf-8") as handle:
        lines = [line for line in handle.read().split("\n") if line]
    check([json.loads(line)["event_id"] for line in lines] == served, f"the ledger holds {lines}")
    keyed = 0
    for line in lines:
        stored = StoredMissionRow.from_json(line)
        written = json.dumps(
            stored.to_dict(), sort_keys=True, separators=(",", ":"), ensure_ascii=False
        )
        check(written == line, f"the stored row {line} is written back as {written}")
        keyed += stored.idempotency_key is not None
    check(keyed == 2, f"{keyed} of the stored rows carry the key, not 2")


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
