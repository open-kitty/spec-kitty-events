# Events 13.0.0 full cut: Mission plan (revision 2)

## Scope

- **Unit of work:** one Spec Kitty Mission in open-kitty/spec-kitty-events.
  - It closes ADR-0011's open points, #438 and #440.
  - It folds in the contract and service side of #432 and #429.
- **Landing:** each work package (WP) is one PR, cut from `main` and targeting `main`. The Mission's spec records the maintainer ruling that lets one PR close several issues.
- **Interfaces:** `cut-interface-proposal.md`, revision 2. A § reference below points there.
- **Rulings that bind the plan:**
  - the Operator's full-cut ruling and "Projections, not judgement", both recorded at wayfinder `612f2bf` (`docs/context/architect-ruling-2026-12-26-events-full-cut.md`, wayfinder#169);
  - the Operator's rulings of 26 December, in the proposal's Appendix.
  
  Every charter and ADR amendment below cites the Wayfinder record at `612f2bf`, together with the Appendix ruling it carries out.
- **Citations** are to `main` at `ba656773`. Main is now at `2c1b8976`, with #439 landed.

## Ground rules for every WP

- **Nothing transitional or kept for compatibility:**
  - no schema is copied and kept "until later";
  - no parity test;
  - no fallback reader;
  - no upcaster.
- **Every WP leaves `main` working:**
  - the required checks `acceptance`, `service-gate` and `docs-build` pass, and their names do not change;
  - `./gradlew verifyAll` passes;
  - both services run.
- **Every contract PR gets the charter's compatibility review.** That review documents each break; it does not prevent breaks. An adversarial squad with an opposed lens is recommended for WP03a, WP03b and WP04.
- **Amend rules where they are retired.** A rule that ADR-0011 keeps in force is amended in the WP that retires what the rule governs.

---

## Preconditions

- Landed: #437 (ADR-0011, `ba656773`) and #439 (#431, `2c1b8976`). Since #439, a complete unparseable line in a work-package ledger answers `409 LEDGER_UNPARSEABLE` on the write side. The read side still answers `500` for the same lines; WP04 makes this one rule.
- #434 (the read launcher) lands unchanged before WP02.
- Every Operator question is answered (proposal Appendix). Nothing in this plan waits on the Operator, except the two settings acts in WP07, which the Operator does personally.

---

## Work packages, in landing order

### WP01: generator spike (S–M, about 2 days; on a branch, nothing merged)

**Purpose:** prove the generation the contract design relies on (§7), at openapi-generator 7.25.0, before WP03a depends on it.

**What it exercises:**
- a **32-way** discriminated `oneOf` on `event_type`, with a `const` in each variant;
- the 3-way `kind` `oneOf` (transition, annotation, operational fact);
- the fact payload chosen by `fact_type`, both as `if`/`then` and as a nested discriminated `oneOf`;
- `StoredMissionRow` and `StoredWorkPackageRow` written as `allOf` of a `oneOf` plus the service's members;
- `Actor`, a string-or-object `oneOf`;
- open enums (`x-enum-open`), through a `model_enum.mustache` `_missing_` override;
- absent versus `null` in a delta, using pydantic's `model_fields_set` in `to_dict`;
- `type: [X, 'null']` nullability;
- each case with `useOneOfDiscriminatorLookup=true` and without it;
- the hoisting model view, with the `REMOVE_ANYOF_ONEOF…` normalizer removed and the enum check left in place.

**Java side:**
- the Spring server stub generated from the same bundle;
- a JSON Schema 2020-12 validator, on the JVM and in a GraalVM native image (reflection configuration);
- a JCS writer, checked against the RFC 8785 test vectors.

**Exit:** a findings note that settles four choices:
- the schema style;
- the `fact_type` mechanism;
- the stored-row composition;
- the lookup flag.

If the Python `oneOf` wrapper fails, the fallback (a per-family union in the client view) is decided here, before WP03a starts.

### WP02: contract home, launch split, lockstep versions, lock-interop retired (M)

**Contract home.**
- `contracts/` becomes the only place contracts live.
- Gradle packages the contract bundles into the service jars from `contracts/`.
- The Java reads that still go into the package tree stay where they are until the WP that **replaces** them, and nothing is moved only to be deleted later:
  - `MissionRowForm` keeps reading `composed/legacy/` (`MissionRowForm.java:86, 105`) until WP03b;
  - `domain-model` keeps reading the registry and legacy forms until WP03b;
  - the `event-log` `status_append` fixtures and the `command-cli` `status_transition_parity` fixtures stay until WP03a (parity) and WP04 (goldens);
  - `java/build.gradle.kts` stays until WP05.

