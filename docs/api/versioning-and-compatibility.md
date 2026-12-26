---
title: Versioning & compatibility
description: The one lockstep version of the contracts, what makes a change major versus additive, the artifacts a major bump must ship, and the two validity domains.
doc_status: active
updated: 2026-12-26T00:00:00Z
type: API
kind: Reference
related:
  - api/lane-vocabulary
---

# Versioning & compatibility

> **This page summarises. The governing contract is**
> [`contracts/versioning-and-compatibility.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/versioning-and-compatibility.md),
> and the public policy plus the single declaration of the current package version is
> [`COMPATIBILITY.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/COMPATIBILITY.md).

## One version: full lockstep

Every contract module under `contracts/` carries exactly the release version as its `info.version`
(`13.0.0-SNAPSHOT` on `main`, then `13.0.0-rc.N`, then `13.0.0`); there is no per-module version
(Operator ruling "Full lockstep", #436). The generated Python clients carry the same version in its
PEP 440 form. `breaking_check.py` and `release_check.py` refuse a module on another version.

**Adds only in a major.** The generated clients refuse an unknown member of a closed response form,
so a member added to a served closed form is a breaking change and waits for a major release, unless
it goes into a declared open object. The rule assumes Core installs the clients and the services at
the same version.

For the current release number, read `COMPATIBILITY.md`'s single declaration rather than any
figure restated elsewhere.

## Major versus additive

A change is **major** if it flips the accept/reject boundary for any role — producer or
consumer:

- widening or narrowing the [lane vocabulary](/api/lane-vocabulary/);
- changing a typed payload's required fields, or renaming a field;
- adding to the forbidden-key set, or widening where it is enforced;
- any change that makes a previously-accepted envelope rejected, or a previously-rejected one
  accepted (`11.0.0` made `lamport_clock` optional and reshaped the glossary payloads);
- removing a public export (`11.0.0` removed `LOCAL_ONLY_EVENT_TYPES`).

Adding a **new** event type with its own payload model is **additive** (a minor bump): the
new family is a new capability while every existing contract keeps its boundary. `6.1.0`
added `MissionReopened` and `FollowUpRecorded` this way. A minor version does not make an
unknown event safe for every consumer — producers must capability-gate emission until each
intended consumer can validate the new type.

## Artifacts a major bump must ship

a `docs/changelog/unreleased/` fragment (`section: Breaking`, one line per change plus its consequence;
the release folds it into `CHANGELOG.md`, see ADR 0005), `COMPATIBILITY.md`
(the version line plus the migration per role, and an old-to-new field map for any renamed
field), `pyproject.toml`, `__version__`, the README masthead and pip lines and `uv.lock`,
every regenerated `*.schema.json`, and conformance fixtures covering the new accept/reject
boundary. Forbidden: bumping without a changelog entry, editing `[Unreleased]` by hand, changing models without
regenerating schemas, documenting a breaking change as additive, or weakening the
local-CLI compatibility wording.

## Two validity domains

A row acceptable in one domain is not necessarily acceptable in the other:

- **Local-CLI compatibility** — the CLI reads historical `status.events.jsonl` rows off disk
  permissively, so users never lose their own history. Not weakened by any package bump.
- **Canonical validity** — a writer appends only canonical envelopes
  ([the ledger write contract](/api/ledger-write-contract/)); raw historical rows are not
  rewritten, so a consumer reading locally must not assume its rows have been canonicalized.
