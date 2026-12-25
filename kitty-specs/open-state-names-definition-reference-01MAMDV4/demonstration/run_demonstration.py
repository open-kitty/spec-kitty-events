#!/usr/bin/env python3
"""Events 13 demonstration: write and read referenced rows and operational facts through the services.

The Operator's ruling "Operational facts in Events 13" asks to "demonstrate writing and retrieving the
records through the actual service boundary". This script does that against the built jars, with the
request shapes of the write contract (`contracts/mission-write`, the shapes core's
`specify_cli/status/write_service_protocol.py` sends), then reconstructs the record from a fresh clone.
The undertaking is deliberately unfamiliar to Events (a research inquiry, not software delivery): its
activities, progression, operational facts and outcome are recorded and recovered without Events
understanding its methodology. Events is a ledger (Operator ruling of 25 December 2026): it checks the
form and continuity of the record and decides nothing.

1. A git repository whose Events storage (`kitty-events/`, spec-kitty-events#418) holds one
   research-inquiry Mission (WP01, WP02) and one Mission whose log was written for Events 12, each in
   `kitty-events/<mission_id>/status.events.jsonl`. There is no `kitty-specs/`, no `meta.json`, no
   `tasks/` folder and no `.kittify/`: Events reads none of them (a Mission is its `mission_id`, a
   well-formed `wpId` is the work package's identity). The research Mission's log starts with the
   Mission-level `MissionCreated` row Core writes itself; the write service has no Mission-level route.
2. The write service (`command-cli serve --root <project> --state-dir <dir>`) records, over HTTP, in the
   ledger of the Mission each request's path names. Every row is sent without an `event_id`: the
   service mints it and answers it (#418); a fact's `lane_event_id` is the id the service answered for
   that lane row. Every write carries an `Idempotency-Key`; one write is retried under its key and
   answered as a replay, and the key is then reused for another row and refused 422:
   - WP01 null -> proposed -> investigating -> challenged -> investigating -> accepted (referenced rows);
   - WP02 null -> proposed -> investigating;
   - a stale referenced write and a forced stale one (both refused 409, nothing written);
   - an unreferenced row (refused 400 at the write edge: a transition row needs a definition);
   - a referenced row dated far in the future (refused 400: it would sort after every later row
     and block the work package, as the record orders a work package's rows by `at` as text);
   - one fact of each type: progression_outcome (taken and refused), contribution_boundary, admission,
     landing;
   - a referenced row for the Events 12 Mission (refused 409 `EVENTS_12_LOG`, nothing written).
3. The log is committed; the read service (`mission-status-api`) serves /missions, the Mission and each
   work package by its id alone, the Mission history, the history of each work package (#411: with
   the row's evidence, review and execution mode as written) and the complete change feed of the
   Mission, and refuses the Events 12 Mission's history with 422 `EVENTS_12_LOG` while listing it with
   `ledger: events_12` and its record members null.
4. A fresh `git clone` is read by the package (`diary.reduce`) and by a second read service; both agree
   with what the first one served.

Usage: run_demonstration.py <repo root> <out dir>. Needs the jars built (`:command-cli:bootJar`,
`:mission-status-api:bootJar`), JDK 25 on PATH, and the package importable (`uv run`).
"""

from __future__ import annotations

import json
import shutil
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

from spec_kitty_events.diary import reduce

MISSION_ID = "01J38000000000000000000D01"
SLUG = "research-inquiry-demo"
EVENTS_12_ID = "01J38000000000000000000D12"
EVENTS_12_SLUG = "events-12-mission"
EMPTY_DIGEST = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
DEFINITION = {
    "lifecycle_id": "research-inquiry",
    "definition_ref": "architectural-research",
    "revision": "sha256:1f0c6e0d4a7b9e2c3d5f8a1b6c4e7d9f0a2b3c5d6e8f9a1b2c3d4e5f6a7b8c9d",
}
# The request context is the actor only: the Mission is the path's, its ledger the service's (#418).
CONTEXT = {"actor": "claude"}
# The id the write service minted for the row the script numbers n (#418: a client sends no event_id).
MINTED: dict[int, str] = {}


