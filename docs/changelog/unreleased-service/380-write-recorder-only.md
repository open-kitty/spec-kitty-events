---
section: Changed
---

- **The write service is a ledger of Events 13 rows: it checks the record, and Core decides
  legality** ([#380](https://github.com/open-kitty/spec-kitty-events/issues/380); Operator rulings
  "Recorder only" and "Operational facts in Events 13", 24 December 2026, and "Ledger checks only"
  and "Require definition, we will not support 12.x versions anymore", 25 December 2026).
  `contracts/mission-write` moves to `1.0.2-SNAPSHOT`
  ([CHANGELOG](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/CHANGELOG.md)),
  which breaks clients of `1.0.1-SNAPSHOT` as listed below. It ships with package `13.0.0`
  ([#377](https://github.com/open-kitty/spec-kitty-events/issues/377),
  [#379](https://github.com/open-kitty/spec-kitty-events/issues/379)). These are deliberate behaviour
  changes, not preserved compatibility (open-kitty/wayfinder ADR-0008 §3).
  - **Events 12 is not supported.** A transition row must carry a non-null `definition`; a row
    without one is `400 REQUEST_MALFORMED`. A Mission whose log already holds a transition row
    without a definition answers the new code `409 EVENTS_12_LOG` to every write and to
    the status-log repair, and nothing is written; the detail says to use `service-v0.1.0-rc.5`, the
    last write service release that serves Events 12. A log that holds an Events 12 row is reported
    as `EVENTS_12_LOG` even when another of its lines cannot be parsed. Gone with 12.x: the closed lane vocabulary (`unknown_lane`), the 12.x fold
    (`TransitionFold`'s lane arbitration with its force and reconstruction-seed exemptions,
    `EventOrdering`'s approval-aware order and first-wins dedup), the split of a work package at its
    first referenced row, and the Python-equality event ids (`TransitionId`, `EventIds`).
  - **Removed from command-cli:** the lane state machine (`LaneMachine`), its guards (`Guards`,
    `PipelineGuards`), the claim and start rules (`ClaimRules`, `ActorCompatibility`), dependency
    gating (`DependencyVerdict`), the cancellation and implementer projections
    (`StateProjections`), the claim, verdict and runtime slot folds (`AnnotationFold` and the slots
    of `TransitionFold`), and the work-package task-file frontmatter readers (`adapter.out.mission`:
    `DiskMissionFacts`, `Frontmatter`, `Yaml12Schema`, `FactValues`) and the task-file lookup
    (`TasksFiles`). The divergences R15, R18–R23 and R25–R30, which governed that
    frontmatter, retire with it.
  - **Removed from the contract:** the request members `TransitionUnit.operation` (and the
    `WriteOperation` schema and pin) and `TransitionUnit.implementationEvidencePresent`; the codes
    `WP_ALREADY_CLAIMED`, `DEPENDENCIES_NOT_SATISFIED` and `WP_NOT_FOUND`; and every `WriteRefusalReason` but
    `stale_from_lane`. A unit that still sends `operation` or `implementationEvidencePresent` is
    `400 REQUEST_MALFORMED`. A move the lane machine refused is now recorded when it continues the
    record.
  - **A work package is known by its id** (Operator ruling "Drop it", 25 December 2026). The
    service no longer reads Core's `tasks/` folder: a well-formed `wpId` is the work package's
    identity, so a write for a work package without a task file is recorded, where it was `404
    WP_NOT_FOUND`. The Mission is still located by its `meta.json`; no other Core-owned file is
    read on the write side.
  - **Every transition row gets these checks and only these:** its form (a definition, open state
    names, a `from_lane` that may be `null`), the `at` gate (an RFC 3339 instant written with `T` and
    `+00:00`, at most five minutes ahead of the service clock), and record continuity: its
    `from_lane` names the state the record holds as the package's reader folds the log, and it comes
    after the work package's last row in `(at, event_id)` order (`TRANSITION_REJECTED` /
    `stale_from_lane` otherwise). Neither `force` nor any actor is exempt, and `force` and `reason`
    are recorded as written: no row is refused because of them, so a forced row with a null or blank
    `reason` is recorded (Operator ruling of 25 December 2026; that rule is Core's write policy). The identity, duplicate,
    replay, lock, append, fsync, read-back and repair checks are unchanged. No new concurrency
    mechanism is added.
  - **The write fold computes the held state only**: per work package, the state held and its last
    row. Rows sharing an `event_id` keep the canonical minimum (the one `CanonicalKey` the read fold
    uses too); the rest apply in `(at, event_id)` order when their `from_lane` names the state held.
    Annotations and operational facts are read, so the log stays readable, and move no state.
  - **Subtask statuses are open names** (package [#382](https://github.com/open-kitty/spec-kitty-events/issues/382)).
    An annotation's `delta.subtasks` values are checked as the package's reader checks them
    (`diary.open_state_name`): a non-empty name with no whitespace (the code points `str.isspace`
    accepts, spelled out as the package's `WHITESPACE`) and no non-printable character is recorded
    as written. The closed subtask vocabulary and the `skipped`/`not_applicable` aliases are gone, so
    a log the package reads, holding for example `drafted`, stays writable.
  - New `POST /api/v1/missions/{missionId}/operational-facts`: one `kind: "operational_fact"` row,
    checked exactly as the package's strict `OperationalFactRow` checks its structure (the
    producer's side: an unknown member, `fact_type` or closed value is refused). Record-consistency
    issues, such as a `lane_event_id` that names no lane row, are not refused; the reader reports
    them. The write fold reads the facts already in a log tolerantly, as the package's reader does.
  - **Tests.** The status-transition parity corpus (12.x logs, Core's 12.x lane machine) no longer
    binds the service, and the package removes it (see the package changelog): the `TRANSITION-007` scenario, the `:command-cli` Cucumber-JVM runner and
    `ProtocolCorpusTest` are retired; the invalid `status_append` rows still go over HTTP
    (`InvalidStatusRowHttpTest`). The core-extracted `ack-bytes.json` resource and
    `scripts/conformance/extract_ack_bytes.py` are removed (Golden Calf). The fold-differential corpus,
    `FoldDifferentialTest` and their generator `scripts/conformance/generate_fold_differential.py` are
    removed: they compared the write fold with `diary.reduce` on hand-written 12.x and mixed logs.
    `ReferencedLogFoldTest` folds every packaged `status_diary` vector: each referenced golden to the
    package's held states, exactly, in any line order, and each refused vector as an Events 12 log.
    The write fold keeps its own continuity fold (the read service's is package-private to
    `event-log` and folds decoded ledger lines); these shared vectors hold both to the package.
  - **The lock-interop spike tests the lock only.** `LockInteropSpikeTest` no longer compares row
    bytes with the pinned Core peer, whose rows carry no `definition`, and no longer runs either
    reader over the appended log. It checks what the lock and the append guarantee, on every leg:
    mutual exclusion, whole lines, every acknowledged append present once, each writer's order, and
    the Java rows intact (`AppendedLog`, with `AppendedLogTest` showing each check catch its failure). The service's tests write Events 13 rows, and
    pin the Events 12 refusals.
