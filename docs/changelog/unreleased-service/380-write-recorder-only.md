---
section: Changed
---

- **The write service is a ledger: it checks the record, and decides no legality**
  ([#380](https://github.com/open-kitty/spec-kitty-events/issues/380); Operator rulings "Recorder only" and
  "Operational facts in Events 13", 24 December 2026, and "Ledger checks only" and "Require definition, we will
  not support 12.x versions anymore", 25 December 2026). These are deliberate behaviour changes, not preserved
  compatibility (open-kitty/wayfinder ADR-0008 §3). Which moves are allowed is not decided by Events: Charter
  defines it and Core executes those definitions (spec C-008). The checks a row gets in 13.0.0 are #436's entries
  ("The Events 13 wire", "One fold serves both services").
  - **Events 12 is not supported.** A transition row must carry a non-null `definition`; a row without one is
    `400 REQUEST_MALFORMED`. Gone with 12.x: the closed lane vocabulary (`unknown_lane`), the 12.x fold
    (`TransitionFold`'s lane arbitration with its force and reconstruction-seed exemptions, `EventOrdering`'s
    approval-aware order and first-wins dedup), the split of a work package at its first referenced row, and the
    Python-equality event ids (`TransitionId`, `EventIds`). A ledger written for Events 12 is read with a
    `service-v*` release up to `service-v0.1.0-rc.5`.
  - **Removed from command-cli:** the lane state machine (`LaneMachine`), its guards (`Guards`,
    `PipelineGuards`), the claim and start rules (`ClaimRules`, `ActorCompatibility`), dependency gating
    (`DependencyVerdict`), the cancellation and implementer projections (`StateProjections`), the claim, verdict
    and runtime slot folds (`AnnotationFold` and the slots of `TransitionFold`), and the work-package task-file
    frontmatter readers (`adapter.out.mission`: `DiskMissionFacts`, `Frontmatter`, `Yaml12Schema`, `FactValues`)
    and the task-file lookup (`TasksFiles`). The divergences R15, R18–R23 and R25–R30, which governed that
    frontmatter, retire with it.
  - **Removed from the contract:** the request members `TransitionUnit.operation` (and the `WriteOperation`
    schema and pin) and `TransitionUnit.implementationEvidencePresent`; the codes `WP_ALREADY_CLAIMED`,
    `DEPENDENCIES_NOT_SATISFIED` and `WP_NOT_FOUND`. A move the lane machine refused is now recorded when it
    continues the record.
  - **A work package is known by its id** (Operator ruling "Drop it", 25 December 2026). The service no longer
    reads Core's `tasks/` folder: a well-formed `wpId` is the work package's identity, so a write for a work
    package without a task file is recorded, where it was `404 WP_NOT_FOUND`. No Core-owned file is read on the
    write side (#418 locates a Mission by its id).
  - **`force` and `reason` are recorded as written:** no row is refused because of them, and neither `force` nor
    any actor is exempt from record continuity (Operator ruling of 25 December 2026).
  - **Subtask statuses are open state names.** The closed subtask vocabulary and the `skipped`/`not_applicable`
    aliases are gone.
  - New `POST /api/v1/missions/{missionId}/operational-facts`: one `kind: "operational_fact"` row. Record
    consistency, such as a `lane_event_id` that names no lane row, is not refused; the reader reports it.
  - **Tests.** The status-transition parity corpus (12.x logs, Core's 12.x lane machine) no longer binds the
    service: the `TRANSITION-007` scenario, the `:command-cli` Cucumber-JVM runner, `ProtocolCorpusTest`, the
    core-extracted `ack-bytes.json` resource and the fold-differential corpus with `FoldDifferentialTest` are
    removed.
