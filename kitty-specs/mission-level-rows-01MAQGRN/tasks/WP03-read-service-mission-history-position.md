---
work_package_id: WP03
title: 'Read service: Mission history and position'
dependencies:
- WP01
requirement_refs:
- FR-007
- FR-008
- FR-009
planning_base_branch: issue-402-mission-level-rows
merge_target_branch: issue-402-mission-level-rows
branch_strategy: Planning artifacts for this mission were generated on issue-402-mission-level-rows. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into issue-402-mission-level-rows unless the human explicitly redirects the landing branch.
subtasks:
- T009
- T010
- T011
phase: Phase 2 - Services
history:
- at: '2026-12-25T22:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
authoritative_surface: service/src/
create_intent: []
execution_mode: code_change
owned_files:
- service/src/**
- service/event-log/**
- contracts/mission-status/**
tags: []
tracker_refs: []
---

# Work Package Prompt: WP03 - Read service: Mission history and position

Implements spec FR-007 and FR-008. Follow plan.md, "Design", "Read service". It starts from #418's head.

- **T009.** `GET /missions/{id}/history` serves the Mission ledger's rows as recorded.
- **T010.** Add `missionPosition` (`at` or `ended`, step, event, eventId, at) to `GET /missions/{id}`. It comes from the last position-moving row, as written, and nothing else.
- **T011.** `GET /events` emits Mission-ledger rows as `mission-event` on #418's cursor. Contract `mission-status`, with tests.
