#!/usr/bin/env python3
"""Events 13 demonstration of #402: a Mission's own history, written and read through the services.

SC-001 and SC-002 of `kitty-specs/mission-level-rows-01MAQGRN/spec.md`, run at service level against
the built jars. Every row is written through `POST /api/v1/missions/{id}/mission-rows` (the write
service, `command-cli serve`) and every read goes through the read service (`mission-status-api`).
No row is placed in a ledger by hand. Events is a ledger (Operator ruling of 25 December 2026): it
checks the form, identity and state continuity of the record and decides nothing.

1. An unfamiliar Mission Type, `evidence-review` (steps `assess`, `gather`, `report`), with no work
   packages, from `MissionCreated` to `MissionRunCompleted`. Each advance is one write, as Core writes
   it (`DecisionInputAnswered`, `NextStepAutoCompleted`, `NextStepIssued` with `from_step` and
   `event`). It includes an artifact-phase row (`SpecifyStarted`, `.v2`) and a decision row
   (`DecisionPointOpened`, `.v2`, in the decision envelope: `at`, no aggregate). Every row names the Mission
   by ULID and carries a `definition` reference with a sha256 revision.
2. Read back: the history serves every row as recorded, in order, with the ids the service minted;
   `missionPosition` is `at` each step in turn and `ended` from the last step after completion.
3. A fresh checkout: a second read service, on a new project root configured with the same storage
   directory, serves the same history and position.
4. A second performer (a second write service, its own fresh state directory, the same root and
   storage) moves the Mission from a step it has already left: `409 stale_from_step`, and the
   ledger's bytes are unchanged.
5. A back-edge (`report` -> `gather`) is recorded: Events applies no step graph.
6. A second Mission with a marker definition (`ungoverned`, with a free label) is recorded, its label
   stored and served as written.
7. A write retried under its `Idempotency-Key` answers the first acknowledgement with `replayed: true`;
   the key reused for other rows is `422 IDEMPOTENCY_KEY_REUSED`.
8. A third Mission with work packages: their transitions go through the work-package route into
   `status.events.jsonl`, the Mission rows into `mission.events.jsonl`; taking every work package to
   `done` leaves `missionPosition` unchanged.

Usage: run_demonstration.py <repo root> [<transcript.json>]. Needs the jars built
(`:command-cli:bootJar`, `:mission-status-api:bootJar`) and JDK 25 on PATH. Every file it makes is in
a temporary directory that is removed on exit; only the transcript, when named, is kept.
"""

from __future__ import annotations

import json
import socket
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

EVIDENCE = "01KTE5R3V1EWEV1DENCE0000A1"  # the evidence-review Mission, no work packages
MARKED = "01KTE5R3V1EWMARKER00000A02"  # the Mission with a marker definition
WITH_WPS = "01KTE5R3V1EWW0RKPACKA6EA03"  # the Mission with work packages
DEFINITION = {
    "definition_ref": "evidence-review",
    "revision": "sha256:9b1d5c0e7a3f2468ace13579bdf02468ace13579bdf02468ace13579bdf0246a",
}
# a work-package row's definition names its lifecycle; on a Mission row that part is optional (R3)
WP_DEFINITION = {"lifecycle_id": "evidence-review-wp", **DEFINITION}
MARKER = {"marker": "ungoverned", "label": "Field notes, kept the way the team writes them"}
ACTOR = {
    "actor_id": "agent-1",
    "actor_type": "llm",
    "display_name": "Agent 1",
    "provider": None,
    "model": None,
    "tool": None,
}
RUN_ID = "01KTE5R3V1EWRVN00000000001"
CONTEXT = {"actor": "claude"}


def at(minute: int) -> str:
    return f"2026-12-26T00:{minute:02d}:00+00:00"


# ---- rows, in the package's persisted-row forms without event_id (contracts/mission-write MissionRow)


def journal(event_type: str, mission: str, minute: int, **payload: Any) -> dict[str, Any]:
    return {
        "row_version": 1,
        "event_type": event_type,
        "timestamp": at(minute),
        "payload": {
            "run_id": RUN_ID,
            "actor": ACTOR,
            "mission_id": mission,
            "mission_slug": None,
            "definition": DEFINITION,
            **payload,
        },
    }


