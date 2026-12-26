---
work_package_id: WP02
title: Contract home, launch split, lockstep versions, lock-interop retired
dependencies: []
requirement_refs:
- FR-035
- FR-042
- FR-052
- NFR-001
- NFR-004
- C-002
- C-003
planning_base_branch: main
merge_target_branch: main
branch_strategy: Planning artifacts for this mission were generated on main. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into main unless the human explicitly redirects the landing branch.
subtasks:
- T006
- T007
- T008
- T009
- T010
- T011
- T012
- T013
phase: Phase 1 - Foundations
history:
- at: '2026-12-26T18:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
agent_profile: java-jenny
authoritative_surface: contracts/
create_intent:
- contracts/service-launch/
- docs/changelog/unreleased-service/436-contract-home-launch-lockstep.md
execution_mode: code_change
owned_files:
- contracts/service-launch/**
- contracts/mission-write/**
- contracts/mission-status/**
- contracts/_shared/**
- contracts/versioning-and-compatibility.md
- contracts/tools/**
- contracts/build.gradle
- service/core-pin.json
- service/event-log/src/test/java/org/speckitty/missionstatus/spike/lockinterop/**
- service/launcher/**
- service/command-cli/**
- service/src/**
- service/build.gradle.kts
- settings.gradle.kts
- .github/workflows/service.yml
- tests/test_service_workflows.py
- scripts/release/python-client-wheel.py
- scripts/ci/python-client/**
- docs/adr/0002-events-domain-owns-its-services.md
- .kittify/charter/charter.md
- .kittify/charter/charter.yaml
- docs/changelog/unreleased-service/436-contract-home-launch-lockstep.md
role: implementer
tags: []
tracker_refs: []
---
# Work Package Prompt: WP02 - Contract home, launch split, lockstep versions, lock-interop retired

## Do This First: Load Agent Profile

Load `java-jenny` (`spec-kitty agent profile show java-jenny`).

## Precondition

#434 (the read service's launcher) is on `main` and in this branch's base, unchanged (spec FR-035).
If it is not, stop and report: see plan.md, Q-2. Do not re-implement #434.

## Objective

Make `contracts/` the only contract home, split launching into its own contract module and client,
put every contract module on the release version (full lockstep), and retire lock-interop with the
rules that governed it. Both services behave as before. Nothing is moved only to be deleted later.

## Context

- `research/mission-plan.md` WP02; `research/interface-proposal.md` §5; Appendix rulings "Retire it"
  and "Full lockstep".
- Spec FR-035, FR-042, FR-052, C-002, C-003.
- Files: `service.yml:10-19, 102-130` (the `detect` step reading `core-pin.json` and the
  `lock-interop` job; line numbers at `ba656773`), `tests/test_service_workflows.py:37, :194`,
  `docs/adr/0002-...md:166-169`, `.kittify/charter/charter.md:68, :90`,
  `contracts/versioning-and-compatibility.md:11-25`.

## Subtasks

### T006 - Contracts packaged from `contracts/`

Gradle packages the contract bundles into the service jars from `contracts/` only. **Do not move**
the Java reads that still point into the package tree: `MissionRowForm` keeps `composed/legacy/`
(until WP08), `domain-model` keeps the registry and legacy forms (until WP08), the `event-log`
`status_append` fixtures stay (until WP03/WP04), `java/build.gradle.kts` stays (until WP05).

### T007 - `contracts/service-launch/`

New module: `/handshake`, `/health`, `/shutdown` for both services, the `endpoint.json` schema
(`contract`, `storage_dir`; #434) and one `LAUNCHER.md` merged from `contracts/mission-write/LAUNCHER.md`
and #434's `contracts/mission-status/LAUNCHER.md`. `mission-write` and `mission-status` lose those
routes and schemas. The services serve the routes as before; their contract tests point at the new
module.

### T008 - The launch client wheel

`contracts/build.gradle` gains `pythonClient_service-launch`; `scripts/release/python-client-wheel.py`
packs `openkitty-events-service-launch-client`; `scripts/ci/python-client/check.sh` and `exercise.py`
install and exercise the third wheel (handshake and health of both services). `service.yml`'s
`gradle` job generates, packs and checks three wheels; path filters gain `contracts/service-launch/**`.

### T009 - Full lockstep

Every module's `info.version` becomes `13.0.0-SNAPSHOT`, with a `13.0.0-SNAPSHOT` heading in each
module CHANGELOG. `contracts/versioning-and-compatibility.md` drops the per-module semver and the
two-version-numbers section; the rule is: every contract module carries exactly the release version.
`breaking_check` and `release_check` enforce it (a module on another version fails), with unit tests.
The write protocol header's major version becomes `2` (FR-052), with its contract and edge test.
The same document states FR-039's **adds only in a major** rule (Operator ruling, 26 Dec, first-hand):
the generated clients refuse unknown members of closed responses, so a member added to a served
closed form is breaking and waits for a major release unless it goes into a declared open object;
the rule assumes Core installs clients and services at the same version (lockstep 13.x).
`breaking_check` reports such an addition as breaking (FR-052).

### T010 - Lock-interop retired

Delete the `lock-interop` job and the `detect` step reading `service/core-pin.json`, the file
itself, `PythonPeer` and `LockInteropSpikeTest`. Keep `LedgerLockProcessTest` and `LedgerLockPeer`.
`service-gate`'s `needs` drop the job; the check keeps its name and stays green.
Update `tests/test_service_workflows.py` (`SERVICE_JOBS`, the detect guard).

### T011 - Governance

Amend, citing wayfinder `612f2bf` and the Appendix ruling "Retire it": ADR-0002 D4 (the services have
no test-time coupling to Core); charter Package Boundary's test-only exception (`:68`) and the Services
bullet "the only allowed coupling is the test-only core pin" (`:90`); `charter.yaml` to match; an
amendment-log row.

### T012 - Changelog fragment

`docs/changelog/unreleased-service/436-contract-home-launch-lockstep.md`: the launch module and wheel,
lockstep versions, protocol major `2`, lock-interop retired. Breaking entries are marked as such.

### T013 - Verification and the compatibility review

Run the commands below; record them, their results and what they leave unverified. Record the
charter's compatibility review of the versioning change (it documents the break; it does not block it).

## Acceptance

- FR-035: `contracts/service-launch/` exists with the three routes, `endpoint.json` and one
  `LAUNCHER.md`; `mission-write` and `mission-status` carry ledger routes only; three wheels build
  and pass `check.sh`.
- FR-042: no `lock-interop` job, `core-pin.json`, `PythonPeer` or `LockInteropSpikeTest` remain;
  `LedgerLockProcessTest` runs in `verifyAll`; `service-gate` is still the required check's name.
- FR-052: every module is at `13.0.0-SNAPSHOT`; `breaking_check`/`release_check` refuse a module on
  another version (negative test); protocol major is `2`.
- C-002: ADR-0002 D4 and charter `:68`, `:90` amended in this WP. NFR-001: the commands below pass.

## Verification

```bash
scripts/verify_all.sh -q --offline
for t in layout_check structure_check lint_check example_check enum_pin_check provisional_check breaking_check citation_check run_negative_cases codeowners_check; do
  uv run --frozen python contracts/tools/$t.py --root contracts || echo "FAILED $t"; done   # see each tool's --help for extra args
uv run pytest tests -k "contract or breaking_check or service_workflows" --no-cov -q
# V-CLIENT: bootJar both services, :contracts:pythonClient_{mission-status,mission-write,service-launch}, pack, then
scripts/ci/python-client/check.sh <mission-status-api.jar> <command-cli.jar> <wheel-dir>
make lint
uv run pytest --pyargs spec_kitty_events.conformance && make test-fast
(cd site && npm run validate)
```

## Risks

- `check.sh` takes three positional arguments today; a third wheel changes its contract with
  `service.yml`; change both together.
- `service-gate` turning red because a removed job is still in `needs`.