def ulid(n: int) -> str:
    return MINTED[n]


def at(minute: int) -> str:
    return f"2026-12-24T10:{minute:02d}:00+00:00"


def git(repo: Path, *args: str) -> str:
    return subprocess.run(
        ["git", "-C", str(repo), *args], check=True, capture_output=True, text=True
    ).stdout


def free_port() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return int(s.getsockname()[1])


def request(
    method: str, url: str, body: Any = None, headers: dict[str, str] | None = None
) -> tuple[int, Any]:
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(
        url,
        data=data,
        method=method,
        headers={"Content-Type": "application/json", **(headers or {})},
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read()
            return resp.status, json.loads(raw) if raw else None
    except urllib.error.HTTPError as err:
        raw = err.read()
        return err.code, json.loads(raw) if raw else None


def wait_until(probe: Any, what: str, seconds: float = 90) -> Any:
    deadline = time.time() + seconds
    while time.time() < deadline:
        try:
            value = probe()
            if value:
                return value
        except (OSError, ValueError, urllib.error.URLError):
            pass
        time.sleep(0.5)
    raise SystemExit(f"timed out waiting for {what}")


def ledger(root: Path, mission_id: str) -> Path:
    """Where the write service keeps a Mission's ledger: its storage, one folder per mission_id (#418)."""
    return root / "kitty-events" / mission_id / "status.events.jsonl"


def make_project(root: Path) -> None:
    mission = ledger(root, MISSION_ID)
    mission.parent.mkdir(parents=True)
    mission.write_text(json.dumps(MISSION_CREATED, sort_keys=True) + "\n")
    old = ledger(root, EVENTS_12_ID)
    old.parent.mkdir(parents=True)
    # a lane row without a definition: written for Events 12, which Events 13 neither reads nor appends to
    old.write_text(
        json.dumps(
            {
                "actor": "claude",
                "at": "2026-11-01T09:00:00+00:00",
                "event_id": "01J38000000000000000OLD001",
                "evidence": None,
                "execution_mode": "worktree",
                "force": False,
                "from_lane": "planned",
                "reason": None,
                "review_ref": None,
                "to_lane": "claimed",
                "wp_id": "WP01",
            },
            sort_keys=True,
        )
        + "\n"
    )
    git(root, "init", "--quiet", "-b", "main")
    git(root, "-c", "user.name=demo", "-c", "user.email=demo@example.invalid", "add", "-A")
    git(
        root,
        "-c",
        "user.name=demo",
        "-c",
        "user.email=demo@example.invalid",
        "commit",
        "--quiet",
        "-m",
        "Mission",
    )


MISSION_CREATED = {
    "aggregate_id": SLUG,
    "aggregate_type": "Mission",
    "event_id": "01J38000000000000000DEM000",
    "event_type": "MissionCreated",
    "payload": {},
    "project_slug": None,
    "project_uuid": None,
    "schema_version": "5.0.0",
    "timestamp": "2026-12-24T09:00:00+00:00",
}


def read_feed(url: str, count: int, seconds: float = 30) -> list[dict[str, Any]]:
    """The first ``count`` events of a server-sent event stream, each as its name and data."""
    events: list[dict[str, Any]] = []
    name: str | None = None
    req = urllib.request.Request(url, headers={"Accept": "text/event-stream"})
    deadline = time.time() + seconds
    with urllib.request.urlopen(req, timeout=seconds) as resp:
        while len(events) < count and time.time() < deadline:
            line = resp.readline().decode("utf-8").rstrip("\n")
            if line.startswith("event:"):
                name = line.split(":", 1)[1].strip()
            elif line.startswith("data:") and name is not None:
                events.append({"event": name, "data": json.loads(line.split(":", 1)[1])})
                name = None
    return events


def lane_row(wp: str, frm: str | None, to: str, minute: int, **extra: Any) -> dict[str, Any]:
    row = {
        "mission_slug": SLUG,
        "mission_id": MISSION_ID,
        "wp_id": wp,
        "from_lane": frm,
        "to_lane": to,
        "at": at(minute),
        "actor": "claude",
        "force": False,
        "execution_mode": "worktree",
        "reason": None,
        "review_ref": None,
        "evidence": None,
        "definition": DEFINITION,
    }
    row.update(extra)
    return row


def fact(
    wp: str, minute: int, fact_type: str, payload: dict[str, Any], **extra: Any
) -> dict[str, Any]:
    row = {
        "kind": "operational_fact",
        "mission_id": MISSION_ID,
        "mission_slug": SLUG,
        "wp_id": wp,
        "at": at(minute),
        "actor": "claude",
        "fact_type": fact_type,
        "payload": payload,
    }
    row.update(extra)
    return row


def main() -> int:
    repo_root, out = Path(sys.argv[1]).resolve(), Path(sys.argv[2]).resolve()
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    project, clone = out / "project", out / "clone"
    project.mkdir()
    make_project(project)
    transcript: list[dict[str, Any]] = []

    writer = subprocess.Popen(
        [
            "java",
            "-jar",
            str(repo_root / "service/command-cli/build/libs/command-cli.jar"),
            "serve",
            # the storage boundary and the service's own state directory; it runs no git (#404)
            "--root",
            str(project),
            "--state-dir",
            str(out / "write-state"),
            "--idle-timeout",
            "600",
        ],
        stdout=(out / "write-service.log").open("w"),
        stderr=subprocess.STDOUT,
    )
    readers: list[subprocess.Popen[bytes]] = []
    try:
        endpoint_file = out / "write-state" / "endpoint.json"
        endpoint = wait_until(
            lambda: endpoint_file.exists() and json.loads(endpoint_file.read_text()),
            "endpoint.json",
        )
        base = f"http://127.0.0.1:{endpoint['port']}/api/v1"
        auth = {"Authorization": f"Bearer {endpoint['token']}", "Spec-Kitty-Write-Protocol": "1"}

        def write(
            label: str, n: int, path: str, body: dict[str, Any], expect: int, key: str | None = None
        ) -> Any:
            # every write names itself with an Idempotency-Key, so a retry of it is a replay (#418)
            key = key or f"demo-{n}"
            status, answer = request(
                "POST",
                f"{base}/missions/{MISSION_ID}/{path}",
                body,
                dict(auth, **{"Idempotency-Key": key}),
            )
            transcript.append(
                {
                    "step": label,
                    "path": path,
                    "idempotency_key": key,
                    "status": status,
                    "expected": expect,
                    "answer": answer,
                }
            )
            if status != expect:
                raise SystemExit(f"{label}: expected {expect}, got {status}: {answer}")
            if status == 201:
                MINTED.setdefault(n, answer["eventIds"][0])
            return answer

        def unit(
            label: str, n: int, row: dict[str, Any], expect: int = 201, key: str | None = None
        ) -> Any:
            return write(
                label,
                n,
                "work-package-transitions",
                {"wpId": row["wp_id"], "rows": [row], "context": CONTEXT},
                expect,
                key,
            )

        journey = [
            (None, "proposed"),
            ("proposed", "investigating"),
            ("investigating", "challenged"),
            ("challenged", "investigating"),
            ("investigating", "accepted"),
        ]
        for i, (frm, to) in enumerate(journey, start=1):
            unit(f"WP01 {frm} -> {to}", i, lane_row("WP01", frm, to, i))
        for i, (frm, to) in enumerate(journey[:2], start=11):
            unit(f"WP02 {frm} -> {to}", i, lane_row("WP02", frm, to, i - 10))
        # a retry of WP01's first write under its key: the first acknowledgement, nothing appended (#418)
        replayed = unit(
            "WP01 retry of its first write under the same Idempotency-Key",
            1,
            lane_row("WP01", None, "proposed", 1),
        )
        # the key reused for another row: refused, nothing written
        unit(
            "WP01 Idempotency-Key reused for another row",
            99,
            lane_row("WP01", "accepted", "challenged", 50),
            422,
            key="demo-1",
        )
        unit(
            "WP01 stale referenced write",
            20,
            lane_row("WP01", "investigating", "rejected", 20),
            409,
        )
        unit(
            "WP01 forced stale write (no exemption)",
            21,
            lane_row("WP01", "challenged", "rejected", 21, force=True, reason="override"),
            409,
        )
        unreferenced = lane_row("WP02", "investigating", "accepted", 22)
        unreferenced.pop("definition")
        unit("WP02 unreferenced row (a transition row needs a definition)", 22, unreferenced, 400)
        unit(
            "WP02 far-future at (would block the record order)",
            23,
            lane_row("WP02", "investigating", "challenged", 23, at="9999-12-31T23:59:59+00:00"),
            400,
        )

        def record(label: str, n: int, row: dict[str, Any]) -> None:
            write(
                label,
                n,
                "operational-facts",
                {"wpId": row["wp_id"], "row": row, "context": CONTEXT},
                201,
            )

        record(
            "progression_outcome taken",
            30,
            fact(
                "WP01",
                30,
                "progression_outcome",
                {
                    "occurrence": "requested",
                    "from_state": "investigating",
                    "transition": {"to": "accepted", "event": "accept"},
                    "result": "taken",
                    "guard_outcomes": [
                        {"guard": "evidence-cited", "result": "pass", "blocking": True}
                    ],
                    "lane_event_id": ulid(5),
                },
                definition=DEFINITION,
            ),
        )
        record(
            "contribution_boundary",
            31,
            fact("WP01", 31, "contribution_boundary", {"contribution_id": "WP01-c2"}),
        )
        record(
            "admission",
            32,
            fact(
                "WP01",
                32,
                "admission",
                {
                    "decision": "admit",
                    "content_revision": "4b825dc642cb6eb9a060e54bf8d69288fbee4904",
                    "basis": {"kind": "review", "ref": "review-cycle://WP01/1"},
                    "lane_event_id": ulid(5),
                },
                actor="reviewer-renata",
            ),
        )
        record(
            "landing",
            33,
            fact(
                "WP01",
                33,
                "landing",
                {
                    "consolidation_id": "cons-1",
                    "content_revision": "4b825dc642cb6eb9a060e54bf8d69288fbee4904",
                    "target": "refs/heads/main",
                    "target_revision": "9fceb02d0ae598e95dc970b74767f19372d61af8",
                    "strategy": "squash",
                },
            ),
        )
        record(
            "progression_outcome refused",
            34,
            fact(
                "WP02",
                34,
                "progression_outcome",
                {
                    "occurrence": "requested",
                    "from_state": "investigating",
                    "transition": {"to": "accepted", "event": "accept"},
                    "result": "refused",
                    "reason": "blocking guard failed",
                    "guard_outcomes": [
                        {
                            "guard": "evidence-cited",
                            "result": "fail",
                            "blocking": True,
                            "findings": [{"message": "no source cited", "path": "research.md"}],
                        }
                    ],
                },
                definition=DEFINITION,
            ),
        )
        status, answer = request(
            "POST",
            f"{base}/missions/{EVENTS_12_ID}/work-package-transitions",
            {
                "wpId": "WP01",
                "rows": [
                    dict(
                        lane_row("WP01", "claimed", "in_progress", 40),
                        mission_id=EVENTS_12_ID,
                        mission_slug=EVENTS_12_SLUG,
                    )
                ],
                "context": CONTEXT,
            },
            auth,
        )
        transcript.append(
            {
                "step": "Events 12 Mission: a referenced row is refused (the log is Events 12)",
                "path": "work-package-transitions",
                "status": status,
                "expected": 409,
                "answer": answer,
            }
        )
        events_12_write_refused = (
            status == 409 and isinstance(answer, dict) and answer.get("code") == "EVENTS_12_LOG"
        )
        request("POST", f"{base}/shutdown", {}, auth)
        writer.wait(timeout=60)

        log = ledger(project, MISSION_ID)
        git(project, "-c", "user.name=demo", "-c", "user.email=demo@example.invalid", "add", "-A")
        git(
            project,
            "-c",
            "user.name=demo",
            "-c",
            "user.email=demo@example.invalid",
            "commit",
            "--quiet",
            "-m",
            "Status",
        )
        shutil.copy(log, out / "status.events.jsonl")

        def serve(root: Path, name: str) -> dict[str, Any]:
            port = free_port()
            proc = subprocess.Popen(
                [
                    "java",
                    "-jar",
                    str(repo_root / "service/build/libs/mission-status-api.jar"),
                    f"--mission-status.project-root={root}",
                    f"--mission-status.port={port}",
                ],
                stdout=(out / f"{name}.log").open("w"),
                stderr=subprocess.STDOUT,
            )
            readers.append(proc)
            rbase = f"http://127.0.0.1:{port}/api/v1"
            wait_until(
                lambda: request("GET", f"{rbase}/missions?pageSize=1")[0] == 200,
                f"{name} read service",
            )
            served = {"missions": request("GET", f"{rbase}/missions")}
            # every per-Mission read names the Mission by its id alone: the service reads the ledger
            # its storage keeps for that id (#418); no location travels
            served["mission"] = request("GET", f"{rbase}/missions/{MISSION_ID}")
            served["mission_history"] = request("GET", f"{rbase}/missions/{MISSION_ID}/history")
            for wp in ("WP01", "WP02"):
                served[f"{wp} summary"] = request(
                    "GET", f"{rbase}/missions/{MISSION_ID}/work-packages/{wp}"
                )
                served[wp] = request(
                    "GET", f"{rbase}/missions/{MISSION_ID}/work-packages/{wp}/history"
                )
            served["events_12_history"] = request("GET", f"{rbase}/missions/{EVENTS_12_ID}/history")
            served["events_12_stream"] = request("GET", f"{rbase}/events?missionId={EVENTS_12_ID}")
            # the complete change feed of the Mission: resumed from the start of its log (the reset
            # cursor, offset 0 with the digest of the empty input), so every recorded row is replayed
            served["feed"] = read_feed(
                f"{rbase}/events?missionId={MISSION_ID}&streamCursor=0:{EMPTY_DIGEST}",
                count=len(log.read_text().splitlines()),
            )
            proc.terminate()
            proc.wait(timeout=30)
            return served

        first = serve(project, "read-service")
        subprocess.run(["git", "clone", "--quiet", str(project), str(clone)], check=True)
        again = serve(clone, "read-service-clone")
        rows = [
            json.loads(line)
            for line in ledger(clone, MISSION_ID).read_text().splitlines()
            if line.strip()
        ]
        package = reduce(rows).to_dict()

        items = {item["missionId"]: item for item in first["missions"][1]["items"]}
        research, old = items[MISSION_ID], items[EVENTS_12_ID]
        feed = first["feed"]
        checks = {
            "clone serves what the original served": first == again,
            "no kitty-specs, no meta.json and no .kittify in the project": not (
                (project / "kitty-specs").exists()
                or any(project.rglob("meta.json"))
                or (project / ".kittify").exists()
            ),
            "the service minted every id, increasing in append order": [
                json.loads(line)["event_id"] for line in log.read_text().splitlines()[1:]
            ]
            == sorted(MINTED[n] for n in (1, 2, 3, 4, 5, 11, 12, 30, 31, 32, 33, 34)),
            "a retry under its Idempotency-Key is a replay with the first id": replayed["replayed"]
            is True
            and replayed["eventIds"] == [MINTED[1]],
            "every appended row carries its write's Idempotency-Key": all(
                json.loads(line).get("idempotency_key", "").startswith("demo-")
                for line in log.read_text().splitlines()[1:]
            ),
            "the Mission read by its id is its item of the listing": first["mission"][1]
            == research,
            "each work package read by its id is its entry of the overview": all(
                first[f"{wp} summary"][1] in research["workPackages"] for wp in ("WP01", "WP02")
            ),
            "the history serves the recorded execution mode, evidence and review members (#411)": all(
                {"executionMode", "evidence", "reviewRef", "reviewResult"} <= set(r)
                and r["executionMode"] == "worktree"
                for wp in ("WP01", "WP02")
                for r in first[wp][1]["records"]
                if r["kind"] == "transition"
            ),
            "WP01 accepted (read service)": research["stateCounts"].get("accepted") == 1,
            "WP02 investigating (read service)": research["stateCounts"].get("investigating") == 1,
            # Events records, Core executes (Operator ruling of 25 December 2026): the overview
            # serves the record and derives nothing a lifecycle executor decides
            "overview serves no derived status (read service)": not any(
                member in research
                for member in (
                    "statusLaneCounts",
                    "blockedCount",
                    "progress",
                    "lifecycleStatus",
                    "nextAction",
                )
            ),
            "Mission history serves the MissionCreated record": [
                (r["eventId"], r["eventType"]) for r in first["mission_history"][1]["records"]
            ]
            == [(MISSION_CREATED["event_id"], "MissionCreated")],
            "change feed carries every row in log order": [
                e["data"]["record"]["eventId"] for e in feed
            ]
            == [json.loads(line)["event_id"] for line in log.read_text().splitlines()],
            "change feed names each kind": [e["event"] for e in feed].count("transition") == 7
            and [e["event"] for e in feed].count("operational-fact") == 5
            and [e["event"] for e in feed].count("mission-event") == 1,
            "WP01 accepted (package, from the clone)": package["work_packages"]["WP01"]["lane"]
            == "accepted",
            "WP02 investigating (package)": package["work_packages"]["WP02"]["lane"]
            == "investigating",
            "five facts recorded (package)": sum(
                len(v) for v in package["operational_facts"].values()
            )
            == 5,
            "history carries the five facts": sum(
                1
                for wp in ("WP01", "WP02")
                for r in first[wp][1]["records"]
                if r["kind"] == "operational_fact"
            )
            == 5,
            "no anomaly (package)": "anomalies" not in package,
            "no anomaly (read service)": all(
                first[wp][1]["anomalies"] == [] for wp in ("WP01", "WP02")
            ),
            "refused writes and the replay left no row": len(rows) == 1 + 7 + 5
            and not any(n in MINTED for n in (20, 21, 22, 23, 99)),
            "Events 12 log refused on write (409 EVENTS_12_LOG), nothing written": (
                events_12_write_refused
                and len(ledger(project, EVENTS_12_ID).read_text().splitlines()) == 1
            ),
            "Events 12 log refused on read (422 EVENTS_12_LOG)": first["events_12_history"][0]
            == 422
            and first["events_12_history"][1]["code"] == "EVENTS_12_LOG"
            and first["events_12_stream"][0] == 422,
            "Events 12 Mission listed with ledger events_12, its record members null": old["ledger"]
            == "events_12"
            and all(
                old[member] is None
                for member in (
                    "workPackages",
                    "stateCounts",
                    "wpTotal",
                    "lastTransitionEventId",
                    "transitionCount",
                    "streamCursor",
                )
            ),
        }
        (out / "transcript.json").write_text(
            json.dumps(
                {
                    "writes": transcript,
                    "read_service": first,
                    "read_service_clone": again,
                    "package_reduce_of_clone": package,
                    "checks": checks,
                },
                indent=2,
                sort_keys=True,
            )
            + "\n"
        )
        for name, ok in checks.items():
            print(("PASS " if ok else "FAIL ") + name)
        return 0 if all(checks.values()) else 1
    finally:
        if writer.poll() is None:
            writer.terminate()
        for proc in readers:
            if proc.poll() is None:
                proc.terminate()


if __name__ == "__main__":
    raise SystemExit(main())
