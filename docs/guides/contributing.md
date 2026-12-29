---
title: Contributing
description: How a change lands in spec-kitty-events — the branch-and-PR flow, the tests and contract checks to run, and a review proportionate to risk.
doc_status: active
updated: 2026-12-29T00:00:00Z
type: Guide
kind: How-To
related:
  - guides/docsite
---

# Contributing

`main` is the integration branch: every PR targets `main`, nothing deploys on merge, and
implementers never merge their own work. The binding process is set out in
[`AGENTS.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/AGENTS.md), together with the
project charter (`.kittify/charter/charter.md`).

## Pausing CI

Label a PR `pr:pause-ci` to stop its CI while you rework it: the label cancels the PR's
running workflows and marks its required checks (`acceptance`, `service-gate`, `docs-build`)
failed, and removing it re-runs what was cancelled. A push made
under the label re-posts the failures for the new head; the gates that would have run have no
run from before the pause, so push again once the label is off. `suite` (`ci.yml`) is not a
required check and is skipped under the label. On a PR from a fork the pause workflow's token is read-only,
so it cannot cancel runs or post the failing gates there (#341): do not merge a paused fork PR.

The ruleset on `main` requires those three checks, with "require branches to be up to date
before merging" off, and there is no merge queue (ADR 0005 D3, amended 2026-11-02). A PR
therefore merges on its own passing checks, without being re-tested against a newer `main`.

## Pull requests from forks

GitHub gives no repository secrets to a `pull_request` run whose head is a fork. None of the
required checks needs one: they run on fork PRs as on any other, once a maintainer approves the
run where GitHub asks for approval. No workflow runs fork code with secrets on its own: there is
no `pull_request_target` path.

Until 2026-12-15 a fourth required check, `cross-repo-harness-tests`, cloned a private harness
with the repository secrets, skipped on fork PRs, and so needed a maintainer re-run from an
upstream branch before merge (#95). It was retired because its harness repository stays outside
open-kitty, and the re-run went with it.

## The flow

- **One coherent change → one branch → one PR.** Cut a branch (for example `issue-<n>-<slug>`)
  from `main` and open a PR back to `main`. The PR closes every issue its change resolves; there
  is no one-issue-one-PR rule (Operator ruling, 2026-12-26). Never push to `main`.
- **Run what you touched, plus the blast radius.** Run every test you write or change and the
  tests around it, and record in the PR the commands, their results, and what they leave
  unverified. Do not run a whole-repo suite before opening the PR — that is ci.yml's `suite` job.
- **Review in proportion to risk.** A change to a contract's row forms, members, versions or examples still
  needs a deliberate compatibility review (charter). The
  adversarial squad is a recommended way to carry out a review, not a mandated one. State the
  change's risk and describe in the PR the review actually performed and the limitations that
  materially affect confidence in it; the merging
  maintainer may ask for a fuller review. Fix every finding, major, minor or note, on the branch before merge
  (#466). Leave one out only if it takes significant effort, needs its own reviewable pull request or needs a
  significant operator decision; file an issue for each the same day and name it in the pull request. The binding rule is the "Purpose before proxy" directive in
  [`AGENTS.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/AGENTS.md) (#326).

## Commands

| Purpose | Command |
|---|---|
| Implementer blast-radius baseline | `make test-fast` |
| Whole suite with coverage (ci.yml's `suite` runs it) | `make test-full` |
| Contract tools on the contracts, e.g. the CloudEvents registry check | `uv run --frozen python contracts/tools/cloudevents_check.py --root contracts` |
| Lint (ruff, the changelog fragment checks, the generated-index and schema-page checks) | `make lint` |
| Every Gradle module (services, contracts, `@jvm-only` scenarios), with the contract bundle | `make test-gradle` |
| The BDD scenarios alone (what `acceptance` runs) | `./gradlew scenarios` |

The packaged conformance gate (`pytest --pyargs spec_kitty_events.conformance`) retired with the Python package in
13.0.0 (#436): the contracts, their tools and the services' own tests are what a change is checked against.

The Gradle build (`make test-gradle`, `./gradlew verifyAll`) needs JDK 25 and a
Python 3.10+ interpreter on `PATH` as `python3`: each Cucumber-JVM `scenarios` task asks
`scripts/ci/scenario_contract.py --jvm-count` how many JVM scenarios it must run (standard
library only, #286); the `scenarioPickles` task writes the expected set with `--jvm-pickles`,
and `scenarios` fails on any scenario missing or unexpected (both need `python3`). Pass `-Pscenarios.python=<exe>` where the interpreter has another name, such
as `python` on Windows.

Adding or changing a BDD scenario under `tests/scenarios/`? Read
[The BDD scenario suite](/architecture/bdd-scenario-suite/) for the layout, the tags and the
Cucumber-JVM binding, and run `uv run python scripts/ci/scenario_contract.py` with
`./gradlew scenarios`, as the `acceptance` check does.

## Nightly SonarCloud scan

An informational [SonarCloud](https://sonarcloud.io/dashboard?id=spec-kitty_spec-kitty-events)
analysis of project `spec-kitty_spec-kitty-events` (organization `spec-kitty`) runs from
`.github/workflows/sonar.yml`, configured by `sonar-project.properties`. It listens on
`schedule` (nightly at 04:17 UTC, clear of the CI canary) and
`workflow_dispatch` **only**: there is no `pull_request` trigger, so it reports no required
check and never gates a merge. A red quality gate is surfaced in the run summary and in
SonarCloud, not as a failed workflow.

The job generates its own coverage so it always describes the scanned revision: `./gradlew verifyAll` writes one JaCoCo XML report per Gradle
project with main sources, after the contract bundle is built, as `service.yml` does. The
project list is read from `settings.gradle.kts` by `scripts/sonar_java_modules.py`, so a new
module with main sources is picked up without editing the workflow. The collect step warns with
a `::warning::` for each module whose report is missing, and the step summary lists the reports
it found and the missing modules. It never downloads another run's reports; if one is missing
the run warns and scans without that module's coverage rather than reusing another commit's.
Without the `SONAR_TOKEN` secret (forks) the job skips green with a notice.

Java library types resolve from explicit classpaths. The `sonarLibraries` Gradle task, registered
by the root build, writes each Java project's compile classpath to `build/sonar/libraries.txt` and
its test classpath to `build/sonar/test-libraries.txt`. The collect step joins those files into
`sonar.java.libraries` and `sonar.java.test.libraries`. Only when the classpaths step failed or wrote no such file does it fall
back to the `modules-2` Gradle cache glob, with a warning.

`sonar-project.properties` sets no `sonar.test.inclusions` (it only narrows files already under
`sonar.tests`, so it would drop the Java tests). `sonar.sources` lists the Java main sources of the five service
modules and `sonar.tests` their test sources; no source root overlaps a test root. The Python package's sources
left the scan with the package (#436).

The analysis steps run under `!cancelled()` rather than `always()`, so a cancelled run does not
scan. The scan step's `env` carries `SONAR_TOKEN` alone, and no build step receives the token.
The report step's step summary names each failed build step (JDK, contract bundle, Gradle build and classpath
steps). Those steps are `continue-on-error`, so the scan still
runs and the summary says what it ran without.

`tests/test_sonar_workflow.py` pins these properties, and `tests/test_sonar_java_modules.py`
pins the module derivation.

Run it by hand against a branch:

```bash
gh workflow run sonar.yml --ref <branch>
```

## Recording the change

Every pull request with a user-visible change adds one changelog fragment,
`docs/changelog/unreleased/<issue>-<slug>.md`, and does **not** add entries to `[Unreleased]` in `CHANGELOG.md`.
There is one release line, `v*` ([ADR-0003](../adr/0003-gradle-build-and-service-release-line.md), amendment of
2026-12-27): a release folds the fragments into one section of `CHANGELOG.md`. The fragments filed for the ended
`service-v*` line wait in `docs/changelog/unreleased-service/` and fold into the same section; work begun on that
line may still file there until 13.0.0's release pull request collects it, and all other new work files in
`unreleased/`. `service/CHANGELOG.md` is that line's released history.


```markdown
---
section: Added
---

- What changed and why it matters to a consumer (#<issue>).
```

`section` is one of Breaking, Migration, Added, Changed, Deprecated, Removed, Fixed,
Security or Compatibility; the body is one or more `- ` bullets with no headings. `make lint` runs
`scripts/changelog.py check` (the fragments of both folders are well formed) and `guard` (nobody
edited `CHANGELOG.md`'s `[Unreleased]` subsections by hand; the opening paragraph is free text). The
release pull request of each tag runs `scripts/changelog.py collect --version X.Y.Z[-pre] --date YYYY-MM-DD`,
which folds both folders into one section and deletes the fragments; `preview` shows the result first.
Parallel pull requests then never touch the same lines. See [ADR 0005](../adr/0005-parallel-landing.md) and
`docs/changelog/unreleased/README.md`.

## When you change the contract

A change that refuses what a module accepted, accepts what it refused, or adds a member to a served closed form is
a major and must ship the full artifact set (a changelog fragment, a `COMPATIBILITY.md` section, the module's
`CHANGELOG.md` and examples of the new boundary). Read [versioning & compatibility](/api/versioning-and-compatibility/)
before you start. The contracts are written by hand: nothing is regenerated from code.

## When you change the docs

Validate and build the docsite as [Building the docsite](/guides/docsite/) describes; the docs
CI runs frontmatter validation, a full build and a built-link check.

## License of contributions

The repository is licensed under the [EUPL-1.2 or
later](https://github.com/open-kitty/spec-kitty-events/blob/main/LICENSE). Inbound equals outbound:
you license your contribution under the EUPL-1.2 or later, and you confirm that you have the right
to do so. A contribution to a component that
[NOTICE](https://github.com/open-kitty/spec-kitty-events/blob/main/NOTICE) lists under its own
license is made under that component's license. Keep existing copyright and author lines as they
are.

### Sign-off (DCO)

Every commit carries a `Signed-off-by:` line, made with `git commit -s`. By signing off you certify
the [Developer Certificate of Origin
1.1](https://github.com/open-kitty/spec-kitty-events/blob/main/DCO) for that commit. The pull
request template asks you to confirm it. Sign off with the name you are known by in the project (no
anonymous contributions); a [GitHub no-reply
address](https://docs.github.com/en/account-and-profile/setting-up-and-managing-your-personal-account-on-github/managing-email-preferences/setting-your-commit-email-address)
is fine if you'd rather not publish your email. The organisation's [contributing
guide](https://github.com/open-kitty/.github/blob/main/CONTRIBUTING.md#developer-certificate-of-origin)
explains what the certification means, how to add a missing sign-off, and how sign-offs are kept
when work lands.
