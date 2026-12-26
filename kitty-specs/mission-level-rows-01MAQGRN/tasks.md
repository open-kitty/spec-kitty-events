# Tasks: Mission-level rows through the ledger services

WP02 and WP03 start from #418's head once it is pushed. WP01 starts now.

## WP01 - Package: Mission-level row shapes

- **Depends on:** none.
- **Subtasks:**
  - [ ] T001: `MissionDefinition` (a reference, or a marker with an optional label).
  - [ ] T002: the `mission_next` and `MissionCreated` payload extensions.
  - [ ] T003: registry entries, schemas, and the persisted-row form (`mission_id` required).
  - [ ] T004: fixtures, the conformance gate and unit tests.

## WP02 - Write service: Mission-level route and Mission continuity

- **Depends on:** WP01, and #418 (external).
- **Subtasks:**
  - [ ] T005: contract `mission-write`, the `mission-rows` route.
  - [ ] T006: edge checks.
  - [ ] T007: Mission continuity and the tail check.
  - [ ] T008: tests and `@jvm` scenarios.

## WP03 - Read service: Mission history and position

- **Depends on:** WP01, and #418 (external).
- **Subtasks:**
  - [ ] T009: history from the Mission ledger.
  - [ ] T010: `missionPosition`.
  - [ ] T011: the feed and contract `mission-status`.

## WP04 - Demonstration, compatibility and changelog

- **Depends on:** WP02, WP03.
- **Subtasks:**
  - [ ] T012: the demonstration.
  - [ ] T013: COMPATIBILITY.md.
  - [ ] T014: the changelog fragments.

## WP05 - The 14 further Mission-level types (#427)

- **Depends on:** WP01 and WP02.
- **Subtasks:**
  - [ ] T015: package `.v2` forms for the 14 types.
  - [ ] T016: the write route accepts them.
  - [ ] T017: tests.
