---
work_package_id: WP02
title: 'Write service: Mission-level route and Mission continuity'
dependencies:
- WP01
requirement_refs:
- FR-003
- FR-004
- FR-005
- FR-006
- FR-009
planning_base_branch: issue-402-mission-level-rows
merge_target_branch: issue-402-mission-level-rows
branch_strategy: Planning artifacts for this mission were generated on issue-402-mission-level-rows. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into issue-402-mission-level-rows unless the human explicitly redirects the landing branch.
subtasks:
- T005
- T006
- T007
- T008
phase: Phase 2 - Services
history:
- at: '2026-12-25T22:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
authoritative_surface: service/command-cli/
create_intent: []
execution_mode: code_change
owned_files:
- service/command-cli/**
- contracts/mission-write/**
tags: []
tracker_refs: []
---

# Work Package Prompt: WP02 - Write service: Mission-level route and Mission continuity

Implements spec FR-003 to FR-006. Follow plan.md, "Design", "Write service". It starts from #418's head (`issue-418-mission-id-ledger`) and uses #418's addressing, storage, lock, id minting and idempotency. Do not build your own.

- **T005.** Contract `mission-write`: `POST /missions/{missionId}/mission-rows`. It takes a batch, all-or-nothing, and an optional `expectedPreviousEventId`.
- **T006.** Edge checks:
  - the persisted-row form, minus `event_id`;
  - `event_type` must be one of the recovered Mission-level types;
  - `mission_id` must equal the path;
  - WP rows are refused on this route.
- **T007.** Add the Mission as a subject in #418's single per-subject continuity point:
  - the held position, with the ended flag;
  - `409 stale_from_step`;
  - the tail check.
- **T008.** Unit, integration and `@jvm` scenarios:
  - a WP-less run;
  - a stale move;
  - a back-edge;
  - after the end;
  - batch atomicity;
  - an idempotent retry.
