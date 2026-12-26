---
work_package_id: WP06
title: Documentation and Wayfinder drafts
dependencies:
- WP05
requirement_refs:
- FR-060
- FR-061
- FR-062
- SC-009
- NFR-001
planning_base_branch: main
merge_target_branch: main
branch_strategy: Planning artifacts for this mission were generated on main. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into main unless the human explicitly redirects the landing branch.
subtasks:
- T052
- T053
- T054
- T055
- T056
phase: Phase 5 - Documentation
history:
- at: '2026-12-26T18:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
agent_profile: scribe-sally
authoritative_surface: docs/
create_intent:
- docs/changelog/unreleased-service/436-documentation.md
execution_mode: code_change
owned_files:
- COMPATIBILITY.md
- README.md
- contracts/README.md
- docs/guides/**
- docs/architecture/**
- docs/api/**
- docs/context/**
- docs/README.md
- service/README.md
- service/command-cli/README.md
- docs/changelog/unreleased-service/436-documentation.md
role: implementer
tags: []
tracker_refs: []
---
# Work Package Prompt: WP06 - Documentation and Wayfinder drafts

## Do This First: Load Agent Profile

Load `scribe-sally` (`spec-kitty agent profile show scribe-sally`). Plain-language styleguide applies.

## Objective

Document every 13.0.0 break honestly, rewrite the guides for the services and generated clients, and
draft the Wayfinder notes for Wayfinder's lander. No code changes.

## Context

- `research/mission-plan.md` WP06; spec FR-060 to FR-062, SC-009; the operator ruling §4 ("Document the
  breaking changes honestly"); ADR-0010 D-6 as reworded by #439 (Core does not seed).
- The changelog fragments WP02 to WP05 wrote: the list of breaks starts there.

## Subtasks

- **T052 - `COMPATIBILITY.md`**: every 13.0.0 break with its reason, at least: `event_id` record order;
  JCS lines; host values served as sent; no redaction; one Mission envelope; `kind` on every row;
  absent/`null` in deltas; Events 12 and upcaster retirement; the Python package, `java/` and dossier
  retired; Python-only checks (total order, lifecycle replay, parity corpora) no longer run and what
  replaces them (WP04 goldens); lockstep versions; the launch module; `MissionNextInvoked` and
  `ProjectInitialized` not variants. A reader finds each retired capability's reason (FR-060, SC-009).
- **T053 - Guides**: the python-client guide rewritten for the three wheels; `contracts/README.md`
  (modules, lockstep, `cloudevents/`, tools); `service/README.md`, `service/command-cli/README.md`,
  the running-the-service and protocol guides; the user guide warns "do not publish event ledgers".
- **T054 - Missions in flight** (FR-061): consumer guidance only: finish open Missions before
  upgrading by default; re-logging a pre-13 Mission is done with the generated client; Events builds
  no migration machinery; Core does not seed.
- **T055 - Wayfinder drafts** (FR-062): draft notes, written to Wayfinder's practice, for its lander:
  "one contract, two bindings", ADR-0008's record order and projections, CloudEvents as a convention.
  Put them in `kitty-specs/events-13-full-cut-01MASNQX/research/wayfinder-drafts.md` in a commit of
  its own (a planning artefact; this WP does not push to Wayfinder). Report the file to the coordinator.
- **T056 - Fragment and verification**: `docs/changelog/unreleased-service/436-documentation.md`;
  the commands below.

## Acceptance

- SC-009: each break in FR-060 is listed with its reason; each retired capability has a reason.
- `npm run validate` and `make lint` pass; every changed page keeps valid frontmatter (`updated` bumped).

## Verification

```bash
(cd site && npm run validate)
make lint      # docs index, schema pages, changelog check and guard
uv run pytest tests -k "docs or compatibility" --no-cov -q
```

## Risks

- Documenting intentions rather than what was built: check each statement against the branch's code.

## Revision 2 (Operator, 26 Dec): binding corrections

Apply spec.md "Revision 2" rows R2-1. They override this prompt wherever the two conflict. The verbatim steer is in `research/operator-steer-revision-2.md`.
