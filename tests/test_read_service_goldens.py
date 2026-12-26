"""The read service's conformance goldens agree with the package's reading of the same logs (#380).

The Mission Status read service serves, per Mission, the latest recorded state of each work package
(``workPackages``), a count of those states (``stateCounts``) and the log's transition markers
(``transitionCount``, ``lastTransitionEventId``). Its goldens under ``service/src/test/resources/conformance`` are the
service's own output (byte-level Core parity is retired, and the goldens are not absolute truth), so on
their own they could only pin the service to itself. This test is the independent leg: for every
served golden it reduces the same log with ``spec_kitty_events.diary.reduce``, the authority for what a
log records, and checks that the golden says the same thing. A fold change on either side that changes
the recorded state of a log fails here. Since #436 the ledgers hold stored lines, which this test reads back
into the package's flat rows.

Events 13 reads referenced rows only (Operator ruling of 25 December 2026): a Mission whose log holds a
lane row without a ``definition`` was written for Events 12. The package refuses such a log
(``diary.Events12LogError``, code ``EVENTS_12_LOG``, #396) and the service lists the Mission with
``ledger: events_12`` and every record member null (nothing was read, so nothing is served in its
place); this test checks that the service serves that marker exactly
for the logs the package refuses with that code.
"""

from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Any

import pytest

from spec_kitty_events.diary import EVENTS_12_LOG, Events12LogError, State, reduce

ROOT = Path(__file__).resolve().parents[1] / "service/src/test/resources/conformance"
ULID = re.compile(r"^[0-9A-HJKMNP-TV-Z]{26}$")


def _manifest_fixtures() -> list[tuple[str, str]]:
    manifest = json.loads((ROOT / "manifest.json").read_text(encoding="utf-8"))
    fixtures = []
    for entry in manifest["classes"]:
        if entry["parity"] != "golden":
            continue
        for fixture in entry["fixtures"]:
            # javaOnly fixtures have no golden; a knownDivergence golden would record what the service does not serve
            # (none is tagged since #404: an unterminated final line is not yet written, and both torn-final-line
            # goldens are the service's reading of the terminated rows, compared below like any other)
            if {"javaOnly", "knownDivergence"} & set(fixture.get("tags", [])):
                continue
            fixtures.append((entry["tag"], fixture["name"]))
    return fixtures


def _served(tag: str, name: str) -> dict[str, Any] | None:
    golden = json.loads((ROOT / tag / name / "golden/missions.json").read_text(encoding="utf-8"))
    return None if "refusal" in golden else golden


# Served since #436 where the package refuses them: an actor's profile_source is the writer's vocabulary, served as
# sent (ADR-0010 D-8 amended, ADR-0012), while the package still checks it against a closed list and against profile.
HOST_VALUES = {
    ("malformed-rows", "profile-source-null-mismatch"),
    ("malformed-rows", "profile-source-unknown"),
}

SERVED = [
    fixture
    for fixture in _manifest_fixtures()
    if _served(fixture[0], fixture[1]) is not None and fixture not in HOST_VALUES
]


def _ledger(fixture_dir: Path, mission_id: str) -> Path:
    # the service reads the ledgers of its own storage, one folder per mission_id (#418)
    return fixture_dir / "kitty-events" / mission_id / "status.events.jsonl"


def _rows(ledger: Path) -> list[dict[str, Any]]:
    if not ledger.is_file():
        return []
    raw = ledger.read_bytes()
    # only terminated lines are the record: an unterminated final line is not yet written (#404)
    terminated = raw[: raw.rfind(b"\n") + 1]
    return [
        _flat(json.loads(line)) for line in terminated.decode("utf-8").splitlines() if line.strip()
    ]


def _flat(line: dict[str, Any]) -> dict[str, Any]:
    """The package's flat row of a stored line (#436): the row with its event_id (and key) beside its members.

    The services store ``{event_id, idempotency_key?, row}`` with the row's ``kind`` (``transition`` included);
    the package reads the flat row, a transition without a ``kind``. A line of another form is passed on.
    """
    if not (isinstance(line, dict) and "row" in line and "event_id" in line):
        return line
    flat = dict(line["row"])
    flat["event_id"] = line["event_id"]
    if "idempotency_key" in line:
        flat["idempotency_key"] = line["idempotency_key"]
    if flat.get("kind") == "transition":
        del flat["kind"]
    return flat


def _lane(value: Any) -> str:
    return str(getattr(value, "value", value))


