# Feature Specification: Events 13.0.0, the full cut to Java services

**Mission**: `events-13-full-cut-01MASNQX` (id `01MASNQX8HTZ3HNM7NVWRRWZ2J`)
**Issue**: open-kitty/spec-kitty-events#436
**Mission branch**: `kitty/mission-events-13-full-cut-01MASNQX` (target `main`)
**Created**: 2026-12-26
**Status**: Draft
**Input**: the Operator's full-cut ruling of 26 December 2026 (`research/operator-ruling-full-cut.md`, verbatim), which binds this whole specification.

## Context

### Purpose

Events 13.0.0 makes the Java services the sole Events implementation, the published OpenAPI contracts the authoritative interfaces, and generated clients the way consumers reach Events. It retires the Python Events domain package. The end state is **Core actually consuming the services**, "not an architectural declaration accompanying another release of the incumbent implementation" (ruling §5).

### What "full cut" means

- **One implementation.** Every rule the contracts state (row forms, wire semantics, the fold, the projections) is implemented once, in Java. No second implementation is kept in step by parity tests (ADR-0011, Context; #438 is the drift that parity missed).
- **One source of truth.** The contracts under `contracts/` are written by hand and are authoritative. No schema is generated from Pydantic models, and nothing in the contracts points into `src/spec_kitty_events/`.
- **No compatibility architecture.** "Backwards compatibility is explicitly not an objective of this reconstruction" (ruling §4). Breaking changes are documented honestly; earlier releases and git history preserve the old system "without preserving its authority".
- **Projections, not judgement.** Events records, persists and retrieves operational facts and serves factual projections of them: recorded current state, claims, recorded reviews, annotations and progression history. It never decides methodology, whether a review is required, legality, or whether evidence satisfies an undertaking (ruling §2; Wayfinder record below).
- **Quality is not traded for speed.** "Reduce unnecessary scope, not engineering quality. … We are prepared to accept breaking changes. We are not prepared to accept broken software." (ruling, Clarification.)

### Governing sources

| Source | Where | Standing |
|---|---|---|
| The Operator's full-cut ruling | `research/operator-ruling-full-cut.md` | Binds the spec. |
| The Operator's rulings of 26 Dec on the open questions and after the opposed review | `research/interface-proposal.md`, Appendix | Supersede the proposal's body where they differ. Where the Appendix itself records a later ruling, the later one wins: record order is **`event_id`** ("By event_id"), not `seq` (Q2/Q7); the upcasters and `java/` **go** (CloudEvents ruling), although Q3/Q4/Q6 kept them. |
| The reviewed interface design, revision 2 | `research/interface-proposal.md` (§n below) | The design this spec requires; detail stays there. |
| The work packages, order, risks and governance | `research/mission-plan.md` (revision 2) | The plan phase builds on it. |
| Core's demonstrated needs | `research/core-projection-needs.md`, `research/core-events-consumption-map.md` | The consumer evidence for every requirement. |
| ADR-0011 | `docs/adr/0011-events-becomes-java-only.md` | Accepted; its open points are closed by this Mission. |
| Wayfinder record "Events 13.0.0 as a full architectural cut" | `docs/context/architect-ruling-2026-12-26-events-full-cut.md` at wayfinder `612f2bf` (wayfinder#169) | Architect's direction, including "Projections, not judgement". |
| Core S1b-α's answers, relayed by the coordinator on 26 Dec | this spec, "Dependencies on Core S1b-α" | Settle the two Core items the proposal left open. |

### Issues this Mission closes or folds in

#436 (this Mission), #438 (canonical key), #440 (defects are not refusals), and the contract and service side of #429 (authority record) and #432 (`FollowUpRecorded`). It uses #434 (read launcher) unchanged.

## Scope

**In scope**
- The three ledger contracts (`mission-write`, `mission-status`, new `service-launch`) and the CloudEvents convention, all under `contracts/`, re-specified language-neutrally and typed.
- The Java services and `domain-model` implementing them: one fold, one line reader, schema validation, a JCS writer.
- Retiring the Python Events domain package, the upcasters, `java/`, and the machinery listed in FR-040–FR-046.
- Governance amendments (charter, ADR-0001, -0002, -0003, -0004, -0010, -0011, new ADR-0012), each in the change that retires what it governs.
- Documentation of every break (`COMPATIBILITY.md`, guides) and draft Wayfinder notes.
- The single `v13.0.0` release line, through rcs, with Core integrating an rc.

**Out of scope**
- Core's own changes (S1b-α owns them; listed under Dependencies as coordination, not prescription).
- New feature work on the kept enablers (FR-030–FR-032).
- The Mission ledger in the change feed (#425, unchanged).
- The two release settings acts (C-006), which the Operator performs.
- Everything under "Non-goals".

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Core writes and reads a work package through generated clients (P1)

1. **Given** a running write service, **When** Core sends a transition unit (`kind: transition`) and a claim annotation in one unit, **Then** both are appended as JCS lines with service-minted `event_id`s and acknowledged.
2. **Given** that ledger, **When** Core reads `WorkPackageState`, **Then** it gets `state`, `lastTransition` (full actor, `reason`, `reasonSource`, `authority`), `forceCount`, `reviewResult` with provenance, the slots including `implementer`, `subtasks`, `review`, `factCount` and `anomalyCount`.
3. **When** Core reads the work package's history, **Then** every non-blank line is served typed and unredacted, in `event_id` order, each with its `seq`, paged by `after=<event_id>`.

### User Story 2 - Stale and regressed writes are refused with named codes (P1)

1. **Given** a work package holding `in_progress`, **When** a transition from `planned` arrives, **Then** `409 TRANSITION_REJECTED`, reason `stale_from_lane`; nothing is appended.
2. **When** a transition's `at` is earlier, as an instant, than the last applied transition's, **Then** `409 TRANSITION_REJECTED`, reason `at_regressed`.
3. **Given** a ledger with a complete unparseable line, **Then** a write answers `409 LEDGER_UNPARSEABLE` and a read answers `409 ledger_unparseable`.
4. **Given** a programming defect during a fold, **Then** the answer is `500 SERVICE_FAULT` on a write and `500` on a read, never `409`.

### User Story 3 - Mission-level history for Core's own folds (P1)

1. **Given** a Mission's rows (lifecycle, decision, `mission_next`, Retrospective), **When** Core reads `/missions/{id}/history?eventType=…&order=desc&limit=1`, **Then** it gets the latest matching `StoredMissionRow`, typed by its `event_type` variant.
2. Core folds the decision index and run replay itself over the ordered rows; Events serves no such state.

### User Story 4 - A ledger survives git rewrites (P2)

1. **Given** a ledger whose lines were reordered by a merge, pull or reset, **Then** the projections are unchanged, because the record order is `event_id`.
2. **Given** two lines with one `event_id`, **Then** the lower-`seq` line folds, history serves both, and a disagreeing duplicate is reported `duplicate_event_id_disagrees`.

### User Story 5 - Core integrates an rc (P1)

1. **Given** `v13.0.0-rc.N` on GitHub, **When** Core 4.0 pins its client wheels and runs its suite against the rc services, **Then** Core no longer imports `spec_kitty_events`, and the rc either becomes `v13.0.0` or yields fixes in a further rc.

### Edge Cases

- A line valid as JSON but not in JCS form (hand-edited) is read, not refused.
- A torn last line counts as not yet written; `status-log-repairs` quarantines it (§3.7).
- A work package with only annotations or facts has `state: null`.
- A fact with an unknown `fact_type` or closed value is served as written and reported once; never fatal (F13).
- An Events 12 row is an unparseable line; there is no `EVENTS_12_LOG` path.
- A Mission without a ledger: the write service still creates the ledger on a first write (ADR-0010 D-4, #418); Core refuses such Missions itself (`MISSION_LEDGER_NOT_FOUND`, ADR-0010 D-6 as reworded).

## Requirements *(mandatory)*

The "Source" column traces each requirement to a consumer need (Core inventory, `core-projection-needs.md` §n) or a ruling. "R" is the full-cut ruling; "App." the proposal's Appendix.

### Functional Requirements

**Typed write forms** (`contracts/mission-write`, 13.0.0; proposal §3)

| ID | Requirement | Source |
|---|---|---|
| FR-001 | Every object Events defines is closed (`additionalProperties: false`). Only the named open objects (`x-open: writer-vocabulary`, §3.0) hold a writer's vocabulary, and their members are stored and served as sent. | R §3; Core needs §2 |
| FR-002 | Every work-package row carries `kind` (`transition`, `annotation`, `operational_fact`) and is a discriminated `oneOf` on it. `TransitionRow` gains `reason_source` and `authority` (#429: `AuthorityRecord {kind, basis: asserted\|verified, source}`, `source` a URI iff `verified`); `Actor` is a handle string or a closed `ActorRecord`; `policy_metadata` is open and `WpWindow` leaves the contract; `mission_slug`/`feature_slug` are removed. | §3.2, §3.6; Core needs §1(a), §2 |
| FR-003 | `AnnotationDelta`: an absent member means no change, `null` clears the slot; it gains `implementer`; `shell_pid` is an integer; `tracker_refs`, `tracker_refs_replace` and `release_runtime_claim` are retired. A claim is the claim triple sent in an annotation; a release sends them as `null`. | §3.2; Core needs §1(a) |
| FR-004 | Mission-level rows use one envelope: a discriminated `oneOf` on `event_type` over **32 variants** (29 kept types including the 10 with no writer, plus `RetrospectiveCaptured`, `RetrospectiveCaptureFailed`, `RetrospectiveSkipped`). Payloads are hand-written from the 29 legacy `payload` members; envelope members `aggregate_*`, `project_*`, `schema_version`, `row_version` are removed. Position checks (`stale_from_step`) are unchanged. | §3.4; App. Q3/Q4/Q6; Core needs §1(c), §2 |
| FR-005 | `FollowUpRecorded`'s payload is a discriminated `oneOf` on the follow-up kind (`commit` requires `commit_sha`, `pr` requires `pr_number`) (#432). | §3.4 |
| FR-006 | Stored forms (`StoredTransitionRow`, `StoredAnnotationRow`, `StoredOperationalFactRow`, `StoredWorkPackageRow`, `StoredMissionRow`) are the request forms plus the service's `event_id` and optional `idempotency_key`. A request row that carries `event_id` is refused. | §3.4, §2 |
| FR-007 | The write service validates requests against the bundled contract schemas (JSON Schema 2020-12) and reads no schema from the Python package tree; `MissionRowForm` and `domain-model` stop reading `producer_contract/`. | §7.5; R §3 |
| FR-008 | Write checks are the ledger's own only: form, identity (`mission_id` = path, `wp_id` = unit), continuity of `from_lane` against the state held in `event_id` order, and time (`at_regressed`). | §3.3; R §2 |
| FR-009 | `status-log-repairs` is re-specified without Python rules: torn tail = last byte not `\n`; under the ledger lock, quarantine the bytes after the last `\n` to `<ledger>.torn`, truncate, fsync, ack; a complete unparseable line is left alone; the lock wait is the 10 s write bound. | §3.7 |

**Read projections and the F-rules** (`contracts/mission-status`, 13.0.0; proposal §4)

| ID | Requirement | Source |
|---|---|---|
| FR-010 | One fold (`LedgerFold` in `domain-model`) implements F0–F14 as §4.1 states them and serves both the write service's continuity check and every read projection. `WriteFold`, `StatusReducer`, `ReferencedFold`, `EventOrdering`, `CanonicalKey` and the `Py*` classes are deleted. | §4.1; R §2 ("relocation … rejected"); ADR-0011 Consequences |
| FR-011 | F12 is tightened: a fact's `lane_event_id` must name an **earlier** transition of the same work package in record order (ADR-0010 D-6), else `lane_event_id_unknown`. | §4.1 F12 |
| FR-012 | `GET /missions/{id}/work-packages/{wpId}` serves `WorkPackageState` (§4.4), which covers every Core snapshot field in the §4.4 mapping table. | Core needs §0, §1(a) |
| FR-013 | `GET /missions/{id}` serves `MissionOverview` (F14: `stateCounts`, `wpTotal`, `transitionCount` as defined in F14, `lastTransition`, `lastSeq`, `missionPosition`) with `workPackages[]`. | §4.4; Core needs §0 |
| FR-014 | `GET /missions` and `GET /events` are kept and re-specified (§4.5): `ledger: unparseable` replaces `ledger: events_12`; `/events` serves `{missionId, seq, row: StoredWorkPackageRow}` unredacted, with the existing `StreamCursor` and `LogTruncated`. | §4.5; 25 Dec ruling "leave them for now" |
| FR-015 | Events serves none of §4.6's judgements (cleared verdicts, cancellation classification, readiness, legality, approval bound, windows, decision index, replayed run position beyond `missionPosition`, "is it done"). No Events rule names a state, a row type's meaning, an actor prefix or a value of Core's vocabulary. | R §2; Wayfinder "Projections, not judgement"; App. Q1 |

**History in `event_id` order**

| ID | Requirement | Source |
|---|---|---|
| FR-020 | The record order is ascending `event_id` (F1). `seq` (1-based line number, blanks counted, never served) is the served position and the change-feed cursor, not the record order. | App. "By event_id"; §4.1 |
| FR-021 | Work-package history (`/work-packages/{wpId}/history` and the all-work-packages route with `wpId` filter) serves every terminated non-blank line, duplicates included, as `{seq, row}`, typed and unredacted, in `event_id` then `seq` order, paged by `after=<event_id>`, with the page's F2/F3/F12/F13 anomalies. | §4.2; App. Q2; Core needs §1(b), §4 |
| FR-022 | Mission history (`/missions/{id}/history`) serves `{seq, row: StoredMissionRow}` in record order, with repeatable `eventType` and `order=asc\|desc`; status-ledger rows are no longer merged in. | §4.3; Core needs §1(c) |

**Wire rules** (proposal §2)

| ID | Requirement | Source |
|---|---|---|
| FR-023 | JSON is RFC 8259 / I-JSON (RFC 7493): duplicate member names, unpaired surrogates and non-finite numbers are refused (`400 REQUEST_MALFORMED` in a request; an unparseable line in a ledger); `integer` members lie within ±(2^53−1). | §2; R §3 |
| FR-024 | The service writes every ledger line in JCS form (RFC 8785) plus `\n`; clients never have to send JCS. On read, a line is parsed then canonicalised; a valid non-JCS line is read, not refused. | §2 |
| FR-025 | Row equality is byte equality of the whole JCS form, `event_id` and `idempotency_key` included (settles #438). Idempotent replays are compared the same way. | §2; #438 |
| FR-026 | `at` is `YYYY-MM-DDTHH:MM:SS[.f{1,9}]+00:00`, range-checked, at most 5 minutes ahead of the service clock, compared as an instant. `event_id` matches `^[0-9A-HJKMNP-TV-Z]{26}$` exactly. | §2 |
| FR-027 | Host and developer values are never stripped, redacted or refused for what they are, at any depth; closed forms refuse undeclared members whatever their name; the service computes no `session_duration_s`. No route redacts; `domain/redaction/*`, `LeakClasses`, `Projector` and `StatusRowSanitizer` are deleted. The docs warn: do not publish ledgers. | §2; App. host values, Q2 |
| FR-028 | Nullability uses `type: [X, 'null']`; no `oneOf` with `{type: 'null'}`. | §2 |

**Refusal codes and named enums** (proposal §3.5)

| ID | Requirement | Source |
|---|---|---|
| FR-029 | `WriteRefusalCode` and `WriteRefusalReason` are named, open enums (`x-enum-open: true`) with the §3.5 members: `EVENTS_12_LOG` removed, `SERVICE_FAULT` (500, a defect) and reason `at_regressed` added; the reason is a `reason` member, not part of the `type` URN; `instance` stays a JSON pointer; `title`/`detail` are not contract. The read refusal codes, `FoldAnomalyReason`, `OperationalFactType`, the fact payloads' closed values and `AuthorityBasis` are open named enums too. | §3.5; #440 |
| FR-030 | F0: one line reader in `domain-model` returns a sealed result (row or `Unparseable(reason)`); `OperationalFactReader.Unreadable` becomes a result, not an exception. Any other exception is a defect (FR-029's `SERVICE_FAULT`). | §3.3 items 5–6; #439, #440 |
| FR-036 | The generated Python clients expose the named enums, the `oneOf` variants and discriminator mappings as hoisted models; an unknown value of an open enum is kept, not rejected (`_missing_` override); the `REMOVE_ANYOF_ONEOF_AND_KEEP_PROPERTIES_ONLY` normalizer is removed; `DurabilityAck.fsynced` is removed. The mechanisms are settled by the WP01 spike. | §7; R §1 ("generated clients") |

**CloudEvents as a convention** (proposal §6)

| ID | Requirement | Source |
|---|---|---|
| FR-031 | `contracts/cloudevents/` holds the ADR-0001 envelope schema and a hand-written type registry of **35** entries (3 work-package kinds, 32 Mission variants); each entry's `dataschema` `$ref`s its OpenAPI `Stored*Row` component. No route speaks CloudEvents. A Gradle and contract-tool check proves every `$ref` resolves and every stored form has exactly one type. The registry moves when the package copy is deleted, so `main` never holds two. | App. CloudEvents ruling; §6 |

**Kept enablers** (ruled kept with no current consumer; no new feature work)

| ID | Requirement | Source |
|---|---|---|
| FR-032 | **Operational facts:** the third row kind, its route, hand-written closed payloads (admission, contribution_boundary, landing, progression_outcome; `definition` required for `progression_outcome`), F11–F13. | App. Q3/Q4/Q6; §3.2 |
| FR-033 | **The 10 Mission-level types with no Core writer** (`DecisionPointDeferred`, `DecisionPointCanceled` and the 8 Mission-scope types of §3.4) are typed variants of FR-004. | App. Q3/Q4/Q6; §3.4 |
| FR-034 | **The CloudEvents registry** of FR-031. | App. CloudEvents ruling |

**Launch kept separate** (proposal §5)

| ID | Requirement | Source |
|---|---|---|
| FR-035 | New contract module `contracts/service-launch/` holds `/handshake`, `/health`, `/shutdown` for both services, the `endpoint.json` schema and one `LAUNCHER.md`; the ledger contracts carry ledger routes only; it ships the `openkitty-events-service-launch-client` wheel. #434 is used unchanged and lands before this work. A custom launch client tested against the module is permitted. | R §3 ("process-launching … separate"); §5; #434 |

**Retirements** (each with its governing rule amended in the same change, C-002)

| ID | Requirement | Source |
|---|---|---|
| FR-040 | The Python Events domain package is retired: its models, `schemas/`, `generate.py`, `producer_contract/` (`data/`, `composed/`, `envelope.read.schema.json` and fixtures), the conformance package and its gate, `diary.py`, the package tests and Python pytest-bdd scenarios, and the schema generators (`scripts/generate_{fact_data,mission_row_data}_schema*.py`, `scripts/conformance/`, `scripts/release/check_service_events_version.py`). Incidental Python development tooling and a tooling-only `pyproject.toml` remain. No transitional wheel is published. | R §1; ADR-0011 D2 |
| FR-041 | The Python and Java upcasters, the unpublished `java/` binding, the 347-case upcast corpus and its generator are retired. | App. CloudEvents ruling |
| FR-042 | Lock-interop is retired: the `service.yml` job and its `detect` step, `service/core-pin.json`, `PythonPeer`, `LockInteropSpikeTest`. `LedgerLockProcessTest` and `LedgerLockPeer` are kept. `service-gate` stays green under the same name. | App. "Retire it" |
| FR-043 | Redaction and the sanitizer are retired (FR-027). | App. Q2, host values |
| FR-044 | Dossier rows, their models, schemas and `reduce_mission_dossier` are retired: no consumer exists. | R §3; Core needs §3 |
| FR-045 | `ProjectInitialized` is not a variant: it is a project-level row with no Mission route (Core S1b's decision). | §3.4, §8 |
| FR-046 | Also retired: `contracts/lane-vocabulary.md`, `contracts/total-order.md` and the `total_order` fixtures; `x-source`/`x-derived` entries pointing into the package and `citation_check.py`; `EVENTS_12_LOG`, `Events12Refusal`, `MissionDroppedEvent.events-12`, `ledger: events_12`; `reviewVerdict` and the three-handle read `Actor`; `StatusReducer.PORTED_EVENTS_VERSION`; parity tests (`status_transition_parity`, `CanonicalKeyParityTest` and siblings, the fold-differential corpus). | §8; R §3 ("parity assertions") |
| FR-047 | **`MissionNextInvoked` is retired; settled.** The Operator ruled "Retire it" first-hand in S1b-α's session on 26 Dec (Core DM `01MASGC2E0CR4T75DPBNMESCCK`); Core's readers go in S1b WP15 T090. There is no 33rd variant, and the route refuses it as an unknown `event_type`. This supersedes proposal §3.4 and §9 item 7. | Core S1b-α answer |

**Release** (proposal Appendix Q5; plan WP07)

| ID | Requirement | Source |
|---|---|---|
| FR-050 | One `v13.0.0` line: a `v*` tag publishes, on GitHub only (never PyPI), the services as Linux and Windows native images (linux-x64, linux-arm64, windows-x64) and the JVM jar, the three contract bundles and the three client wheels, each with sha256 and provenance, all at the release version. `service-release.yml` owns `v*`; `publish-release.yml` is deleted; the `service-v*` line ends. | App. Q5; plan WP05, WP07 |
| FR-051 | **No macOS native build and no macOS CI** for v13.0.0. A Mac runs the JVM jar, which is not qualified there; the release notes say so. Nothing in the cut reintroduces macOS natives or macOS CI legs. | Operator, 26 Dec, relayed: "we aren't keeping the MacOS native build in CI. it goes, same as we did for charter."; ADR-0009; #407 |
| FR-052 | Full-lockstep contract versions: every contract module's `info.version` is exactly the release version (`13.0.0-SNAPSHOT` on `main`, then `13.0.0-rc.N`, then `13.0.0`); `contracts/versioning-and-compatibility.md`, `breaking_check` and `release_check` state and enforce that rule. The write protocol header's major version becomes `2`. | App. "Full lockstep"; §3.1 |
| FR-053 | Release order: `v13.0.0-rc.1`, Core S1b-α integrates, further rcs if needed, then `v13.0.0`. Tags are the Operator's act. `scripts/changelog.py collect` folds both fragment folders into one 13.0.0 section, nothing hand-edited. | App. Q5; plan WP07; CLAUDE.md |

**Documentation**

| ID | Requirement | Source |
|---|---|---|
| FR-060 | `COMPATIBILITY.md` and the changelog fragments list every 13.0.0 break honestly (at least: `event_id` record order, JCS lines, host values served as sent, no redaction, one Mission envelope, `kind` on every row, absent/`null` deltas, Events 12 and upcaster retirement, Python-only checks no longer run). During WP03a–WP05 the package README carries a banner that the package no longer describes the service wire. | R §4 ("document … honestly"); plan WP03a, WP06 |
| FR-061 | Missions in flight: **Core does not seed.** Re-logging a pre-13 Mission is consumer guidance only, done with the generated client (ADR-0010 D-6 as reworded by #439); the default is to finish open Missions before upgrading. Events builds no migration machinery. | ADR-0010 amendment of 2026-12-26; R §4 |
| FR-062 | Draft Wayfinder notes, written to Wayfinder's practice, for its lander: "one contract, two bindings", ADR-0008's record order and projections, CloudEvents as a convention. | R §5; ADR-0011 open points |

### Non-Functional Requirements

| ID | Requirement |
|---|---|
| NFR-001 | **Every slice leaves the tree working.** The cut is one PR (C-004); after each WP's commits, the required checks `acceptance`, `service-gate` and `docs-build` pass under unchanged names, `./gradlew verifyAll` passes, and both services run. Nothing is moved only to be deleted later. |
| NFR-002 | **The existing performance gates hold.** The read service's NFR-001 (overview over ≥ 500 Missions) and NFR-004 (connections and appends) budgets in `PerfBudgets.java` keep passing on the JVM and native legs, with the one fold and the new projections; a ceiling changes only by a new measurement (ADR 2026-10-05-2). |
| NFR-003 | **Native images build.** Both services build as GraalVM native images on linux-x64, linux-arm64 and windows-x64 and pass their native smoke tests, with JSON Schema validation and the JCS writer inside the image (the WP01 spike proves this first). |
| NFR-004 | **No compatibility machinery.** No transitional package, adapter, duplicate reducer or writer, fallback reader, upcaster, parity test, Events 12 reader or migration path is added or kept. |
| NFR-005 | **Compatibility review.** Every contract change (WP03a, WP03b, WP04, and the CloudEvents move) gets the charter's deliberate compatibility review, recorded in its PR; it documents each break, it does not prevent breaks. An adversarial squad with an opposed lens is recommended for WP03a, WP03b and WP04. |
| NFR-006 | **One representation of each rule.** Each row form exists once (the OpenAPI component); the registry and the clients reference or generate from it. |

### Constraints

| ID | Constraint |
|---|---|
| C-001 | The Operator's full-cut ruling binds this Mission; the Appendix rulings supersede the proposal's body. |
| C-002 | The charter, ADR-0001, ADR-0004 and the required checks (including the packaged conformance gate) stay in force until each is amended **in the change that retires what it governs** (ADR-0011, Consequences). The plan assigns the amendments: ADR-0002 D4 and charter Package Boundary/Services test-only coupling in WP02; charter Language Bindings bullets 1 and 4, new ADR-0012, ADR-0010 D-4/D-8 in WP03a; ADR-0010 D-8 "no redaction" in WP04; charter bindings, Package Boundary, Policy Summary, ADR-0001 (amended), ADR-0004 package line, ADR-0011 status in WP05; ADR-0004 and ADR-0003's `service-v*` part superseded, charter Services and Deployment Constraints in WP07. Each amendment cites wayfinder `612f2bf` and the Appendix ruling it carries out. |
| C-003 | The required check names `acceptance`, `service-gate`, `docs-build` do not change. |
| C-004 | **The cut lands as one PR** (Operator ruling, 2026-12-26, first-hand: "One PR, the stated rule is dumb and needs to go"). One branch from `main` and one PR to `main` carries every WP. It closes #436, #438 and #440, plus the remainder of #429 and #432. The PR is built and reviewed WP by WP, and every WP's commits leave `main`-equivalent state working (NFR-001). The one-issue-one-PR rule itself is removed by PR #441. Implementers never merge. Changes are recorded as changelog fragments only, never in a hand-edited `[Unreleased]`. |
| C-005 | Releases go to GitHub only, never PyPI. No Events release depends on a Core release, and Core depends only on published Events artefacts; no dependency is circular. |
| C-006 | **The Operator applies personally** the tag ruleset protecting `v*` and the move of the release environment's tag policy from `service-v*` to `v*`, before the first `v13` tag. The Mission neither prepares nor applies them. |
| C-007 | **No macOS.** No macOS native image and no macOS CI job or leg in any WP (FR-051), as for Charter. |
| C-008 | Core's internals are Core's: requirements on Core below are coordination items, not prescriptions. Row-set guards (proposal §9 item 10) and the choice of launch client (item 16) are **owned by Core**. Core S1b-α answered on 26 Dec (Core re-plan, DM 01MASP5FVGR4QYDJE07CQVRAE1):
- **Item 10.** Core retires its row-set guards: the status-log-loss guards, the commit-door check, the status-log merge driver and the landing union. A Core migration removes its merge-driver registration. `commit_introducing_status_event` uses the claim transition's `lane_head`. The git hazards of the storage folder stay Events' under ADR-0010 D-7: Core does not read the storage, and it no longer detects a ledger line lost through git.
- **Item 16.** Core keeps its hand-written stdlib launch client, tested against `contracts/service-launch`. The ledger is read and written through the generated clients.
- **409 `LEDGER_UNPARSEABLE`.** Core maps it to its own refusal, `STATUS_LEDGER_UNPARSEABLE`, whose remedy is repair by hand or the `status-log-repairs` route. |

## Revision 2: Operator corrections (26 Dec 2026, first-hand; verbatim in `research/operator-steer-revision-2.md`)

The Operator approved the direction, the WP structure and the release sequencing, subject to the corrections below. **Where this section conflicts with any requirement above, this section wins.** "Preserve necessary guarantees, not historical implementations." No extra research undertaking, redesign, compatibility project or qualification programme is commissioned.

| Id | Correction | Supersedes or changes | Owner WP |
|---|---|---|---|
| R2-1 | **Core is not commissioned to reproduce Events' retired methodology.** The earlier framing, "leave every lane-keyed rule with Core", is rejected. For each incumbent mechanism (approval lifts, hardcoded review-state behaviour, approval bounds and evidence windows, claim sidecars and special transition rules, cancellation and review-independence assumptions), the legitimate guarantee is established first. A guarantee that is needed is realised through definition-driven execution, in Charter and Core. A mechanism that only preserves incumbent methodology is retired. Events records and serves facts only. The Dispatcher relays this to Core S1b-α, as the Operator instructed. | Proposal Q1 framing; C-008 wording on Core's walks | — (Core, via the Dispatcher); WP06 docs |
| R2-2 | **Stored-row composition.** An `allOf` that extends a closed request schema with service-minted fields fails: `additionalProperties: false` rejects `event_id`, which the Operator confirmed experimentally. WP01 settles one authoritative shape that serves both the request and the stored row, and exercises both. | FR-005 (stored forms) and the `allOf` construction | WP01 → WP03, WP08 |
| R2-3 | **Pagination and duplicate identities.** A cursor holding only the last `event_id` cannot guarantee every row when a page boundary splits duplicate ids. Ordering, identity and pagination are reconciled: the cursor carries the row's full position, `(event_id, occurrence)` or `seq`, so every stored row is retrieved exactly once. **Identical** duplicates (JCS-equal) may be deduplicated. **Conflicting** rows that share an `event_id` get explicit treatment. The fold does not silently pick the first physical occurrence, so the projection stays independent of line order: the conflict is reported and the affected work package's projection marks it explicitly. | F1/F2 "first occurrence wins"; FR-020–022 cursor | WP04 |
| R2-4 | **Timestamp semantics.** `at` is the occurrence time, which the writer asserts. The recording order is the `event_id` order. **`at_regressed` is dropped**, and so is any other clock-based refusal: a delayed observation with an earlier `at` is legitimate and is accepted. No demonstrated guarantee requires refusing it. The five-minute "ahead of the service clock" check is likewise challenged and dropped, unless WP03 shows a guarantee that needs it. | FR-008 `at_regressed`; FR-029 reason `at_regressed`; SC-004 `at_regressed`; US time scenario | WP03 |
| R2-5 | **Idempotency.** Equality of stored rows (JCS) is distinct from equivalence of retried requests. The lost-response-and-retry journey is exercised end to end: a write whose acknowledgement is lost, retried with the same `Idempotency-Key`, gives the same service-minted ids, the same acknowledgement, and no duplicate logical append. A different body under the same key is refused. | FR-026 row equality vs the replay rule | WP01 (spike), WP03 (WP rows), WP08 (Mission rows) |
| R2-6 | **Tolerant reading.** The OpenAPI schemas, the Java implementation and the generated clients agree on which unknown values are supported: open enums and unknown members. Only deliberately required tolerance is kept; there is no speculative compatibility machinery. | FR-029/FR-030 open enums; F13/F14 tolerant reading | WP01 → WP03, WP04, WP08 |
| R2-7 | **Generator spike objective.** The aim is a maintainable generated client that meets actual consumer needs. Interface shapes are simplified where appropriate, and elaborate constructions are not kept only because the generator can handle them. | WP01 scope; the 32-way `oneOf` shape may be simplified | WP01 |
| R2-8 | **Transition plus claim.** The arrangement is exercised under normal execution, interruption and retry. The contract makes RC9's contradictory claim behaviour impossible: a claim is recorded in exactly one place, so a transition sidecar and an annotation can never disagree. | Claim slots (annotation and `policy_metadata.agent`) | WP01 → WP03, WP04 |

## Dependencies on Core S1b-α

Core's adoption is the end state and the real critical path (plan, Risk 6).

| Item | State |
|---|---|
| Claims as annotations, `null` release; `lane_head` on every transition; `implementer` at claim time; `kind` on every row | Accepted by S1b-α (proposal §9 items 1–4) |
| Stop sending `mission_slug`; `shell_pid` as an integer; drop `tracker_refs`, `release_runtime_claim`; move Retrospective rows to the Mission route, dropping `lamport` and the `retrospective.*` block; keep `profile_source` invariants Core-side; read history in `event_id` order; fold the decision index and run replay over §4.3; delete `dossier/events.py`; wire `status-log-repairs` into Core's doctor | Coordination items (proposal §9) |
| **`MissionNextInvoked`'s readers** | **Settled: retired** (FR-047). Core removes its readers in S1b WP15 T090. |
| **`session_*` fields at a row's top level** | **Settled: no Core writer sends them.** `session_started_at`/`session_ended_at` appear only in Core's sanitizer on the direct-write path S1b removes. The closed forms refuse them, and nothing moves into `policy_metadata`. This supersedes proposal §2's host-values note and §9 item 8. |
| Missions in flight | Settled: Core does not seed (FR-061). |
| Row-set guards; launch client | Settled by Core as owner (C-008): the guards are retired, and the launch client is hand-written and tested against `contracts/service-launch`. |
| Integration | S1b-α may generate development clients from a pinned `main` commit before WP07; it moves writes, reads and launcher onto the rc wheels at `v13.0.0-rc.N`; Core 4.0 pins `openkitty-events-*-client>=13,<14`. |

## Success Criteria *(mandatory)*

- **SC-001 (the end state).** Core 4.0 runs on generated clients from a `v13.0.0-rc.N`: its `src/` imports no `spec_kitty_events`, and its writes, reads and launcher go through the services. Further rcs absorb Core's findings; then `v13.0.0` is tagged.
- **SC-002.** `src/spec_kitty_events/`, `java/` and every artefact in FR-040–FR-046 are absent from `main`; no contract file references the package tree.
- **SC-003.** Each Core snapshot field in proposal §4.4's mapping is served by `WorkPackageState` or `MissionOverview`, and each is pinned by a WP04 golden ledger (the golden list in plan WP04) with expected state, overview and history page.
- **SC-004.** The User Story refusals are observed against running services: `stale_from_lane`, `at_regressed`, `409 LEDGER_UNPARSEABLE`/`ledger_unparseable` on both sides, `500 SERVICE_FAULT` for an injected defect.
- **SC-005.** The JCS writer passes the RFC 8785 test vectors on the JVM and in the native images; the CloudEvents registry check passes with 35 entries.
- **SC-006.** `client_smoke` and `scripts/ci/python-client/check.sh` exercise an unknown open-enum code and a `null` clear against a running service, and pass.
- **SC-007.** Every WP PR leaves the required checks green and `./gradlew verifyAll` passing (NFR-001); the NFR-001/NFR-004 perf gates pass on the release build.
- **SC-008.** The `v13.0.0` release carries natives for linux-x64, linux-arm64 and windows-x64, the jar, three bundles and three wheels, all versioned 13.0.0, and no macOS artefact.
- **SC-009.** `COMPATIBILITY.md` lists every break of FR-060, and a reader can find each retired capability's reason.

## Risks

From `research/mission-plan.md`, "Risks"; mitigations there.

1. Python client generation of the discriminated `oneOf`s (32 + 3 + fact payloads, `allOf`-of-`oneOf`); WP01 settles a fallback first.
2. Template fragility (`_missing_`, absent/`null`) across generator upgrades.
3. JCS and schema validation in native images.
4. Git rewrites of the default storage (covered by `event_id` order, F2, `LogTruncated`, `after=` paging; D-7's standing rule remains).
5. Python-only checks (total order, lifecycle replay, parity corpora) are lost deliberately; WP04 goldens cover the rules Core relies on.
6. Core's adoption is the real critical path (~116 fold call sites, ~90 test files, launcher, writer changes); interface frozen at WP04 except fixes.
7. The WP03a–WP05 window, when the unreleased package on `main` does not describe the wire.
8. The kept enablers have no consumer; their goldens and the registry check keep them honest.
9. Review load: three mandatory compatibility reviews.

## Non-goals

Per the ruling's "not commissioned" list (§4) and its closing lines:
- transitional domain packages or wheels, including any 12.x/13 bridging wheel or deferral to 14.0.0;
- legacy compatibility adapters, Events 12 readers, upcasters;
- duplicate reducers or writers, including moving the fold into Core;
- fallback implementations;
- historical data migration machinery (including Core-side seeding);
- continued maintenance of superseded contracts merely because they existed;
- an additional compatibility design or release qualification programme;
- new feature work on the kept enablers;
- macOS natives or macOS CI.

## Operator questions

- **Q-1 (C-004)**: settled. The Operator ruled one PR for the cut; see C-004.
