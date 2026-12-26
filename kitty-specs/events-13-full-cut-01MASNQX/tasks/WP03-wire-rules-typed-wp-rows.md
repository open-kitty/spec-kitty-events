---
work_package_id: WP03
title: Wire rules and typed work-package rows (plan WP03a)
dependencies:
- WP01
- WP02
requirement_refs:
- FR-001
- FR-002
- FR-003
- FR-006
- FR-007
- FR-008
- FR-009
- FR-023
- FR-024
- FR-025
- FR-026
- FR-027
- FR-028
- FR-029
- FR-032
- FR-036
- FR-046
- FR-060
- NFR-001
- NFR-003
- NFR-004
- NFR-005
- NFR-006
- SC-005
- SC-006
- C-002
planning_base_branch: main
merge_target_branch: main
branch_strategy: Planning artifacts for this mission were generated on main. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into main unless the human explicitly redirects the landing branch.
subtasks:
- T014
- T015
- T016
- T017
- T018
- T019
- T020
- T021
- T022
- T023
- T024
- T025
phase: Phase 2 - Contracts and services
history:
- at: '2026-12-26T18:00:00Z'
  actor: system
  action: Prompt generated via /spec-kitty.tasks
agent_profile: java-jenny
authoritative_surface: service/domain-model/
create_intent:
- docs/adr/0012-events-13-wire-semantics-record-order-factual-projections.md
- docs/changelog/unreleased-service/436-wire-rules-typed-rows.md
- docs/changelog/unreleased/436-package-no-longer-wire.md
execution_mode: code_change
owned_files:
- contracts/mission-write/**
- contracts/mission-status/**
- contracts/_shared/**
- contracts/lint/**
- contracts/tools/**
- contracts/build.gradle
- service/domain-model/**
- service/event-log/**
- service/command-cli/**
- service/src/**
- scripts/generate_fact_data_schema.py
- scripts/ci/python-client/**
- tests/scenarios/**
- src/spec_kitty_events/conformance/**
- tests/test_operational_facts.py
- README.md
- COMPATIBILITY.md
- docs/adr/0010-events-services-keep-ledgers-in-their-own-storage.md
- docs/adr/0012-events-13-wire-semantics-record-order-factual-projections.md
- docs/adr/README.md
- .kittify/charter/charter.md
- .kittify/charter/charter.yaml
- docs/changelog/unreleased-service/436-wire-rules-typed-rows.md
- docs/changelog/unreleased/436-package-no-longer-wire.md
role: implementer
tags: []
tracker_refs: []
---
# Work Package Prompt: WP03 - Wire rules and typed work-package rows (plan WP03a)

## Do This First: Load Agent Profile

Load `java-jenny` (`spec-kitty agent profile show java-jenny`).

## Objective

Specify the wire language-neutrally and type the work-package rows, then make the services
implement them once, in Java: a strict I-JSON parser, a JCS writer, schema validation against the
bundle, continuity in `event_id` order, `at_regressed`, and the §3.7 repair. The read side's line
decoder changes here too, so the read routes keep serving the rows. The Mission ledger is untouched.
This is the largest WP: work in the commit checkpoints below, each leaving the tree working.

## Context

- `research/mission-plan.md` WP03a (this WP); `research/interface-proposal.md` §2, §3.0, §3.2, §3.3,
  §3.5, §3.6, §3.7, §7; Appendix rulings "By event_id", host values, Q2.
- `research/spike-findings.md` (WP01): use its six settled choices. Do not reopen them.
- Files to replace: `domain/authority/StatusRowShape.java` (command-cli);
  `adapter/out/filesystem/codec/{StatusRowSanitizer,PythonJson,PythonFloatRepr,StatusRowEncoder}.java`
  (event-log); `domain/model/PyIsoDateTime.java` on the write side; `domain/authority/WriteFold.java`;
  `domain/model/CanonicalKey.java` (leaves the write side); `adapter/out/ledger/TornTailRepair.java`.
- Parity tests to delete: `CanonicalKeyParityTest`, `ActorOracleParityTest`,
  `LedgerLineOracleParityTest` (event-log codec), `FilesystemMissionEventSourceOracleParityTest`
  (read service), the `status_append` family and any remaining `status_transition_parity` or
  fold-differential corpus. `LeakClassesPythonParityTest` goes with redaction in WP04.

## Subtasks

Checkpoint A - the wire layer

- **T014 - Strict parser and JCS writer** in `domain-model` (`wire` package): RFC 8259 / I-JSON
  (RFC 7493) parsing that refuses duplicate member names, unpaired surrogates and non-finite numbers,
  and integers beyond +/-(2^53-1); a JCS (RFC 8785) writer, tested on the RFC 8785 vectors; the `at`
  profile `YYYY-MM-DDTHH:MM:SS[.f{1,9}]+00:00`, range-checked, compared as an instant, at most 5 min
  ahead of the service clock; `event_id` exactly `^[0-9A-HJKMNP-TV-Z]{26}$` (FR-023, FR-024, FR-026).

Checkpoint B - the contract rows

- **T015 - Closed forms and wire text** (§2, §3.0): `additionalProperties: false` everywhere except
  the named `x-open: writer-vocabulary` objects; `type: [X, 'null']` nullability; contract prose for
  JCS lines, record order and "host values are accepted and served as sent" (FR-001, FR-027, FR-028).
- **T016 - Work-package rows** (§3.2, §3.6): `kind` on all three row kinds as a discriminated `oneOf`;
  `TransitionRow` with `reason_source` and #429's `authority` (`AuthorityRecord {kind, basis:
  asserted|verified, source}`, `source` a URI iff `verified`); `Actor` handle or closed `ActorRecord`;
  `AnnotationDelta` absent/`null` with `implementer`, integer `shell_pid`, `tracker_refs`,
  `tracker_refs_replace`, `release_runtime_claim` retired; `OperationalFactRow` with hand-written
  payloads (admission, contribution_boundary, landing, progression_outcome; `definition` required for
  `progression_outcome`), `scripts/generate_fact_data_schema.py` no longer the source and its drift
  check removed; open `policy_metadata`; `WpWindow`, `mission_slug`, `feature_slug` removed;
  `Stored*Row` forms = request + `event_id` + optional `idempotency_key`; a request row with
  `event_id` refused (FR-002, FR-003, FR-006, FR-032).
- **T017 - Named open enums** (§3.5): `WriteRefusalCode`, `WriteRefusalReason` with `EVENTS_12_LOG`
  removed, `SERVICE_FAULT` (500) and `at_regressed` added; reason as a `reason` member; `instance` a
  JSON pointer; `FoldAnomalyReason`, `OperationalFactType`, fact closed values, `AuthorityBasis`
  open; `x-enum-open: true`; `enum_pins.json` updated (FR-029).
- **T018 - Generator view** (§7, as WP01 settled it): hoisted enums and variants with mappings;
  the `REMOVE_ANYOF_ONEOF_AND_KEEP_PROPERTIES_ONLY` normalizer removed; the `model_enum.mustache`
  `_missing_` override replacing the enum-check deletion; `DurabilityAck.fsynced` removed;
  `client_smoke` and `scripts/ci/python-client/exercise.py` exercise an unknown open-enum code and a
  `null` clear against a running service (FR-036, SC-006).

Checkpoint C - the write edge

- **T019 - Schema validation at the edge**: the write service validates requests against the bundled
  `mission-write` schemas (JSON Schema 2020-12, the validator WP01 chose, with native configuration);
  `StatusRowShape`, `StatusRowSanitizer` (no stripping, no `session_duration_s`), `PythonJson`,
  `PythonFloatRepr`, write-side `PyIsoDateTime` deleted; the service writes JCS lines plus `\n`.
  Delete the parity tests listed above in the same commit (FR-007, FR-027, FR-046, NFR-004).

Checkpoint D - continuity

- **T020 - Continuity in `event_id` order** (§3.3): `WriteFold` folds in ascending `event_id`, dedups
  by first `seq`; checks are form, identity (`mission_id` = path, `wp_id` = unit), `from_lane` against
  the held state, `at_regressed`; `EVENTS_12_LOG` removed (an Events 12 row is an unparseable line);
  the shared `LEDGER_UNPARSEABLE` rule kept. Row and replay equality is byte equality of the whole JCS
  form, `event_id` and `idempotency_key` included; `CanonicalKey` leaves the write side (#438)
  (FR-008, FR-025).

Checkpoint E - repair

- **T021 - Status-log repair** (§3.7): torn tail = last byte not `\n`; under the ledger lock,
  quarantine the bytes after the last `\n` to `<ledger>.torn`, truncate, fsync, ack; a complete
  unparseable line is left alone; lock wait is the 10 s write bound; Java-only goldens (FR-009).

Checkpoint F - the read decoder

- **T022 - Read-side line decoder**: the read service's line decoder reads JCS lines (canonicalising
  on read, never refusing a valid non-JCS line), `kind`, typed facts and the new annotation delta,
  so every read route keeps serving the new work-package rows. The projections stay as they are until
  WP04. Read-contract changes only where a served row's shape changes (FR-024).

Checkpoint G - governance and records

- **T023 - Governance** (citing wayfinder `612f2bf`, Appendix "By event_id" and host values): charter
  Language Bindings bullet 1 becomes "The published OpenAPI contracts under `contracts/` are the single
  source of truth for the event contract. Clients are generated from them, or tested against them.";
  bullet 4 becomes "The services are tested against the contracts in their own tests." Bullets 2, 3
  and 5 stay until WP05. New ADR-0012 "Events 13 wire semantics, record order and factual
  projections" (§2, `event_id` record order, F0-F14, host values as sent); ADR-0010 D-4's ordering
  consequence amended to `event_id` order and D-8 to host values; ADR index; `charter.yaml`;
  amendment-log row (C-002).
- **T024 - Package notice and fragments**: FR-060's interim banner in `README.md` and the
  `COMPATIBILITY.md` note that the unreleased package no longer describes the service wire.
  Settled by plan.md Q-3: the Operator ruled "Keep it", so add the banner here; WP05 removes it.
  Fragments `docs/changelog/unreleased-service/436-wire-rules-typed-rows.md` (every break, marked
  breaking) and, if the banner is kept, `docs/changelog/unreleased/436-package-no-longer-wire.md`.
- **T025 - Verification and the compatibility review**: run the commands below and record them.
  Record the charter's compatibility review of every contract change here (NFR-005); an adversarial
  squad with an opposed lens is recommended.

## Acceptance

- FR-023/FR-024/SC-005: the RFC 8785 vectors pass on the JVM and in `:command-cli:nativeTest`;
  duplicate names, non-finite numbers and lone surrogates answer `400 REQUEST_MALFORMED`; a valid
  non-JCS line in a ledger is read.
- FR-001 to FR-003, FR-006: every work-package form is closed, `kind`-discriminated and documented;
  an example per form, valid and invalid, passes `example_check`; a request with `event_id` is refused.
- FR-008, FR-025: a `stale_from_lane` and an `at_regressed` refusal over HTTP; a ledger whose lines
  are out of `seq` order folds by `event_id`; #438's case (two rows equal under the old key, unequal
  as JCS) is distinguished.
- FR-009: torn-tail goldens quarantine to `<ledger>.torn`; a complete unparseable line is untouched.
- FR-027, NFR-004: no sanitizer, no `session_duration_s`, no parity test, no `Py*` class on the write path.
- FR-036, SC-006: `check.sh` passes with an unknown open-enum code and a `null` clear.
- C-002: charter bullets 1 and 4, ADR-0012, ADR-0010 D-4/D-8 amended here.

## Verification

```bash
scripts/verify_all.sh -q --offline
./gradlew --offline :command-cli:nativeCompile :command-cli:nativeTest   # JCS and validation in the image; record if not buildable locally
for t in layout_check structure_check lint_check example_check enum_pin_check provisional_check breaking_check citation_check run_negative_cases codeowners_check; do
  uv run --frozen python contracts/tools/$t.py --root contracts || echo "FAILED $t"; done   # breaking_check must report the documented breaks only
# V-CLIENT (plan.md): build jars and wheels, then
scripts/ci/python-client/check.sh <mission-status-api.jar> <command-cli.jar> <wheel-dir>
make lint
uv run pytest --pyargs spec_kitty_events.conformance && make test-fast && uv run mypy src/spec_kitty_events --strict
uv run pytest tests/scenarios --no-cov -q
(cd site && npm run validate)
```

## Risks

- XL size: if the WP cannot finish in one sitting, stop at a checkpoint boundary (each leaves the tree
  working) and hand over with the remaining checkpoints listed.
- Template fragility of `_missing_` and absent/`null` (mission-plan Risk 2): `check.sh` covers both.
- The read decoder lagging the write form: Checkpoint F lands in this WP, never later.

## Revision 2 (Operator, 26 Dec): binding corrections

Apply spec.md "Revision 2" rows R2-2, R2-4, R2-5, R2-6, R2-8. They override this prompt wherever the two conflict. The verbatim steer is in `research/operator-steer-revision-2.md`.
