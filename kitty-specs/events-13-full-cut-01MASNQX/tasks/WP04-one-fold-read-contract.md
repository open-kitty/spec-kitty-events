---
work_package_id: WP04
title: 'One fold, F0, #440, the read contract, no redaction'
dependencies:
- WP03
- WP08
requirement_refs:
- FR-010
- FR-011
- FR-012
- FR-013
- FR-014
- FR-015
- FR-020
- FR-021
- FR-022
- FR-027
- FR-029
- FR-030
- FR-043
- NFR-001
- NFR-002
- NFR-004
- NFR-005
- NFR-006
- SC-003
- SC-004
- C-002
planning_base_branch: main
merge_target_branch: main
branch_strategy: Planning artifacts for this mission were generated on main. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into main unless the human explicitly redirects the landing branch.
subtasks:
- T032
- T033
- T034
- T035
- T036
- T037
- T038
- T039
- T040
- T041
- T042
phase: Phase 3 - One fold and the read contract
history:
- at: '2026-12-26T18:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
agent_profile: java-jenny
authoritative_surface: service/domain-model/
create_intent:
- service/event-log/src/test/resources/ledger-goldens/
- docs/changelog/unreleased-service/436-one-fold-read-contract.md
execution_mode: code_change
owned_files:
- contracts/mission-status/**
- contracts/mission-write/**
- contracts/_shared/**
- contracts/tools/**
- service/domain-model/**
- service/event-log/**
- service/command-cli/**
- service/src/**
- scripts/ci/python-client/**
- tests/scenarios/**
- docs/adr/0010-events-services-keep-ledgers-in-their-own-storage.md
- docs/changelog/unreleased-service/436-one-fold-read-contract.md
role: implementer
tags: []
tracker_refs: []
---
# Work Package Prompt: WP04 - One fold, F0, #440, the read contract, no redaction

## Do This First: Load Agent Profile

Load `java-jenny` (`spec-kitty agent profile show java-jenny`).

## Objective

Implement the F-rules once: `LedgerFold` in `domain-model` serves the write service's continuity and
every read projection. Make an unparseable line one rule on both sides (F0), make defects answer
`500` (#440), publish `mission-status` 13.0.0 (§4.2 to §4.5), retire redaction, and replace the
Python corpora with golden ledgers that pin the rules Core relies on. After this WP the branch
carries the complete interface; later WPs change it only for fixes.

## Context

- `research/mission-plan.md` WP04; `research/interface-proposal.md` §3.3 items 5-6, §4.1 (F0-F14),
  §4.2 to §4.6; `research/core-projection-needs.md` §0, §1, §4 and the §4.4 mapping table.
- Spec FR-010 to FR-015, FR-020 to FR-022, FR-029, FR-030, FR-043, NFR-002, SC-003, SC-004.
- Files: `WriteFold.java:44-52` (the catch-all, `ba656773`), `OperationalFactReader.java:38`
  (`Unreadable`), event-log `domain/readmodel/reducer/{StatusReducer,ReferencedFold,EventOrdering,FactFold}.java`,
  domain-model `{CanonicalKey,PyText,...}.java`, read service `domain/redaction/*`,
  `service/src/test/java/org/speckitty/missionstatus/perf/PerfBudgets.java`.

## Subtasks

- **T032 - `LineDecoder` (F0)**: one decoder in `domain-model` returns a sealed result: a row or
  `Unparseable(reason)`. `OperationalFactReader.Unreadable` becomes a result, not an exception. The
  Mission ledger reads through it too (FR-030).
- **T033 - `LedgerFold` (F0-F14)**: F1 ascending `event_id`, F2 duplicates (lower `seq` folds;
  `duplicate_event_id_disagrees` reported), F3 continuity, annotations (latest wins, `null` clears,
  subtask merge, `implementer`), `reviewResult` provenance, F11-F13 from `FactFold` re-homed (tolerant
  reading, each anomaly reported once), F12 tightened: `lane_event_id` must name an earlier transition
  of the same work package, else `lane_event_id_unknown`; F14 `MissionOverview` with `transitionCount`
  as defined (FR-010, FR-011, FR-013).
- **T034 - Both services on `LedgerFold`**: the write service's continuity and the read service's
  projections use it; `WriteFold`, `StatusReducer`, `ReferencedFold`, `EventOrdering`, `CanonicalKey`,
  `PyText` and the remaining `Py*` classes deleted (FR-010, NFR-006).
- **T035 - #440**: `WriteFold.fold`'s catch-all is gone with it; an unparseable line answers
  `409 LEDGER_UNPARSEABLE` (write) and `409 ledger_unparseable` (read); any other exception answers
  `500 SERVICE_FAULT` (write) and `500` (read), never 409 (FR-029, FR-030, SC-004).
- **T036 - Work-package history (§4.2)**: `/work-packages/{wpId}/history` and the all-work-packages
  route with a `wpId` filter serve every terminated non-blank line, duplicates included, as
  `{seq, row}`, typed and unredacted, in `event_id` then `seq` order, paged by `after=<event_id>`,
  with the page's F2/F3/F12/F13 anomalies (FR-020, FR-021).
- **T037 - Mission history (§4.3)**: `/missions/{id}/history` serves `{seq, row: StoredMissionRow}`
  in record order with repeatable `eventType` and `order=asc|desc`; status-ledger rows are no longer
  merged in (FR-022).
- **T038 - State and overview (§4.4) and the listing and feed (§4.5)**: `WorkPackageState` (`state`,
  `lastTransition` with full actor, `reason`, `reasonSource`, `authority`; `forceCount`;
  `reviewResult` with provenance; slots including `implementer`; `subtasks`; `review`; `factCount`;
  `anomalyCount`); `MissionOverview` (`stateCounts`, `wpTotal`, `transitionCount`, `lastTransition`,
  `lastSeq`, `missionPosition`) with `workPackages[]`; `GET /missions` with `ledger: unparseable`
  replacing `events_12`; `/events` serving `{missionId, seq, row: StoredWorkPackageRow}` with the
  existing `StreamCursor` and `LogTruncated`; open read refusal enums; `reviewVerdict`, the three-handle
  `Actor`, `Events12Refusal`, `MissionDroppedEvent.events-12` removed. None of §4.6's judgements are
  served (FR-012 to FR-015, FR-029).
- **T039 - Redaction retired**: `domain/redaction/*`, `LeakClasses`, `Projector`,
  `LeakClassesPythonParityTest` deleted; ADR-0010 D-8 amended to "no redaction; do not publish
  ledgers", citing wayfinder `612f2bf` and the Appendix Q2 and host-values rulings (FR-027, FR-043, C-002).
- **T040 - Golden ledgers** under `service/event-log/src/test/resources/ledger-goldens/`, each with
  its expected `WorkPackageState`, `MissionOverview` and history page, kept only if it pins an F-rule
  or a refusal Core relies on: continuity applied; continuity discontinuous; a disagreeing duplicate
  served and reported; `event_id` order differing from `seq` and from `at`; latest annotation wins and
  `null` clears; subtask merge; `reviewResult` provenance; the `implementer` slot; each fact anomaly
  and tolerant reading; `at_regressed`; an unparseable line answered 409 on both sides; the #440 defect
  answered 500; a torn tail; `LogTruncated`; the Mission position. Request examples, one valid and one
  invalid per read form, under `contracts/mission-status/examples/`; `@jvm` scenarios kept where they
  exercise routes; the read native golden requests updated (SC-003).
- **T041 - Fragment**: `docs/changelog/unreleased-service/436-one-fold-read-contract.md` (breaking:
  record order, unredacted history, new state and overview shapes, removed members).
- **T042 - Verification and the compatibility review**: commands below; NFR-002's budgets pass
  unchanged on the JVM; the charter's compatibility review recorded (NFR-005); an opposed-lens squad
  recommended.

## Acceptance

- SC-003: every Core snapshot field in proposal §4.4's mapping is served and pinned by a golden.
- SC-004: `stale_from_lane`, `at_regressed`, `409 LEDGER_UNPARSEABLE`/`ledger_unparseable` and a
  `500 SERVICE_FAULT` for an injected defect, observed over HTTP against running services.
- FR-010/NFR-006: one fold; `git ls-files service | grep -E "WriteFold|StatusReducer|ReferencedFold|EventOrdering|CanonicalKey|/Py[A-Z]"` is empty.
- FR-021: a ledger with a duplicate `event_id` serves both lines in history, the lower `seq` folds.
- FR-043: no redaction package; `GET` history returns host values exactly as written.
- NFR-002: `PerfBudgets` NFR-001 and NFR-004 pass with no ceiling changed.

## Verification

```bash
scripts/verify_all.sh -q --offline      # goldens, WebMvc, @jvm, PerfBudgets
./gradlew --offline :mission-status-api:nativeCompile :mission-status-api:nativeTest :mission-status-api:nativeSmoke
./gradlew --offline :command-cli:nativeCompile :command-cli:nativeTest
for t in layout_check structure_check lint_check example_check enum_pin_check provisional_check breaking_check citation_check run_negative_cases codeowners_check; do
  uv run --frozen python contracts/tools/$t.py --root contracts || echo "FAILED $t"; done
scripts/ci/python-client/check.sh <mission-status-api.jar> <command-cli.jar> <wheel-dir>
make lint
uv run pytest --pyargs spec_kitty_events.conformance && make test-fast
(cd site && npm run validate)
```

## Risks

- Perf: one fold doing more per line; measure before touching a ceiling (ADR 2026-10-05-2).
- Goldens that pin incidental structure: keep only goldens that pin an F-rule or a refusal Core relies on.

## Revision 2 (Operator, 26 Dec): binding corrections

Apply spec.md "Revision 2" rows R2-3, R2-6, R2-8. They override this prompt wherever the two conflict. The verbatim steer is in `research/operator-steer-revision-2.md`.