def created(mission: str, minute: int, mission_type: str, definition: Any) -> dict[str, Any]:
    return {
        "event_type": "MissionCreated",
        "aggregate_id": mission,
        "aggregate_type": "Mission",
        "schema_version": "5.0.0",
        "timestamp": at(minute),
        "payload": {
            "mission_id": mission,
            "mission_slug": mission_type,
            "mission_number": None,
            "mission_type": mission_type,
            "target_branch": "main",
            "wp_count": 0,
            "actor": "claude",
            "friendly_name": "Evidence review",
            "purpose_tldr": "Review the evidence for a claim.",
            "purpose_context": "An undertaking without work packages.",
            "created_at": at(minute),
            "definition": definition,
        },
        "project_uuid": None,
        "project_slug": None,
    }


def run_started(mission: str, minute: int) -> dict[str, Any]:
    return journal("MissionRunStarted", mission, minute, mission_type="evidence-review")


def issued(mission: str, minute: int, frm: str | None, to: str, event: str) -> dict[str, Any]:
    return journal(
        "NextStepIssued",
        mission,
        minute,
        step_id=to,
        agent_id="agent-1",
        from_step=frm,
        event=event,
    )


def requested(mission: str, minute: int, step: str) -> dict[str, Any]:
    return journal(
        "DecisionInputRequested",
        mission,
        minute,
        decision_id=f"proceed-{step}",
        step_id=step,
        question=f"Is {step} complete?",
        options=["yes", "no"],
        input_key="proceed",
    )


def answered(mission: str, minute: int, step: str) -> dict[str, Any]:
    return journal(
        "DecisionInputAnswered", mission, minute, decision_id=f"proceed-{step}", answer="yes"
    )


def autocompleted(mission: str, minute: int, step: str) -> dict[str, Any]:
    return journal(
        "NextStepAutoCompleted", mission, minute, step_id=step, agent_id="agent-1", result="success"
    )


def advance(
    mission: str, minute: int, frm: str, to: str, event: str = "next"
) -> list[dict[str, Any]]:
    """One advance, as Core writes it: the answer, the step done, the next step issued."""
    return [
        answered(mission, minute, frm),
        autocompleted(mission, minute, frm),
        issued(mission, minute, frm, to, event),
    ]


def completed(mission: str, minute: int, frm: str) -> dict[str, Any]:
    return journal(
        "MissionRunCompleted",
        mission,
        minute,
        mission_type="evidence-review",
        from_step=frm,
        event="next",
    )


def specify_started(mission: str, minute: int) -> dict[str, Any]:
    return {
        "event_type": "SpecifyStarted",
        "aggregate_id": mission,
        "aggregate_type": "Mission",
        "schema_version": "5.0.0",
        "timestamp": at(minute),
        "payload": {
            "mission_id": mission,
            "mission_slug": "evidence-review",
            "definition": DEFINITION,
            "mission_number": None,
            "actor": "claude",
            "at": at(minute),
            "artifact_path": "evidence/assessment.md",
        },
        "project_uuid": None,
        "project_slug": None,
    }


def decision_opened(mission: str, minute: int) -> dict[str, Any]:
    """An interview decision, as Core's decisions/emit.py writes it: the decision envelope (#427)."""
    return {
        "at": at(minute),
        "event_type": "DecisionPointOpened",
        "payload": {
            "origin_surface": "planning_interview",
            "decision_point_id": "01J0000000000000000000DP01",
            "mission_id": mission,
            "definition": DEFINITION,
            "run_id": "01J0000000000000000000RUN1",
            "mission_slug": "evidence-review",
            "mission_type": "evidence-review",
            "phase": "assess",
            "origin_flow": "specify",
            "question": "Which evidence counts?",
            "options": ["primary", "secondary"],
            "input_key": "evidence_scope",
            "step_id": "assess",
            "actor_id": "claude",
            "actor_type": "llm",
            "state_entered_at": at(minute),
            "recorded_at": at(minute),
        },
    }


def lane_row(wp: str, frm: str | None, to: str, minute: int) -> dict[str, Any]:
    return {
        "mission_slug": "evidence-review-with-wps",
        "mission_id": WITH_WPS,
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
        "definition": WP_DEFINITION,
    }


# ---- plumbing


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


