---
title: The BDD scenario suite
description: The black-box Gherkin suite over the Events contract — what it proves, its layout and closed tag vocabulary, the Cucumber-JVM binding, and where CI runs it.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: Architecture
kind: Explanation
related:
  - architecture/overview
  - guides/contributing
---

# The BDD scenario suite

`tests/scenarios/` holds Gherkin scenarios that state what the Events contract promises, independent of how the
services implement it (epic #121, documented by #122). This page explains the design. The rules the contract check
enforces, and the available steps of each area, live next to the scenarios in
[`tests/scenarios/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/tests/scenarios/README.md)
and in each area's `README.md`. When this page and that file disagree, that file is right.

## What the suite proves

- **Black-box over the committed contract.** A scenario names a class of the contract's examples (for instance
  every valid example of every `MissionRow` variant) and checks the service's answer against what the example pins.
  It never copies a row or a schema, so the contracts under `contracts/` stay the single source of truth, and a new
  example is picked up without editing a feature file.
- **Promises, not implementation.** Each scenario carries one promise id. Each area's `PROMISES.md` maps that id to
  its guarantee, the requirement that states it, and the binding that runs it.

## One binding: Cucumber-JVM

Until 13.0.0 pytest-bdd was the reference binding, run against the Python package, and Cucumber-JVM bound a subset.
The pytest-bdd binding retired with the package, and so did the areas only it bound (`envelope/`, `ledger/`,
`upcast/`, `compatibility/`, `status/`) and the `replay/` area before them (#397, #436). From 13.0.0 Cucumber-JVM is
the only binding, every scenario is `@jvm-only`, and the services are what the scenarios drive.

[`jvm-runners.json`](https://github.com/open-kitty/spec-kitty-events/blob/main/tests/scenarios/jvm-runners.json)
names each runner: the Gradle project, its test sources, its glue package and its areas. An area belongs to at most
one runner.

| Runner | Areas |
|--------|-------|
| `:command-cli` | `mission-rows/` (the Mission route: every variant's valid example recorded unchanged, every invalid one refused, retired and project-level types refused, keyed retries) |

The build-logic plugin `events.scenarios` gives each runner's project a `scenarios` task. It is part of `check`, so
`./gradlew verifyAll` runs it, and `./gradlew scenarios` runs every runner's alone. The task runs the runner's gating
scenarios through Cucumber's own CLI and fails when a scenario fails, a step is undefined, or the scenarios that ran
differ, in number or as a set, from those the tags select. The contract check's own parser derives both on every run
(`scripts/ci/scenario_contract.py --jvm-count <project>`), never from a hand-kept list.

## Tags

The tag vocabulary is closed: the contract check reports any other tag as `UNKNOWN_TAG`.

| Tag | Meaning |
|-----|---------|
| `@promise:PR-EVENTS-<AREA>-NNN` | Required on every scenario, unique across the suite (an outline counts once). |
| `@jvm-only` | Cucumber-JVM binds the scenario; every step must match exactly one Java step definition. |
| `@wip` | A draft, with `@wip-owner:<handle>` and `@wip-since:<YYYY-MM-DD>`. Not run; does not gate. |
| `@manual` | A specified promise CI cannot run (it needs a host or an operator step), with `@manual-reason:<text>`. Runs in no binding. |
| `@defect:<issue>` | Links a known defect. |

Tags on a Feature or a Rule apply to every scenario under it. **An `Examples:` block takes no tags**
(`EXAMPLES_TAG`); tag the Scenario Outline instead.

## Where it runs

| Check | What it runs |
|-------|--------------|
| `acceptance` (required) | The scenario contract check (`scripts/ci/scenario_contract.py`, standard library, no JDK) and every Gradle project's `scenarios` task, as named steps on every PR. |
| `service-gate` (required) | Fails when a job it needs fails, among them the `gradle` job's `./gradlew verifyAll`, which runs every runner's `scenarios` task with its scenario count asserted. |

A `pr:pause-ci` label pauses a PR's CI, these checks included. The contract check runs the suite through no binding:
it checks the layout, the tag rules, that every step of a gating scenario binds exactly once, the runners against
the Gradle build, and that each area's `README.md` and `PROMISES.md` agree with its scenarios. Each rule has a broken
fixture under `tests/fixtures/scenario_contract/` that proves it can fail.

## Adding to the suite

1. Create `tests/scenarios/<area>/<behaviour>/<behaviour>.feature`, the area's `README.md` with its
   available-steps table, and its `PROMISES.md`, which declares `JVM binding: full` and gives one row per promise
   with Binding `jvm`.
2. Add the area to a runner in `jvm-runners.json` in the same change as its first `@jvm-only` tag (else
   `JVM_SCENARIO_NOT_RUN`), or add a runner: apply `id("events.scenarios")` in the project's build file and name its
   own `src/test/java` as `testSources`.
3. Write the Java step definitions in that runner's glue package, in test sources.
4. Add the area to the table in `tests/scenarios/README.md`, then run
   `uv run python scripts/ci/scenario_contract.py` and the project's `scenarios` task (JDK 25 and a Python 3.10+
   `python3` on `PATH`; see [Contributing](/guides/contributing/#commands)).
