---
work_package_id: WP01
title: Generator and native spike
dependencies: []
requirement_refs:
- FR-006
- FR-036
- FR-037
- FR-038
- FR-039
- NFR-003
- SC-005
- SC-006
- SC-010
- SC-012
- SC-013
- SC-014
planning_base_branch: main
merge_target_branch: main
branch_strategy: Planning artifacts for this mission were generated on main. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into main unless the human explicitly redirects the landing branch.
subtasks:
- T001
- T002
- T003
- T004
- T005
- T063
- T064
- T065
- T066
phase: Phase 0 - Spike
history:
- at: '2026-12-26T18:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
agent_profile: java-jenny
authoritative_surface: kitty-specs/events-13-full-cut-01MASNQX/research/
create_intent:
- kitty-specs/events-13-full-cut-01MASNQX/research/spike-findings.md
execution_mode: planning_artifact
owned_files:
- kitty-specs/events-13-full-cut-01MASNQX/research/spike-findings.md
role: implementer
tags: []
tracker_refs: []
---
# Work Package Prompt: WP01 - Generator and native spike

## Do This First: Load Agent Profile

Load `java-jenny` (`spec-kitty agent profile show java-jenny`). The Python half of the spike
(T002) is generator work; read `python-pedro` too if you need its guidance.

## Objective

Establish, before WP03 depends on it, a **maintainable generated client that satisfies Core's
actual needs** (spec FR-036): typed reads and writes of every row form at openapi-generator
**7.25.0**, with the Spring stub, a JSON Schema 2020-12 validator and a JCS (RFC 8785) writer on the
JVM **and in a GraalVM native image**. The aim is not to show that the generator can accommodate
elaborate schema constructions. Where a simpler interface serves the consumer, simplify it: the
32-way Mission `oneOf`, the `fact_type` payload selection and the stored-row composition are all open
to simplification. The spike also settles one authoritative definition for request and stored rows
(FR-006), the tolerance list (FR-039), and exercises the transition-plus-claim unit under normal
execution, interruption and retry (FR-037, FR-038). The output is one findings note. Nothing of the
spike's code is committed to the Mission branch (plan WP01: "on a branch, nothing merged").

## Context

- Spec FR-006, FR-036 to FR-039, SC-010, SC-012 to SC-014; the Operator's steer
  `research/operator-steer-revision-2.md` §2 and §3.
- `research/mission-plan.md` WP01 (the case list), Risks 1 to 3.
- `research/interface-proposal.md` §3.2 (three row kinds), §3.4 (32 Mission variants), §3.5 (open
  enums), §7 (the generator change).
- Today's generator wiring: `contracts/build.gradle` (the normalizer at `:41, :48`, the enum-check
  deletion at `:95-135`, the model view at `:138-200`; line numbers at `ba656773`, re-read them).
- `contracts/tools/client_smoke.py`, `scripts/ci/python-client/` (how the wheels are exercised).
- Native builds: `service/command-cli/build.gradle.kts` and `service/build.gradle.kts` (`nativeCompile`,
  `nativeTest`, reachability metadata).

## Subtasks

### T001 - Spike branch and a minimal contract

Cut `spike/events-13-generator` from the Mission branch. Write a throwaway OpenAPI 3.1 module under
`contracts/` holding: the 32-way discriminated `oneOf` on `event_type` with a `const` per variant;
the 3-way `kind` `oneOf` (transition, annotation, operational fact); the fact payload chosen by
`fact_type` both as `if`/`then` and as a nested discriminated `oneOf`; the stored-row candidates of
T063; `Actor` as string-or-object `oneOf`; open enums marked `x-enum-open: true`; a delta with members
that may be absent or `null`; `type: [X, 'null']` nullability. Bundle it with
`contracts/tools/bundle.py --module <spike-module> --bundle-only`.

### T002 - Python client generation

For each case, with `useOneOfDiscriminatorLookup=true` and without it:
- generate with the hoisting model view, the `REMOVE_ANYOF_ONEOF_AND_KEEP_PROPERTIES_ONLY`
  normalizer removed and the enum check kept;
- add a `model_enum.mustache` override whose `_missing_` returns a pseudo-member keeping the raw
  value for `x-enum-open` enums;
- make `to_dict` honour absent versus `null` through pydantic's `model_fields_set`;
- round-trip one valid instance per variant (parse, serialise, compare bytes after JCS) and one
  unknown enum value; record "multiple matches" or other failures.
If the Python `oneOf` wrapper fails, design and test the fallback (a per-family union in the client
view) here.

### T003 - Java: Spring stub and JSON Schema validation, JVM and native

Generate the Spring stub from the same bundle. Choose a JSON Schema 2020-12 validator; validate
the T001 instances (valid and invalid) on the JVM and inside a native image built with the
command-cli native toolchain (reflection and resource configuration recorded). Record image size
and start-up deltas.

### T004 - JCS writer

