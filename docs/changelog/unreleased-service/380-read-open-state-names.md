---
section: Breaking
---

- **The Mission Status API serves records and factual views only, and reads Events 13 logs only**
  ([#380](https://github.com/open-kitty/spec-kitty-events/issues/380); Operator rulings of 25 December
  2026, "Records + factual views" and "Require definition, we will not support 12.x versions anymore";
  it consumes the package's [#377](https://github.com/open-kitty/spec-kitty-events/issues/377),
  [#379](https://github.com/open-kitty/spec-kitty-events/issues/379) and
  [#396](https://github.com/open-kitty/spec-kitty-events/issues/396) and ships with package 13.0.0).
  The `mission-status` contract moves to `1.0.1-SNAPSHOT`
  ([CHANGELOG](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-status/CHANGELOG.md)).
  Events remembers what happened; it does not decide what should happen. Every item below is an
  intentional behaviour change.
  - **Breaking: the caller names the ledger** (Operator ruling of 25 December 2026, "The caller passes
    the ledger path"). The per-Mission routes (both history routes, and the event stream with
    `missionId`) take `missionDirectory`: the Mission directory whose `status.events.jsonl` is read,
    relative to the project root, named as a write names its `missionDirectory`. It must hold the
    Mission's `meta.json`, or the Mission is unknown (404); absent or not of the form it is
    `400 invalid_mission_directory`. The service no longer resolves Core's coordination topology:
    `ReadDirResolver` (the stored `topology`, `coordination_branch`, `lanes.json` and the
    `.worktrees/<slug>-<mid8>-coord` directory) is removed, with its resolver cases and the
    coordination fixtures. The listing reads the log beside each `meta.json` under `kitty-specs/`.
    ADR-0007 and ADR-0008 carry the amendment.
  - **Breaking: Events 12 logs are refused.** A Mission whose status log holds a lane row without a
    `definition` (a mixed log included) is listed with `ledger: events_12`, every record member null,
    and one `EVENTS_12_LOG` diagnostic, written when the log is judged (the verdict is kept per state
    of the log, so a listing does not read it again); its history routes and its scoped event stream answer
    `422 EVENTS_12_LOG` (the package's `Events12LogError` code), whose detail says to read the log
    with a spec-kitty-events 12.x release. The log is neither folded nor served raw. The 12.x lane
    fold, the seed and force rules, the approved-departure lift and the implicit definition are
    removed. `force` and `reason` are served as written: a forced row with a null or blank `reason`
    is folded like any other and never dropped or reported (Operator ruling of 25 December 2026).
  - **Breaking: the overview is the record.** `MissionOverview` serves the Mission's identity
    (`missionId`, `mid8`, `slug`, `friendlyName`, `displayNumber`, `missionType`, `targetBranch`,
    `createdAt`), `ledger` (`read`, `unreadable`, `events_12`), `workPackages` (each work package's
    latest recorded `state` with its `definition`, `lastEventId` and `lastTransitionAt`, as written),
    `stateCounts`, `wpTotal`, `lastTransitionEventId`, `transitionCount` (lane-transition rows only;
    `1.0.0`'s `lastEventId` and `eventCount`, renamed) and `streamCursor`. These record members are
    null unless `ledger` is `read`: an unreadable or Events 12 log is no longer shown as an empty log
    with zero counts and a start cursor. Removed:
    `lifecycleStatus`, `progress`, `nextAction`, `statusLaneCounts`, `blockedCount`, `topology`,
    `lastActivityAt`, `acceptedAt`, `mergedAt` and `discardedAt` (no log records an acceptance, a
    merge or a discard as a row). The state is the package's `diary.reduce`: canonical-minimum
    dedup, `(at, event_id)` text order, record-level continuity only; a work package with
    annotations only has no state.
  - **Breaking: removed routes.** `GET /api/v1/project`, the two artifact routes
    (`/missions/{missionId}/artifacts` and `.../artifacts/content`), and from the contract `/drift`,
    `/ops/invocations` and `/missions/{missionId}/work-packages/{wpId}/detail`. The service reads no
    `.kittify/` file, no git `HEAD` and no planning artifact any more.
  - **Breaking: a complete change feed.** `GET /api/v1/events` forwards every row in log order,
    unfolded and undeduplicated: `transition`, `operational-fact` (a fact of an unknown `fact_type`
    too, with `record: null` and its `readingReports`), `annotation`, `mission-event`,
    `log-truncated` and `mission-dropped`, which says with a code why the stream stopped carrying a
    Mission (a fault in its log, or a row that cannot be served, which is no longer skipped while the
    stream goes on past it). `status-transition` and `mission-lifecycle` are removed; annotations and
    Mission-level rows of every type are forwarded, a Mission-level row's values redacted one by one.
    Each log is read whole once when the stream starts watching it, and an unscoped stream does not
    watch an Events 12 log. Cursor and resume semantics are
    unchanged. A row's `at` is served as written; an offset-less `at` is no longer dropped.
  - New routes: `GET /api/v1/missions/{missionId}/history` (the Mission-level rows as recorded:
    explicitly recorded outcomes and decisions, nothing inferred) and
    `GET /api/v1/missions/{missionId}/work-packages/{wpId}/history` (the lane rows the record keeps
    for the work package, applied or not, its operational facts and the anomalies reported for it).
    Operational facts are read tolerantly, as the package's `operational_fact.read_fact` reads them.
    Subtask statuses are open names, as the package reads them (#382); a row with no `kind` and no
    `definition` is an Events 12 row whatever it lacks; and a malformed row refuses the log even after
    an Events 12 row, in `parse_diary`'s precedence.
  - The overview's record members are reduced and projected once per state of the log and kept,
    not projected again on every request (NFR-001; the perf corpus gains Events 12 Missions).
  - The conformance goldens are the service's own output and are checked against the package's
    `diary.reduce` by `tests/test_read_service_goldens.py`; every 12.x fixture ledger was rewritten
    with a `definition`, and `referenced/mixed-log`, `referenced/events-12-bare-row`,
    `referenced/events-12-then-malformed` and `referenced/open-subtask-name` pin the Events 12 rules
    and the open subtask names. The native smoke
    request set drops the project and artifact requests and adds the history routes and the Events
    12 refusals.
