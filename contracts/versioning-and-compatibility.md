# Contract: Versioning and Compatibility

**Status**: durable · **Applies to**: every release of `spec-kitty-events`

> Promoted here from
> [`kitty-specs/teamspace-event-contract-foundation-01KQHDE4/contracts/versioning-and-compatibility.md`](../kitty-specs/teamspace-event-contract-foundation-01KQHDE4/contracts/versioning-and-compatibility.md),
> which remains as that mission's historical artifact and is scoped to the
> `4.x → 5.0.0` bump specifically. **This document governs**; that one records
> one application of it.

## One version: full lockstep

Every contract module under `contracts/` carries exactly the
release version as its `info.version`: each release's version (`13.0.0-rc.N`, then `13.0.0`) at its tag, and between tags the next development version, `<next>-SNAPSHOT`, on `main` (#452; the release guide's "Cut a release", step 8)
(Operator ruling "Full lockstep", wayfinder `612f2bf`; spec-kitty-events#436, FR-052). There is no per-module semantic
version and no second version number beside it: the modules, the generated Python clients built from them (the PEP 440
form of the same version) and the services that serve them move together, and each module's `CHANGELOG.md` has a
heading for that version. `contracts/tools/breaking_check.py` and `contracts/tools/release_check.py` refuse a module on
another version (`VERSION_NOT_LOCKSTEP`).

A breaking change to any module therefore needs a major release, and a release carries every module at its version
whether the module changed or not.

## Adds only in a major

The generated clients are strict: they refuse an unknown member of a closed response form rather than drop it
(spec-kitty-events#436, FR-036 and FR-039). So **a member added to a served closed form is a breaking change and waits
for a major release**, unless it goes into a declared open object (`x-open: writer-vocabulary`), whose members a client
keeps. By the same client behaviour, a value added to a closed enum breaks older clients too, unless the enum is open
(`x-enum-open: true`). Within 13.x, no member is added to a served closed form (Operator ruling of 26 December 2026,
"Adds only in a major"). `breaking_check.py` reports such an addition as breaking (`BREAKING_WITHOUT_MAJOR` unless the
major moved).

The rule assumes that Core installs the generated clients and the services at the same version (lockstep 13.x). Core's
`>=13,<14` pin does not by itself make an older client safe against a newer service's additions.

## What requires a major release

A change is major if it is a behaviour change for **any** role, writer or reader, of any module. Concretely:

- **A request form refuses what it accepted, or accepts what it refused**, in any module: a required member added or
  removed, a member renamed, a pattern or bound narrowed, a closed enum or a closed `oneOf` (`WorkPackageRow`'s kinds,
  `MissionRow`'s variants) changed. A new row variant is a new member of a closed form, so it is major too.
- **A served form changes** so that a generated client of the previous release refuses or misreads it (see "Adds only
  in a major" above).
- **A stored form changes** (`StoredWorkPackageRow`, `StoredMissionRow`, the history items): ledgers written under the
  previous release must still be read.
- **The CloudEvents convention changes** (`cloudevents/envelope.schema.json`, `cloudevents/registry.json`): a type
  removed or renamed, or an entry naming another stored form.

`breaking_check.py` classifies a module's change against its baseline, the latest final `vX.Y.Z` tag (never a release
candidate, Operator ruling Q-27), and refuses a breaking change without a major (`BREAKING_WITHOUT_MAJOR`). It reports an
optional member added to a closed request form as breaking, and a value added to an open enum (`x-enum-open: true`) as
not. It does not yet report the other request widenings (a bound or a pattern relaxed, a value added to a closed request
enum), nor tell a member added inside a declared open object apart from one added to a closed form.

## Required artifacts on a release

The work package that lands a breaking change MUST update:

1. **The changelog**: a fragment in `docs/changelog/unreleased/` (the one `v*` release line, ADR-0003 amendment of
   2026-12-27; ADR 0005), naming each breaking change with a one-line summary and the
   consumer-visible consequence. The release pull request folds the fragments in with `scripts/changelog.py collect`;
   no pull request edits `[Unreleased]` by hand.
2. **`COMPATIBILITY.md`**: a section explaining the change and the migration each affected role must perform.
3. **Each changed module's `CHANGELOG.md`** under the release version heading (`structure_check.py`).
4. **Examples** covering the new accept/refuse boundary (`x-invalid-examples` for what is now refused;
   `example_check.py`).

## When a version is frozen (release tags, not mainline SHAs)

A version is **spent the moment it is released**, tagged, not when it first lands on `main`. An unreleased version on
`main` is still open. Consumers pin release tags, not mainline SHAs (operator ruling of 2026-10-19).

Until 13.0.0, `scripts/check_version_not_amended.py` failed a change under the Python package's `src/` made under an
already-tagged package version. It retired with the package (#436, #180, Operator ruling Q-12 of 27 December 2026):
with no `src/` it had nothing to guard. That a released version is not amended is `breaking_check.py`'s to guard
against the latest final release tag (#436 WP07, #151).

## What 13.0.0 retired

Events 13.0.0 retired the Python Events domain package of the `v*` line, its schemas, its conformance fixtures and
the packaged conformance gate (`pytest --pyargs` over the package's conformance module), the upcasters and the Java binding
(#436, ADR-0011). The rules this document gave for them (the package version line of `COMPATIBILITY.md` pinned to
`__version__`, regenerated `*.schema.json` files, the canonical lane vocabulary, the forbidden-key set, the strict
envelope profile and the "local-CLI compatibility versus canonical validity" split) went with them. A reader of a
pre-13 ledger reads it with a 12.x release of the package; the services read 13.0.0 ledgers only.

## Forbidden patterns

- Changing a released module without a new release version (`VERSION_NOT_LOCKSTEP`, `BREAKING_WITHOUT_MAJOR`).
- Releasing without a changelog fragment for each change.
- Editing `[Unreleased]` in `CHANGELOG.md` by hand instead of adding a fragment under `docs/changelog/unreleased/`.
- Documenting a breaking change as additive.
- A second, hand-copied definition of a row (NFR-006): a stored form nests its request form, and the CloudEvents
  registry `$ref`s both.

## Validation

- `contracts/tools/breaking_check.py` and `release_check.py`: lockstep versions and breaking changes against the
  baseline.
- `contracts/tools/example_check.py`: every example and invalid example against its schema.
- `contracts/tools/cloudevents_check.py`: every registry `$ref` resolves and every stored form has exactly one type.
- `contracts/tools/structure_check.py`: each module's `CHANGELOG.md` carries the release heading.