Run a JCS writer (a library, or a small in-repo writer) against the RFC 8785 test vectors (number
serialisation, string escaping, UTF-16 key order) on the JVM and in the native image. Also check:
duplicate member names and non-finite numbers refused by the strict parser in front of it.

### T063 - One definition for request and stored rows (FR-006, SC-010)

The proposal's `allOf` that extends a closed request schema with `event_id` and `idempotency_key`
fails: `additionalProperties: false` in the request schema refuses the added `event_id` (the
Operator's JSON Schema 2020-12 experiment). Reproduce that failure first. Then try candidate shapes
that keep **one** authoritative definition per row serving both forms, for example
`unevaluatedProperties: false` in place of `additionalProperties: false`, or one schema whose
service-minted members are `readOnly` and refused in a request. For the chosen shape, exercise both
forms for a work-package row and a Mission row: a valid request validates; a request with `event_id`
is refused; a stored row with `event_id`, with and without `idempotency_key`, validates on the JVM
(and in the native image) and parses and re-serialises unchanged in the generated Python client.
Prefer the shape that generates the simplest client.

### T064 - Transition plus claim; lost response and retry (FR-037, FR-038, SC-012, SC-014)

Through the generated client, send a unit holding a transition and its claim annotation (the claim
members exist only on the annotation; the transition has none). Exercise it against a stub of the
write route, or the real write service on the spike branch, with an `Idempotency-Key`:
- normal execution: both rows recorded once, one acknowledgement with service-minted `event_id`s;
- lost response: the acknowledgement is dropped client-side and the request retried with the same
  key: the same acknowledgement and `event_id`s come back and nothing is appended twice;
- interruption: the write is stopped after the transition's line is durable and before the
  annotation's, then retried with the same key: the unit ends recorded exactly once;
- the same key with a different request is refused `422 IDEMPOTENCY_KEY_REUSED`.
Record which retry mechanism (completing a write cut short under the same key, or an
all-or-nothing unit append) meets this, and what ADR-0010 D-4 must say. RC9's contradictory claim
behaviour (a transition sidecar and an annotation disagreeing) must be impossible by construction.

### T065 - Tolerance agreement (FR-039, SC-013)

List every place an unknown value is supported: the open enums of FR-029 and the named open
objects. For each, check that the contract marking (`x-enum-open: true`, `x-open:
writer-vocabulary`), the JVM validator and the generated client agree on an unknown value or member;
for a closed form, all three refuse an unknown member. Record a reason for each open location; flag
any without one for WP03 to close. Add no tolerance beyond the list.

### T066 - Simplify the interface (FR-036, FR-004)

For each construction the spike tried, record whether Core needs it and whether a simpler shape
serves the same need (for example fewer `oneOf` levels, the `fact_type` payload selection, the
32-variant envelope as one discriminated `oneOf` or a simpler form). Keep the simplest shape that
gives Core typed rows; drop a construction kept only because the generator can handle it.

### T005 - Findings note

Write `kitty-specs/events-13-full-cut-01MASNQX/research/spike-findings.md`. It settles, each with the
evidence and the commands used:
1. the schema style and the simplifications made (T066), including the Mission envelope's shape;
2. the `fact_type` mechanism (`if`/`then`, nested discriminated `oneOf`, or simpler);
3. the one definition serving request and stored rows (T063), with both forms exercised;
4. `useOneOfDiscriminatorLookup` on or off;
5. the validator library and the JCS implementation, with their native configuration;
6. the tolerance list with a reason per open location (T065);
7. the retry and transition-plus-claim findings and the retry mechanism for WP03 (T064);
8. the Python fallback, if one was needed.
Record what was not exercised. Delete the spike branch only after the note is committed.

## Acceptance

- The note answers all eight points with evidence (FR-036's mechanisms; NFR-003 and SC-005's native
  feasibility proven first; SC-006's unknown-enum and `null` behaviour shown in a generated client).
- T063 / SC-010: the closed-`allOf` failure is reproduced, and the chosen shape is shown accepting a
  valid request, refusing a request with `event_id`, and accepting and round-tripping a stored row,
  for a work-package row and a Mission row, from one definition.
- T064 / SC-012, SC-014: normal execution, lost response, interruption and key reuse each give the
  outcome listed in T064; no run records a claim anywhere but the annotation.
- T065 / SC-013: every open location has a reason, and contract, JVM and client agree on it.
- T066 / FR-036: each kept construction names the consumer need it serves.
- The Mission branch carries only the note: `git diff --stat <WP01 base>..HEAD` lists one file.

## Verification

- On the spike branch: the generator commands and native build commands recorded in the note, with
  their output summaries.
- On the Mission branch: `spec-kitty validate-encoding --mission events-13-full-cut-01MASNQX` for the
  note; no product check is affected.

## Risks

- A green round-trip that hides a lossy `oneOf` match: compare serialised bytes, not object equality.
- Proving elaborate constructions instead of serving the consumer: T066 records the need behind each.
- Native reflection configuration that works only for the tested classes: list how WP03 generates it.
