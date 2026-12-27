---
section: Added
---

- **The 13.0.0 contract additions of 27 December** (#436, WP09; Operator rulings Q-8, Q-9, Q-11 and Q-13; [`contracts/mission-write/CHANGELOG.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-write/CHANGELOG.md)). Each added member is optional, recorded and served as written, and read by no projection, and a row without it is unchanged; one row variant is new (the last item):
  - **`agent` and `model` beside `actor`** (#261) on the 13 Mission lifecycle rows whose payload carries the handle `actor` (`MissionCreated`, `MissionStarted`, `MissionClosed`, `MissionCompleted`, `MissionCancelled`, `PhaseEntered`, `SpecifyStarted`, `SpecifyCompleted`, `PlanStarted`, `PlanCompleted`, `TasksStarted`, `TasksCompleted`, `WPCreated`): the harness and the model as the harness reports it, text or `null`, never inferred.
  - **`authority`** (#429) on `NextStepIssued`, `NextStepAutoCompleted` and `MissionRunCompleted`: the `AuthorityRecord` of a work-package transition, asserted or verified against its source.
  - **`guard_outcomes`** (#393) on `NextStepIssued` and `MissionRunCompleted`, the rows that record a step transition taken: a list of `GuardOutcome`, now a schema of its own that `ProgressionOutcomeFact` shares, its form unchanged.
  - **`StepTransitionRefused`** (#393, Q-13), a 33rd Mission row variant: a step transition refused because no guard set passes, `{run_id, from_step, event, actor, guard_outcomes, authority?}`, with `NextStepIssued`'s `from_step`, `event` and `actor`, `guard_outcomes` required and never empty, and the optional `authority`. Core may write it when it refuses; it moves no position and has no continuity check.
