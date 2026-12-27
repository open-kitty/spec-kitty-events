---
work_package_id: WP09
title: 13.0.0 contract additions (Q-8 to Q-11)
dependencies:
- WP04
requirement_refs:
- FR-039
- NFR-001
- NFR-005
- C-009
planning_base_branch: main
merge_target_branch: main
branch_strategy: Planning artifacts for this mission were generated on main. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into main unless the human explicitly redirects the landing branch.
subtasks:
- T081
- T082
- T083
- T084
- T085
phase: Phase 3 - Contract additions
history:
- at: '2026-12-27T14:00:00Z'
  actor: coordinator
  action: Added for the Operator's rulings of 27 Dec (spec Q-8 to Q-11)
agent_profile: java-jenny
authoritative_surface: contracts/mission-write/
create_intent:
- docs/changelog/unreleased-service/436-contract-additions.md
execution_mode: code_change
owned_files:
- contracts/mission-write/**
- contracts/mission-status/**
- contracts/_shared/**
- service/domain-model/**
- service/command-cli/**
- service/event-log/**
- service/src/**
- scripts/ci/python-client/**
- tests/scenarios/**
- docs/adr/0012-events-13-wire-semantics-record-order-and-factual-projections.md
- docs/changelog/unreleased-service/436-contract-additions.md
role: implementer
---

# Work Package Prompt: WP09 - 13.0.0 contract additions

## Objective
Add the members the Operator ruled into 13.0.0 on 27 Dec, while the cut still may add to closed forms
(FR-039, "adds only in a major"). Each addition is optional unless stated, is stored and served as
written, and feeds no projection unless stated. The spec's "Operator questions" Q-8 to Q-11 are
authoritative; this prompt does not reopen them.

## Subtasks
- **T081 - `agent` and `model` on the lifecycle rows (#261, Q-8).** Optional `agent` and `model` beside
  `actor` on the 12 Mission lifecycle rows (MissionStarted, MissionCompleted, MissionCancelled,
  PhaseEntered, Specify/Plan/Tasks Started/Completed, WPCreated; confirm the set against the contract).
  Follow #261's ruled shape (2026-12-01) and align types and patterns with `ActorRecord` and `RunActor`.
- **T082 - Guard outcomes on step rows (#393, Q-9).** A carrier for guard outcomes on the Mission-level
  step rows, reusing `GuardOutcome` (today only in `ProgressionOutcomeFact`). Read #393 for which rows
  and whether a refused step transition is recorded; if #393 leaves the carrier's placement or
  cardinality open in a way the spec does not settle, stop and report the question.
- **T083 - `authority` on step rows (#429, Q-11).** The optional `AuthorityRecord`
  `{kind, basis: asserted|verified, source iff verified}` (as on `TransitionRow`) on NextStepIssued,
  NextStepAutoCompleted and MissionRunCompleted.
- **T084 - `StateName` bound (#386 item 2, Q-10).** `maxLength` (64, as `WpId`, unless the existing
  vocabulary needs more: check and report) and a description stating that names compare by code
  points with no Unicode normalisation. Remove its reference to the retired package as authority.
- **T085 - Evidence.** Valid and invalid examples per change, golden ledgers and `routes.json` where
  served, the `ToleranceAgreementTest` pins, `exercise.py` probes through the generated client,
  ADR-0012 note if a rule changes, the contract CHANGELOGs, and the fragment
  `docs/changelog/unreleased-service/436-contract-additions.md` (Added; the `StateName` bound under
  Breaking). Record the compatibility review (NFR-005) for the PR.

## Verification
V-GRADLE, V-CONTRACT (baseline: lint 2, `run_negative_cases` 137/141), V-CLIENT, V-LINT, the
conformance gate, V-SITE if docs change. Native legs are CI-only.
