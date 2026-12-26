# Demonstration: a Mission's own history through the services (#402, WP04)

SC-001 and SC-002 of [`spec.md`](../spec.md), run at service level. `run_demonstration.py` starts the
built service jars, writes every row through `POST /api/v1/missions/{id}/mission-rows` (and, for
check 8, the work-package route), and reads everything back through the read service. No row is put
into a ledger by hand. The script's docstring describes each step. It mirrors #387's demonstration
(`kitty-specs/open-state-names-definition-reference-01MAMDV4/demonstration/`).

## How to run it

```bash
export LC_ALL=C.UTF-8
out="$(mktemp -d)"
uv run --frozen python contracts/tools/bundle.py --root contracts --out "$out" --bundle-only
export CONTRACT_BUNDLE="$out/bundle/mission-status/openapi.yaml"
export CONTRACT_BUNDLE_SHA256="$(sha256sum "$CONTRACT_BUNDLE" | cut -d' ' -f1)"
./gradlew --no-daemon :command-cli:bootJar :mission-status-api:bootJar
python3 kitty-specs/mission-level-rows-01MAQGRN/demonstration/run_demonstration.py . \
  kitty-specs/mission-level-rows-01MAQGRN/demonstration/transcript.json
```

The script needs JDK 25 on `PATH` and the Python standard library only. It works in one temporary
directory (the project root, a separate storage directory, two write-service state directories and
a fresh checkout root), stops every service it started, and removes that directory on exit. Only the
transcript is kept, if you give it a path. You can rerun it: each run starts from empty storage. The
ids the service mints differ from run to run.

## What it does

The Missions:
- **The main Mission** has an unfamiliar Mission Type, `evidence-review`, with steps `assess`,
  `gather` and `report` and no work packages.
  - Every row carries the Mission's ULID `mission_id` and
    `definition: {definition_ref: "evidence-review", revision: "sha256:<64 hex>"}`.
  - It is written in this order:
    1. `MissionCreated`;
    2. `MissionRunStarted` and the first `NextStepIssued` (`from_step: null`, to `assess`);
    3. `SpecifyStarted` (`.v2`, an artifact-phase row) and `DecisionPointOpened` (`.v2`, a decision
       row in the decision envelope: `at`, no aggregate), in one write;
    4. `DecisionInputRequested`;
    5. the advances, each as one write (`DecisionInputAnswered`, `NextStepAutoCompleted`,
       `NextStepIssued` with `from_step` and `event`): `assess → gather → report → gather` (a
       back-edge, `event: revise`) `→ report`;
    6. `MissionRunCompleted` from `report`.
- **A second Mission** carries `definition: {marker: "ungoverned", label: "…"}`.
- **A third Mission** has work packages WP01 and WP02.

The performers and readers:
- **Performer B** is a second write service, started on its own fresh state directory against the
  same root and storage. It reads the position at `gather`. After performer A has moved the Mission
  on, it tries to advance from `gather`.
- **The fresh checkout** is a second read service, on a new, empty project root, configured with
  `--mission-status.storage-dir` pointing at the same storage.

## The record

Run on 2026-12-26 at commit `81f2179` (branch `issue-402-mission-level-rows`), after remediation
round 3 of #428 (a row of another Mission in either ledger refuses every write and repair; such a row
outranks an unreadable status log on the read routes; the significance and timeout rows keep their `.v1`
RACI openness; `actual_participants` items drop credential-named members). None of these changes a
check's outcome. The jars were built from that tree: `command-cli.jar` and `mission-status-api.jar`,
JVM, Temurin 25.0.5. The script exited 0. Output:

