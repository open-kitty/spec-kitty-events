---
work_package_id: WP01
title: Generator and native spike
dependencies: []
requirement_refs:
- FR-036
- NFR-003
- SC-005
- SC-006
planning_base_branch: main
merge_target_branch: main
branch_strategy: Planning artifacts for this mission were generated on main. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into main unless the human explicitly redirects the landing branch.
subtasks:
- T001
- T002
- T003
- T004
- T005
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

Prove, before WP03 depends on it, that the contract design of `research/interface-proposal.md`
§3 and §7 generates and runs: Python clients at openapi-generator **7.25.0**, the Spring stub, a
JSON Schema 2020-12 validator and a JCS (RFC 8785) writer on the JVM **and in a GraalVM native
image**. The output is one findings note that settles six choices. Nothing of the spike's code is
committed to the Mission branch (plan WP01: "on a branch, nothing merged").

## Context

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
`fact_type` both as `if`/`then` and as a nested discriminated `oneOf`; `StoredMissionRow` and
`StoredWorkPackageRow` as `allOf` of a `oneOf` plus `event_id` and optional `idempotency_key`;
`Actor` as string-or-object `oneOf`; open enums marked `x-enum-open: true`; a delta with members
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

### T005 - Findings note

Write `kitty-specs/events-13-full-cut-01MASNQX/research/spike-findings.md`. It settles, each with the
evidence and the commands used:
1. the schema style (where `const` goes; how variants are named and hoisted);
2. the `fact_type` mechanism (`if`/`then` or nested discriminated `oneOf`);
3. the stored-row composition (`allOf` of `oneOf`, or per-variant stored forms);
4. `useOneOfDiscriminatorLookup` on or off;
5. the validator library and the JCS implementation, with their native configuration;
6. the Python fallback, if one was needed.
Record what was not exercised. Delete the spike branch only after the note is committed.

## Acceptance

- The note answers all six choices with evidence (FR-036's mechanisms; NFR-003 and SC-005's native
  feasibility proven first; SC-006's unknown-enum and `null` behaviour shown in a generated client).
- The Mission branch carries only the note: `git diff --stat <WP01 base>..HEAD` lists one file.

## Verification

- On the spike branch: the generator commands and native build commands recorded in the note, with
  their output summaries.
- On the Mission branch: `spec-kitty validate-encoding --mission events-13-full-cut-01MASNQX` for the
  note; no product check is affected.

## Risks

- A green round-trip that hides a lossy `oneOf` match: compare serialised bytes, not object equality.
- Native reflection configuration that works only for the tested classes: list how WP03 generates it.

## Revision 2 (Operator, 26 Dec): binding corrections

Apply spec.md "Revision 2" rows R2-2, R2-5, R2-6, R2-7, R2-8. They override this prompt wherever the two conflict. The verbatim steer is in `research/operator-steer-revision-2.md`.
