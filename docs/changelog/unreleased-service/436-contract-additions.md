---
section: Added
---

- **The 13.0.0 contract additions of 27 December** (#436, WP09; Operator rulings Q-8, Q-9 and Q-11; [`contracts/mission-write/CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/CHANGELOG.md)). Each member is optional, recorded and served as written, and read by no projection; a row without it is unchanged:
  - **`agent` and `model` beside `actor`** (#261) on the 13 Mission lifecycle rows whose payload carries the handle `actor` (`MissionCreated`, `MissionStarted`, `MissionClosed`, `MissionCompleted`, `MissionCancelled`, `PhaseEntered`, `SpecifyStarted`, `SpecifyCompleted`, `PlanStarted`, `PlanCompleted`, `TasksStarted`, `TasksCompleted`, `WPCreated`): the harness and the model as the harness reports it, text or `null`, never inferred.
  - **`authority`** (#429) on `NextStepIssued`, `NextStepAutoCompleted` and `MissionRunCompleted`: the `AuthorityRecord` of a work-package transition, asserted or verified against its source.
  - **`guard_outcomes`** (#393) on `NextStepIssued` and `MissionRunCompleted`, the rows that record a step transition taken: a list of `GuardOutcome`, now a schema of its own that `ProgressionOutcomeFact` shares, its form unchanged. A refused step transition is recorded by no row.