class Writer:
    """One write service (`command-cli serve`) on a root, a state directory and a storage directory."""

    def __init__(self, jar: Path, root: Path, state: Path, storage: Path, log: Path) -> None:
        self.proc = subprocess.Popen(
            [
                "java",
                "-jar",
                str(jar),
                "serve",
                "--root",
                str(root),
                "--state-dir",
                str(state),
                "--storage-dir",
                str(storage),
                "--idle-timeout",
                "600",
            ],
            stdout=log.open("w"),
            stderr=subprocess.STDOUT,
        )
        endpoint_file = state / "endpoint.json"
        endpoint = wait_until(
            lambda: endpoint_file.exists() and json.loads(endpoint_file.read_text()),
            f"{state.name}/endpoint.json",
        )
        self.base = f"http://127.0.0.1:{endpoint['port']}/api/v1"
        self.auth = {
            "Authorization": f"Bearer {endpoint['token']}",
            "Spec-Kitty-Write-Protocol": "1",
        }

    def post(self, mission: str, route: str, body: Any, key: str | None) -> tuple[int, Any]:
        headers = dict(self.auth)
        if key is not None:
            headers["Idempotency-Key"] = key
        return request("POST", f"{self.base}/missions/{mission}/{route}", body, headers)

    def stop(self) -> None:
        if self.proc.poll() is None:
            request("POST", f"{self.base}/shutdown", {}, self.auth)
            try:
                self.proc.wait(timeout=60)
            except subprocess.TimeoutExpired:
                self.proc.terminate()


class Reader:
    """One read service (`mission-status-api`) on a project root and a storage directory."""

    def __init__(self, jar: Path, root: Path, storage: Path, log: Path) -> None:
        port = free_port()
        self.proc = subprocess.Popen(
            [
                "java",
                "-jar",
                str(jar),
                f"--mission-status.project-root={root}",
                f"--mission-status.storage-dir={storage}",
                f"--mission-status.port={port}",
            ],
            stdout=log.open("w"),
            stderr=subprocess.STDOUT,
        )
        self.base = f"http://127.0.0.1:{port}/api/v1"
        wait_until(
            lambda: request("GET", f"{self.base}/missions?pageSize=1")[0] == 200, "read service"
        )

    def get(self, path: str) -> Any:
        status, body = request("GET", f"{self.base}{path}")
        if status != 200:
            raise SystemExit(f"GET {path}: {status} {body}")
        return body

    def position(self, mission: str) -> Any:
        return self.get(f"/missions/{mission}")["missionPosition"]

    def stop(self) -> None:
        if self.proc.poll() is None:
            self.proc.terminate()
            self.proc.wait(timeout=30)


def lines(path: Path) -> list[dict[str, Any]]:
    return [json.loads(line) for line in path.read_text().splitlines() if line.strip()]


