---
work_package_id: WP07
title: The single v13.0.0 release line
dependencies:
- WP05
- WP06
requirement_refs:
- FR-050
- FR-051
- FR-052
- FR-053
- SC-007
- SC-008
- NFR-001
- C-002
- C-005
- C-006
- C-007
planning_base_branch: main
merge_target_branch: main
branch_strategy: Planning artifacts for this mission were generated on main. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into main unless the human explicitly redirects the landing branch.
subtasks:
- T057
- T058
- T059
- T060
- T061
- T062
phase: Phase 6 - Release
history:
- at: '2026-12-26T18:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
agent_profile: java-jenny
authoritative_surface: .github/workflows/service-release.yml
create_intent:
- docs/changelog/unreleased-service/436-single-release-line.md
execution_mode: code_change
owned_files:
- .github/workflows/service-release.yml
- .github/workflows/service.yml
- .github/workflows/release-protection-audit.yml
- tests/fixtures/release_protection/**
- scripts/release/**
- scripts/changelog.py
- tests/test_service_workflows.py
- tests/test_changelog_fragments.py
- tests/test_release_protection*.py
- docs/changelog/unreleased/README.md
- docs/adr/0003-gradle-build-and-service-release-line.md
- docs/adr/0004-dual-artifact-line.md
- docs/adr/README.md
- .kittify/charter/charter.md
- .kittify/charter/charter.yaml
- docs/changelog/unreleased-service/436-single-release-line.md
role: implementer
tags: []
tracker_refs: []
---
# Work Package Prompt: WP07 - The single v13.0.0 release line

## Do This First: Load Agent Profile

Load `java-jenny` (`spec-kitty agent profile show java-jenny`).

## Scope pending an Operator ruling

plan.md Q-1 asks how WP07 fits the one PR. The recommended reading, which this prompt follows until
ruled otherwise: this WP puts the **release machinery** in the cut PR, with every contract module
left at `13.0.0-SNAPSHOT`. Setting `13.0.0-rc.N` / `13.0.0` and running `scripts/changelog.py collect`
happen in a small release PR per tag, after the cut has merged. Tags are the Operator's act.

## Precondition (not this WP's to do)

Before the first `v13` tag the Operator personally (C-006): adds a tag ruleset protecting `v*`, and
moves the release environment's tag policy from `service-v*` to `v*`. This WP neither prepares nor
applies them; it only makes the repository's own expectations match (`release-protection-expected.json`).

## Objective

One `v*` line: a `v*` tag publishes, on GitHub only, the services as natives for linux-x64,
linux-arm64 and windows-x64 and the JVM jar, the three contract bundles and the three client wheels,
each with sha256 and provenance, all at the release version. No macOS artefact.

## Context

- `research/mission-plan.md` WP07; Appendix Q5; spec FR-050 to FR-053, SC-007, SC-008, C-005 to C-007.
- Files: `service-release.yml:1-28, :59` (trigger), `tests/test_service_workflows.py` (its check that
  `v*` does not match `service-v*`, `service-release.yml:9`), `scripts/release/release-protection-expected.json`,
  `scripts/release/release_protection_audit.py`, `scripts/release/service-release-assets.sh`, `scripts/changelog.py` (`collect --version` /
  `--service-version`), `docs/changelog/unreleased/README.md`.

## Subtasks

- **T057 - `service-release.yml` owns `v*`**: trigger `v*` (not `service-v*`); assets: natives
  (linux-x64, linux-arm64, windows-x64), the jar, three contract bundles, three wheels, sha256 and
  provenance for each, at the tag's version; the release environment's name kept; no macOS leg
  (FR-050, FR-051, C-007).
- **T058 - Workflow tests and the audit**: `tests/test_service_workflows.py` checks that only
  `service-release.yml` owns `v*`; `scripts/release/release-protection-expected.json` and the daily audit expect
  `v*` protection; `tests/test_release_protection_*.py` and their fixtures follow.
- **T059 - One changelog section**: `scripts/changelog.py collect` folds `unreleased/` and
  `unreleased-service/` into one 13.0.0 section; `release_check` accepts `v13.0.0-rc.N` and `v13.0.0`
  with lockstep module versions; tests; `docs/changelog/unreleased/README.md` describes the one line.
  Do not run `collect` on this branch (FR-053).
- **T060 - Governance** (citing wayfinder `612f2bf`, Appendix Q5): ADR-0004 superseded; ADR-0003's
  `service-v*` part superseded; charter Services (`:86-91`, release-line bullets `:88-89`), Deployment
  Constraints in the Policy Summary (`:46`) and Branch Strategy (`:26`); `charter.yaml`; amendment log;
  ADR index (C-002).
- **T061 - Fragment**: `docs/changelog/unreleased-service/436-single-release-line.md` (breaking: the
  `service-v*` line ends; one `v*` line; GitHub only, never PyPI, C-005).
- **T062 - Verification**: commands below; a dry assembly of the release assets from the `gradle`
  job's outputs on this commit (names, versions, sha256 files), recorded.

## Acceptance

- FR-050/SC-008: the workflow, read statically and by its tests, publishes exactly the listed assets
  at one version and none for macOS.
- FR-052: `release_check` refuses a tag whose version differs from any module's `info.version`.
- FR-053: `collect` produces one 13.0.0 section from both folders in a test fixture; nothing hand-edited.
- C-006: the Operator's two acts are listed in the PR description as preconditions of the first tag.

## Verification

```bash
uv run pytest tests -k "service_workflows or changelog or release_protection" --no-cov -q
uv run python scripts/changelog.py check && uv run python scripts/changelog.py guard
uv run --frozen python contracts/tools/release_check.py --help   # then run it against a 13.0.0-rc.1 fixture
scripts/verify_all.sh -q --offline
make lint
(cd site && npm run validate)
```

## Risks

- A tag pushed before the Operator's settings acts: the PR description lists them first.
- `collect` run on the cut branch by mistake: the release PRs own it.

## Added 27 Dec (Operator ruling Q-12)
- **T087 - Release checks in the single workflow (#314).** On `v*` tag pushes, `service-release.yml`
  runs `scripts/changelog.py release-check` against the one 13.0.0 section and
  `contracts/tools/release_check.py --release-version` (lockstep and tag version), before building;
  a rehearsal warns. A test in `tests/test_service_workflows.py`.
- **T088 - `breaking_check` on contract PRs (#151, runner part).** Run `breaking_check` (and
  `release_check`) on PRs that touch `contracts/`, with the baseline resolved from the latest `v*` tag
  (`--baseline-root` over `git show <tag>:contracts`); before the first tag it reports the initial line.
  No new required check unless the Operator says so. The rest of #151 stays open.
- **T089 - Every finding printed (#403).** Remove the per-kind cap of 20 in
  `contracts/tools/breaking_check.py` (or print "N more" and add `--all`); test it.
- Labels: `squad:passed`/`squad:exhausted` retire together with `ci.yml`'s dependency on them, if the CI
  rework removes it (Lab note of 27 Dec).
- **T090 - Listing fault isolation (#384, Q-19).** One unreadable Mission directory no longer fails
  the whole listing with 500 `mission_dir_unreadable`: it is listed with `ledger: unreadable` and the
  other Missions are served (`FailLoudMappingTest.l11…` changes accordingly; a golden with one readable
  and one unreadable Mission). Fragment on the service line. Owned beyond the WP07 list: `service/src/**`
  for this fix only.
