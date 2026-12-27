# Tasks: Events 13.0.0, the full cut to Java services

**Mission**: events-13-full-cut-01MASNQX - **Branch**: `kitty/mission-events-13-full-cut-01MASNQX` (`single_branch` topology) - **Lands as**: one PR to `main` (spec C-004), closing #436, #438, #440 and the contract and service side of #429 and #432 - **Spec**: [spec.md](./spec.md) - **Plan**: [plan.md](./plan.md)

Ids: Spec Kitty accepts only `WPnn`, so `research/mission-plan.md`'s WP03a is **WP03** and its WP03b is
**WP08**. WP08 runs after WP03 and before WP04 (plan.md, "Sequence"). Every WP's commits leave the tree
working (NFR-001): each WP runs its verification block before its last commit and records the
commands, results and what they leave unverified for the PR description.

Verification ids (commands in plan.md, "Verification reference"): V-GRADLE `scripts/verify_all.sh -q --offline`
(it builds `CONTRACT_BUNDLE` with `contracts/tools/bundle.py --bundle-only`; by hand use
`--module mission-status --bundle-only` and export `CONTRACT_BUNDLE`/`CONTRACT_BUNDLE_SHA256`); V-CONTRACT the contract tools;
V-CLIENT `scripts/ci/python-client/check.sh`; V-NATIVE the native compile and test tasks; V-LINT `make lint`;
V-SITE `cd site && npm run validate`; V-PY the Python gates, until WP05 removes them.

## Subtask Index