def main() -> int:
    repo = Path(sys.argv[1]).resolve()
    transcript_out = Path(sys.argv[2]).resolve() if len(sys.argv) > 2 else None
    write_jar = repo / "service/command-cli/build/libs/command-cli.jar"
    read_jar = repo / "service/build/libs/mission-status-api.jar"
    for mission in (EVIDENCE, MARKED, WITH_WPS):
        assert len(mission) == 26, mission

    with tempfile.TemporaryDirectory(prefix="demo-402-") as tmp:
        work = Path(tmp)
        root, storage, fresh_root = work / "project", work / "storage", work / "fresh-checkout"
        root.mkdir()
        fresh_root.mkdir()
        transcript: list[dict[str, Any]] = []
        checks: dict[str, bool] = {}
        services: list[Writer | Reader] = []
        try:
            performer_a = Writer(write_jar, root, work / "state-a", storage, work / "write-a.log")
            services.append(performer_a)
            reader = Reader(read_jar, root, storage, work / "read.log")
            services.append(reader)
            # the rows each Mission was sent, in order, and the ids the service minted for them
            sent: dict[str, list[dict[str, Any]]] = {EVIDENCE: [], MARKED: [], WITH_WPS: []}
            minted: dict[str, list[str]] = {EVIDENCE: [], MARKED: [], WITH_WPS: []}
            positions: list[tuple[str, Any]] = []

            def write(
                label: str,
                mission: str,
                rows: list[dict[str, Any]],
                expect: int = 201,
                key: str | None = None,
                performer: Writer = performer_a,
            ) -> Any:
                body = {"rows": rows, "context": CONTEXT}
                status, answer = performer.post(mission, "mission-rows", body, key)
                transcript.append(
                    {
                        "step": label,
                        "mission": mission,
                        "route": "mission-rows",
                        "idempotency_key": key,
                        "event_types": [r["event_type"] for r in rows],
                        "status": status,
                        "expected": expect,
                        "answer": answer,
                    }
                )
                if status != expect:
                    raise SystemExit(f"{label}: expected {expect}, got {status}: {answer}")
                if status == 201 and not answer.get("replayed"):
                    sent[mission].extend(rows)
                    minted[mission].extend(answer["eventIds"])
                return answer

            def where(label: str, mission: str = EVIDENCE) -> Any:
                position = reader.position(mission)
                positions.append((label, position))
                return position

            # ---- 1. the evidence-review Mission, from its creation to its end
            m = EVIDENCE
            write("MissionCreated", m, [created(m, 0, "evidence-review", DEFINITION)], key="ev-1")
            p_created = where("after MissionCreated")
            write(
                "run started, first step issued (null -> assess)",
                m,
                [run_started(m, 1), issued(m, 1, None, "assess", "start")],
                key="ev-2",
            )
            p_assess = where("after the first move")
            write(
                "SpecifyStarted (artifact phase, .v2) and DecisionPointOpened (decision envelope, .v2)",
                m,
                [specify_started(m, 2), decision_opened(m, 2)],
                key="ev-3",
            )
            write("decision requested at assess", m, [requested(m, 3, "assess")], key="ev-4")
            gather_rows = advance(m, 4, "assess", "gather")
            first_ack = write("advance assess -> gather", m, gather_rows, key="ev-5")
            p_gather = where("after assess -> gather")

            # ---- 7. the same write retried under its key: the first acknowledgement, nothing appended
            ledger = storage / m / "mission.events.jsonl"
            before_retry = ledger.read_bytes()
            replay = write("retry of the advance under key ev-5", m, gather_rows, key="ev-5")
            after_retry = ledger.read_bytes()
            reused = write(
                "key ev-5 reused for other rows",
                m,
                [requested(m, 5, "gather")],
                expect=422,
                key="ev-5",
            )
            checks[
                "7. a retry under its Idempotency-Key answers the first ack, replayed, nothing appended"
            ] = (
                replay["replayed"] is True
                and replay["eventIds"] == first_ack["eventIds"]
                and replay["appendedLines"] == 0
                and before_retry == after_retry
            )
            checks[
                "7. the key reused for other rows is 422 IDEMPOTENCY_KEY_REUSED, nothing appended"
            ] = (
                reused.get("code") == "IDEMPOTENCY_KEY_REUSED"
                and ledger.read_bytes() == after_retry
            )

            # ---- 4. a second performer reads the position, then performer A moves first
            performer_b = Writer(
                write_jar, root, work / "state-b-fresh", storage, work / "write-b.log"
            )
            services.append(performer_b)
            b_read = reader.position(m)
            write("decision requested at gather", m, [requested(m, 6, "gather")], key="ev-6")
            write(
                "advance gather -> report (performer A)",
                m,
                advance(m, 7, "gather", "report"),
                key="ev-7",
            )
            p_report = where("after gather -> report")
            before_stale = ledger.read_bytes()
            stale = write(
                "performer B advances from gather, already left",
                m,
                advance(m, 8, b_read["step"], "report"),
                expect=409,
                key="ev-b-1",
                performer=performer_b,
            )
            checks["4. a second performer's move from the left step is 409 stale_from_step"] = (
                b_read["step"] == "gather"
                and stale.get("code") == "TRANSITION_REJECTED"
                and stale.get("type") == "urn:spec-kitty:write-refusal:stale_from_step"
            )
            checks["4. the refused write left the ledger's bytes unchanged"] = (
                ledger.read_bytes() == before_stale
            )
            checks["4. the position after the refusal is still report"] = (
                reader.position(m) == p_report
            )

            # ---- 5. a back-edge the definition allows, recorded (Events applies no graph)
            write(
                "back-edge report -> gather (performer B, after re-reading)",
                m,
                advance(m, 9, reader.position(m)["step"], "gather", event="revise"),
                key="ev-b-2",
                performer=performer_b,
            )
            p_back = where("after the back-edge report -> gather")
            write("advance gather -> report", m, advance(m, 10, "gather", "report"), key="ev-8")
            p_report_again = where("after gather -> report again")
            write("MissionRunCompleted from report", m, [completed(m, 11, "report")], key="ev-9")
            p_ended = where("after MissionRunCompleted")
            checks["5. the back-edge report -> gather is recorded and the position is gather"] = (
                p_back["state"] == "at"
                and p_back["step"] == "gather"
                and p_back["event"] == "revise"
            )

            types = [row["event_type"] for row in sent[m]]
            checks[
                "1. the evidence-review Mission is recorded from MissionCreated to MissionRunCompleted, every write as expected"
            ] = (
                types[0] == "MissionCreated"
                and types[-1] == "MissionRunCompleted"
                and types.count("NextStepIssued") == 5
                and all(t["status"] == t["expected"] for t in transcript if t["mission"] == m)
            )

            # ---- 2. read back: history and position
            history = reader.get(f"/missions/{m}/history")
            recorded = lines(ledger)
            records = history["records"]
            checks["2. the history serves every row, in ledger order, with the minted ids"] = [
                (r["eventId"], r["eventType"]) for r in records
            ] == [(i, row["event_type"]) for i, row in zip(minted[m], sent[m], strict=True)]
            checks["2. each served row is the ledger's row as recorded"] = [
                r["row"] for r in records
            ] == recorded
            checks[
                "2. each recorded row is the row sent, plus its event_id and idempotency_key"
            ] = all(
                {k: v for k, v in row.items() if k not in ("event_id", "idempotency_key")} == want
                for row, want in zip(recorded, sent[m], strict=True)
            ) and all(row["event_id"] in minted[m] for row in recorded)
            checks["2. the service minted every id, distinct and increasing in append order"] = (
                minted[m] == sorted(set(minted[m])) and len(minted[m]) == len(recorded)
            )
            checks["2. every row carries the ULID mission_id and the definition reference"] = all(
                r["row"]["payload"]["mission_id"] == m
                and r["row"]["payload"]["definition"] == DEFINITION
                for r in records
            )
            served_types = [r["eventType"] for r in records]
            checks[
                "2. the artifact-phase row SpecifyStarted and the decision row DecisionPointOpened are in the history"
            ] = (
                served_types.count("SpecifyStarted") == 1
                and served_types.count("DecisionPointOpened") == 1
            )
            moves = [
                (p_created, None),
                (p_assess, ("at", "assess", "start")),
                (p_gather, ("at", "gather", "next")),
                (p_report, ("at", "report", "next")),
                (p_back, ("at", "gather", "revise")),
                (p_report_again, ("at", "report", "next")),
                (p_ended, ("ended", "report", "next")),
            ]
            checks[
                "2. missionPosition is null, then at each step in turn, then ended from report"
            ] = all(
                (got is None if want is None else (got["state"], got["step"], got["event"]) == want)
                for got, want in moves
            )
            last_move = next(
                r
                for r in reversed(records)
                if r["eventType"] in ("NextStepIssued", "MissionRunCompleted")
            )
            checks["2. the ended position names the row that set it"] = p_ended[
                "eventId"
            ] == last_move["eventId"] == minted[m][-1] and p_ended["at"] == at(11)
            overview = reader.get(f"/missions/{m}")
            checks["2. the overview serves no work package and no derived status"] = (
                overview["workPackages"] == []
                and overview["wpTotal"] == 0
                and overview["missionLedger"] == "read"
                and not any(
                    k in overview for k in ("progress", "lifecycleStatus", "nextAction", "status")
                )
            )
            checks["2. no status ledger was created for the Mission without work packages"] = not (
                storage / m / "status.events.jsonl"
            ).exists()

            # ---- 6. a Mission with a marker definition
            k = MARKED
            marked_rows = [created(k, 20, "field-notes", MARKER)]
            marked_rows[0]["payload"]["friendly_name"] = "Field notes"
            write("MissionCreated with a marker definition", k, marked_rows, key="mk-1")
            first_move = [run_started(k, 21), issued(k, 21, None, "observe", "start")]
            for row in first_move:
                row["payload"]["definition"] = MARKER
            write("run started under the marker", k, first_move, key="mk-2")
            marked_history = reader.get(f"/missions/{k}/history")["records"]
            checks[
                "6. the marker definition is accepted and its label stored and served as written"
            ] = (
                [r["row"]["payload"]["definition"] for r in marked_history] == [MARKER] * 3
                and all(
                    r["payload"]["definition"] == MARKER
                    for r in lines(storage / k / "mission.events.jsonl")
                )
                and reader.position(k)["step"] == "observe"
            )

            # ---- 8. a Mission with work packages: two ledgers, independent
            w = WITH_WPS
            write(
                "MissionCreated (with work packages)",
                w,
                [created(w, 30, "evidence-review", DEFINITION)],
                key="wp-1",
            )
            write(
                "run started, first step issued (null -> assess)",
                w,
                [run_started(w, 31), issued(w, 31, None, "assess", "start")],
                key="wp-2",
            )
            wp_before = reader.position(w)
            mission_bytes = (storage / w / "mission.events.jsonl").read_bytes()
            wp_minute = 32
            for wp in ("WP01", "WP02"):
                for frm, to in (
                    (None, "planned"),
                    ("planned", "in_progress"),
                    ("in_progress", "done"),
                ):
                    body = {
                        "wpId": wp,
                        "rows": [lane_row(wp, frm, to, wp_minute)],
                        "context": CONTEXT,
                    }
                    status, answer = performer_a.post(
                        w, "work-package-transitions", body, f"{wp}-{to}"
                    )
                    transcript.append(
                        {
                            "step": f"{wp} {frm} -> {to}",
                            "mission": w,
                            "route": "work-package-transitions",
                            "status": status,
                            "expected": 201,
                            "answer": answer,
                        }
                    )
                    if status != 201:
                        raise SystemExit(f"{wp} {frm} -> {to}: {status} {answer}")
                    wp_minute += 1
            wp_after = reader.position(w)
            wp_overview = reader.get(f"/missions/{w}")
            status_rows = lines(storage / w / "status.events.jsonl")
            mission_rows = lines(storage / w / "mission.events.jsonl")
            checks[
                "8. work-package rows are in status.events.jsonl only, Mission rows in mission.events.jsonl only"
            ] = (
                len(status_rows) == 6
                and all("event_type" not in r and "wp_id" in r for r in status_rows)
                and [r["event_type"] for r in mission_rows]
                == ["MissionCreated", "MissionRunStarted", "NextStepIssued"]
            )
            checks["8. the work-package writes left the Mission ledger's bytes unchanged"] = (
                storage / w / "mission.events.jsonl"
            ).read_bytes() == mission_bytes
            checks["8. every work package done, missionPosition unchanged"] = (
                {s["wpId"]: s["state"] for s in wp_overview["workPackages"]}
                == {"WP01": "done", "WP02": "done"}
                and wp_after == wp_before
                and wp_after["state"] == "at"
                and wp_after["step"] == "assess"
            )

            # ---- 3. a fresh checkout configured against the same storage
            first = {
                mission: (
                    reader.get(f"/missions/{mission}/history"),
                    reader.get(f"/missions/{mission}"),
                )
                for mission in (EVIDENCE, MARKED, WITH_WPS)
            }
            fresh = Reader(read_jar, fresh_root, storage, work / "read-fresh.log")
            services.append(fresh)
            again = {
                mission: (
                    fresh.get(f"/missions/{mission}/history"),
                    fresh.get(f"/missions/{mission}"),
                )
                for mission in (EVIDENCE, MARKED, WITH_WPS)
            }
            checks[
                "3. a fresh checkout on the same storage serves the same history and position"
            ] = first == again and again[EVIDENCE][1]["missionPosition"] == p_ended
            listed = {item["missionId"] for item in fresh.get("/missions")["items"]}
            checks[
                "3. the fresh checkout lists all three Missions, the one without work packages included"
            ] = listed == {EVIDENCE, MARKED, WITH_WPS}

            record = {
                "writes": transcript,
                "positions": positions,
                "evidence_review_history": history,
                "evidence_review_ledger": recorded,
                "with_work_packages_overview": wp_overview,
                "checks": checks,
            }
        finally:
            for service in reversed(services):
                service.stop()
    if transcript_out is not None:
        transcript_out.write_text(json.dumps(record, indent=2, sort_keys=True) + "\n")
    for name, ok in sorted(checks.items(), key=lambda item: item[0].split(".")[0]):
        print(("PASS " if ok else "FAIL ") + name)
    print(f"{sum(checks.values())}/{len(checks)} checks passed")
    return 0 if all(checks.values()) else 1


if __name__ == "__main__":
    raise SystemExit(main())