**Launch split (§5).**
- New module `contracts/service-launch/`: `/handshake`, `/health`, `/shutdown`, the `endpoint.json` schema, and one `LAUNCHER.md`, merged from the write service's and #434's.
- `mission-write` loses those routes.
- New wheel `openkitty-events-service-launch-client`.
- `service.yml` path filters gain `contracts/service-launch/**`.

**Lockstep versions (ruled: "Full lockstep").**
- Every module's `info.version` becomes `13.0.0-SNAPSHOT`.
- `contracts/versioning-and-compatibility.md` drops its per-module semver and its two-version-numbers section (`:11-25`). The rule becomes: every contract module carries exactly the release version.
- `breaking_check` and `release_check` are aligned with that rule.

**Lock-interop retired (ruled: "Retire it").**
- Deleted:
  - the `lock-interop` job;
  - the `detect` step that reads `service/core-pin.json` (`service.yml:10-19, 102-130`);
  - `service/core-pin.json`;
  - `PythonPeer` and `LockInteropSpikeTest` (`service/event-log/src/test/.../spike/lockinterop/`).
- Kept: `LedgerLockProcessTest` and `LedgerLockPeer`.
- `service-gate`'s `needs` drop the job, so the required check stays green.
- `tests/test_service_workflows.py` (`:37`, `:194`) is updated.
- Amended:
  - ADR-0002 D4 (`docs/adr/0002-…md:166-169`): the services have no test-time coupling to Core;
  - the charter's Package Boundary test-only exception (`charter.md:68`);
  - the Services bullet "the only allowed coupling is the test-only core pin" (`charter.md:90`).

**What Core gets:** nothing released.

**What `main` is left with:** both services behave as before.

### WP03a: wire rules and typed work-package rows (XL)

**Contract.**
- §2 in full:
  - strict I-JSON: duplicate names and non-finite numbers refused;
  - the JCS ledger line (the service canonicalises on read and never refuses a line for not being in JCS form);
  - the `at` profile, compared as instants;
  - exact ULIDs;
  - host and developer values accepted and served as sent (ruled);
  - type-array nullability.
- §3.0: the closed-form policy.
- §3.2: `kind` on all three row kinds, and:
  - `TransitionRow` gains `reason_source` and #429's `authority`;
  - `Actor` takes two shapes;
  - `AnnotationDelta` uses absent/`null` and gains `implementer`;
  - `OperationalFactRow` gets hand-written payloads; `scripts/generate_fact_data_schema.py` stops being the source;
  - `policy_metadata` is open, and `WpWindow` is retired.
- §3.3: continuity in **`event_id` order**, the `at_regressed` reason, the shared `LEDGER_UNPARSEABLE` rule, and `EVENTS_12_LOG` removed.
- §3.5: open named enums, including `SERVICE_FAULT`.
- §3.7: status-log repair re-specified.
- §7: the generator changes, as WP01 settled them.

**Service.**
- These are replaced by schema validation against the bundle, a strict parser and a JCS writer:
  - `StatusRowShape`;
  - `StatusRowSanitizer`, with no stripping and no `session_duration_s` (`StatusRowSanitizer.java:14-27, 74`);
  - `PythonJson`, `PythonFloatRepr`, and `PyIsoDateTime` on the write side.
- `WriteFold` folds in `event_id` order, and dedups by first `seq`. `CanonicalKey` leaves the write side, which closes #438.
- `TornTailRepair` follows §3.7, and its goldens become Java-only.
- **The read side's line decoder changes in the same PR**, so the read routes keep serving the new work-package rows: `kind`, JCS lines and typed facts. Its projections stay as they are until WP04.
- The Mission ledger is untouched in this PR.

**Python package.**
- The tests that tie the package to the service wire are deleted: the fold-differential corpus, `status_transition_parity`, `CanonicalKeyParityTest` and its siblings.
- A `COMPATIBILITY.md` note and a package README banner say the package no longer describes the service wire.

**Governance.**
- **Charter, Language Bindings (`charter.md:74-82`), final wording:**
  - bullet 1 becomes: "The published OpenAPI contracts under `contracts/` are the single source of truth for the event contract. Clients are generated from them, or tested against them."
  - bullet 4 becomes: "The services are tested against the contracts in their own tests."
  - Bullets 2, 3 and 5 (the Python binding, the Java binding, Pydantic) remain until WP05 removes them. Nothing here is interim wording.