| ID | Description | WP | Parallel |
|---|---|---|---|
| T001 | Spike branch and a minimal contract with every §3/§7 shape | WP01 | |
| T002 | Python client generation: hoisting view, `_missing_`, absent/`null`, lookup flag on and off, fallback | WP01 | [P] |
| T003 | Spring stub and a JSON Schema 2020-12 validator, JVM and native image | WP01 | [P] |
| T004 | JCS writer on the RFC 8785 vectors, JVM and native | WP01 | [P] |
| T005 | Findings note settling the eight points | WP01 | |
| T006 | Contract bundles packaged from `contracts/` only; package-tree reads left until replaced | WP02 | |
| T007 | `contracts/service-launch/`: three routes, `endpoint.json`, one `LAUNCHER.md` | WP02 | |
| T008 | `openkitty-events-service-launch-client` wheel; `check.sh` and `service.yml` on three wheels | WP02 | |
| T009 | Full lockstep `13.0.0-SNAPSHOT`; `breaking_check`/`release_check`; protocol major `2` | WP02 | [P] |
| T010 | Lock-interop retired; `service-gate` stays green | WP02 | [P] |
| T011 | ADR-0002 D4, charter `:68`, `:90`, `charter.yaml`, amendment log | WP02 | |
| T012 | Changelog fragment | WP02 | |
| T013 | Verification and the compatibility review | WP02 | |
| T014 | Strict I-JSON parser, JCS writer, `at` and ULID forms in `domain-model` | WP03 | |
| T015 | Closed forms, nullability and wire text (§2, §3.0) | WP03 | |
| T016 | Work-package rows: `kind`, transition with `authority`, `Actor`, delta, typed facts, stored forms | WP03 | |
| T017 | Named enums (refusal codes and anomaly reasons open; fact type, fact values, `AuthorityBasis` closed), `SERVICE_FAULT` added, `EVENTS_12_LOG` removed, no `at_regressed` | WP03 | |
| T018 | Generator settings as WP01 settled (FR-036); unknown-enum and `null` probes in the client checks | WP03 | |
| T019 | Schema validation at the write edge; sanitizer, `Py*` writers and parity tests deleted | WP03 | |
| T020 | Continuity in `event_id` order; stored-row equality as JCS bytes (#438) | WP03 | |
| T021 | Status-log repair re-specified (§3.7) with Java goldens | WP03 | |
| T022 | Read-side line decoder serves the new rows | WP03 | |
| T023 | Charter bindings 1 and 4; ADR-0012; ADR-0010 D-4, D-8 | WP03 | |
| T024 | Interim package banner (plan Q-3 settled: keep it) and fragments | WP03 | |
| T025 | Verification and the compatibility review | WP03 | |
| T026 | Mission envelope and 32 `event_type` variants | WP08 | |
| T027 | `StoredMissionRow`; `FollowUpRecorded` discriminated (#432) | WP08 | |
| T028 | `MissionRowForm` validates against the bundle; retired types refused | WP08 | |
| T029 | `MissionLedgerLine` on the one envelope in both services | WP08 | |
| T030 | Examples per variant, `@jvm` scenarios, client probe, fragment | WP08 | |
| T031 | Verification and the compatibility review | WP08 | |
| T032 | `LineDecoder` (F0) with a sealed result | WP04 | |
| T033 | `LedgerFold` F0-F14, F12 tightened | WP04 | |
| T034 | Both services on `LedgerFold`; old folds and `Py*` deleted | WP04 | |
| T035 | #440: 409 for unparseable lines on both sides, 500 for defects | WP04 | |
| T036 | Work-package history (§4.2) | WP04 | |
| T037 | Mission history (§4.3) | WP04 | |
| T038 | `WorkPackageState`, `MissionOverview`, listing and feed (§4.4, §4.5) | WP04 | |
| T039 | Redaction retired; ADR-0010 D-8 | WP04 | [P] |
| T040 | Golden ledgers, request examples, native golden requests | WP04 | |
| T041 | Changelog fragment | WP04 | |
| T042 | Verification, perf budgets, compatibility review | WP04 | |
| T043 | `contracts/cloudevents/`: envelope, 36-entry registry, registry check | WP05 | |
| T044 | `src/spec_kitty_events/` and its tests, generators and scripts deleted | WP05 | |
| T045 | `java/`, the Java upcaster and the upcast corpus deleted | WP05 | [P] |
| T046 | Remaining retirements (lane vocabulary, total order, `x-source`, `citation_check`) | WP05 | |
| T047 | Workflows and `Makefile` under unchanged check names; `publish-release.yml` deleted | WP05 | |
| T048 | Charter, ADR-0001, ADR-0004 package line, ADR-0011, `CLAUDE.md`/`AGENTS.md` | WP05 | |
| T049 | `README.md` and the `COMPATIBILITY.md` pointer | WP05 | |
| T050 | Changelog fragments (both lines) | WP05 | |
| T051 | Verification and the compatibility review of the CloudEvents move | WP05 | |
| T052 | `COMPATIBILITY.md`: every break with its reason | WP06 | |
| T053 | Guides, `contracts/README.md`, service READMEs, "do not publish ledgers" | WP06 | [P] |
| T054 | Consumer guidance for Missions in flight | WP06 | [P] |
| T055 | Draft Wayfinder notes | WP06 | [P] |
| T056 | Fragment and verification | WP06 | |
| T057 | `service-release.yml` owns `v*`; assets for three natives, jar, bundles, wheels | WP07 | |
| T058 | Workflow tests and the release-protection expectations | WP07 | |
| T059 | `changelog.py collect` folds both folders into one 13.0.0 section | WP07 | |
| T060 | ADR-0004, ADR-0003 `service-v*` part, charter Services and Deployment | WP07 | |
| T061 | Changelog fragment | WP07 | |
| T062 | Verification and a dry asset assembly | WP07 | |
| T063 | One definition for request and stored rows; the closed-`allOf` failure reproduced; both forms exercised | WP01 | |
| T064 | Transition plus claim under normal execution, lost response, interruption and retry | WP01 | |
| T065 | Tolerance list: contract, JVM and client agree on supported unknown values | WP01 | [P] |
| T066 | Simplify the interface to what Core needs | WP01 | |
| T067 | Work-package request and stored rows from one definition | WP03 | |
| T068 | `at` as occurrence time: `at_regressed` and the clock-ahead check dropped, after confirming no guarantee needs them | WP03 | |
| T069 | Retried requests (optional key; equal, prefix or 422 from the ledger; no `replayed`); ADR-0010 D-4 amended | WP03 | |
| T070 | Tolerance agreement, work-package side | WP03 | |
| T071 | Claim only in an annotation; transition-plus-claim journeys | WP03 | |
| T080 | Annotation `policy_metadata` and `authority`, served as written (FR-003) | WP03 | |
| T072 | Mission request and stored rows from one definition | WP08 | |
| T073 | Retried Mission writes | WP08 | |
| T074 | Tolerance agreement, Mission side | WP08 | |
| T075 | Full-position history cursor | WP04 | |
| T076 | Duplicate identities independent of line order | WP04 | |
| T077 | Tolerance agreement, read side | WP04 | |
| T078 | Claim slots from annotations only | WP04 | |
| T079 | Retired mechanisms documented as not ported to Core | WP06 | [P] |
| T081 | Optional `agent` and `model` on the 12 Mission lifecycle rows (#261, Q-8) | WP09 | |
| T082 | Guard outcomes on the Mission-level step rows, reusing `GuardOutcome` (#393, Q-9) | WP09 | |
| T083 | Optional `authority` record on NextStepIssued, NextStepAutoCompleted, MissionRunCompleted (#429, Q-11) | WP09 | |
| T084 | `StateName` `maxLength` and code-point comparison (#386 item 2, Q-10) | WP09 | |
| T085 | Examples, goldens, client probe, fragment; verification and the compatibility review | WP09 | |
| T086 | Version-amend check retired: script, test, Makefile line (#180, Q-12) | WP05 | |
| T087 | Release workflow runs the changelog release-check and the contract lockstep check (#314, Q-12) | WP07 | |
| T088 | `breaking_check` on contract PRs, baseline from the latest `v*` tag (#151 runner part, Q-12) | WP07 | |
| T089 | `breaking_check` prints every finding (#403, Q-12) | WP07 | |
| T090 | An unreadable Mission directory is listed as `unreadable`; the rest are served (#384, Q-19) | WP07 | |

## WP01 - Generator and native spike

Prompt: [tasks/WP01-generator-native-spike.md](./tasks/WP01-generator-native-spike.md). Size S-M. Phase 0. Profile: java-jenny. Mode: planning artefact.

**Status: done (26 Dec).** `research/spike-findings.md` settles the eight points; its outcomes and the Operator's two rulings that followed ("Keep it optional" for `Idempotency-Key`, "Adds only in a major") are written into the spec ("WP01 outcomes and the rulings of 26 Dec") and the WP03, WP04, WP08 prompts. Next: WP02, then WP03.

**Dependencies**: none

Summary: establishes, on a throwaway branch at openapi-generator 7.25.0, a maintainable generated
client that meets Core's actual needs, simplifying the interface where appropriate; one definition
for request and stored rows (the closed-`allOf` composition fails); the tolerance list; the
transition-plus-claim unit under normal execution, interruption and retry; a JSON Schema 2020-12
validator and a JCS writer on the JVM and in a native image. Leaves only `research/spike-findings.md`.

Owned: `kitty-specs/events-13-full-cut-01MASNQX/research/spike-findings.md`.
Acceptance: FR-006, FR-036 to FR-039 (first evidence), NFR-003 and SC-005 (feasibility in native), SC-006, SC-010, SC-012 to SC-014.
Verification: the spike commands recorded in the note; `spec-kitty validate-encoding --mission events-13-full-cut-01MASNQX`.

## WP02 - Contract home, launch split, lockstep versions, lock-interop retired

Prompt: [tasks/WP02-contract-home-launch-lockstep.md](./tasks/WP02-contract-home-launch-lockstep.md). Size M. Phase 1. Profile: java-jenny. Precondition: #434 on `main` and in the branch base (plan Q-2).

**Dependencies**: none

Summary: contracts packaged from `contracts/` only; `contracts/service-launch/` and its client wheel;
every module at `13.0.0-SNAPSHOT` with `breaking_check`/`release_check` enforcing lockstep; protocol
major `2`; lock-interop retired with ADR-0002 D4 and the charter's coupling exceptions amended.

Owned: `contracts/**` (launch, write, status, shared, tools, `versioning-and-compatibility.md`, `build.gradle`), `service/launcher/**`, `service/command-cli/**`, `service/src/**`, the lock-interop spike tests, `service/core-pin.json`, `service.yml`, `tests/test_service_workflows.py`, `scripts/release/python-client-wheel.py`, `scripts/ci/python-client/**`, ADR-0002, the charter.
Acceptance: FR-035, FR-042, FR-052, C-002, C-003, NFR-001.
Verification: V-GRADLE, V-CONTRACT, V-CLIENT (three wheels), V-LINT, V-PY, V-SITE.

## WP03 - Wire rules and typed work-package rows

Prompt: [tasks/WP03-wire-rules-typed-wp-rows.md](./tasks/WP03-wire-rules-typed-wp-rows.md). Size XL (plan WP03a). Phase 2. Profile: java-jenny. Seven commit checkpoints (A to G), each leaving the tree working.

**Dependencies**: WP01, WP02

Summary: strict I-JSON, JCS lines, `at` and ULID forms; closed, `kind`-discriminated work-package rows
with #429's `authority`, absent/`null` deltas and typed facts; open named enums; the generator view
WP01 settled, with one definition for request and stored rows; schema validation at the write edge
replacing the sanitizer and the `Py*` writers; continuity in `event_id` order, `at` as occurrence time
(no `at_regressed`, no clock-ahead check), #438 closed; retried requests and the transition-plus-claim
unit (a claim only in an annotation); tolerance agreement; §3.7 repair; the read decoder serving the
new rows; charter bindings 1 and 4, ADR-0012, ADR-0010 D-4/D-8.

Owned: `contracts/{mission-write,mission-status,_shared,lint,tools}/**`, `contracts/build.gradle`, `service/{domain-model,event-log,command-cli,src}/**`, `scripts/generate_fact_data_schema.py`, `scripts/ci/python-client/**`, `tests/scenarios/**`, `src/spec_kitty_events/conformance/**`, `README.md`, `COMPATIBILITY.md`, ADR-0010, ADR-0012, the charter, two fragments.
Acceptance: FR-001 to FR-003, FR-006 to FR-009, FR-023 to FR-029, FR-032, FR-036 to FR-039, FR-046, FR-060 (banner, Q-3 settled), NFR-001, NFR-003 to NFR-006, SC-004, SC-005, SC-006, SC-010, SC-012 to SC-014, C-002, C-009.
Verification: V-GRADLE, V-NATIVE (command-cli), V-CONTRACT, V-CLIENT, V-LINT, V-PY, V-SITE.

Risks: size; template fragility; read decoder lagging the write form (it lands in this WP).

## WP08 - Mission-level rows, one envelope

Prompt: [tasks/WP08-mission-level-rows.md](./tasks/WP08-mission-level-rows.md). Size L (plan WP03b). Phase 2. Profile: java-jenny.

**Dependencies**: WP03

Summary: one Mission envelope discriminated over 32 `event_type` variants in WP01's shape (29 kept,
the 10 with no writer included, plus three Retrospective rows), `StoredMissionRow`, #432's
`FollowUpRecorded` as a discriminated `oneOf`, hand-written payloads; `MissionRowForm` validates
against the bundle; `domain-model`'s registry and legacy-form reads end; `MissionLedgerLine` reads the
one envelope in both services. `MissionNextInvoked` and `ProjectInitialized` are not variants.
Request and stored Mission rows come from one definition; retries and tolerance as WP03.

Owned: `contracts/{mission-write,mission-status,_shared,tools}/**`, `contracts/build.gradle`, `service/{domain-model,command-cli,src}/**`, `scripts/generate_mission_row_data_schemas.py`, `scripts/ci/python-client/**`, `tests/scenarios/**`, one fragment.
Acceptance: FR-004 to FR-007, FR-033, FR-037, FR-039, FR-045, FR-047, NFR-001, NFR-004 to NFR-006, SC-010, SC-012, SC-013, C-009.
Verification: V-GRADLE, V-NATIVE (command-cli), V-CONTRACT (`example_check` per variant), V-CLIENT, V-LINT, V-PY, V-SITE.

## WP04 - One fold, F0, #440, the read contract, no redaction

Prompt: [tasks/WP04-one-fold-read-contract.md](./tasks/WP04-one-fold-read-contract.md). Size L-XL. Phase 3. Profile: java-jenny.

**Dependencies**: WP03, WP08

Summary: `LineDecoder` (F0) and `LedgerFold` (F0-F14, F12 tightened; duplicates independent of line
order, conflicting identities reported and marked; claim slots from annotations only) in `domain-model`, used by both
services; `WriteFold`, `StatusReducer`, `ReferencedFold`, `EventOrdering`, `CanonicalKey`, `Py*`
deleted; 409 for unparseable lines on both sides and 500 for defects (#440); `mission-status` 13.0.0
(§4.2 to §4.5, history paged by a full-position cursor); redaction retired with ADR-0010 D-8; golden ledgers and request examples replace the
Python corpora. After WP04 the branch carries the complete interface.

Owned: `contracts/{mission-status,mission-write,_shared,tools}/**`, `service/{domain-model,event-log,command-cli,src}/**` including `service/event-log/src/test/resources/ledger-goldens/`, `scripts/ci/python-client/**`, `tests/scenarios/**`, ADR-0010, one fragment.
Acceptance: FR-010 to FR-016, FR-020 to FR-022, FR-027, FR-029, FR-030, FR-038, FR-039, FR-043, NFR-001, NFR-002, NFR-004 to NFR-006, SC-003, SC-004, SC-011, SC-013, SC-014, C-002.
Verification: V-GRADLE (goldens, `PerfBudgets`), V-NATIVE (both services, `nativeSmoke`), V-CONTRACT, V-CLIENT, V-LINT, V-PY, V-SITE.

## WP09 - 13.0.0 contract additions

Prompt: [tasks/WP09-contract-additions.md](./tasks/WP09-contract-additions.md). Size M. Phase 3. Profile: java-jenny.

**Dependencies**: WP04

Summary: the Operator's 27 Dec rulings Q-8 to Q-11 add members to closed forms while 13.0.0 still may (FR-039, "adds only in a major"): optional `agent`/`model` on the lifecycle rows (#261), a guard-outcome carrier (#393) and the optional `authority` record (#429) on the step rows Core writes, and a `StateName` bound with a stated comparison rule (#386 item 2).

Owned: `contracts/{mission-write,mission-status,_shared}/**`, `service/{domain-model,command-cli,src,event-log}/**`, `scripts/ci/python-client/**`, `tests/scenarios/**`, ADR-0012, one fragment.
Acceptance: FR-039, NFR-001, NFR-005, Q-8 to Q-11.
Verification: V-GRADLE, V-CONTRACT, V-CLIENT, V-LINT, V-SITE.

## WP05 - Python domain package retired; CloudEvents re-homed

Prompt: [tasks/WP05-retire-python-rehome-cloudevents.md](./tasks/WP05-retire-python-rehome-cloudevents.md). Size L. Phase 4. Profile: java-jenny.

**Dependencies**: WP04, WP08, WP09

Summary: `contracts/cloudevents/` with the envelope and a 36-entry registry whose `dataschema`s `$ref`
the `Stored*Row` components, checked in Gradle and by a contract tool; `src/spec_kitty_events/`,
`java/`, both upcasters, the upcast corpus, the generators, `scripts/conformance/`, `lane-vocabulary.md`,
`total-order.md`, `citation_check.py` deleted; `acceptance`, `ci`, `sonar`, `docs-site` moved to the
contracts and Gradle under unchanged check names; `publish-release.yml` deleted; charter, ADR-0001,
ADR-0004 package line, ADR-0011 and the agent command tables amended.

Owned: `contracts/cloudevents/**` and the retired contract files, `src/**`, `java/**`, `tests/**`, the retired `scripts/`, `service/**`, Gradle settings and build logic, `pyproject.toml`, `uv.lock`, `Makefile`, `sonar-project.properties`, five workflows, `README.md`, `COMPATIBILITY.md`, `CLAUDE.md`, `AGENTS.md`, ADR-0001, ADR-0004, ADR-0011, the charter, two fragments.
Acceptance: FR-031, FR-034, FR-040, FR-041, FR-044, FR-046, NFR-001, NFR-004 to NFR-006, SC-002, SC-005, C-002, C-003.
Verification: V-GRADLE (registry check), V-CONTRACT (without `citation_check`), V-CLIENT, V-LINT, tooling tests, V-SITE. V-PY retires here.

## WP06 - Documentation and Wayfinder drafts

Prompt: [tasks/WP06-documentation-wayfinder.md](./tasks/WP06-documentation-wayfinder.md). Size M. Phase 5. Profile: scribe-sally.

**Dependencies**: WP05

Summary: `COMPATIBILITY.md` lists every 13.0.0 break with its reason; the python-client guide,
`contracts/README.md` and the service guides rewritten; "do not publish event ledgers"; consumer
guidance for Missions in flight (Core does not seed); draft Wayfinder notes in the Mission's `research/`;
retired mechanisms documented as retired, not ported to Core (C-008).

Owned: `COMPATIBILITY.md`, `README.md`, `contracts/README.md`, `docs/{guides,architecture,api,context}/**`, `docs/README.md`, the service READMEs, one fragment.
Acceptance: FR-015 (docs), FR-060, FR-061, FR-062, SC-009, NFR-001, C-008.
Verification: V-SITE, V-LINT, the docs tooling tests.

## WP07 - The single v13.0.0 release line

Prompt: [tasks/WP07-single-v13-release-line.md](./tasks/WP07-single-v13-release-line.md). Size M. Phase 6. Profile: java-jenny. Scope per plan Q-1 (settled: release machinery in the cut PR; per-tag release PRs set the version and run collect). Operator's settings acts (C-006) are preconditions of the first tag, not part of this WP.

**Dependencies**: WP05, WP06

Summary: `service-release.yml` owns `v*` and publishes three natives, the jar, three bundles and three
wheels with sha256 and provenance at one version, no macOS; workflow tests and release-protection
expectations follow; `changelog.py collect` folds both fragment folders into one 13.0.0 section;
ADR-0004 and ADR-0003's `service-v*` part superseded; charter Services, Deployment Constraints and
Branch Strategy amended. Versions stay `13.0.0-SNAPSHOT`; rc and final versions and `collect` go in
per-tag release PRs (Q-1, settled by the Operator).

Owned: `service-release.yml`, `service.yml`, `release-protection-audit.yml`, `scripts/release/**`, `scripts/changelog.py`, the workflow, changelog and release-protection tests and fixtures, `docs/changelog/unreleased/README.md`, ADR-0003, ADR-0004, the charter, one fragment.
Acceptance: FR-050 to FR-053, SC-007, SC-008, NFR-001, C-002, C-005 to C-007.
Verification: the workflow and changelog tests, `changelog.py check`/`guard`, `release_check`, V-GRADLE, V-LINT, V-SITE, a dry asset assembly.

## Dependency and execution summary

- Order: WP01 and WP02 side by side; then WP03; WP08; WP04; WP09; WP05; WP06; WP07. WP01, WP02, WP03, WP08 and WP04 are done.
- Critical path: WP01 -> WP03 -> WP08 -> WP04 -> WP09 -> WP05 -> WP06 -> WP07.
- External: #434 on `main` before WP02 (plan Q-2). After WP07: the Operator's two settings acts,
  then `v13.0.0-rc.1`, Core S1b-alpha integration, further rcs, `v13.0.0` (FR-053; SC-001 is
  observed there, outside this branch).

## Requirements coverage

| Requirement | WP |
|---|---|
| FR-001, FR-002, FR-003, FR-008, FR-009, FR-023, FR-024, FR-025, FR-026, FR-028, FR-032 | WP03 |
| FR-036 | WP01, WP03 |
| FR-004, FR-005, FR-033, FR-045, FR-047 | WP08 |
| FR-037, FR-039 | WP01, WP03, WP08 (FR-039 also WP04) |
| FR-038 | WP01, WP03, WP04 |
| FR-006 | WP01, WP03, WP08 |
| FR-007 | WP03, WP08 |
| FR-010, FR-011, FR-012, FR-013, FR-014, FR-016, FR-020, FR-021, FR-022, FR-030, FR-043 | WP04 |
| FR-015 | WP04, WP06 (docs) |
| FR-027, FR-029 | WP03, WP04 |
| FR-031, FR-034, FR-040, FR-041, FR-044 | WP05 |
| FR-046 | WP03, WP05 |
| FR-035, FR-042 | WP02 |
| FR-050, FR-051, FR-053 | WP07 |
| FR-052 | WP02, WP07 |
| FR-060 | WP03 (banner, Q-3), WP06 |
| FR-061, FR-062 | WP06 |
| NFR-001 | every WP |
| NFR-002 | WP04 |
| NFR-003 | WP01, WP03 |
| NFR-004 | WP02, WP03, WP04, WP05, WP08 |
| NFR-005 | WP03, WP04, WP05, WP08 |
| NFR-006 | WP03, WP04, WP05, WP08 |
| SC-001 | observed after WP07 (Core integration of an rc) |
| SC-002 | WP05 |
| SC-003, SC-011 | WP04 |
| SC-004 | WP03, WP04 |
| SC-010, SC-012 | WP01, WP03, WP08 |
| SC-013 | WP01, WP03, WP04, WP08 |
| SC-014 | WP01, WP03, WP04 |
| SC-005 | WP01, WP03, WP05 |
| SC-006 | WP01, WP03 |
| SC-007, SC-008 | WP07 |
| SC-009 | WP06 |
| C-001, C-004 | every WP (binding rulings; one PR) |
| C-008 | every WP (Core-owned items not touched; no retired rule in the contract); WP06 documents it |
| C-002 | WP02, WP03, WP04, WP05, WP07 |
| C-003 | WP02, WP05 |
| C-005, C-006, C-007 | WP07 |
| C-009 | WP03, WP08 (and every later contract change) |