def _expected_wp(wp_id: str, state: dict[str, Any]) -> dict[str, Any]:
    """The WorkPackageSummary the package's reading gives, before the service's nullable projection."""
    if state.get("last_event_id") is None:
        # annotations only: the package holds it in its uninitialized lane, the service serves no state
        return {
            "wpId": wp_id,
            "state": None,
            "definition": None,
            "lastEventId": None,
            "lastTransitionAt": None,
        }
    definition = state["definition"]
    served_definition = {
        "lifecycleId": definition["lifecycle_id"],
        "definitionRef": definition["definition_ref"],
        "revision": definition["revision"],
    }
    return {
        "wpId": wp_id,
        "state": _lane(state["lane"]),
        "definition": served_definition,
        "lastEventId": state["last_event_id"],
        "lastTransitionAt": state["last_transition_at"],
    }


def _read(rows: list[dict[str, Any]]) -> State | Events12LogError:
    """The package's reading of a log: its state, or its refusal of a log written for Events 12."""
    try:
        return reduce(rows)
    except Events12LogError as refusal:
        assert refusal.code == EVENTS_12_LOG
        return refusal


def _projected_id(value: str | None, served: str | None) -> bool:
    """A served id equals the package's, or is null where the service may not serve it (not clean, too long)."""
    if served == value:
        return True
    return (
        served is None and value is not None and (len(value) > 64 or "/" in value or "@" in value)
    )


@pytest.mark.parametrize(("tag", "name"), SERVED, ids=[f"{t}/{n}" for t, n in SERVED])
def test_every_served_golden_holds_the_state_diary_reduce_reconstructs(tag: str, name: str) -> None:
    fixture_dir = ROOT / tag / name
    golden = _served(tag, name)
    assert golden is not None
    by_id = {item["missionId"]: item for item in golden["items"]}
    checked = 0
    for folder in sorted((fixture_dir / "kitty-events").glob("*/")):
        mission_id = folder.name
        item = by_id.get(mission_id)
        if item is None:
            continue
        rows = _rows(_ledger(fixture_dir, mission_id))
        state = _read(rows)
        if isinstance(state, Events12LogError):
            assert item["ledger"] == "events_12", mission_id
            record = ("workPackages", "stateCounts", "wpTotal", "lastTransitionEventId")
            assert all(item[key] is None for key in record), mission_id
            assert item["transitionCount"] is None and item["streamCursor"] is None, mission_id
            checked += 1
            continue
        assert item["ledger"] == "read", mission_id
        expected = sorted(
            (_expected_wp(wp_id, wp_state) for wp_id, wp_state in state.work_packages.items()),
            key=lambda wp: wp["wpId"],
        )
        served = item["workPackages"]
        assert [wp["wpId"] for wp in served] == [wp["wpId"] for wp in expected]
        for got, want in zip(served, expected, strict=True):
            assert got["state"] == want["state"], (mission_id, got["wpId"])
            assert got["definition"] == want["definition"], (mission_id, got["wpId"])
            assert got["lastTransitionAt"] == want["lastTransitionAt"], (mission_id, got["wpId"])
            assert _projected_id(want["lastEventId"], got["lastEventId"]), (mission_id, got["wpId"])
        counts: dict[str, int] = {}
        for wp in expected:
            if wp["state"] is not None:
                counts[wp["state"]] = counts.get(wp["state"], 0) + 1
        assert item["stateCounts"] == counts
        assert item["wpTotal"] == len(state.work_packages)
        assert item["transitionCount"] == state.event_count
        last = state.last_event_id
        assert item["lastTransitionEventId"] == (
            last if last is not None and ULID.match(last) else None
        )
        checked += 1
    assert checked == len(golden["items"]), "every served Mission was checked"


def test_the_goldens_exercise_states_under_definitions_an_events_12_log_and_a_work_package_with_no_state() -> (
    None
):
    """Non-vacuity: the served goldens hold states under more than one definition, an Events 12 log and an annotation-only work package."""
    documents = [_served(tag, name) for tag, name in SERVED]
    items = [item for doc in documents if doc for item in doc["items"]]
    wps = [wp for item in items for wp in item["workPackages"] or []]
    assert all((wp["definition"] is None) == (wp["state"] is None) for wp in wps)
    assert (
        len(
            {
                json.dumps(wp["definition"], sort_keys=True)
                for wp in wps
                if wp["definition"] is not None
            }
        )
        > 1
    )
    assert any(wp["state"] is None for wp in wps)
    assert any(item["ledger"] == "events_12" for item in items)
    assert len(SERVED) > 15
