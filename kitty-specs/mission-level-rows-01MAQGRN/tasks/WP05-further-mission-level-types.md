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

## Constraints received on 26 Dec

- **Landing order:** #419, then #426 (Ghost Town), then #402 (Operator, relayed by the Events lander).
- **The ten lifecycle-envelope types:** build them on the current stack.
- **The four `DecisionPoint*` types:** build them only after #402 is rebased onto #426.
  - #426 mints the single `decision.resolved.v2` (Operator: one v2, v1 removed). #402 adds `definition` and a ULID `mission_id` to that same v2: no v3, and no recreated v1 shape.
  - Their form is the **decision envelope** (`event_id`, `at`, `event_type`, `payload`), a third form beside the journal and lifecycle forms. The service mints `event_id`, so Core stops minting it.
- **`WPCreated`:** no emitter in Core `src/` today (S1b, Core `05e5bdcb`). It is still in scope per the ruling.
- **On the rebase onto #426:**
  - drop the `UNBROADCAST_FIELDS`, codec fixture and `test_zeitgeist_attrs.py` edits;
  - regenerate the upcast corpus;
  - merge the prose in ADR 0001, `producer-row-schemas/README.md` and `mission_next.py`.