```text
PASS 1. the evidence-review Mission is recorded from MissionCreated to MissionRunCompleted, every write as expected
PASS 2. the history serves every row, in ledger order, with the minted ids
PASS 2. each served row is the ledger's row as recorded
PASS 2. each recorded row is the row sent, plus its event_id and idempotency_key
PASS 2. the service minted every id, distinct and increasing in append order
PASS 2. every row carries the ULID mission_id and the definition reference
PASS 2. the artifact-phase row SpecifyStarted and the decision row DecisionPointOpened are in the history
PASS 2. missionPosition is null, then at each step in turn, then ended from report
PASS 2. the ended position names the row that set it
PASS 2. the overview serves no work package and no derived status
PASS 2. no status ledger was created for the Mission without work packages
PASS 3. a fresh checkout on the same storage serves the same history and position
PASS 3. the fresh checkout lists all three Missions, the one without work packages included
PASS 4. a second performer's move from the left step is 409 stale_from_step
PASS 4. the refused write left the ledger's bytes unchanged
PASS 4. the position after the refusal is still report
PASS 5. the back-edge report -> gather is recorded and the position is gather
PASS 6. the marker definition is accepted and its label stored and served as written
PASS 7. a retry under its Idempotency-Key answers the first ack, replayed, nothing appended
PASS 7. the key reused for other rows is 422 IDEMPOTENCY_KEY_REUSED, nothing appended
PASS 8. work-package rows are in status.events.jsonl only, Mission rows in mission.events.jsonl only
PASS 8. the work-package writes left the Mission ledger's bytes unchanged
PASS 8. every work package done, missionPosition unchanged
23/23 checks passed
```

These are the writes as the service answered them. The full answers, the positions read after each
move, the main Mission's history and ledger, and the third Mission's overview are in
[`transcript.json`](./transcript.json).

| Status | Write |
|---|---|
| 201 | `MissionCreated` |
| 201 | run started, first step issued (`null → assess`) |
| 201 | `SpecifyStarted` (artifact phase, `.v2`) and `DecisionPointOpened` (decision envelope, `.v2`) |
| 201 | decision requested at `assess` |
| 201 | advance `assess → gather` (key `ev-5`) |
| 201, `replayed: true` | retry of the advance under key `ev-5` |
| 422 `IDEMPOTENCY_KEY_REUSED` | key `ev-5` reused for other rows |
| 201 | decision requested at `gather` |
| 201 | advance `gather → report` (performer A) |
| 409 `TRANSITION_REJECTED`, `stale_from_step` | performer B advances from `gather`, already left |
| 201 | back-edge `report → gather` (performer B, after re-reading) |
| 201 | advance `gather → report` |
| 201 | `MissionRunCompleted` from `report` |
| 201 | marker Mission: `MissionCreated`, then run started under the marker |
| 201 | third Mission: `MissionCreated`, run started (`null → assess`) |
| 201 ×6 | WP01 and WP02 `null → planned → in_progress → done`, through `work-package-transitions` |

The final position of the main Mission was
`{state: "ended", step: "report", event: "next", eventId: <the MissionRunCompleted row's id>, at: "2026-12-26T00:11:00+00:00"}`.

## What the checks establish

- Each check compares what the service served or stored with what was sent, or with the bytes
  stored before the request. None of them only checks that a request succeeded:
  - check 2 compares the history with the ledger file, row for row;
  - checks 4, 7 and 8 compare the ledger's bytes before and after;
  - check 3 compares every response of the two read services in full.
- Every write is also asserted on its expected status. Any other status stops the run with a
  non-zero exit.
- The 409 and 422 refusals are asserted on their `code` and, for the 409, on its `type` URN.

## What the demonstration does not show

- **Native images.** It runs the JVM jars only. The GraalVM native binaries are not exercised here.
- **Core itself.** The rows are Core-shaped: they follow the contract's `MissionRow` and the forms in
  `MissionRows.java`. But they are written by this script, not by Core's write client. The S6
  demonstration through Core is Core's.
- **Most of the further types.** Of the rows beyond the step progression, only `SpecifyStarted` and
  `DecisionPointOpened` are written here. The route accepts all 29 types, and
  `MissionRowsIntegrationTest` and `MissionLedgerRoutesTest` cover the others, the eight of #428
  included; this script does not write them.
- **A fault of the Mission's own ledger, or a row of another Mission in it.** `MissionLedgerRoutesTest`
  covers both; no ledger is touched by hand here.
- **Other things not shown:**
  - the optional `expectedPreviousEventId` tail check (it is covered by
    `MissionRowsIntegrationTest`);
  - the status-log repair of a torn Mission ledger;
  - the change feed, which does not carry Mission-ledger rows yet (#425);
  - concurrent writes racing on the lock. The two performers write one after the other: what is
    shown is the stale-state refusal, not lock contention.
