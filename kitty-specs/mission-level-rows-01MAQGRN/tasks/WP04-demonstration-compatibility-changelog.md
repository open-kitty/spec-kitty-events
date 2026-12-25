---
work_package_id: WP04
title: Demonstration, compatibility and changelog
dependencies:
- WP02
- WP03
requirement_refs:
- FR-010
planning_base_branch: issue-402-mission-level-rows
merge_target_branch: issue-402-mission-level-rows
branch_strategy: Planning artifacts for this mission were generated on issue-402-mission-level-rows. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into issue-402-mission-level-rows unless the human explicitly redirects the landing branch.
subtasks:
- T012
- T013
- T014
phase: Phase 3 - Delivery
history:
- at: '2026-12-25T22:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
authoritative_surface: tests/integration/
create_intent:
- docs/changelog/unreleased/402-mission-level-rows.md
- docs/changelog/unreleased-service/402-mission-level-rows.md
execution_mode: code_change
owned_files:
- tests/integration/test_402_mission_level_demonstration*.py
- docs/changelog/unreleased/402-mission-level-rows.md
- docs/changelog/unreleased-service/402-mission-level-rows.md
- COMPATIBILITY.md
tags: []
tracker_refs: []
---

# Work Package Prompt: WP04 - Demonstration, compatibility and changelog

Implements spec SC-001 and SC-002, NFR-001 and FR-010.

- **T012.** Demonstration through the services: an unfamiliar Mission Type without work packages, recorded from creation to its end and read back. Then a fresh checkout against the same storage, and a concurrent advance that is refused.
- **T013.** A COMPATIBILITY.md entry, and the input to the compatibility review.
- **T014.** Changelog fragments: `docs/changelog/unreleased/402-mission-level-rows.md` and `docs/changelog/unreleased-service/402-mission-level-rows.md`.