- **New ADR-0012:** "Events 13 wire semantics, record order and factual projections". It records §2, `event_id` record order, F0–F14, and host values served as sent.
- **ADR-0010:** D-4's ordering consequence is amended to `event_id` record order, and D-8 is amended for host values.

### WP03b: Mission-level rows (L; after WP03a)

**Contract (§3.4).**
- One envelope, and a discriminated `oneOf` over **32 variants**:
  - 29 kept types, the 10 types with no writer included (ruled);
  - plus the 3 Retrospective rows.
- `StoredMissionRow`.
- #432's `FollowUpRecorded` as a discriminated `oneOf`.
- Payloads are hand-written from the 29 legacy `payload` members; `scripts/generate_mission_row_data_schemas.py` stops being the source.
- `MissionNextInvoked` is added as a 33rd variant only if the Core owner keeps its readers (§3.4).

**Service.**
- `MissionRowForm` validates against the bundle; this is where its package-tree read ends.
- `domain-model`'s registry and legacy-form reads end.
- `MissionLedgerLine`, shared by both services, reads the one envelope. This change lands **here, for both services**: WP03a has no dependency on the Mission envelope, and WP03b has none on WP04.

**What Core gets:** nothing released. S1b-α may generate development clients from a pinned `main` commit.

### WP04: one fold and the read contract (L–XL; after WP03a, beside WP03b)

**The one fold.**
- `LedgerFold` in `domain-model` implements F0–F14 in `event_id` record order. It serves the write service (continuity, state held) and the read service (projections, history).
- **Kept and re-homed into `domain-model`:** `FactFold`'s rules (F11–F13), and the tolerant fact reader `OperationalFactReader`, as a function that returns a result.
- **F12 tightens one rule:** a `lane_event_id` must name an earlier transition of the same work package (ADR-0010 D-6).
- **Deleted:** `WriteFold`, `StatusReducer`, `ReferencedFold`, `EventOrdering`, `CanonicalKey`, `PyText`, and the remaining `Py*` classes.

