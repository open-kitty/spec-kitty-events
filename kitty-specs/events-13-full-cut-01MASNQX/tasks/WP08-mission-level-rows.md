---
work_package_id: WP08
title: Mission-level rows, one envelope (plan WP03b)
dependencies:
- WP03
requirement_refs:
- FR-004
- FR-005
- FR-006
- FR-007
- FR-033
- FR-045
- FR-047
- NFR-001
- NFR-004
- NFR-005
- NFR-006
planning_base_branch: main
merge_target_branch: main
branch_strategy: Planning artifacts for this mission were generated on main. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into main unless the human explicitly redirects the landing branch.
subtasks:
- T026
- T027
- T028
- T029
- T030
- T031
phase: Phase 2 - Contracts and services
history:
- at: '2026-12-26T18:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
agent_profile: java-jenny
authoritative_surface: contracts/mission-write/
create_intent:
- docs/changelog/unreleased-service/436-mission-level-rows.md
execution_mode: code_change
owned_files:
- contracts/mission-write/**
- contracts/mission-status/**
- contracts/_shared/**
- contracts/tools/**
- contracts/build.gradle
- service/domain-model/**
- service/command-cli/**
- service/src/**
- scripts/generate_mission_row_data_schemas.py
- scripts/ci/python-client/**
- tests/scenarios/**
- docs/changelog/unreleased-service/436-mission-level-rows.md
role: implementer
tags: []
tracker_refs: []
---
# Work Package Prompt: WP08 - Mission-level rows, one envelope (plan WP03b)

## Do This First: Load Agent Profile

Load `java-jenny` (`spec-kitty agent profile show java-jenny`).

## Why WP08

`research/mission-plan.md` calls this WP03b. Spec Kitty ids must be `WPnn`, so it is WP08. It runs
after WP03 and before WP04 (plan.md, "Sequence"). It must not depend on anything WP04 introduces.

## Objective

Type the Mission-level rows as one envelope with a discriminated `oneOf` on `event_type` over **32
variants**, validate them against the bundle, and end every Java read of the package's registry and
legacy forms. `MissionLedgerLine` reads the one envelope in both services, so the read service's
existing Mission history and `missionPosition` keep working; WP04 re-specifies Mission history (§4.3).

## Context

- `research/mission-plan.md` WP03b; `research/interface-proposal.md` §3.4; Appendix Q3/Q4/Q6.
- Spec FR-004, FR-005, FR-033, FR-045, FR-047 (`MissionNextInvoked` retired: no 33rd variant).
- `research/spike-findings.md`: the schema style and stored-row composition.
- Files: `service/command-cli/.../adapter/in/http/operations/MissionRowForm.java` (reads
  `producer_contract/composed/legacy/` at `:86, :105`), `service/domain-model/.../MissionLedgerLine.java`,
  the `domain-model` registry and legacy-form readers, `contracts/mission-write/schemas/MissionRow*.yaml`,
  `scripts/generate_mission_row_data_schemas.py`.

## Subtasks

- **T026 - The envelope and 32 variants**: one envelope (`event_type`, `event_id` on the stored form,
  `mission_id`, `at`, `definition`, `payload`), envelope members `aggregate_*`, `project_*`,
  `schema_version`, `row_version` removed; a discriminated `oneOf` over the 29 kept types (the 10 with
  no writer included: `DecisionPointDeferred`, `DecisionPointCanceled` and the 8 Mission-scope types of
  §3.4) plus `RetrospectiveCaptured`, `RetrospectiveCaptureFailed`, `RetrospectiveSkipped`. Payloads
  hand-written from the 29 legacy `payload` members; `scripts/generate_mission_row_data_schemas.py` is
  no longer the source and its drift check is removed. `ProjectInitialized` is not a variant (FR-045);
  `MissionNextInvoked` is not a variant (FR-047). Position checks (`stale_from_step`) unchanged.
- **T027 - `StoredMissionRow` and `FollowUpRecorded`**: the stored form per WP01's composition; #432's
  `FollowUpRecorded` payload as a discriminated `oneOf` on the follow-up kind (`commit` requires
  `commit_sha`, `pr` requires `pr_number`) (FR-005, FR-006).
- **T028 - Write validation**: `MissionRowForm` validates against the bundle; its package-tree read
  ends. `MissionNextInvoked` and `ProjectInitialized` answer as unknown `event_type`s (FR-007, FR-047).
- **T029 - `MissionLedgerLine` in both services**: `domain-model`'s registry and legacy-form reads end;
  `MissionLedgerLine` reads the one envelope; the read service's Mission history and `missionPosition`
  serve the new rows unchanged in route shape.
- **T030 - Examples, scenarios, fragment**: a valid and an invalid example per variant and for each
  follow-up kind under `contracts/mission-write/examples/`; `@jvm` scenarios for the Mission route;
  `exercise.py` writes one Mission row through the generated client; fragment
  `docs/changelog/unreleased-service/436-mission-level-rows.md` (breaking).
- **T031 - Verification and the compatibility review**: commands below; the charter's compatibility
  review recorded (NFR-005); an opposed-lens squad recommended.

## Acceptance

- FR-004/FR-033: the bundle holds exactly 32 `event_type` variants; each has a valid and an invalid
  example passing `example_check`.
- FR-005: a `commit` follow-up without `commit_sha` and a `pr` follow-up without `pr_number` are refused.
- FR-007: `grep -rn "producer_contract\|spec_kitty_events" service/` finds no Java read of the package
  tree for Mission rows or the registry.
- FR-045/FR-047: `ProjectInitialized` and `MissionNextInvoked` are refused as unknown types over HTTP.
- NFR-001: the read service's Mission history and position tests pass on the new rows.

## Verification

```bash
scripts/verify_all.sh -q --offline
./gradlew --offline :command-cli:nativeCompile :command-cli:nativeTest
for t in layout_check structure_check lint_check example_check enum_pin_check provisional_check breaking_check citation_check run_negative_cases codeowners_check; do
  uv run --frozen python contracts/tools/$t.py --root contracts || echo "FAILED $t"; done
scripts/ci/python-client/check.sh <mission-status-api.jar> <command-cli.jar> <wheel-dir>
make lint
uv run pytest --pyargs spec_kitty_events.conformance && make test-fast
(cd site && npm run validate)
```

## Risks

- The Python client and a 32-way `oneOf` (mission-plan Risk 1): WP01's fallback applies.
- Hand-written payloads drifting from Core's writers: the examples come from the 29 legacy payloads.

## Revision 2 (Operator, 26 Dec): binding corrections

Apply spec.md "Revision 2" rows R2-2, R2-5, R2-6. They override this prompt wherever the two conflict. The verbatim steer is in `research/operator-steer-revision-2.md`.
