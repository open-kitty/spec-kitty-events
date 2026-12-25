---
work_package_id: WP01
title: 'Package: Mission-level row shapes'
dependencies: []
requirement_refs:
- FR-001
- FR-002
- FR-009
planning_base_branch: issue-402-mission-level-rows
merge_target_branch: issue-402-mission-level-rows
branch_strategy: Planning artifacts for this mission were generated on issue-402-mission-level-rows. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into issue-402-mission-level-rows unless the human explicitly redirects the landing branch.
subtasks:
- T001
- T002
- T003
- T004
phase: Phase 1 - Package
history:
- at: '2026-12-25T22:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
authoritative_surface: src/spec_kitty_events/
create_intent: []
execution_mode: code_change
owned_files:
- src/spec_kitty_events/**
- java/**
- COMPATIBILITY.md
- docs/changelog/unreleased/402-mission-level-rows.md
- docs/changelog/unreleased/402-mission-definition.md
- tests/unit/**
- tests/fixtures/**
- tests/test_mission_level_rows*.py
tags: []
tracker_refs: []
---

# Work Package Prompt: WP01 - Package: Mission-level row shapes

Implements spec FR-001, FR-002 and FR-009 (package side). Follow plan.md, "Design", "Package". It starts from `main`, with no #418 dependency.

- **T001.** Add `MissionDefinition` (`definition_reference.py`), a tagged union:
  - a reference `{definition_ref, revision, lifecycle_id?}`;
  - a marker `{marker in {ungoverned, user-defined}, label?}`.
  
  The checks are on form only.
- **T002.** Extend the `mission_next` payloads:
  - `definition` on every one;
  - on `NextStepIssuedPayload` and `MissionRunCompletedPayload`: `from_step` (`str | None`) and `event` (`str`, non-empty).
  
  Also add `definition` to the `MissionCreated` payload. Keep the reducer reading pre-13 journals.
- **T003.** Registry entries, regenerated schemas, and the persisted-row schemas: `mission_id` is required and non-null on the Mission ledger form.
- **T004.** Valid and invalid fixtures (listed in the plan), the packaged conformance gate and unit tests.

**Done when:** `make test-fast`, the conformance gate and the lint and changelog checks pass.
