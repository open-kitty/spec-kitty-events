# Agent Guide: open-kitty/spec-kitty-events

This repo is `open-kitty/spec-kitty-events` (formerly `spec-kitty/spec-kitty-events`), the only development line of
the Events domain: the events-domain Java services (`service/`), their OpenAPI contracts (`contracts/`, with the
CloudEvents convention in `contracts/cloudevents/`) and the Python clients generated from them
([ADR-0002](./docs/adr/0002-events-domain-owns-its-services.md)). The Python Events domain package, the upcasters
and the Java binding (`java/`) retired in 13.0.0 ([ADR-0011](./docs/adr/0011-events-becomes-java-only.md), #436); the
Python left here is development tooling. A former fork of the package is fully merged here and archived read-only;
its issue and PR numbers cited in the changelog history, docs and docstrings still refer to that archive.
There is no branch ladder here: **`main` IS the integration branch** — every PR targets `main`,
nothing deploys on merge except the docs site (`docs-site.yml` publishes GitHub Pages on
a push to `main` that touches `docs/**`, `site/**`, `contracts/**`,
`scripts/schema_pages.py`, `scripts/schema_pages_map.json`, `scripts/docs/requirements.txt`,
`scripts/docs_index.py` or the workflow itself; changelog fragments never count), and nothing on GitHub enforces
anything beyond the operator's ruleset on `main`: required checks only (`acceptance`,
`service-gate`, `docs-build`), "up to date before merging" off,
no merge queue. `ci.yml`'s `suite` is not required, and a `pr:pause-ci` label pauses a PR's CI
(`pr-pause-ci.yml`; ADR 0005 D3, amended 2026-11-02, #177). The `cross-repo-harness-tests`
check, and with it the fork-PR harness re-run of #95, was retired on 2026-12-15: its harness
repository stays outside open-kitty
([contributing guide](./docs/guides/contributing.md#pull-requests-from-forks)). The deterministic CI suite is
`.github/workflows/ci.yml` (`make test-full` on a GitHub-hosted runner, #341); the other workflows run the
acceptance check (`acceptance.yml`: the scenario contract, the Cucumber-JVM `@jvm` scenarios through Gradle and the
tooling tests) and the daily read-only release-protection audit
(`release-protection-audit.yml`), and build and deploy the docs site. No workflow publishes a Python package
(`publish-release.yml` retired with the package, #436), and nothing is published to PyPI (#339). `service.yml` runs the Gradle build
(`./gradlew verifyAll`: the services under `service/`, the contracts with the CloudEvents registry check, and the
`@jvm` scenarios) on `main` pushes that touch the Java, Gradle, service, contract or
`tests/scenarios/` paths, and on every pull request, where its `detect` job
skips the build unless the change touches those paths; on a pull request that touches `contracts/` its advisory
`contract-compatibility` job runs `breaking_check.py` and `release_check.py` (#151). Through the same workflow,
`service-release.yml`, the only workflow that runs on a tag, builds, attests and publishes on GitHub the releases of the
one release line, `v*` tags: the services' natives and jars, the contract bundles and tools and the three client
wheels, all at one version (every contract module's `info.version`). The `service-v*` line has ended
([ADR-0003](./docs/adr/0003-gradle-build-and-service-release-line.md), amendment of 2026-12-27; ADR-0004 superseded).
Tags, releases, rulesets and the release environment are the Operator's.
The binding process is the rules below, together with the project charter
(`.kittify/charter/charter.md`) and
[`contracts/versioning-and-compatibility.md`](./contracts/versioning-and-compatibility.md), which superseded the
charter's former programme exception (operator ruling of 2026-10-19; the exception left the charter with the package,
#436). Where a question turns on something they do not carry, ask a
maintainer rather than infer it.

- Cut a branch from `main` (for example `issue-<n>-<slug>`) and open a PR targeting `main`. A PR
  carries one coherent change and closes every issue that change resolves; there is no
  one-issue-one-PR rule (Operator ruling, 2026-12-26). Never push to `main`; implementers never merge.
- Run every test you write or change plus your blast radius, and record in the PR the
  commands, their results, and what they leave unverified (#326). Do **not**
  run a whole-repo suite before opening the PR — that is ci.yml's `suite` job (`make test-full`).
- Record the change as a fragment, `docs/changelog/unreleased/<issue>-<slug>.md`. There is one release line, `v*`;
  the fragments filed for the ended `service-v*` line wait in `docs/changelog/unreleased-service/`, and a release
  folds both folders into one section of `CHANGELOG.md`. Work begun on the ended line may still file its fragments
  there until 13.0.0's release pull request collects the folder; all other new work files in `unreleased/`. Never add entries to
  `[Unreleased]` in `CHANGELOG.md` by hand — only the release PR's `scripts/changelog.py collect --version` writes its
  subsections ([ADR 0005](./docs/adr/0005-parallel-landing.md), `docs/changelog/unreleased/README.md`);
  `service/CHANGELOG.md` is the ended line's released history.
- Review in proportion to the change's risk. The charter's deliberate compatibility review of
  any change to envelopes, payload fields, schema versioning or conformance fixtures stays
  mandatory (`.kittify/charter/charter.md`). The adversarial squad is a recommended way to
  carry out a review, not a mandated gate (catalog `DIRECTIVE_046`, which this charter does
  not select). Use it where the change carries risk: a contract, schema, fixture,
  compatibility, release or security change. A smaller change may get a lighter review. The
  implementer states the change's risk in the PR; the merging maintainer may ask for a fuller
  review. In the PR, describe the review actually performed and the limitations that
  materially affect confidence in its conclusions. Sharing a model, session or briefing with
  the author does not by itself make a review not independent, and differing in them does not
  by itself make it independent. This replaces the earlier rule of exactly one
  adversarial-squad review per PR, by operator ruling of 2026-12-08 (#326). Fix every finding,
  major, minor or note, on the branch before merge (operator ruling of 2026-12-29, #466,
  replacing #326's "fix blocking findings and file the rest"). Leave one out only if it takes
  significant effort, needs its own reviewable PR or needs a significant operator decision;
  file an issue for each the same day and name it in the PR. Merging stays as above (implementers never merge); no approving
  review is enforced on GitHub (`.github/CODEOWNERS`). `ci.yml`'s optional `suite` job runs
  on a PR only once it carries `squad:passed` or `squad:exhausted`; a PR reviewed without the
  squad may add the label by hand or rely on the required checks.
- On exe.dev VMs use `gh api repos/<owner>/<repo>/...`, not `gh pr` / `gh issue`.

## Entering work

On entering new work here, use Open Packs' foundation procedure
[`orient-on-entering-work`](https://github.com/open-kitty/open-packs/blob/71814e0f1eb17c7c8dcbc2da14cd74ab1759f125/packs/foundation/procedures/orient-on-entering-work.procedure.yaml)
in proportion to the risk of the work; it is available guidance, not a gate.
Without web access, read it in a clone of open-kitty/open-packs at `71814e0`,
under `packs/foundation/procedures/`.

## Engineering directive: Purpose before proxy

Binding by operator instruction of 2026-12-08 (#326). Where other guidance in this repository
conflicts with it, the directive wins. These stay in force regardless: the required checks,
the conformance gate (the packaged gate retired with the package by the charter amendment of 2026-12-27, #436; the
contract tools, which `service.yml` runs on the contracts under `service-gate`, and the services' conformance tests
replace it), and the release gates and protections. The foundation pack is getting the
directive's authoritative text. Once it lands there, this section shrinks to a pointer. Until
then, the text is held here verbatim:

> Engineering practices exist to realise benefits. Observable adherence is not a substitute for those benefits.
>
> **Verification**
> - Verify meaningful behaviour, contracts, architectural boundaries and operational guarantees.
> - Prefer verification that remains valid under behaviour-preserving implementation changes.
> - Do not introduce tests solely to increase coverage, mutation scores, test counts or other quantitative indicators.
> - Do not assert incidental implementation names, private structure or interaction sequences unless they represent an intentional guarantee.
> - Preserve meaningful negative cases and evidence that verification can detect relevant failures.
>
> **Engineering practices**
> - Use test-first development where it provides useful feedback, design discovery or defect reproduction.
> - Do not retrospectively manufacture procedural compliance.
> - Report the actual development sequence and evidence honestly.
> - Treat recommendations as recommendations unless their applicable governance explicitly establishes an obligation.
>
> **Enforcement**
> - Distinguish the importance of an expectation from the appropriate consequence of deviation.
> - Exercise explicitly permitted discretion.
> - Do not introduce additional enforcement merely because an expectation exists.
> - Establish whether an existing actor, mechanism or boundary already provides the necessary protection.
> - Escalate consequential ambiguity rather than inventing additional obligations.
>
> **Complexity**
> - Before introducing a compensating mechanism, investigate whether the generating constraint can be removed, simplified or relocated.
> - Prefer a single authoritative representation of a rule where practical.
> - Consider the maintenance burden introduced by implementation and verification together.
> - Do not undertake unrelated historical cleanup merely to demonstrate compliance with this directive.
>
> **Evidence and authority**
> - State what verification establishes and what remains unverified.
> - Do not describe delegated review as independent without describing the review actually performed and its limitations; a different actor, session or model does not by itself establish independence.
> - Technical permission does not establish delegated decision authority.
> - Existing integrity protections, mandatory checks and release requirements remain in force.
>
> The objective is improved engineering outcomes, not additional compliance artefacts.
> No separate attestation, checklist, test suite or recurring report is required merely to demonstrate adherence to this directive.

## Commands

| Purpose | Command |
|---|---|
| Implementer blast-radius baseline (the tooling tests) | `make test-fast` |
| Whole suite — ci.yml's `suite` runs it | `make test-full` |
| Contract tools on the contracts, e.g. the CloudEvents registry check | `uv run --frozen python contracts/tools/cloudevents_check.py --root contracts` |
| Contract compatibility against the latest `v*` release tag (oasdiff from `install_tools.py --only oasdiff`), and the release dry run | `uv run --frozen python contracts/tools/breaking_check.py --root contracts` and `uv run --frozen python contracts/tools/release_check.py --root contracts --out <dir outside the repo>` |
| Lint (whole repo, part of "Tests run") | `ruff check . && ruff format --check .` |
| Changelog fragments of both folders well formed, `CHANGELOG.md`'s `[Unreleased]` not hand-edited (both in `make lint`) | `uv run python scripts/changelog.py check && uv run python scripts/changelog.py guard` |
| Java build and tests, every Gradle module (services, contracts, `@jvm` scenarios), with the contract bundle — part of `make test-full` | `make test-gradle` |
| The same by hand: export `CONTRACT_BUNDLE` and `CONTRACT_BUNDLE_SHA256` first ([runbook §5](./docs/guides/service-cutover-runbook.md#5-verification)) | `./gradlew verifyAll` |
| The `@jvm` BDD scenarios alone (what `acceptance` runs) | `./gradlew scenarios` |
| Docs frontmatter and source links (the doc-toolkit `site/package.json` pins, natively excluding the changelog fragments) | `cd site && npm run validate` |

The packaged conformance gate (`pytest --pyargs` over the package's conformance module) retired with the Python
package in 13.0.0 (#436); there is no Python package to test or type-check. Its replacement is the contract tools
(`contracts/tools/`), which `service.yml` runs on the contracts under `service-gate`, and the services' own tests.

## Documentation

`docs/` follows the DocKitty convention; start at [`docs/README.md`](./docs/README.md).
Each section's `README.md` is its index and carries frontmatter (`title`, `description`
≤ 180 chars, `doc_status`, `updated`, plus `type`/`kind`). Validate locally from `site/`
with `npm run validate`, which runs the published doc-toolkit's (the version `site/package.json` pins)
`validate-frontmatter` and `check-links` against `../docs` with
`--exclude ../docs/changelog/unreleased --exclude ../docs/changelog/unreleased-service`; the site
build excludes the same folders through `exclude:` in `site/astro.config.mjs`. Both hold changelog
fragments, not pages, so no docs gate flags them (ADR 0005, amended 2026-11-03;
toolkit ADR-0070's native `exclude`).


<!-- spec-kitty:orientation -->
**Spec Kitty v4.0.0rc10** - project: spec-kitty-events (healthy)

Two usage patterns:
- **Full mission** (spec -> plan -> tasks -> implement -> review -> merge):
  trigger: "spec out", "create a mission", "write a spec", "plan this"
  -> run `/spec-kitty.specify` (slash-command agents), `$spec-kitty-specify` (codex), `/skill:spec-kitty-specify` (pi) or `/spec-kitty-specify` (antigravity, devin, letta, vibe)
- **Lightweight dispatch** (ad-hoc fix, question, or advice - no mission created):
  trigger: "hey spec kitty", "use spec kitty to", "spec kitty <anything>"
  -> **ALWAYS run `spec-kitty dispatch "<request verbatim>"` - do NOT answer directly.**
  If you work under a named profile, record it:
  `spec-kitty dispatch "<request verbatim>" --profile <profile-id>`
  Reason: `spec-kitty dispatch` opens and records the Op (a stated profile is
  recorded unverified). Skipping it leaves the work untracked.
  After finishing the work, close the Op with the command printed in the capsule
  (`spec-kitty profile-invocation complete --invocation-id <id> --outcome <done|failed|abandoned>`).
<!-- /spec-kitty:orientation -->
