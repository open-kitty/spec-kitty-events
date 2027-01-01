# Changelog fragments

One file per change, so parallel pull requests never edit the same lines of
`CHANGELOG.md` ([ADR 0005](../../adr/0005-parallel-landing.md), issue #175). The layout
matches core and doc-kitty (doc-kitty ADR-0072).

This folder holds **entries, not pages**. It is outside the docs site: the site build and
the local gates exclude it natively (toolkit 0.6.0's `exclude`, in `site/astro.config.mjs`
and in `--exclude` on `pnpm run validate`; #181), a change here alone does not trigger the
docs build, and no index lists it.

## Which folder

The repository has **one release line**, `v*` (#436; [ADR-0003](../../adr/0003-gradle-build-and-service-release-line.md),
amendment of 2026-12-27): a tag publishes the services, the contract bundles and the client wheels at one version,
and its notes are one section of `CHANGELOG.md`. It replaces the two lines of
[ADR 0004](../../adr/0004-dual-artifact-line.md) (superseded): the Python package's `v*` (retired with the package)
and the services' `service-v*` (ended).

File every new entry **here**, in `docs/changelog/unreleased/`, unless its work began on the ended line. The second folder,
[`docs/changelog/unreleased-service/`](../unreleased-service/README.md), holds the entries filed for the ended
`service-v*` line, and those of work begun on that line, which may still file there until 13.0.0's release pull
request collects it; `collect` folds both folders into the same section, so an entry there needs no move. Once a
release pull request has collected it empty, it can be removed.

## Writing one

Name it `<issue>-<slug>.md`: the issue number the branch is cut for, then a
lowercase kebab-case slug (`175-changelog-fragments.md`). Two pull requests for
one issue use two slugs.

```markdown
---
section: Added
---

- What changed and why it matters to a consumer (#175).
  - Nested detail is kept as written.
```

- `section` is one of `Breaking`, `Migration`, `Added`, `Changed`, `Deprecated`,
  `Removed`, `Fixed`, `Security`, `Compatibility`. One fragment, one section; a change
  with entries in two sections adds two fragments (`175-x.md`, `175-x-fix.md`).
- The body is one or more `- ` bullets, written as they will read in the changelog.
  No headings. Name repository files in backticks (`docs/adr/…`). A Markdown link must work
  from where the entry is read, `CHANGELOG.md` at the repository root; a full
  `https://github.com/open-kitty/spec-kitty-events/blob/main/…` URL works anywhere.
- Do **not** add entries to `## [Unreleased]` in `CHANGELOG.md`: `make lint` fails a pull request that changes
  its `###` subsections by hand (`scripts/changelog.py guard`, compared with the branch's merge-base, so a branch that
  is merely behind `main` passes) and checks every fragment of both folders (`scripts/changelog.py check`). The opening
  paragraph of `[Unreleased]` is free text. `service/CHANGELOG.md` is the ended `service-v*` line's released history:
  nothing folds into it any more.

## Releasing

Each tag gets a small release pull request (the Operator's ruling Q-1 of Mission `events-13-full-cut-01MASNQX`): it
sets every contract module's `info.version` and CHANGELOG heading to the release version and folds the fragments of
both folders into one section of `CHANGELOG.md`, deleting them. `collect` runs only there, never on another branch:

```bash
uv run python scripts/changelog.py preview                                             # [Unreleased] as collect writes it
uv run python scripts/changelog.py collect --version 13.0.0-rc.1 --date 2026-12-30     # for the tag v13.0.0-rc.1
```

`collect` appends each fragment to its `###` subsection of `[Unreleased]` (creating the subsection in the order above
if it is missing), ordered by issue number. With `--version` it renames that section `## [X.Y.Z[-pre]] - DATE` under a
fresh, empty `[Unreleased]`; it refuses to cut an empty section unless you pass `--allow-empty`. Write or adjust the
section's opening paragraph in the same pull request.

Tag the release pull request's **merge commit**, not a later `main`: on a `v*` tag push `service-release.yml` runs
`scripts/changelog.py release-check --version X.Y.Z[-pre]` before it builds (#314), which refuses a fragment pending in
either folder (one that merged after the release pull request belongs to the next release) and a version without its
section. A rehearsal (`workflow_dispatch`) runs the same check and only warns.
