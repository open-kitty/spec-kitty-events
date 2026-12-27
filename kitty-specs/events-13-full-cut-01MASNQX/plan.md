# Implementation Plan: Events 13.0.0, the full cut to Java services

**Branch**: `kitty/mission-events-13-full-cut-01MASNQX` (single-branch topology; lands as one PR to `main`, spec C-004) | **Date**: 2026-12-26 | **Spec**: [spec.md](./spec.md)
**Input**: [spec.md](./spec.md); [research/operator-steer-revision-2.md](./research/operator-steer-revision-2.md) (the Operator's revision-2 corrections, carried out in spec and plan); [research/mission-plan.md](./research/mission-plan.md) (revision 2); [research/interface-proposal.md](./research/interface-proposal.md) (revision 2, with its Appendix rulings; historical, superseded in part); [research/operator-ruling-full-cut.md](./research/operator-ruling-full-cut.md).
**Issue**: open-kitty/spec-kitty-events#436 (closes #436, #438, #440; the contract and service side of #429 and #432).

## Summary

Events 13.0.0 makes the Java services the only Events implementation. The hand-written OpenAPI
contracts under `contracts/` become the single source of truth, and generated clients become the way
consumers reach Events. The Python Events domain package, the upcasters and `java/` are retired.

The plan builds the cut in eight work packages on one branch, which lands as one PR (C-004). Each
WP's commits leave the tree working (NFR-001), so the PR can be reviewed WP by WP. The WP set and
order are `research/mission-plan.md`'s, with one renumbering forced by the tooling (below).

Precedence, when sources disagree: the spec (which carries out the Operator's revision-2 corrections)
wins; then the Appendix rulings of `interface-proposal.md`; then the proposal's body and
`mission-plan.md`. In particular:

- record order is ascending **`event_id`** (Appendix "By event_id"), not `seq` (Q2/Q7);
- the upcasters and `java/` **go** (CloudEvents ruling), although Q3/Q4/Q6 had kept them;
- `MissionNextInvoked` is **retired** (FR-047); there is no 33rd Mission variant;
- the cut lands as **one PR** (C-004), not one PR per WP as `mission-plan.md` "Scope" says;
- stored rows **nest** the request row, `{event_id, idempotency_key?, row}`, closed (FR-006, settled by
  WP01); the history item is that stored form plus `seq` (FR-021, FR-022);
- duplicates: JCS-equal lines fold once, a conflicting identity is reported and marked, never
  resolved by line position (FR-016); history pages by a **full-position cursor** (FR-021), not
  `after=<event_id>`;
- `at` is occurrence time; **`at_regressed` and the clock-ahead check are dropped** (FR-026);
- a retried request is compared as a request, not as a stored row: the stored `row`s under the key
  against the request's rows, as JCS (FR-037); `Idempotency-Key` **stays optional** (Operator, 26 Dec),
  and the acknowledgement carries no `replayed` flag;
- generated clients stay strict, so **additions to a served closed form wait for a major** unless they
  go into a declared open object (Operator, 26 Dec; FR-039, FR-052);
- a claim is recorded only by an annotation (FR-038);
- the methodology Events retires is **not** handed to Core (C-008): "leave every lane-keyed rule
  with Core" is rejected.

## WP numbering

Spec Kitty accepts only `WPnn` ids (`wps.schema.json`: `^WP\d{2}$`), so the plan's WP03a and WP03b
cannot keep their names. The plan's WP03a takes the id **WP03**; the plan's WP03b takes the free id
**WP08**. Every other WP keeps its number, so the spec's references to WP04, WP05 and WP07 still hold.

| Id | Plan name | Title | Size |
|---|---|---|---|
| WP01 | WP01 | Generator and native spike | S-M |
| WP02 | WP02 | Contract home, launch split, lockstep versions, lock-interop retired | M |
| WP03 | WP03a | Wire rules and typed work-package rows | XL |
| WP08 | WP03b | Mission-level rows, one envelope | L |
| WP04 | WP04 | One fold, F0, #440, the read contract, no redaction | L-XL |
| WP05 | WP05 | Python domain package retired; CloudEvents re-homed | L |
| WP06 | WP06 | Documentation and Wayfinder drafts | M |
| WP07 | WP07 | The single `v13.0.0` release line | M |

## Technical Context

**Language/Version**: Java 25 (Temurin 25.0.5 via `scripts/ensure_jdk25.sh`) for the services and `domain-model`; Python 3.12 for development tooling only after WP05 (contract tools, changelog, docs, wheel packing); YAML OpenAPI 3.1 / JSON Schema 2020-12 for the contracts.
**Primary Dependencies**: Gradle (Kotlin DSL) with strict dependency verification; Spring Boot (both services); GraalVM native image; openapi-generator 7.25.0 (Spring stub, Python clients); networknt `json-schema-validator` 3.0.8 (already pinned) and an in-repo RFC 8785 (JCS) writer over the strict Jackson 3 tree, with `io.github.erdtman:java-json-canonicalization:1.1`'s `NumberToJSON` for numbers (both settled by WP01); Cucumber-JVM for `@jvm` scenarios; ArchUnit; PyYAML for `contracts/tools/bundle.py`.
**Storage**: the services' own ledger storage (ADR-0010): `<storage>/<mission_id>/` with the work-package ledger and the Mission ledger, one JCS line each, under the Events-owned ledger lock.
**Testing**: JUnit, ArchUnit, WebMvc contract tests, Cucumber-JVM `@jvm` scenarios, golden ledgers under `service/event-log/src/test/resources/ledger-goldens/` (WP04), native smoke and native tag floors, `PerfBudgets` (NFR-002), the contract tools, `client_smoke` and `scripts/ci/python-client/check.sh` (SC-006). The Python package suite and its conformance gate stay required until WP05 deletes them.
**Target Platform**: linux-x64, linux-arm64, windows-x64 natives and the JVM jar (FR-050). No macOS native and no macOS CI (FR-051, C-007).
**Project Type**: services plus contracts, in one Gradle build (`settings.gradle.kts`).
**Performance Goals**: the read service's NFR-001 (overview over >= 500 Missions) and NFR-004 (connections and appends) budgets in `service/src/test/java/org/speckitty/missionstatus/perf/PerfBudgets.java` keep passing on the JVM and native legs (spec NFR-002). A ceiling moves only on a new measurement.
**Constraints**: spec C-001 to C-008. No compatibility machinery (NFR-004). One representation of each rule (NFR-006). Required check names `acceptance`, `service-gate`, `docs-build` unchanged (C-003). GitHub releases only, never PyPI (C-005).
**Scale/Scope**: about 150 Java main classes across four Gradle service modules, three contract modules, the Python package (`src/spec_kitty_events/`, about 30 modules plus `producer_contract/` and `conformance/`), `java/`, eight workflows.

## Charter Check

*Gate: checked before WP01 and re-checked at each WP's review.*

| Charter rule (`.kittify/charter/charter.md`) | How the plan meets it |
|---|---|
| Deliberate compatibility review of any change to envelopes, payload fields, schema versioning or conformance fixtures | Mandatory for WP02 (versioning), WP03, WP08, WP04 and WP05 (CloudEvents registry). Recorded in the PR, WP by WP. It documents each break; it does not prevent breaks (NFR-005). An adversarial squad with an opposed lens is recommended for WP03, WP08 and WP04. |
| Quality gates: pytest, schema generation checks, mypy `--strict`, the packaged conformance gate, `./gradlew verifyAll` | Kept in force until WP05, which retires the package and amends the gates in the same change (C-002). `verifyAll` stays mandatory throughout. |
| Package Boundary (test-only Core pin), Services ("only allowed coupling") | Amended in WP02, with the lock-interop retirement. |
| Language Bindings | Bullets 1 and 4 amended in WP03; bullets 2, 3 and 5 removed in WP05. |
| Deployment Constraints, Services release-line bullets, Branch Strategy | Amended in WP07, with the release line. |
| Amendment Process | Every amendment cites wayfinder `612f2bf` and the Appendix ruling it carries out, and adds an amendment-log row. |
| Exception Policy / implementers never merge | The PR is opened by the implementer and merged by a maintainer. Tags and the two release settings acts are the Operator's (C-006). |

The charter's Testing and Quality Gates name Python tooling that WP05 removes. WP05 rewrites them; it
does not leave them naming tools that no longer run.

## Architecture after the cut

### Responsibilities

- **Contracts** (`contracts/`) are written by hand and authoritative. They state every row form, wire
  rule, refusal and projection, language-neutrally. Nothing in them points into `src/`.
- **`domain-model`** (Java, framework-free) holds the one implementation of every rule the contracts
  state: the strict line reader (F0), the JCS form, row model, and `LedgerFold` (F0-F14).
- **`event-log`** owns storage: the ledger lock, append and fsync, torn-tail repair, the change feed.
- **`command-cli`** (write service) validates requests against the bundled schemas, checks the
  ledger's own rules (form, identity, continuity), recognises retries by `Idempotency-Key`
  (FR-037), and appends.
- **`mission-status-api`** (read service, `service/`) serves projections and history from `LedgerFold`.
- **`service-launch`** (from #434) is the launch contract both services implement; it is separate
  from the ledger contracts (FR-035).
- **Consumers** use the generated clients (`openkitty-events-{mission-write,mission-status,service-launch}-client`)
  or a custom client tested against the contracts.

Events serves projections, never judgements (FR-015): no Events rule names a state, a row type's
meaning, an actor prefix or a value of Core's vocabulary. The intended division (C-008): Charter
provides authored definitions, governance and authorisation semantics; Core executes those
definitions, evaluates declared guards and interprets recorded facts; Events records, persists and
serves facts and factual projections. What Events retires is not ported into Core; a guarantee
behind it survives only if it is necessary, through definition-driven execution in Charter and Core.
That clarification reached Core S1b-α through the Dispatcher, and Core has settled it (spec C-008):
Core retired the incumbent mechanisms (approval lift, `in_review`-keyed approval and verdict clearing,
lane-name keying, `doing`, the claim sidecar and the rest C-008 lists), keeps one invariant of its own
read from Events' history, and needs nothing new in the Events interface. No WP here changes Core,
and each contract WP's compatibility review checks that none of the retired rules appears in the
Events contract (FR-015).

### Repository layout after WP07

```
contracts/
  _shared/                      shared parameters, responses, schemas (Actor, Problem, open enums)
  mission-write/                ledger write routes only (13.0.0); CHANGELOG.md; examples/ (valid + invalid per form)
  mission-status/               read routes (13.0.0); examples/
  service-launch/               /handshake, /health, /shutdown, endpoint.json schema, LAUNCHER.md   (WP02)
  cloudevents/                  envelope.schema.json, registry (35 entries, $ref to Stored*Row)   (WP05)
  tools/                        bundle, layout/structure/lint/example/enum-pin/breaking/release checks,
                                client_smoke, registry check (citation_check.py removed in WP05)
  versioning-and-compatibility.md   full lockstep: every module carries exactly the release version
  build.gradle                  bundles, javaView, Python clients
service/
  domain-model/                 wire/ (strict I-JSON parser, JCS writer, `at` and ULID forms)
                                ledger/ (LineDecoder -> Row | Unparseable, LedgerFold F0-F14, fact reader)
  event-log/                    ledger storage, lock, append, TornTailRepair (§3.7), change feed
                                src/test/resources/ledger-goldens/   (WP04)
  command-cli/                  write service: schema validation, write checks, routes
  service-launcher/             launch module from #434
  src/                          read service (mission-status-api): projections, history, /missions, /events
scripts/                        changelog.py, docs*, schema_pages.py, release/python-client-wheel.py,
                                release_protection_audit, ci/python-client/, verify_all.sh, ensure_jdk25.sh
tests/                          tooling tests only (changelog, docs, workflows, contract tools)
pyproject.toml                  tooling only; no package
.github/workflows/              acceptance (Gradle acceptance, same check name), ci, service, service-release (v*),
                                docs-site, sonar (Java only), release-protection-audit, pr-pause-ci
```

Gone after the cut: `src/spec_kitty_events/`, `java/`, `contracts/lane-vocabulary.md`,
`contracts/total-order.md`, `service/core-pin.json`, `publish-release.yml`, the schema generators,
`scripts/conformance/`, `scripts/generate_upcast_corpus.py`, the redaction package, every `Py*` class,
`WriteFold`, `StatusReducer`, `ReferencedFold`, `EventOrdering`, `CanonicalKey`, `StatusRowShape`,
`StatusRowSanitizer`, `PythonJson`, `PythonFloatRepr`.

### Data flow

1. **Write.** Request -> edge filters -> strict I-JSON parse (`400 REQUEST_MALFORMED` on duplicate
   names, non-finite numbers, unpaired surrogates) -> JSON Schema validation against the bundled
   `mission-write` component -> identity checks -> lock -> `LineDecoder` over the ledger
   (`409 LEDGER_UNPARSEABLE` on a complete unparseable line) -> a held `Idempotency-Key`? the
   stored `row`s under it are compared as JCS with the request's rows: equal, the first ids and no
   append; a strict prefix, only the remainder is appended (a write cut short); otherwise
   `422 IDEMPOTENCY_KEY_REUSED` (FR-037; an unkeyed write is never a retry) -> `LedgerFold` in `event_id` order -> continuity (`stale_from_lane`;
   no `at` check, FR-026) -> mint `event_id` -> JCS line of the stored row `{event_id, idempotency_key?, row}` + `\n`
   -> append, fsync -> ack `{event_ids}`. Any other
   exception is `500 SERVICE_FAULT` (#440).
2. **Read.** `LineDecoder` (`409 ledger_unparseable`) -> `LedgerFold` -> `WorkPackageState`,
   `MissionOverview` (conflicting identities marked, FR-016), history pages in `event_id` then `seq`
   order with a full-position cursor (FR-021). No redaction. Any other exception is `500`.

## Implementation Concern Map

| IC | Concern | WP |
|---|---|---|
| IC-01 | A maintainable generated client for Core's actual needs, with the interface simplified where appropriate; one authoritative request/stored-row shape; tolerance agreement; the transition-plus-claim unit under normal execution, interruption and retry; schema validator and JCS in native images | WP01 |
| IC-02 | `contracts/` the only contract home; Gradle packages bundles from it | WP02 |
| IC-03 | Launch split into `contracts/service-launch/` and its client wheel | WP02 |
| IC-04 | Full-lockstep contract versions and the tools that enforce them | WP02 |
| IC-05 | Lock-interop retired, with ADR-0002 D4 and the charter's coupling exceptions amended | WP02 |
| IC-06 | Wire rules (§2): strict I-JSON, JCS lines, `at`, ULIDs, host values served as sent, nullability | WP03 |
| IC-07 | Typed work-package rows (§3.0, §3.2, §3.5, §3.6 #429), one definition per request and stored row, claims only in annotations, and schema validation at the edge | WP03 |
| IC-08 | Write continuity in `event_id` order, `at` as occurrence time (no time refusals), #438 closed; idempotent retry (FR-037); status-log repair (§3.7) | WP03 |
| IC-09 | Mission-level rows: one envelope, 32 variants, #432, `MissionLedgerLine` in both services (§3.4) | WP08 |
| IC-10 | One fold `LedgerFold` (F0-F14), duplicates independent of line order (FR-016), F12 tightened, the fact reader as a result | WP04 |
| IC-11 | F0 and #440: one unparseable-line rule on both sides; defects answer 500 | WP04 |
| IC-12 | Read contract 13.0.0 (§4.2 to §4.5) with the full-position cursor, and redaction retired | WP04 |
| IC-13 | Golden ledgers and request examples replace the Python corpora | WP04 |
| IC-14 | Python domain package, upcasters and `java/` retired; workflows and gates moved to Gradle | WP05 |
| IC-15 | CloudEvents re-homed to `contracts/cloudevents/` with the registry check | WP05 |
| IC-16 | Governance: charter, ADR-0001/-0002/-0003/-0004/-0010/-0011, new ADR-0012 | WP02, WP03, WP04, WP05, WP07 |
| IC-17 | `COMPATIBILITY.md`, guides, "do not publish ledgers", Wayfinder drafts, the Charter/Core/Events division for retired mechanisms | WP06 |
| IC-19 | OpenAPI, Java and generated clients agree on the supported unknown values (FR-039) | WP01, WP03, WP08, WP04 |
| IC-18 | The single `v*` release line, assets, changelog collect | WP07 |

## Sequence

```
WP01 (spike) --+
               +--> WP03 (wire + WP rows) --> WP08 (Mission rows) --> WP04 (one fold + read) --> WP09 (13.0.0 additions) --> WP05 (retire Python) --> WP06 (docs) --> WP07 (release)
WP02 (home) ---+
   ^ #434 landed on main and in the branch's base
```

- **Status (27 Dec):** WP01, WP02, WP03, WP08 and WP04 are done; WP09 is next. WP09 was added on 27 Dec for the Operator's rulings Q-8 to Q-11 (spec, "Operator questions").
- **Critical path:** WP01 -> WP03 -> WP08 -> WP04 -> WP09 -> WP05 -> WP06 -> WP07. WP06 sits on it because
  WP07 needs the documented breaks before an rc is tagged.
- **In parallel:** WP02 beside WP01 only.
- **One change from `mission-plan.md`: WP08 (its WP03b) runs before WP04, not beside it.** Two
  reasons. WP04's Mission history (§4.3) serves `StoredMissionRow`, which WP08 defines; and both
  write the same files (the `mission-status` contract, its CHANGELOG under the lockstep heading,
  `MissionLedgerLine`'s readers in the read service). Spec Kitty refuses overlapping files between
  WPs with no dependency path, and on one branch the parallelism would only have been nominal. WP08
  still does not depend on anything WP04 introduces, as the plan requires, and WP04 remains the WP
  after which the branch carries the complete interface. The cost is WP08 (L) on the critical path.
- **External precondition:** #434 (the read launcher) lands on `main` unchanged, and the Mission
  branch is rebased onto it, before WP02 starts. Today #434 exists only as a local branch
  (`issue-434-read-service-launcher`, `e96ef18f`); see "Open questions".

## Work packages

Each section names the concern map rows, the files, the spec requirements and the verification.
`tasks/WPnn-*.md` holds the subtasks and the exact commands.

### WP01: generator and native spike (S-M) - done

- **Status: done (26 Dec).** The findings note is `research/spike-findings.md`; its outcomes and the
  Operator's two rulings that followed are carried into the spec ("WP01 outcomes and the rulings of
  26 Dec") and into the WP03, WP04 and WP08 prompts. Next: WP02 (precondition #434, Q-2), then WP03.

- **Objective:** establish a maintainable generated client that satisfies Core's actual needs at
  openapi-generator 7.25.0, before WP03 depends on it. It is not a demonstration that the generator
  can accommodate elaborate schema constructions: where a simpler interface serves the consumer, the
  spike simplifies it (FR-036; the 32-way Mission `oneOf`, the `fact_type` selection and the
  stored-row composition are all open to simplification).
- **Does:** tries the candidate shapes (the 32 Mission variants, the 3-way `kind`, the `fact_type`
  payload, the string-or-object `Actor`, open enums through a `model_enum.mustache` `_missing_`
  override, absent versus `null` through `model_fields_set`, `type: [X, 'null']`, the hoisting model
  view with the `REMOVE_ANYOF_ONEOF...` normalizer removed, the lookup flag on and off) and keeps the
  simplest that meets the need. **Stored rows:** a closed request schema extended by `allOf` refuses
  `event_id`, so the spike finds one authoritative definition serving request and stored row and
  exercises both (FR-006, SC-010). **Retry and claim:** through the generated client, a
  transition-plus-claim unit under normal execution, a lost response and an interruption, each
  retried with the same `Idempotency-Key`, against a throwaway service stub or the real write
  service (FR-037, FR-038, SC-012, SC-014). **Tolerance:** for each open enum and open object, the
  contract marking, a JVM validator and the generated client agree (FR-039). On the JVM: the Spring
  stub from the same bundle, a JSON Schema 2020-12 validator on the JVM and in a native image, a JCS
  writer against the RFC 8785 vectors.
- **Leaves:** a findings note in the Mission's `research/`, which settles the schema style and any
  simplification, the `fact_type` mechanism, the request/stored-row shape, the lookup flag, the
  validator library and the JCS implementation (library or in-repo), the tolerance list, the
  retry-and-claim findings WP03 builds on, and the Python fallback if one was needed. Spike code
  stays on a throwaway branch; nothing of it is committed to the Mission branch.
- **Spec:** FR-006, FR-036, FR-037, FR-038, FR-039, NFR-003, SC-005, SC-006, SC-010, SC-012 to SC-014
  (first evidence; the WPs that build the forms meet them).
- **Verification:** the note records each case's generated client round-trip, both forms of each
  row, the retry-and-claim journeys and the native-image run, with the commands used. The Mission
  branch's checks are unaffected.

### WP02: contract home, launch split, lockstep, lock-interop retired (M)

- **Does:** IC-02 to IC-05 and the WP02 part of IC-16, as `mission-plan.md` WP02 states them.
  Java reads into the package tree stay until the WP that replaces them (nothing moved only to be
  deleted). `contracts/service-launch/` takes `/handshake`, `/health`, `/shutdown`, `endpoint.json`
  and one `LAUNCHER.md` merged from the write service's and #434's; `mission-write` loses those
  routes; a third client wheel; `service.yml` path filters. Every module's `info.version` becomes
  `13.0.0-SNAPSHOT`; `versioning-and-compatibility.md`, `breaking_check` and `release_check` state and
  enforce lockstep and FR-039's "adds only in a major" rule (an added member of a closed form is breaking). Lock-interop goes (job, `detect` step, `core-pin.json`, `PythonPeer`,
  `LockInteropSpikeTest`); `LedgerLockProcessTest` and `LedgerLockPeer` stay; `service-gate` stays
  green. ADR-0002 D4 and charter `:68`, `:90` amended.
- **Spec:** FR-035, FR-042, FR-052, NFR-001, C-002, C-003.
- **Verification:** `scripts/verify_all.sh -q --offline`; contract tools over three modules; the
  three-wheel `check.sh` run; `make lint`; Python gates; site validate (the ADR and charter change).

### WP03: wire rules and typed work-package rows (XL)

- **Does:** IC-06 to IC-08 and the WP03 part of IC-16, as `mission-plan.md` WP03a states them, with
  the generator changes WP01 settled. The write side replaces `StatusRowShape`, `StatusRowSanitizer`,
  `PythonJson`, `PythonFloatRepr` and write-side `PyIsoDateTime` with schema validation, the strict
  parser and the JCS writer (in `domain-model`'s `wire` package, so the read side shares them).
  The work-package rows use WP01's nested stored form (`StoredWorkPackageRow = {event_id,
  idempotency_key?, row}`, FR-006) and C-009's schema style; facts carry a nested `fact_type`
  `oneOf` with `definition` in `ProgressionOutcomeFact` (FR-032); the Python client follows WP01's
  generator settings (FR-036); a claim exists only in an annotation, sent as
  `TransitionUnitRequest {transition, annotation?}` (FR-038). `WriteFold` folds in `event_id` order, folding JCS-equal duplicates once and
  never choosing among conflicting ones by position (FR-016; WP04 completes it in `LedgerFold`);
  `CanonicalKey` leaves the write side (#438). `at` is occurrence time: no `at_regressed`, no
  clock-ahead check, and WP03 confirms no guarantee needs either (FR-026). Retries follow FR-037 (optional key; equal,
  prefix or 422, decided from the ledger; no `replayed`), including a write cut short, with ADR-0010
  D-4 amended with FR-037's text. `TornTailRepair` follows §3.7 with Java-only goldens. **The read side's line decoder
  changes in the same WP**, so the read routes keep serving the new rows; its projections stay until
  WP04. The Mission ledger is untouched. The parity tests are deleted. Charter Language Bindings
  bullets 1 and 4, new ADR-0012, ADR-0010 D-4 and D-8 (host values).
- **Spec:** FR-001 to FR-003, FR-006 to FR-009, FR-023 to FR-029 (work-package side), FR-032 (fact
  payloads), FR-036, FR-037 to FR-039 (work-package side), FR-046 (parity tests, `EVENTS_12_LOG`),
  FR-060 (interim banner, see Q-3), NFR-001, NFR-003, NFR-004, NFR-005, SC-010, SC-012 to SC-014
  (work-package side), C-002.
- **Internal order** (commit checkpoints that each leave the tree working): (1) wire layer and its
  tests; (2) contract rows and generator view; (3) write edge onto schema validation, parity and
  sanitizer deleted; (4) `event_id`-order continuity, time as occurrence (no time refusal), #438,
  idempotent retry and the transition-plus-claim unit; (5) §3.7 repair; (6) read decoder;
  (7) governance and changelog fragments.
- **Verification:** `verify_all.sh`; JCS RFC 8785 vectors on the JVM and in the command-cli native
  test; contract tools with `breaking_check` reporting the documented breaks; `check.sh` with an
  unknown open-enum code and a `null` clear (SC-006); both forms of each work-package row (SC-010);
  a delayed observation accepted over HTTP (SC-004); the lost-response retry, a reused key and the
  interrupted transition-plus-claim unit against the running write service (SC-012, SC-014); the
  tolerance agreement for the work-package enums and open objects (SC-013); `make lint`; Python
  gates (the remaining package suite still passes); site validate.

### WP08: Mission-level rows (L; plan WP03b)

- **Does:** IC-09, as `mission-plan.md` WP03b states it, plus the Mission history route (§4.3) so
  that WP04 and WP08 stay independent: one envelope, a discriminated `oneOf` on `event_type` over 32
  variants (29 kept, including the 10 with no writer, plus the three Retrospective rows),
  `StoredMissionRow`, #432's `FollowUpRecorded` as a discriminated `oneOf`, payloads hand-written from
  the 29 legacy `payload` members. `MissionRowForm` validates against the bundle; `domain-model`'s
  registry and legacy-form reads end; `MissionLedgerLine` reads the one envelope in both services, so
  the read service's existing Mission history keeps serving the Mission ledger (its re-specification
  to `StoredMissionRow` with filters is WP04's §4.3). `MissionNextInvoked` is refused as an unknown
  `event_type` (FR-047). The envelope's shape is the one WP01 settled (FR-004, FR-036);
  `StoredMissionRow` comes from the same definition as the request (FR-006); the Mission route meets
  FR-037's retry rule; the Mission-level open enums and open objects meet FR-039.
- **Spec:** FR-004, FR-005, FR-006 (Mission), FR-007, FR-033, FR-037 and FR-039 (Mission side),
  FR-045, FR-047, NFR-001, NFR-005, SC-010, SC-012, SC-013 (Mission side).
- **Verification:** as WP03, plus a valid and an invalid example per variant through
  `example_check`, both forms of a Mission row (SC-010), the lost-response retry on the Mission route
  (SC-012), and `@jvm` scenarios for the Mission route.

### WP04: one fold, F0, #440, the read contract, no redaction (L-XL)

- **Does:** IC-10 to IC-13 and the WP04 part of IC-16, as `mission-plan.md` WP04 states it.
  `LedgerFold` in `domain-model` implements F0-F14 in `event_id` order, with FR-016's duplicate
  rule (JCS-equal lines fold once; a conflicting identity folds no line, is reported and is marked in
  the affected projection), and serves the write service's continuity and every read projection; `FactFold`'s rules and
  `OperationalFactReader` re-homed into it, the latter returning a result; F12 tightened. `WriteFold`,
  `StatusReducer`, `ReferencedFold`, `EventOrdering`, `CanonicalKey`, `PyText` and the remaining `Py*`
  deleted. One `LineDecoder`: write `409 LEDGER_UNPARSEABLE`, read `409 ledger_unparseable`. #440:
  `WriteFold.fold`'s catch-all goes; any other exception is `500 SERVICE_FAULT` / `500`.
  `mission-status` 13.0.0: §4.2 and §4.3 paged by a cursor naming the last row's full position
  (`event_id` and `seq`), so a page boundary inside a run of duplicates loses nothing (FR-021,
  FR-022); §4.3's Mission history of `StoredMissionRow` with repeatable `eventType` and `order`
  (status-ledger rows no longer merged in); §4.4 with the conflict marker and claim slots from
  annotations only (FR-038); §4.5; open refusal enums agreed with the services and clients (FR-039). Redaction deleted; ADR-0010 D-8
  "no redaction; do not publish ledgers". Golden ledgers (the list in `mission-plan.md` WP04) and
  request examples replace the corpora.
- **Spec:** FR-010 to FR-016, FR-020 to FR-022, FR-027 (read side), FR-029, FR-030, FR-038 and FR-039
  (read side), FR-043, NFR-001, NFR-002, NFR-005, NFR-006, SC-003, SC-004, SC-011, SC-013 (read side),
  SC-014 (read side).
- **Verification:** `verify_all.sh` (goldens, WebMvc, `@jvm`, `PerfBudgets`); the read native
  `nativeTest` and `nativeSmoke` with the new golden requests; contract tools; `check.sh`; an
  injected defect answers 500 on both sides; paging across split duplicates and permuted-line
  goldens (SC-011); `make lint`; Python gates; site validate.

### WP05: Python domain package retired; CloudEvents re-homed (L)

- **Does:** IC-14, IC-15 and the WP05 part of IC-16, as `mission-plan.md` WP05 states it. The
  registry moves to `contracts/cloudevents/` at the moment the package copy is deleted, so `main`
  never holds two. `acceptance.yml` runs Gradle acceptance under the same check name; `ci.yml`,
  `sonar.yml`, `docs-site.yml` and `schema_pages.py` move to the contracts; `publish-release.yml`
  deleted. Charter bindings, Package Boundary, Policy Summary and `charter.yaml`; ADR-0001 amended;
  ADR-0004's package line superseded; ADR-0011 status; `CLAUDE.md`/`AGENTS.md` command tables.
- **Spec:** FR-031, FR-034, FR-040, FR-041, FR-044, FR-046, NFR-001, NFR-004, NFR-005, NFR-006,
  SC-002, SC-005 (registry), C-002, C-003.
- **Verification:** `verify_all.sh` with the registry check (35 entries); contract tools without
  `citation_check`; `check.sh`; `make lint` (tooling only); the tooling tests; site validate;
  `grep -rn spec_kitty_events contracts/ service/ .github/` finds nothing (SC-002). The Python gates
  are gone; the WP records that the conformance gate retires here.

### WP06: documentation and Wayfinder drafts (M)

- **Does:** IC-17, as `mission-plan.md` WP06 states it. `COMPATIBILITY.md` lists every break of
  FR-060 with its reason; python-client guide rewritten; `contracts/README.md`; "do not publish
  event ledgers" in the user guide; consumer guidance for Missions in flight (FR-061); draft Wayfinder
  notes in the Mission's `research/` for Wayfinder's lander. Where the docs describe a mechanism
  Events retires (approval lifts, review-state behaviour, approval bounds and evidence windows, claim
  sidecars and special transition rules, cancellation and review-independence assumptions), they say
  it is retired from Events and is not ported into Core, and state the Charter/Core/Events division
  (C-008, FR-015).
- **Spec:** FR-015 (docs), FR-060, FR-061, FR-062, SC-009, C-008.
- **Verification:** `cd site && npm run validate`; `make lint` (docs index, schema pages,
  changelog); `tests/test_compatibility_doc.py` if kept as tooling, else its WP06 replacement.

### WP07: the single `v13.0.0` release line (M)

- **Does:** IC-18 and the WP07 part of IC-16, as `mission-plan.md` WP07 states it: `service-release.yml`
  owns `v*` and publishes the three natives, the jar, three bundles and three wheels with sha256 and
  provenance; `tests/test_service_workflows.py` checks that only it owns `v*`;
  `release-protection-expected.json` and the audit expect `v*`; `scripts/changelog.py collect` folds
  both fragment folders into one 13.0.0 section; ADR-0004 and the `service-v*` part of ADR-0003
  superseded; charter Services, Deployment Constraints, Branch Strategy, `charter.yaml`, amendment
  log. The Operator's two settings acts (C-006) are neither prepared nor applied.
- **Spec:** FR-050 to FR-053, SC-007, SC-008, C-005, C-006, C-007.
- **Verification:** the workflow tests; `release_check` and `scripts/changelog.py check`/`guard`;
  `verify_all.sh`; a dry run of the release asset assembly from the `gradle` job's outputs;
  `make lint`; site validate. Tagging is the Operator's act and is outside the WP (see Q-1).

## Verification reference

Every WP runs the commands its prompt lists, records them with their results and what they leave
unverified (CLAUDE.md, §6 as extended by #326), and does not run a whole-repo suite for the PR
(`ci.yml`'s `suite` does). The building blocks:

| Id | Command | Until |
|---|---|---|
| V-GRADLE | `scripts/verify_all.sh -q --offline` (it writes the bundle with `contracts/tools/bundle.py --bundle-only` into a temporary directory and exports `CONTRACT_BUNDLE` and `CONTRACT_BUNDLE_SHA256` itself) | always |
| V-GRADLE-BY-HAND | `out=$(mktemp -d); uv run --frozen python contracts/tools/bundle.py --root contracts --out "$out" --module mission-status --bundle-only; export CONTRACT_BUNDLE="$out/bundle/mission-status/openapi.yaml" CONTRACT_BUNDLE_SHA256=$(sha256sum "$CONTRACT_BUNDLE" \| cut -d' ' -f1); ./gradlew --offline <tasks>` (JDK from `scripts/ensure_jdk25.sh`) | always |
| V-CONTRACT | `uv run --frozen python contracts/tools/<tool>.py --root contracts` for `layout_check`, `structure_check`, `lint_check`, `example_check`, `enum_pin_check`, `provisional_check`, `breaking_check`, `run_negative_cases`, `codeowners_check`, and `citation_check` until WP05; plus the contract-tool unit tests (`uv run pytest tests -k "contract or breaking_check" --no-cov -q`) | always |
| V-CLIENT | build the jars and wheels as `service.yml`'s `gradle` job does (`:mission-status-api:bootJar`, `:command-cli:bootJar`, `:contracts:pythonClient_<module>`, `scripts/release/python-client-wheel.py pack`), then `scripts/ci/python-client/check.sh <status-jar> <write-jar> <wheel-dir>` | always |
| V-NATIVE | `./gradlew --offline :command-cli:nativeCompile :command-cli:nativeTest` and `:mission-status-api:nativeCompile :mission-status-api:nativeTest :mission-status-api:nativeSmoke` when a WP changes code that runs in the image; record if the local machine cannot build natives and leave it to `service.yml` | always |
| V-LINT | `make lint` | always |
| V-SITE | `cd site && npm run validate` | always |
| V-PY | `uv run pytest --pyargs spec_kitty_events.conformance`, `make test-fast` (blast radius), `uv run mypy src/spec_kitty_events --strict`, `pytest tests/scenarios --no-cov` | until WP05 |
| V-CHANGELOG | `uv run python scripts/changelog.py check && uv run python scripts/changelog.py guard` (part of V-LINT) | always |

## Governance amendments, by WP

| WP | Amendment |
|---|---|
| WP02 | ADR-0002 D4 (no test-time coupling to Core); charter Package Boundary test-only exception (`:68`) and Services coupling bullet (`:90`); amendment-log row |
| WP03 | Charter Language Bindings bullets 1 and 4 (final wording in `mission-plan.md` WP03a); new ADR-0012 "Events 13 wire semantics, record order and factual projections" (including `at` as occurrence time and `event_id` as recording order); ADR-0010 D-4 (`event_id` record order; retried-request equivalence and a write cut short, with FR-037's proposed text; the optional key; no `replayed`), D-8 (host values) |
| WP04 | ADR-0010 D-8 "no redaction; do not publish ledgers"; ADR-0012 gains the duplicate rule (FR-016) and the full-position cursor |
| WP05 | Charter Language Bindings bullets 2, 3, 5 removed; Package Boundary; Policy Summary (Languages/Frameworks, Testing, Quality Gates); `charter.yaml`; ADR-0001 amended; ADR-0004 package line superseded; ADR-0011 status; `CLAUDE.md`/`AGENTS.md` command tables |
| WP07 | ADR-0004 superseded; ADR-0003's `service-v*` part superseded; charter Services (`:86-91`), Deployment Constraints (`:46`), Branch Strategy (`:26`), `charter.yaml`, amendment log |

Each cites wayfinder `612f2bf` (`docs/context/architect-ruling-2026-12-26-events-full-cut.md`) and the
Appendix ruling it carries out. Line numbers are at `ba656773`; the implementer re-reads them.

## Changelog fragments

One fragment per line a WP ships on, named `docs/changelog/unreleased/436-<slug>.md` (package line,
until WP05 removes the package) or `docs/changelog/unreleased-service/436-<slug>.md` (services and
contracts). Each WP owns its own fragment files. Nothing is written into `[Unreleased]` by hand;
WP07's `collect` folds them.

## Risks

`research/mission-plan.md` "Risks" 1 to 9 stand, with their mitigations. Two change with C-004:

- **Risk 7 (the WP03-WP05 window)** no longer exists on `main`: `main` moves from the 12.x package
  to the cut in one merge. It exists only inside the branch. See Q-3.
- **Review load (Risk 9)** concentrates in one PR. The PR description indexes the review WP by WP,
  and each WP's compatibility review is recorded under its own heading.

Two are added:

- **An interrupted keyed write** may leave part of a unit durable before the retry. FR-037 and SC-014
  require the retry to end with each row exactly once. WP01 settled the mechanism (an all-or-nothing
  append alone is not enough): the retry completes the unit from the ledger, appending only the
  missing rows. WP03 implements it against the running service and amends ADR-0010 D-4, whose current
  text answers a write cut short with 422. A write without a key has no such protection; the key
  stays optional (Operator, 26 Dec).
- **Shared files across sequential WPs.** The charter, ADR-0010, `service.yml`, the contract
  CHANGELOGs and `contracts/build.gradle` are edited by several WPs in turn. Each WP edits them in its
  own commits on top of the previous WP's; only WP01 and WP02 run side by side, and WP01 commits
  nothing but its findings note.

## Open questions

Brought back to the coordinator; none is decided here.

- **Q-1: settled.** The Operator ruled on 26 Dec, first-hand: "Machinery in cut PR". The cut PR carries WP07's release machinery (`v*` ownership, assets, audit expectations, governance, the `collect` tooling change), with versions left at `13.0.0-SNAPSHOT`. Each tag then gets a small release PR that sets the version and runs `collect`: one for rc.1, one for the final release.
- **Q-2: #434.** It lands as its own PR before WP02. The coordinator pushes it after its rework, and the Mission branch is rebased onto it.
- **Q-3: settled.** The Operator ruled on 26 Dec, first-hand: "Keep it". The interim banner of FR-060 is added in WP03 (T024) and removed in WP05.
