---
work_package_id: WP05
title: Python domain package retired; CloudEvents re-homed
dependencies:
- WP04
- WP08
requirement_refs:
- FR-031
- FR-034
- FR-040
- FR-041
- FR-044
- FR-046
- NFR-001
- NFR-004
- NFR-005
- NFR-006
- SC-002
- SC-005
- C-002
- C-003
planning_base_branch: main
merge_target_branch: main
branch_strategy: Planning artifacts for this mission were generated on main. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into main unless the human explicitly redirects the landing branch.
subtasks:
- T043
- T044
- T045
- T046
- T047
- T048
- T049
- T050
- T051
phase: Phase 4 - Retirement
history:
- at: '2026-12-26T18:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
agent_profile: java-jenny
authoritative_surface: contracts/cloudevents/
create_intent:
- contracts/cloudevents/
- docs/changelog/unreleased-service/436-python-retired-cloudevents.md
- docs/changelog/unreleased/436-package-retired.md
execution_mode: code_change
owned_files:
- contracts/cloudevents/**
- contracts/tools/**
- contracts/lane-vocabulary.md
- contracts/total-order.md
- contracts/mission-write/**
- contracts/mission-status/**
- contracts/_shared/**
- contracts/build.gradle
- src/**
- java/**
- tests/**
- scripts/generate_fact_data_schema.py
- scripts/generate_mission_row_data_schemas.py
- scripts/generate_upcast_corpus.py
- scripts/conformance/**
- scripts/release/check_service_events_version.py
- scripts/schema_pages.py
- scripts/schema_pages_map.json
- scripts/ci/scenario_contract.py
- service/**
- settings.gradle.kts
- build.gradle.kts
- build-logic/**
- pyproject.toml
- uv.lock
- Makefile
- sonar-project.properties
- .github/workflows/acceptance.yml
- .github/workflows/ci.yml
- .github/workflows/sonar.yml
- .github/workflows/docs-site.yml
- .github/workflows/publish-release.yml
- .github/workflows/service.yml
- README.md
- COMPATIBILITY.md
- CLAUDE.md
- AGENTS.md
- docs/adr/0001-cloudevents-envelope.md
- docs/adr/0004-dual-artifact-line.md
- docs/adr/0011-events-becomes-java-only.md
- .kittify/charter/charter.md
- .kittify/charter/charter.yaml
- docs/changelog/unreleased-service/436-python-retired-cloudevents.md
- docs/changelog/unreleased/436-package-retired.md
role: implementer
tags: []
tracker_refs: []
---
# Work Package Prompt: WP05 - Python domain package retired; CloudEvents re-homed

## Do This First: Load Agent Profile

Load `java-jenny` (`spec-kitty agent profile show java-jenny`); read `python-pedro` for the tooling
that stays.

## Objective

Delete the Python Events domain package, the upcasters and `java/`, move every gate they fed onto the
contracts and Gradle under the same required check names, and re-home the CloudEvents envelope and
type registry into `contracts/cloudevents/` in the same change, so the branch never holds two
registries. Amend every rule that governed what goes, in this WP (C-002).

## Context

- `research/mission-plan.md` WP05; `research/interface-proposal.md` §6, §8; Appendix CloudEvents ruling.
- Spec FR-031, FR-034, FR-040, FR-041, FR-044, FR-046, SC-002, SC-005, C-002, C-003.
- What stays as development tooling: `contracts/tools/*.py` minus `citation_check.py`;
  `scripts/changelog.py`, `scripts/docs*`, `scripts/docs_index.py`, `scripts/release/python-client-wheel.py`,
  `release_protection_audit`; their tests; a tooling-only `pyproject.toml`.

## Subtasks

- **T043 - CloudEvents re-homed**: `contracts/cloudevents/envelope.schema.json` (ADR-0001 envelope)
  and a hand-written type registry of 36 entries (3 work-package kinds: `lane.transitioned.v2`,
  `wp.innerstate.changed.v1`, `wp.fact.recorded.v1`; 33 Mission variants under their current names),
  each `dataschema` a `$ref` to its `Stored*Row` component. A contract tool and a Gradle check prove
  every `$ref` resolves and every stored form has exactly one type, with negative cases (FR-031, SC-005).
  Note (open): FR-006's nested stored form (WP01) leaves two stored components,
  `StoredWorkPackageRow` and `StoredMissionRow`, not one `Stored*Row` per type, so a `dataschema`
  cannot name a per-type stored component as FR-031 words it. Settle what each entry names (for
  example the stored form together with the variant's request component) without adding a second copy
  of any definition (NFR-006), and bring it back as a question if it changes FR-031.
- **T044 - The package deleted**: `src/spec_kitty_events/` whole (models, `schemas/`, `generate.py`,
  `producer_contract/` with `data/`, `composed/`, `envelope.read.schema.json` and fixtures, the
  conformance package and its gate, the Python upcaster, `diary.py`, dossier and
  `reduce_mission_dossier`); the package tests and Python pytest-bdd scenarios; `scripts/generate_*`,
  `scripts/conformance/`, `scripts/release/check_service_events_version.py` (FR-040, FR-044).
- **T045 - `java/` and the Java upcaster deleted**: `java/`, `:java-binding` in `settings.gradle.kts`,
  its runner in `tests/scenarios/jvm-runners.json`, the 347-case upcast corpus,
  `scripts/generate_upcast_corpus.py` (FR-041).
- **T046 - The remaining retirements** (FR-046): `contracts/lane-vocabulary.md`,
  `contracts/total-order.md` and the `total_order` fixtures; every `x-source`/`x-derived` entry pointing
  into the package and `contracts/tools/citation_check.py`; `StatusReducer.PORTED_EVENTS_VERSION`
  coupling if any remains; Java tests reading package fixtures re-pointed at WP04's goldens or deleted.
- **T047 - Workflows** under unchanged check names (C-003): `acceptance.yml` runs Gradle acceptance
  (scenario contract and `@jvm` scenarios) as `acceptance`; `ci.yml` runs `make test-full` without the
  package suite; `sonar.yml` Java only; `docs-site.yml` drops package triggers and `schema_pages.py`
  renders the contract schemas; `service.yml` path filters drop package paths; `publish-release.yml`
  deleted (WP07 gives `v*` to `service-release.yml`). `Makefile`: `test-fast`, `test-floor`,
  `test-full`, `lint`, `test-java` reflect tooling only; `pyproject.toml` and `uv.lock` tooling only.
- **T048 - Governance** (citing wayfinder `612f2bf` and the Appendix rulings): charter Language
  Bindings bullets 2, 3, 5 removed; Package Boundary (`:64-72`) with no Python library and lockstep
  SemVer and fixture wording; Policy Summary (`:40-46`) Languages/Frameworks, Testing, Quality Gates
  (no pytest/mypy for the package, no `--pyargs` gate); `charter.yaml`; amendment-log row. ADR-0001
  amended (CloudEvents a convention, no upcaster, registry in `contracts/cloudevents/`); ADR-0004's
  package line and binding/package coupling superseded; ADR-0011 status "carried out";
  `CLAUDE.md`/`AGENTS.md` command tables lose the conformance-gate, mypy and package pytest rows (C-002).
- **T049 - README and COMPATIBILITY**: `README.md` describes the services, contracts and clients;
  the interim banner (if WP03 added it) goes; `COMPATIBILITY.md` keeps a pointer for WP06.
- **T050 - Fragments**: `docs/changelog/unreleased-service/436-python-retired-cloudevents.md` and
  `docs/changelog/unreleased/436-package-retired.md` (the last fragment on the package line, which
  WP07 folds into one 13.0.0 section).
- **T051 - Verification and the compatibility review** of the CloudEvents move (NFR-005).

## Acceptance

- SC-002: `test ! -e src/spec_kitty_events && test ! -e java`; `grep -rn "spec_kitty_events\|src/spec_kitty_events" contracts service .github build-logic settings.gradle.kts` is empty.
- SC-005 / FR-031: the registry check passes with 36 entries and fails on a planted dangling `$ref`
  and on a stored form with two types.
- C-003: `acceptance`, `service-gate`, `docs-build` keep their names; `acceptance` runs without
  Python packaging.
- NFR-004: no transitional wheel, adapter, upcaster or parity test remains.

## Verification

```bash
scripts/verify_all.sh -q --offline
for t in layout_check structure_check lint_check example_check enum_pin_check provisional_check breaking_check run_negative_cases codeowners_check; do
  uv run --frozen python contracts/tools/$t.py --root contracts || echo "FAILED $t"; done
uv run --frozen python contracts/tools/<registry_check>.py --root contracts   # the T043 tool
scripts/ci/python-client/check.sh <mission-status-api.jar> <command-cli.jar> <wheel-dir>
make lint
uv run pytest --no-cov -q        # tooling tests only now
(cd site && npm run validate)
```
The Python gates (V-PY) retire here; record that the packaged conformance gate is gone with the
charter amendment that retired it.

## Risks

- `acceptance` silently running nothing: assert in the workflow test that it runs the Gradle scenarios.
- Java tests that still read package fixtures: find them with `grep -rn "src/spec_kitty_events" service`.

## Added 27 Dec (Operator ruling Q-12)
- **T086 - Version-amend check retired (#180).** Delete `scripts/check_version_not_amended.py`,
  `tests/test_version_not_amended.py` and its `make lint` line; with `src/` gone the check is vacuous, and
  the "released version amended" guarantee moves to `breaking_check` (WP07 T088). #180 closes on #443.
  Also: the `StateName` description no longer cites the retired package (done in WP09 T084; check it).
