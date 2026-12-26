---
work_package_id: WP05
title: "The 14 further Mission-level types (#427)"
requirement_refs: ["FR-001", "FR-002", "FR-003", "FR-009"]
owned_files:
- src/spec_kitty_events/**
- java/**
- service/command-cli/**
authoritative_surface: src/spec_kitty_events/
create_intent: []
execution_mode: code_change
dependencies: ["WP01", "WP02"]
planning_base_branch: issue-402-mission-level-rows
merge_target_branch: issue-402-mission-level-rows
branch_strategy: "Planning artifacts were generated on issue-402-mission-level-rows; completed changes must merge back into issue-402-mission-level-rows."
subtasks: ["T015", "T016", "T017"]
phase: "Phase 2 - Services"
history:
- at: "2026-12-26T00:35:00Z"
  actor: "system"
  action: "Added after the scope widening of 26 Dec (#427)"
---

# Work Package Prompt: WP05 - The 14 further Mission-level types (#427)

The widened scope is in spec.md ("Scope widened on 26 Dec").

- **T015 (package).** Make the 14 types `.v2`, each with a required `definition` and a ULID `mission_id`, following WP01's pattern exactly:
  - the registry, schemas, fixtures and both upcasters;
  - COMPATIBILITY.md and the fragment.

  Watch the overlap with PR #426, which removes `DecisionPointWidened` and the Slack models.
- **T016 (write route).** The Mission route accepts the 14 `.v2` forms, with form checks only. None moves the position. They are written to `mission.events.jsonl`.
- **T017 (tests).** Each type is accepted; each malformed form is refused; a work-package route refuses them.
