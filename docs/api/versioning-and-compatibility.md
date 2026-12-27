---
title: Versioning & compatibility
description: The one lockstep version of the contracts, what makes a change major, what a generated client tolerates, and the artifacts a breaking change must ship.
doc_status: active
updated: 2026-12-27T00:00:00Z
type: API
kind: Reference
related:
  - api/lane-vocabulary
---

# Versioning & compatibility

> **This page summarises. The governing contract is**
> [`contracts/versioning-and-compatibility.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/versioning-and-compatibility.md),
> and every break of a release, with its reason, is in
> [`COMPATIBILITY.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/COMPATIBILITY.md).

## One version: full lockstep

Every contract module under `contracts/` carries exactly the release version as its `info.version`
(`13.0.0-SNAPSHOT` on `main` until the first release pull request, then each release's version: `13.0.0-rc.N`, then `13.0.0`); there is no per-module version
(Operator ruling "Full lockstep", #436). The generated Python clients carry the same version in its
PEP 440 form, and the services that serve the contracts move with them. `breaking_check.py` and
`release_check.py` refuse a module on another version (`VERSION_NOT_LOCKSTEP`).

## What a generated client tolerates

The clients are strict, deliberately (FR-039):

- **A closed form** (every object not marked open): an unknown member is refused, not dropped.
- **A closed enum and a discriminator** (`kind`, `event_type`, `fact_type`): an unknown value is refused. A new row
  type is a new variant, never an open value.
- **An open enum** (`x-enum-open`: `WriteRefusalCode`, `WriteRefusalReason`, `ReadRefusalCode`,
  `FoldAnomalyReason`): an unknown value is kept, as an `UNKNOWN` member holding the raw value. Route it to generic
  handling.
- **An open object** (`x-open: writer-vocabulary`: `policy_metadata`, `evidence`, `review_result`, `review`,
  `cleared_merge`, `significance_score`, the items of `actual_participants`, `policy_source`): unknown members are
  kept.

## Adds only in a major

Because the clients refuse an unknown member of a closed form, **a member added to a served closed form is a
breaking change and waits for a major release**, unless it goes into a declared open object. By the same client
behaviour, a value added to a closed enum breaks older clients too. The rule assumes Core installs the clients and
the services at the same version; a `>=13,<14` pin does not by itself make an older client safe against a newer
service's additions.

## Major versus additive

A change is **major** if it changes behaviour for any role, writer or reader, of any module:

- a request form that refuses what it accepted, or accepts what it refused (a required member, a renamed member, a
  narrowed pattern or bound, a closed enum, a new row variant);
- a served form that a client of the previous release would refuse or misread;
- a stored form that changes, since ledgers written under the previous release must still be read;
- a change to the CloudEvents convention (a type removed or renamed, an entry naming another stored form).

Within a major, what may be added is what no client of that major refuses: a member of a declared open object, a
value of an open enum, a new optional request parameter.

## Artifacts a breaking change must ship

A changelog fragment under `docs/changelog/unreleased/` naming the change and its consequence (the release
folds it into the changelog, ADR 0005); a section in `COMPATIBILITY.md` explaining the change and what each affected
role does; each changed module's `CHANGELOG.md` under the release version; and examples covering the new
accept/refuse boundary. Forbidden: changing a released module without a new release version, editing
`[Unreleased]` by hand, documenting a breaking change as additive, and a second, hand-copied definition of a row.

## Earlier releases

Up to 12.x the Python package carried its own version, the envelope's `schema_version` (`3.0.0`) and rules for
regenerated schemas, a closed lane vocabulary, a forbidden-key set and two validity domains for local and canonical
rows. All of that retired with the package in 13.0.0; a ledger written for Events 12 is read with a 12.x release of
the package.
