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
- FR-037
- FR-039
- FR-045
- FR-047
- NFR-001
- NFR-004
- NFR-005
- NFR-006
- SC-010
- SC-012
- SC-013
- C-009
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
- T072
- T073
- T074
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

Type the Mission-level rows as one envelope discriminated on `event_type` over **32 variants**, in
the shape WP01 settled (a discriminated `oneOf`, or the simpler form WP01 chose; FR-004, FR-036),
with one definition serving request and stored rows, retries per FR-037 and tolerance per FR-039;
validate them against the bundle, and end every Java read of the package's registry and
legacy forms. `MissionLedgerLine` reads the one envelope in both services, so the read service's
existing Mission history and `missionPosition` keep working; WP04 re-specifies Mission history (§4.3).

## Context

- `research/mission-plan.md` WP03b; `research/interface-proposal.md` §3.4; Appendix Q3/Q4/Q6.
- Spec FR-004, FR-005, FR-033, FR-045, FR-047 (`MissionNextInvoked` retired: no 33rd variant).
- `research/spike-findings.md` (WP01, done), as the spec now states it: C-009's schema style, FR-004's
  envelope shape (a 32-way `oneOf` one level deep on `const` tags; no `discriminator` keyword), FR-006's
  nested stored form, FR-039's tolerance list and FR-037's retry rule. The 32 payloads were simplified
  in the spike; the real member sets are this WP's.
- Spec FR-006, FR-037, FR-039, SC-010, SC-012, SC-013.
- Files: `service/command-cli/.../adapter/in/http/operations/MissionRowForm.java` (reads
  `producer_contract/composed/legacy/` at `:86, :105`), `service/domain-model/.../MissionLedgerLine.java`,
  the `domain-model` registry and legacy-form readers, `contracts/mission-write/schemas/MissionRow*.yaml`,
  `scripts/generate_mission_row_data_schemas.py`.

## Subtasks

- **T026 - The envelope and 32 variants**: one request envelope `MissionRow` (`event_type`,
  `mission_id`, `at`, `definition`, `payload`; `event_id` lives only in the stored wrapper, T072), envelope members `aggregate_*`, `project_*`,
  `schema_version`, `row_version` removed; a 32-way `oneOf` on `event_type`, each variant stating `event_type: {type: string, const: <type>}`
  and no `discriminator` keyword (C-009; the model view derives it), over the 29 kept types (the 10 with
  no writer included: `DecisionPointDeferred`, `DecisionPointCanceled` and the 8 Mission-scope types of
  §3.4) plus `RetrospectiveCaptured`, `RetrospectiveCaptureFailed`, `RetrospectiveSkipped`. Payloads
  hand-written from the 29 legacy `payload` members; `scripts/generate_mission_row_data_schemas.py` is
  no longer the source and its drift check is removed. `ProjectInitialized` is not a variant (FR-045);
  `MissionNextInvoked` is not a variant (FR-047). Position checks (`stale_from_step`) unchanged.
- **T027 - `StoredMissionRow` and `FollowUpRecorded`**: the stored form per T072, the ledger line its
  JCS form `{"event_id":...,"idempotency_key":...,"row":{...}}`; #432's
  `FollowUpRecorded` payload as a `oneOf` discriminated by a `const` tag (C-009) on the follow-up kind (`commit` requires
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
- **T072 - One definition for request and stored Mission rows** (FR-006, SC-010):
  `StoredMissionRow = {event_id, idempotency_key?, row: MissionRow}`, closed, nesting the request
  envelope unchanged (WP01 §3; not `allOf`, `unevaluatedProperties`, `readOnly` or per-variant copies). Examples: a valid request, a request with `event_id` (refused), and a stored row
  with and without `idempotency_key` (valid, and round-tripped by the generated client).
- **T073 - Retried Mission writes** (FR-037, SC-012): the Mission route follows WP03's retry rule
  (key optional; the stored `row`s under the key compared as JCS with the request's: equal, the first
  ids and no append; a prefix, the remainder once; otherwise 422; no `replayed` in the
  acknowledgement): a lost-response retry with the same key and request returns a byte-identical
  acknowledgement with the same `event_id` and appends nothing; the same key with a different request
  answers `422 IDEMPOTENCY_KEY_REUSED`. This was not exercised in WP01.
  Exercised over HTTP through the generated client.
- **T074 - Tolerance agreement, Mission side** (FR-039, SC-013): the Mission envelope's open enums and
  open objects (if any, from FR-039's list; a Mission location with no stated reason is closed, and
  additions to a closed form wait for a major) carry their marking and reason; contract, services and
  generated client agree on an unknown value or member there and refuse one in a closed variant.
- **T031 - Verification and the compatibility review**: commands below; the charter's compatibility
  review recorded (NFR-005); an opposed-lens squad recommended.

## Acceptance

- FR-004/FR-033: the bundle holds exactly 32 `event_type` variants in WP01's shape; each has a valid
  and an invalid example passing `example_check`.
- FR-006/SC-010: one definition serves request and stored Mission rows; T072's examples pass in the
  validator and the generated client.
- FR-037/SC-012: T073's lost-response retry and key-reuse refusal are observed over HTTP.
- FR-039/SC-013: T074's check passes for every Mission-side open location.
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

- The Python client and a 32-way `oneOf` (mission-plan Risk 1): WP01's simplification or fallback applies.
- Hand-written payloads drifting from Core's writers: the examples come from the 29 legacy payloads.