**F0, one rule for an unparseable line (#439 follow-up).**
- One line decoder in `domain-model` returns a sealed result.
- An unparseable line is answered `409 LEDGER_UNPARSEABLE` on a write route and `409 ledger_unparseable` on a read route. The read route answers `500` today.

**#440, defects are not refusals.**
- Today `WriteFold.fold`'s catch-all turns any `RuntimeException` into a 409 (`WriteFold.java:44-52`).
- `OperationalFactReader.Unreadable` (`OperationalFactReader.java:38`) becomes a decode result, not an exception. Narrowing the catch to `IllegalArgumentException` alone would not be enough.
- Any other exception is a defect: `500 SERVICE_FAULT` on a write, and `500` on a read.

**Read contract (`mission-status`, 13.0.0).**
- §4.2: work-package history in record order, served unredacted and typed. Every non-blank line is served, duplicates included. Each row carries its `seq`. Pages are addressed by `after=<event_id>`. There is an all-work-packages route.
- §4.3: Mission history, with the `eventType` and `order` filters.
- §4.4: `WorkPackageState`, including `implementer` and `factCount`, and `MissionOverview` (F14, with `transitionCount` defined).
- §4.5: the listing and `/events` re-specified.
- Open refusal enums.

**Redaction retired (ruled).** `domain/redaction/*`, `LeakClasses` and `Projector` are deleted. ADR-0010 D-8 is amended to "no redaction; do not publish ledgers".

**Fixtures moved into Gradle.**
- Golden ledgers with their expected `WorkPackageState`, `MissionOverview` and history page, under `service/event-log/src/test/resources/ledger-goldens/`.
- A golden is kept only if it pins an F-rule or a refusal that Core relies on:
  - continuity applied and continuity discontinuous;
  - a disagreeing duplicate, served and reported;
  - `event_id` order that differs from `seq` and from `at`;
  - the latest annotation wins, and `null` clears;
  - subtask merge;
  - `reviewResult` provenance;
  - the `implementer` slot;
  - each fact anomaly, and tolerant reading;
  - `at_regressed`;
  - an unparseable line answered 409 on both sides;
  - the #440 defect answered 500;
  - a torn tail;
  - `LogTruncated`;
  - the Mission position.
- Request examples, one valid and one invalid for each form, under `contracts/*/examples/`. `example_check` and WebMvc tests check them.
- Cucumber-JVM `@jvm` scenarios are kept where they exercise the routes.

**What Core gets:** nothing released. After this PR, `main` carries the complete interface.

### WP05: retire the Python domain package; re-home CloudEvents (L)

**Re-homed (ruled, §6).**
- `contracts/cloudevents/` holds `envelope.schema.json` and a hand-written type registry with 35 entries.
- Each entry's `dataschema` is a `$ref` to its OpenAPI `Stored*Row` component.
- A Gradle and contract-tool check proves that every reference resolves, and that each stored form has exactly one type.
- The registry moves in this WP, at the moment the package copy is deleted, so `main` never has two registries.

**Deleted.**
- From `src/spec_kitty_events/`:
  - the models, `schemas/` and `generate.py`;
  - `producer_contract/`: `data/`, `composed/`, `envelope.read.schema.json` and its fixtures;
  - the conformance package and its gate;
  - the Python upcaster;
  - `diary.py`;
  - dossier.
- `java/`: the Java upcaster and binding, with the 347-case upcast corpus and `scripts/generate_upcast_corpus.py`.
- `scripts/generate_{fact_data,mission_row_data}_schema*.py`, `scripts/conformance/` and `scripts/release/check_service_events_version.py`.
- `StatusReducer.PORTED_EVENTS_VERSION` coupling.
- `contracts/lane-vocabulary.md` and `contracts/total-order.md`, with the `total_order` fixtures.
- The package tests and the Python pytest-bdd scenarios.
- `x-source`/`x-derived` entries that point into the package, and `citation_check.py`.

**Kept as development tooling.**
- `contracts/tools/*.py` (minus `citation_check`).
- `scripts/changelog.py`, `scripts/docs*`, `scripts/release/python-client-wheel.py` and `release_protection_audit.py`.
- The tooling tests.
- A `pyproject.toml` for tooling only.

**Workflows.**
- `acceptance.yml` runs Gradle acceptance under the same check name.
- `ci.yml` runs `make test-full` without the package suite.
- `sonar.yml` analyses Java only.
- `docs-site.yml` drops its package triggers, and `schema_pages.py` renders the contract schemas.
- **`publish-release.yml` is deleted.** It owns `v*` for the wheel today. WP07 gives `v*` to `service-release.yml`.

**Governance (citing wayfinder `612f2bf`).**
- **Charter:**
  - Language Bindings: bullets 2, 3 and 5 are removed;
  - Package Boundary (`:64-72`): no Python library, and SemVer and conformance-fixture wording that matches lockstep contracts;
  - Policy Summary (`:40-46`): Languages/Frameworks, Testing, Quality Gates (no pytest/mypy for the package, no `--pyargs` gate) and Deployment Constraints (the deployment line itself changes in WP07);
  - `charter.yaml`, regenerated or edited to match;
  - an amendment-log row.
- **ADR-0001 is amended, not superseded:** CloudEvents is a convention of the contract, with no upcaster and the registry in `contracts/cloudevents/` (ruled).
- **ADR-0004:** the package line and the coupling between the binding version and the package version are superseded. The release line is settled in WP07.
- **ADR-0011:** its status records that the retirement has been carried out.
- `CLAUDE.md`/`AGENTS.md` command tables: the conformance-gate, mypy and package pytest rows are removed.

**What Core gets:** nothing. Core stays on its released 12.x wheel until WP07.

### WP06: documentation and Wayfinder (M)

- `COMPATIBILITY.md` lists every 13.0.0 break honestly, including:
  - `event_id` record order;
  - JCS lines;
  - host values served as sent;
  - no redaction;
  - one Mission envelope;
  - `kind` on every row;
  - absent/`null` in deltas;
  - the Events 12 and upcaster retirement.
- The python-client guide is rewritten, and `contracts/README.md` is updated.
- The user guide carries the warning "do not publish event ledgers".
- Seeding guidance for Missions already in flight (D-6), now done through the client.
- Draft Wayfinder notes for its lander, written to Wayfinder's practice: "one contract, two bindings", ADR-0008's record order and projections, and CloudEvents as a convention.

### WP07: the single `v13.0.0` release (M)

**Before tagging, the Operator does two settings acts personally (ruled: "I'll do them myself").** The plan neither prepares nor applies them:
1. Add a tag ruleset that protects `v*` tags.
2. Move the release environment's tag policy from `service-v*` to `v*`.

**The release PR.**
- **`service-release.yml`:**
  - the trigger moves from `service-v*` to `v*` (`service-release.yml:1-28, 59`);
  - it publishes the services (native images and jar, with sha256 and provenance), the three contract bundles and the three client wheels, all at the release version;
  - the release environment's name is kept.
- **`tests/test_service_workflows.py`:** its check that `v*` does not match `service-v*` (`service-release.yml:9`) becomes a check that only `service-release.yml` owns `v*`.
- **`release-protection-expected.json`** and the daily audit expect `v*` protection.
- **Every contract module's `info.version`** moves from `13.0.0-SNAPSHOT` to `13.0.0-rc.N`, then to `13.0.0`.
- **Changelogs:** `scripts/changelog.py collect` folds `unreleased/` and `unreleased-service/` into one 13.0.0 section. The tooling change that makes this possible is part of the release PR, and nothing is hand-edited.
- **Governance:**
  - ADR-0004 is superseded;
  - the `service-v*` part of ADR-0003 is superseded;
  - in the charter: the Services section (`:86-91`, the release-line bullets at `:88-89`), Deployment Constraints in the Policy Summary (`:46`) and in Branch Strategy (`:26`), `charter.yaml`, and the amendment log.

**Sequence.** Tag `v13.0.0-rc.1`. Core S1b-α integrates. Further rcs follow if needed. Then tag `v13.0.0`. Releases go to GitHub only, never PyPI. Tags are the Operator's act.

---

## What Core consumes, and when

| Step | Events publishes | Core |
|---|---|---|
| WP01–WP06 on `main` | nothing | Stays on its released 12.x wheel. May generate development clients from a pinned `main` commit. |
| WP07 rc | `v13.0.0-rc.N`: services, bundles, the three wheels | S1b-α moves its writes, reads and launcher onto the rc wheels and makes the writer-side changes in proposal §9. |
| WP07 final | `v13.0.0` | Core 4.0 pins `openkitty-events-*-client>=13,<14`. |

- Events never depends on a Core release, and Core depends only on published Events artefacts.
- No dependency is circular. Core's rc feedback can delay Events' final tag, but that is a schedule dependency.

## Sizes and the critical path

| WP | Size | Depends on |
|---|---|---|
| WP01 spike | S–M | — |
| WP02 home, launch, lockstep, lock-interop | M | #434 |
| WP03a wire + WP rows | XL | WP01, WP02 |
| WP03b Mission rows | L | WP03a |
| WP04 one fold + read | L–XL | WP03a |
| WP05 retire Python, re-home CloudEvents | L | WP03b, WP04 |
| WP06 docs + Wayfinder | M | WP05 |
| WP07 release | M | WP05, WP06, the Operator's two settings acts |

- **Critical path:** WP01 → WP03a → WP04 → WP05 → WP07.
- **In parallel:** WP02 runs beside WP01, and WP03b beside WP04.

## Risks

1. **The Python client and the discriminated `oneOf`.**
   - The variants grow to 32, plus the 3-way `kind`, the fact payloads and `allOf`-of-`oneOf` stored forms.
   - Today the normalizer and the deleted enum check break this ("multiple matches").
   - Mitigation: WP01 runs first, the fallback is decided there, and `useOneOfDiscriminatorLookup` is tried.
2. **Template fragility.** The `_missing_` override and the absent/`null` handling can break when the generator is upgraded. Mitigation: `client_smoke` and `scripts/ci/python-client/check.sh` exercise an unknown code and a `null` clear against a running service.
3. **JCS and schema validation in native images.** Mitigation: WP01 checks both. The fallback is an in-repo JCS writer tested on the RFC 8785 vectors.
4. **Git rewrites of the default storage.**
   - Record order is `event_id`, so a merge, pull or reset that reorders lines does not change state.
   - A merged ledger can still hold ids that two branches minted, interleaved by service clock. That is the recorded order, and F2 reports any duplicate id.
   - `seq` and the stream cursor can shift; `LogTruncated` and `after=<event_id>` paging cover this.
   - The underlying hazard stays ADR-0010 D-7's standing rule.
5. **Checks that existed only in Python are lost:** total order, lifecycle replay and the parity corpora. This is deliberate. The WP04 goldens replace them for the rules Core relies on, and `COMPATIBILITY.md` states it.
6. **Core's adoption is the real critical path.**
   - The work: about 116 fold call sites, about 90 test files, its launcher, and the writer-side changes.
   - Mitigation: rc releases right after WP05, and the interface frozen at WP04 except for fixes.
7. **The WP03a–WP05 window.** During it, the unreleased Python package on `main` does not describe the service wire. Mitigation: the README banner and the `COMPATIBILITY.md` note. WP05 removes the package.
8. **The kept enablers have no consumer.** Facts, the ten Mission types and the CloudEvents registry are tested only by Events' own tests. This was accepted by ruling ("enablers for future features"). Their WP04 goldens and the registry check keep them from rotting.
9. **Review load.** WP03a, WP03b and WP04 are contract changes, so the charter's compatibility review is mandatory for each.
