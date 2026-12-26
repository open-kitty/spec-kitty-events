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
- FR-037
- FR-038
- FR-039
- FR-046
- FR-060
- NFR-001
- NFR-003
- NFR-004
- NFR-005
- NFR-006
- SC-004
- SC-005
- SC-006
- SC-010
- SC-012
- SC-013
- SC-014
- C-002
- C-009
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
- T067
- T068
- T069
- T070
- T071
- T080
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
bundle, continuity in `event_id` order, `at` as occurrence time (no time refusal), idempotent
retry (FR-037), a claim recorded only in an annotation (FR-038), and the §3.7 repair. The read side's line
decoder changes here too, so the read routes keep serving the rows. The Mission ledger is untouched.
This is the largest WP: work in the commit checkpoints below, each leaving the tree working.

## Context

- `research/mission-plan.md` WP03a (this WP); `research/interface-proposal.md` §2, §3.0, §3.2, §3.3,
  §3.5, §3.6, §3.7, §7; Appendix rulings "By event_id", host values, Q2.
- `research/spike-findings.md` (WP01, done): use its settled choices, now written into the spec
  (FR-006 nested stored form, C-009 schema style, FR-032 `fact_type`, FR-036 generator settings,
  FR-029/FR-039 open lists, FR-037 retry rule, FR-038 transition unit, FR-023/FR-024/NFR-003
  validator and JCS). Do not reopen them. Its "Not exercised" list is this WP's to cover against the
  running services (Spring native images, the real write route, real payload member sets, wheels).
- The Operator's rulings of 26 Dec: `Idempotency-Key` stays optional (FR-037); generated clients stay
  strict and additions to closed forms wait for a major (FR-039).
- Spec FR-006, FR-016, FR-025, FR-026, FR-037 to FR-039; the Operator's steer
  `research/operator-steer-revision-2.md` §2.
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
  (RFC 7493) parsing over the strict Jackson 3 tree (`STRICT_DUPLICATE_DETECTION`,
  `FAIL_ON_TRAILING_TOKENS`, non-finite numbers refused), plus an **explicit unpaired-surrogate check**
  (Jackson accepts `"\ud800"`), in the request parser and the line reader; integers beyond
  +/-(2^53-1) refused; the JCS (RFC 8785) writer is in-repo (about 60 lines over the Jackson tree:
  members by `String.compareTo`, only `"`, `\` and control characters escaped), with numbers through
  `io.github.erdtman:java-json-canonicalization:1.1`'s `NumberToJSON` (added to dependency
  verification) and the in-repo ES6 formatter as the fallback, carrying the `Double.MIN_VALUE` fix
  (`5e-324`); tested on the RFC 8785 vectors and an ES6 `Number::toString` sample, on the JVM and in
  the native image; the `at`
  profile `YYYY-MM-DDTHH:MM:SS[.f{1,9}]+00:00`, range-checked, compared as an instant, with no
  service-clock check (T068); `event_id` exactly `^[0-9A-HJKMNP-TV-Z]{26}$` (FR-023, FR-024, FR-026).

Checkpoint B - the contract rows

- **T015 - Closed forms and wire text** (§2, §3.0): `additionalProperties: false` everywhere except
  the named `x-open: writer-vocabulary` objects (no `unevaluatedProperties`, no `readOnly`);
  `type: [X, 'null']` nullability; C-009's style (each tag `{type: string, const: X}`, no
  `discriminator` keyword, no `\p{...}` in patterns: e.g. the lane pattern becomes
  `^[^\s\u0000-\u001f\u007f-\u009f]+$`); `minimum`/`maximum` of +/-(2^53-1) on every `integer` member
  (FR-023); contract prose for
  JCS lines, record order and "host values are accepted and served as sent" (FR-001, FR-027, FR-028).
- **T016 - Work-package rows** (§3.2, §3.6): `kind` on all three row kinds as a discriminated `oneOf`;
  `TransitionRow` with `reason_source` and #429's `authority` (`AuthorityRecord {kind, basis:
  asserted|verified, source}`, `source` a URI iff `verified`); `Actor` handle or closed `ActorRecord`;
  `AnnotationDelta` absent/`null` with `implementer`, integer `shell_pid`, `tracker_refs`,
  `tracker_refs_replace`, `release_runtime_claim` retired; `OperationalFactRow` whose `payload` is
  `OperationalFactPayload`, a nested discriminated `oneOf` of `AdmissionFact`,
  `ContributionBoundaryFact`, `LandingFact` and `ProgressionOutcomeFact`, each with
  `fact_type: {type: string, const: ...}` and its hand-written members; `definition` moves from the row
  into `ProgressionOutcomeFact` as a required member (FR-032); `scripts/generate_fact_data_schema.py` no longer the source and its drift
  check removed; open `policy_metadata`; `WpWindow`, `mission_slug`, `feature_slug` removed;
  `StoredWorkPackageRow` per T067; `TransitionUnitRequest {transition, annotation?}` and no claim
  member on a transition (T071) (FR-002, FR-003, FR-006, FR-032).
- **T017 - Named enums** (§3.5): `WriteRefusalCode`, `WriteRefusalReason` with `EVENTS_12_LOG`
  removed and `SERVICE_FAULT` (500) added, and no `at_regressed`; reason as a `reason` member; `instance` a
  JSON pointer; open (`x-enum-open: true`, with the reason stated): the write and read refusal codes
  and reasons and `FoldAnomalyReason`; **closed**: `OperationalFactType` (a discriminator value), the
  fact payload values (`decision`, `result`, guard `result`) and `AuthorityBasis` (no reason to keep
  them open was found, WP01 §6); `enum_pins.json` updated (FR-029).
- **T018 - Generator settings** (FR-036, as WP01 settled them; client E): in `contracts/build.gradle`
  (1) remove the `REMOVE_ANYOF_ONEOF_AND_KEEP_PROPERTIES_ONLY` normalizer and keep the stock enum
  check (delete the deletion); (2) a `model_enum.mustache` override adding `_missing_` for
  `x-enum-open` enums (an `UNKNOWN` pseudo-member keeping the raw value), anchored on `def from_json`;
  (3) a `model_generic.mustache` override whose `from_dict` passes only the keys present in the input
  (absent stays absent, `null` stays `null`); (4) the model view (`pythonClientView`) hoists titled
  enums and titled `oneOf`s (including inside `allOf` parts) as well as titled objects, and derives
  each `discriminator` and `mapping` from the variants' `const` (C-009); (5)
  `useOneOfDiscriminatorLookup=true`; (6) `disallowAdditionalPropertiesIfNotPresent=true` (the client
  refuses an unknown member of a closed form; FR-039, "adds only in a major"); (7) drop
  `enumUnknownDefaultCase`. Any Spring models are generated from the same model view; the services
  keep validating raw JSON and map rows by hand. `docs/guides/python-client.md`'s reason for the old
  option ("a member a later minor adds is kept") is wrong and goes (WP06 rewrites the guide);
  `DurabilityAck.fsynced` removed;
  `client_smoke` and `scripts/ci/python-client/exercise.py` exercise an unknown open-enum code and a
  `null` clear against a running service (FR-036, SC-006).
- **T067 - One definition for request and stored rows** (FR-006, NFR-006, SC-010): the request row
  `WorkPackageRow` (the `kind` `oneOf`) is defined once; the stored form nests it unchanged,
  `StoredWorkPackageRow = {event_id, idempotency_key?, row: WorkPackageRow}`, closed (not `allOf`,
  `unevaluatedProperties`, `readOnly` or per-variant copies, all rejected by WP01 §3). The ledger line
  is its JCS form, `{"event_id":...,"idempotency_key":...,"row":{...}}`, and the read side's history
  item is the same plus `seq`. A request with `event_id` (or a body `idempotency_key`) is refused by
  the closed request form. Examples:
  for each row kind, a valid request, a request with `event_id`, and a stored row with and without
  `idempotency_key`, run through `example_check`, the write service's validator and the generated
  client's round-trip. No hand-copied stored schema exists.
- **T070 - Tolerance agreement, work-package side** (FR-039, SC-013): each open enum and open object
  of the write contract carries its marking and its reason in the contract (WP01 §6's list, as FR-039
  now names it); a location with no reason is closed. The write side refuses an unknown value of an
  open enum (the strict schema is the write gate); WP04 keeps the read side from refusing one a newer
  writer stored. A check (a contract tool or test, one per location) shows the
  contract, the write service and the generated client agree on an unknown value or member there, and
  all three refuse an unknown member of a closed form.

Checkpoint C - the write edge

- **T019 - Schema validation at the edge**: the write service validates requests against the bundled
  `mission-write` schemas with networknt `json-schema-validator` 3.0.8 (already pinned; Draft 2020-12,
  format assertions on, each titled schema compiled from the inlined bundle); the native build keeps
  GraalVM's `metadataRepository` enabled (`format: date-time` needs its `leap_second_dates.csv`);
  record the native image size and start-up delta inside the Spring image (WP01 measured about +19 MB
  outside Spring);
  `StatusRowShape`, `StatusRowSanitizer` (no stripping, no `session_duration_s`), `PythonJson`,
  `PythonFloatRepr`, write-side `PyIsoDateTime` deleted; the service writes JCS lines plus `\n`.
  Delete the parity tests listed above in the same commit (FR-007, FR-027, FR-046, NFR-004).

Checkpoint D - continuity

- **T020 - Continuity in `event_id` order** (§3.3): `WriteFold` folds in ascending `event_id`;
  JCS-equal duplicates fold once and conflicting identities are never resolved by line position
  (FR-016; `LedgerFold` in WP04 completes the rule); the fold reads the nested `row` of each stored line;
  checks are form, identity (`mission_id` = path, `wp_id` = unit) and `from_lane` against the held state; `EVENTS_12_LOG` removed (an Events 12 row is
  an unparseable line); the shared `LEDGER_UNPARSEABLE` rule kept. Stored-row equality is byte
  equality of the JCS form of the whole stored row `{event_id, idempotency_key?, row}`; `CanonicalKey` leaves
  the write side (#438) (FR-008, FR-025). Retried requests are T069's, not this rule's.
- **T068 - `at` as occurrence time** (FR-020, FR-026, SC-004): no `at_regressed` and no clock-ahead
  check. Before removing each, confirm that no demonstrated guarantee requires it (search the
  contracts, ADRs, Core's needs and the goldens for a reader that depends on `at` order or on the
  clock bound); record the finding in the PR, and bring any guarantee found back to the coordinator
  as a question instead of keeping the check. A continuous transition whose `at` is earlier than the
  last applied transition's is accepted and folds in `event_id` order. ADR-0012 states `at` as
  occurrence time and `event_id` as recording order.
- **T069 - Retried requests** (FR-037, SC-012): `Idempotency-Key` stays optional (Operator, 26 Dec);
  the contract's `IdempotencyKey` parameter says a write without one is never a retry and appends
  again, which is the caller's choice. A keyed write is decided from the ledger alone, with no side
  table: the stored `row`s under the key, in order, are compared as JCS with the rows the request
  makes (service-minted members never take part). Equal: append nothing, answer the first ids. A strict
  prefix (a write cut short): append only the missing rows, once, minting ids for them alone, and
  answer all the ids. Otherwise: `422 IDEMPOTENCY_KEY_REUSED`. Remove `DurabilityAck.replayed` (and
  `BatchDurabilityAck`'s status rule derived from it): the first answer, a completing answer and a
  replay are byte-identical `{event_ids}`. A completed unit may sort after an intervening write in
  `event_id` order; record that as expected. Amend ADR-0010 D-4 with FR-037's text ("A keyed write is
  recognised from the ledger. Request equivalence compares the stored `row`s under the key with the
  request's rows as JCS; service-minted members never take part. Equal: no append, the first ids.
  Prefix: the remainder is appended once. Otherwise: 422."), replacing its answer of 422 to a write
  cut short and its `replayed` wording. Test over HTTP against the running service: drop the
  acknowledgement, retry, compare acknowledgements (byte-identical) and history; a reused key with a
  different request; an unkeyed retry appending again, documented as the hazard.
- **T071 - Transition plus claim** (FR-038, SC-014): the unit is
  `TransitionUnitRequest {transition: TransitionRow, annotation?: AnnotationDelta}`, closed; the
  service writes the transition row, then an annotation row with the transition's `mission_id`,
  `wp_id`, `at` and `actor`. The claim members exist only on the annotation; the contract defines none
  on a transition (a raw request with one is refused `400 REQUEST_MALFORMED`, and the client refuses to
  build it), and the fold reads no claim from a transition or its `policy_metadata`, which keeps no
  `propertyNames` restriction. Exercise the unit over HTTP under normal execution, a lost response and
  an interruption between the unit's rows (fault injected in a test), each retried with the same key:
  every case ends with both rows recorded once and the same projected state and claim slots as normal
  execution; the interrupted case's retry appends only the annotation (T069's prefix rule).

Checkpoint E - repair

- **T021 - Status-log repair** (§3.7): torn tail = last byte not `\n`; under the ledger lock,
  quarantine the bytes after the last `\n` to `<ledger>.torn`, truncate, fsync, ack; a complete
  unparseable line is left alone; lock wait is the 10 s write bound; Java-only goldens (FR-009).

Checkpoint F - the read decoder

- **T022 - Read-side line decoder**: the read service's line decoder reads the nested stored lines
  `{event_id, idempotency_key?, row}` as JCS (canonicalising on read, never refusing a valid non-JCS
  line; refusing unpaired surrogates as T014 does), `kind`, typed facts and the new annotation delta,
  so every read route keeps serving the new work-package rows. The projections stay as they are until
  WP04. Read-contract changes only where a served row's shape changes (FR-024).

Checkpoint G - governance and records

- **T080 - Annotation `policy_metadata` and `authority`** (FR-003): `AnnotationRow` gains the
  optional open `policy_metadata` (writer vocabulary, untyped) and the optional `authority` record
  (the same `AuthorityRecord` as transitions). Both are stored and served as written, project into
  no slot, and are accepted on a terminal WP. Tests: write and read back on a canceled WP; the
  projection is unchanged by them; a malformed `authority` is refused.
- **T023 - Governance** (citing wayfinder `612f2bf`, Appendix "By event_id" and host values): charter
  Language Bindings bullet 1 becomes "The published OpenAPI contracts under `contracts/` are the single
  source of truth for the event contract. Clients are generated from them, or tested against them.";
  bullet 4 becomes "The services are tested against the contracts in their own tests." Bullets 2, 3
  and 5 stay until WP05. New ADR-0012 "Events 13 wire semantics, record order and factual
  projections" (§2, `event_id` record order, F0-F14, host values as sent); ADR-0010 D-4's ordering
  consequence amended to `event_id` order, and its retry text replaced as T069 states (optional key,
  ledger-decided equivalence, no `replayed`); D-8 to host values; ADR index; `charter.yaml`;
  amendment-log row (C-002).
- **T024 - Package notice and fragments**: FR-060's interim banner in `README.md` and the
  `COMPATIBILITY.md` note that the unreleased package no longer describes the service wire.
  Settled by plan.md Q-3: the Operator ruled "Keep it", so add the banner here; WP05 removes it.
  Fragments `docs/changelog/unreleased-service/436-wire-rules-typed-rows.md` (every break, marked
  breaking, including `at_regressed` and the clock-ahead check removed, retry equivalence, `replayed` removed,
  the nested stored-row shape and line, closed fact values and `AuthorityBasis`, and the client refusing
  unknown members) and, if the banner is kept, `docs/changelog/unreleased/436-package-no-longer-wire.md`.
- **T025 - Verification and the compatibility review**: run the commands below and record them.
  Record the charter's compatibility review of every contract change here (NFR-005); an adversarial
  squad with an opposed lens is recommended.

## Acceptance

- FR-023/FR-024/SC-005: the RFC 8785 vectors pass on the JVM and in `:command-cli:nativeTest`;
  duplicate names, non-finite numbers and lone surrogates answer `400 REQUEST_MALFORMED`; a valid
  non-JCS line in a ledger is read.
- FR-001 to FR-003, FR-006, SC-010, C-009: every work-package form is closed, `kind`-discriminated
  by `const` tags (no `discriminator` keyword, no `\p{...}`) and documented; the stored form nests the
  one request definition; an example per form, valid and invalid,
  passes `example_check`; a request with `event_id` is refused; a stored row with and without
  `idempotency_key` validates and round-trips in the generated client.
- FR-008, FR-025, FR-026, SC-004: a `stale_from_lane` refusal over HTTP; a delayed observation
  (earlier `at`) accepted over HTTP; no `at_regressed` in the contract and no clock-ahead check in the
  code, with T068's finding recorded; a ledger whose lines are out of `seq` order folds by `event_id`;
  #438's case (two rows equal under the old key, unequal as JCS) is distinguished.
- FR-037, SC-012: the lost-response retry returns a byte-identical acknowledgement (no `replayed`)
  with the same `event_id`s and appends nothing; a retry after a write cut short appends only the
  remainder; a reused key with a different request answers 422; an unkeyed retry appends again and the
  contract says so; ADR-0010 D-4 amended with FR-037's text.
- FR-038, SC-014: the `TransitionUnitRequest` unit ends the same under normal execution, a lost
  response and an interruption, each retried; no claim member exists on a transition.
- FR-039, SC-013: the work-package tolerance check passes for every open location; closed forms refuse
  unknown members in contract, service and client alike.
- FR-009: torn-tail goldens quarantine to `<ledger>.torn`; a complete unparseable line is untouched.
- FR-027, NFR-004: no sanitizer, no `session_duration_s`, no parity test, no `Py*` class on the write path.
- FR-036, SC-006: `check.sh` passes with an unknown open-enum code and a `null` clear.
- C-002: charter bullets 1 and 4, ADR-0012, ADR-0010 D-4 (record order, retries)/D-8 amended here.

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
