# Slice A: triage of 28 open issues (read-only)

Baselines verified: `origin/main` = `c17dc18b` (local HEAD equal); #443 branch
`origin/kitty/mission-events-13-full-cut-01MASNQX` = `9f1eaab0` (37 commits ahead, all WPs still `planned` in
`status.json`, so the branch tree is still main's code; the spec, plan and WP prompts are the #443 evidence).
#443's spec names none of these 28 issues directly ("Issues this Mission closes or folds in", spec.md:41 lists
only #436, #438, #440, #429, #432, #434). Where I say "#443 removes X" it is by FR/WP, not by an issue citation.
Wayfinder read at `/home/user/open-kitty/wayfinder` (working tree).

### #43 — 6.2.0: publish the `WPResolvedBindingChanged` contract — the CLI gate at status/emit.py:97 is already shipped and dark
- Type: - → Feature
- Priority: none → none (closing) — the separate event type is not part of the 13.0.0 contract
- Milestone: close
- Disposition: superseded — superseded once #443 lands. The need (record a resolved-binding change that has no lane change) is met by the 13.0.0 annotation row: `AnnotationDelta` carries `role`, `agent_profile`, `agent_profile_version`, `model`, `provider` as latest-wins slots (absent = no change, `null` = clear). The Mission-level type set is fixed at 32 variants, none of them this one, and the Python package export that Core's `hasattr` gate probes is retired.
- Evidence: #443 spec FR-003 (`AnnotationDelta`), FR-004 ("The set of types is fixed"), FR-040 (package retired); `research/interface-proposal.md` §3.2 `AnnotationDelta` (role/agent_profile/…/provider members); `research/core-projection-needs.md:20,46` (Core reads those slots from annotations); `git grep WPResolvedBindingChanged origin/main` = no match; ADR-0011 D2; the 26 Dec Ghost Town restatement on the issue.
- Action proposed: add `Closes #43` to #443's body; comment that the off-transition binding is an annotation delta in 13.0.0 and that Core's `_EVENTS_SUPPORTS_RESOLVED_BINDING` gate (spec-kitty `status/emit.py:97`) is Core's to remove. Remove the stale `status:ready` label.
- Operator decision needed: confirm that no separate `WPResolvedBindingChanged` type is wanted (the annotation delta is the record).
- Label gap: a "closes with #443 / 13.0.0" marker (none exists).

### #72 — status-diary reducer: thread parent_id/lamport_clock into StatusEvent for causal ordering (durable #69 follow-up, candidate fix 4)
- Type: Feature → Feature
- Priority: P2 → P3 — parked by the Architect's 18 Dec direction ("keep the design question open for when Core moves to Events 13. No new work")
- Milestone: E3
- Disposition: deferred — Reopen when: Core moves to Events 13 (the Architect's stated trigger). The Python half (`StatusEvent` in `diary.py`/`status.py`) is removed by #443 FR-040. The Java half may already be answered by #443: record order is the service-minted ascending `event_id` (FR-020), and the write-time continuity check runs against state held in `event_id` order (FR-008), so the service refuses the gap the issue describes instead of folding round it.
- Evidence: #443 spec FR-008, FR-010 ("No fold rule depends on line position"), FR-020, FR-040; ADR-0010 D-4 (service mints `event_id`); issue comment of 19 Dec citing wayfinder `architect-direction-2026-12-18-reconciliation-research.md`; `git grep parent_id|lamport origin/main -- service` finds only a negative assertion (`ValueObjectsTest.java:31`).
- Action proposed: set P3, milestone E3, swap `status:ready` for `status:deferred`; narrow the body to the Java `LedgerFold`. Once #443 lands, check whether FR-008 plus FR-020 make it moot.
- Operator decision needed: ask the Architect whether #443's FR-020 record order answers this, so it can close when #443 lands, or whether happens-before ordering is still wanted.
- Label gap: none

### #131 — Converge producer-row run.significance.evaluated.v1 actor_id with the package RaciRoleBinding
- Type: - → Task
- Priority: P2 → P3 — no writer exists to tighten against
- Milestone: close
- Disposition: deferred — Reopen when: Core writes `SignificanceEvaluated` and always sets `actor_id`. On main the row is now `.v2`, with `actor_id` optional and nullable under the Operator's 26 Dec "Keep optional" ruling. In 13.0.0 `SignificanceEvaluated` is a "kept as enabler" variant with **no writer**. Tightening a closed form within 13.x is breaking ("adds only in a major", FR-052), and the surface moves from `producer_contract/` to a hand-written `contracts/mission-write` payload.
- Evidence: `src/spec_kitty_events/producer_contract/data/run.significance.evaluated.v2.schema.json:104-123` (nullable); `decision_significance.py:20-25` ("requiring it again waits on core setting it (#131, open)"); `docs/changelog/unreleased/402-mission-level-rows.md:23`; #443 `research/interface-proposal.md` §3.4 table ("Mission scope, kept as enablers (8) | SignificanceEvaluated … | none (ruled: kept)"); WP08 T026; FR-040, FR-052.
- Action proposed: close as not planned with a "Reopen when" comment that names the mission-write payload as the new surface, or keep it open at P3 if the Operator prefers.
- Operator decision needed: keep the item open while no writer exists, or close it with a reopen trigger?
- Label gap: none

### #132 — Conformance fixtures for payload modules with no fixture family
- Type: - → Task
- Priority: P3 → none (closing) — surface removed
- Milestone: close
- Disposition: superseded — superseded once #443 lands. #443 retires the conformance package and its gate, and most of the listed modules are not 13.0.0 variants. #443 adds valid and invalid contract examples per variant in their place.
- Evidence: #443 FR-040 (conformance package and gate retired), WP08 T030 (examples per variant under `contracts/mission-write/examples/`); `git ls-tree origin/main src/spec_kitty_events/` (no `merge.py`, `build_lifecycle.py`, `work_replay.py` or `ops_invocation.py` on main, so part of the list was already stale).
- Action proposed: add `Closes #132` to #443.
- Operator decision needed: none
- Label gap: the "closes with #443" marker

### #145 — Java CloudEvent validator: align SCHEMA_VIOLATION issue-ordering with Python before the ADR-0001 cutover
- Type: Task → Task
- Priority: P3 → none (closing)
- Milestone: close
- Disposition: superseded — superseded once #443 lands. `java/` (including `CloudEventValidator.java`) and the Python `cloudevents/` validator are both retired, no route speaks CloudEvents, and Python/Java parity is not an objective (ADR-0011).
- Evidence: `java/src/main/java/ai/speckitty/events/cloudevents/CloudEventValidator.java` on main; #443 FR-041 (unpublished `java/` binding retired), FR-031 (registry only; "No route speaks CloudEvents"), FR-046 (parity tests retired), NFR-004; ADR-0011 ruling 1 (no parity machinery).
- Action proposed: add `Closes #145` to #443.
- Operator decision needed: none
- Label gap: the "closes with #443" marker

### #146 — decision_significance docstring still says core mirrors the models by shape, never by import
- Type: - → Task
- Priority: none → none (closing)
- Milestone: close
- Disposition: superseded — superseded once #443 lands. `decision_significance.py` is deleted with the package, and core #6445's import direction no longer arises because Core uses generated clients.
- Evidence: `src/spec_kitty_events/decision_significance.py:3-9` still says "by shape and never by import"; #443 FR-040; ADR-0011 D2.
- Action proposed: add `Closes #146` to #443.
- Operator decision needed: none
- Label gap: the "closes with #443" marker

### #149 — Add actionlint to CI as a hard dependency (pre-tag rehearsal items 1–3 done)
- Type: Task → Task
- Priority: P2 → P2 — #443 WP07 rewrites `service-release.yml` to own `v*`, a tag-only workflow whose expression errors would otherwise surface only at the first v13 tag
- Milestone: E5
- Disposition: live-work — no workflow installs actionlint. Both actionlint tests are still skip-if-absent: `tests/test_service_workflows.py:841` and also `tests/test_release_protection_workflow.py:195-197`, which the issue does not name.
- Evidence: `git grep actionlint origin/main -- .github` = no match; the two tests above; #443 FR-050 and WP07 (owned files include `service-release.yml`, `service.yml`, `release-protection-audit.yml`).
- Action proposed: P2, milestone E5. Widen the body to cover both skip-if-absent tests. Recommend landing it before the first `v13.0.0-rc` tag.
- Operator decision needed: none
- Label gap: none

### #151 — Port core's contract-tooling CI (verify-pins, lint, breaking check, tool tests) to events
- Type: - → Task
- Priority: none → P1 — #443 FR-052's "adds only in a major" rule and the strict generated clients rest on `breaking_check`, which no workflow runs
- Milestone: E2
- Disposition: live-work — partly superseded. Gone or retiring: `citation_check` and `x-source` (#443 FR-046), and the `contract-<module>-v*` baseline question becomes the `v*` line (FR-050). Still live:
  - a required workflow that runs the contract tools (#443 runs them only locally, as V-CONTRACT, plan.md:404);
  - `breaking_check` resolving its baseline from the `v*` release asset;
  - #216's initial-line cases;
  - `verify_pins` (reproduced `ZERO_USES_LINES` on c17dc18);
  - `codeowners_check` (reproduced exit 2 with `--root contracts`, although `.github/CODEOWNERS` exists);
  - the tool tests.
- Evidence: `.github/workflows/` on main has no contracts workflow; `contracts/tools/*.py` are invoked from CI only as `bundle.py` (`service.yml:230`, `docs-site.yml:172`, `sonar.yml:129`); #443 plan.md:404 (V-CONTRACT local), WP02 T009 (`breaking_check`/`release_check` enforce lockstep), FR-046, FR-050, FR-052.
- Action proposed: set type Task, P1, milestone E2. Narrow the body: drop `citation_check`/`x-source`, restate the baseline as `v*` assets, keep the rest. Sequence it after #443, or have WP02 add the workflow.
- Operator decision needed: should #443 (WP02) add the contracts workflow, since it already makes `breaking_check` the enforcer of FR-052, or should it follow #443 as its own PR?
- Label gap: none

### #153 — Wire core's cross-leg native digest comparison and nativePerf into service.yml
- Type: - → Task
- Priority: none → P3 — every native leg already uploads its digest, so only the cross-leg comparison and the perf leg are missing
- Milestone: E5
- Disposition: live-work — `digests` is still not called by any workflow (only `native-tag-floor` is), and `nativePerf` is defined but not run in CI. The script already expects exactly three legs (linux-x64, linux-arm64, windows-x64), so the body's "four legs / `--expected-count 4`" is stale (FR-051).
- Evidence: `service.yml:462,465,576` (only `native-tag-floor`); `service.yml:496` (uploads `digest-${{ matrix.target }}`); `scripts/ci/mission_status_gate_checks.py:8,109-111` (three targets); `service/build.gradle.kts:268` (`nativePerf` task); #443 FR-051, NFR-003.
- Action proposed: set type Task, P3, milestone E5; correct the leg count in the body.
- Operator decision needed: none
- Label gap: none

### #157 — Epic: Mission Status Read API (events half)
- Type: - → - (epic; no native Epic type)
- Priority: P1 → none (closing)
- Milestone: close
- Disposition: delivered — the read service is served from main. Its remaining child #169 is delivered or superseded (below), the approved-departure clause (#170) closed as completed, and #443 FR-015 retires the approval lift anyway. The Core half (#5528) stays in Core.
- Evidence: `contracts/mission-status/openapi.yaml` paths (missions, mission, history, work-package, wp history, events); `MissionController.java:27,32`; #170 closed completed; #443 FR-012 to FR-015.
- Action proposed: close as completed together with #169, or by adding `Closes #157` to #443 alongside #169.
- Operator decision needed: none
- Label gap: none

### #163 — Epic: Mission Write API (events half)
- Type: - → - (epic)
- Priority: P1 → none (closing)
- Milestone: close
- Disposition: responsibility-question — Events' part is done:
  - the write core, canonical writer, authority port, native build and lane cut-over (#155, #156, #160, #161 closed as completed);
  - Mission-level rows (#402/#428).
  The four open children are operational coordination: `accept`, `consolidate` and the action gate (Core executes; Charter supplies authorisation semantics), plus Python-parity cut-overs that ADR-0011 removes.
- Evidence: child states (#155, #156, #160, #161 closed completed); `status:frozen-event-horizon` disposition 5 on the issue; ADR-0011 D3 (Charter: authorisation semantics; Core: guards and progression); #443 FR-008, FR-015, C-008.
- Action proposed: once #164–#167 are dispositioned, close as completed with a comment: "Events' half done; coordination re-homed to Core per Event Horizon disposition 5 and ADR-0011 D3".
- Operator decision needed: confirm closing frozen epics here instead of leaving them open "until Core takes it up"; whether Core holds a matching issue is unverified from this session.
- Label gap: none (`home:core` exists)

### #164 — Mission Write API: action-gate plugin extension point (out-of-process, stdio)
- Type: - → Feature
- Priority: P2 → none (closing here)
- Milestone: close
- Disposition: responsibility-question — an authorize/confirm/release gate before lane moves, `accept` or `consolidate` decides whether an action may proceed. Core owns execution and Charter owns authorisation semantics. Events only records the outcome, as operational facts (`ProgressionOutcomeFact`, #443 FR-032).
- Evidence: ADR-0011 D3; #443 FR-008 ("Write checks are the ledger's own only"), FR-015, FR-032; Event Horizon disposition on the issue.
- Action proposed: close here as not planned, with a pointer for Core and Charter; add `home:core`.
- Operator decision needed: who owns the action gate: Core, or Charter (authorisation)? If either wants it, should the proposal be re-filed there?
- Label gap: none

### #165 — Mission Write API (6/9): history, lifecycle and decision writes to the write core
- Type: - → Feature
- Priority: P2 → none (closing)
- Milestone: close
- Disposition: superseded — the record half is delivered or in flight: Mission-level lifecycle and decision rows go through the ledger services (#402, PR #428), and Retrospective rows are added as variants in #443 WP08. The rest is superseded:
  - the "golden-output parity with the Python implementation" fidelity gate (ADR-0011: no parity);
  - "Python stops writing" through Java commands (Core writes through the generated clients).
  Which rows to write, and when, is Core's.
- Evidence: PR #428 "feat(#402)!: Mission-level rows through the ledger services"; #402 closed completed; #443 FR-004 (32 variants incl. `RetrospectiveCaptured/…Failed/…Skipped`), NFR-004, FR-046; ADR-0011 D2–D4.
- Action proposed: close as not planned with a pointer to #402/#428 and #443 WP08.
- Operator decision needed: none
- Label gap: none

### #166 — Mission Write API (7/9): accept in the write core
- Type: - → Feature
- Priority: P2 → none (closing here)
- Milestone: close
- Disposition: responsibility-question — `accept` and its pre-mutation checks (freshness, approval-stamp bound, review independence) are Core's operational gates. #443 explicitly serves no such judgement (FR-015: "approval bound … 'is it done'"). Python golden parity is superseded (ADR-0011).
- Evidence: #443 FR-015, C-008; ADR-0011 D3 ("Core … evaluates guards … determines legitimate progression"); Event Horizon disposition on the issue.
- Action proposed: close here as not planned, with a Core pointer; `home:core`.
- Operator decision needed: confirm that Core holds or files the need (unverified).
- Label gap: none

### #167 — Mission Write API (8/9): consolidate in the write core
- Type: - → Feature
- Priority: P2 → none (closing here)
- Milestone: close
- Disposition: responsibility-question — `consolidate`, compare-and-swap ref advances, the reconciliation gate and rollback authority are Core's coordination. Git-ref status publication was itself withdrawn: ADR-0007/0008 were superseded by ADR-0010, and Core does no git publication of status.
- Evidence: ADR-0007 header "Superseded 2026-12-25 by ADR-0010" (`docs/adr/0007-…md:3,19,25`); 25 Dec persistence rulings; #443 FR-015, C-008.
- Action proposed: close here as not planned, with a Core pointer; `home:core`.
- Operator decision needed: same as #166.
- Label gap: none

### #169 — Mission Status service: serve getMission, getWorkPackage and getWorkPackageDetail (rest of #957)
- Type: - → Feature
- Priority: P1 → none (closing)
- Milestone: close
- Disposition: delivered — `getMission` and `getWorkPackage` are served (PR #419 for #418). `getWorkPackageDetail` was removed from the contract by PR #416 (#404): "none of them serves a record of the status log". The "equal the Python reference" gate is superseded by ADR-0011, and #158's "where does `WorkPackageAssignment` live" question is moot. One acceptance item is unmet: the native replay set (`requests.json`) has no `/missions/{id}` or `/work-packages/{wpId}` request. #443 WP04 T040 updates "the read native golden requests" and re-specifies both routes (FR-012, FR-013).
- Evidence: `service/.../adapter/in/http/MissionController.java:27-32`; `OutOfScopeRoutesTest.java:12-21` ("the Mission and work-package operations when #418 served them"; `/detail` still 404); commit `4bcf097e` mission-status CHANGELOG ("Removed paths … `/work-packages/{wpId}/detail`"); `service/src/test/resources/nativesmoke/requests.json` (only events, missions list, histories, openapi); #443 FR-012, FR-013, WP04 T040.
- Action proposed: add `Closes #169` (and #157) to #443, so the native-replay remainder closes with WP04; or close now as completed and leave the native item to WP04.
- Operator decision needed: none
- Label gap: the "closes with #443" marker

### #171 — command-cli: hardening follow-ups from the #156 pre-PR squad (Windows ACLs, state-dir owner, lock handoff, clocks)
- Type: - → Task
- Priority: none → P3 — minor hardening (squad minors); the services are local and owner-only on POSIX
- Milestone: E3
- Disposition: live-work — partly delivered or moot.
  - Still present: `OwnerOnly.restrict` grants `acl.getOwner()` and applies the ACL after creation (`OwnerOnly.java:37-58`); `StateDirectory` checks exposure, not owner (`StateDirectory.java:59-72`); `ServiceLifecycle` measures idleness with `Clock.instant()` (`ServiceLifecycle.java:35,49-90`); `LifecycleTest.aShutdownRemovesTheEndpointFileBeforeTheExit` (`LifecycleTest.java:51`).
  - Delivered: the unused `own` parameter, since `finishDrain(Duration budget)` is at `ServiceLifecycle.java:103`.
  - Moot: the macOS identity test (FR-051), and the acceptance-matrix rows of a finished mission (historical).
  - Unverified: the stale `.tmp` sweep, the container 400 bodies and the lock-drain handoff (the code moved to `service/launcher`).
- Evidence: the files cited above on origin/main; #443 FR-051; the launcher module was shared through PR #442.
- Action proposed: set type Task, P3, milestone E3. Narrow the body to the Windows ACL/owner, idle clock, test naming, drain handoff, temp-file sweep and container-400 items, with paths under `service/launcher`.
- Operator decision needed: none
- Label gap: none

### #180 — Version-bump hotspot: the first src/ PR after each v* tag must bump five files
- Type: - → Task
- Priority: none → none (closing)
- Milestone: close
- Disposition: superseded — superseded once #443 lands. Of the five files, `__version__`, the package README masthead and the package `COMPATIBILITY.md` lines go with the package (FR-040), and `pyproject.toml`/`uv.lock` become tooling-only. #443 adopts the issue's own proposal in another form: `main` carries `13.0.0-SNAPSHOT` in every contract module (FR-052). Note that `scripts/check_version_not_amended.py` (in `make lint`, `Makefile:32`) is not on FR-040's retirement list.
- Evidence: `scripts/check_version_not_amended.py` and `Makefile:32` on main; #443 FR-040, FR-052, WP05 T048 ("`pyproject.toml` and `uv.lock` tooling only").
- Action proposed: add `Closes #180` to #443, and have WP05 retire or rewrite `check_version_not_amended.py` for the SNAPSHOT rule.
- Operator decision needed: should WP05 retire `check_version_not_amended.py` explicitly (it is not named in FR-040)?
- Label gap: the "closes with #443" marker

### #203 — Docs-site workflow hardening and generator test gaps from the #201 squad
- Type: - → Task
- Priority: none → P3 — "none publishes wrong content"; hardening of a required check's supply chain
- Milestone: E5
- Disposition: live-work — partly superseded.
  - Still present on main (after PR #444): the job-level `container:`/`services:` (`docs-site.yml:53,56`), the unpinned `apt-get install python3-venv` (`:153-154`), and the unhashed `pyyaml==6.0.3` (`scripts/docs/requirements.txt`, installed at `:162`). The checkout at `:92` was not checked for `persist-credentials`.
  - Superseded: the `schema_pages.py` nits on package pages (`activity_ref`, `agent_profile_ref`, `producer-envelope-read`), because #443 WP05 moves `schema_pages.py` to the contracts and retires the package schemas.
- Evidence: the lines above; #443 FR-040, WP05 (owned `scripts/schema_pages.py`, `docs-site.yml`; plan.md:356).
- Action proposed: set type Task, P3, milestone E5. Narrow to the workflow items and the two test gaps, and re-check the `schema_pages` items after #443.
- Operator decision needed: none
- Label gap: none

### #206 — Mission status stream: minor follow-ups from the #204 squad
- Type: - → Bug
- Priority: none → P3 — narrow, read-from-source only, nothing silently wrong beyond one tick window
- Milestone: E3
- Disposition: live-defect — the misleading comment is still at `ChangeFeed.java:206`. The "never repeated here" Javadoc is at `ChangeFeed.java:42`, against `MissionStatusQueryService.java:402` (`Skipped` path). #443 keeps `/events`, `StreamCursor` and `LogTruncated` (FR-014), so the change feed survives the cut. The replay-rollback window and the double report were not reproduced (none were by the author either).
- Evidence: the lines cited above; `FilesystemMissionEventSourceLedgerEndTest.java` exists; #443 FR-014, WP04 T038.
- Action proposed: set type Bug, P3, milestone E3; refresh the line numbers in the body.
- Operator decision needed: none
- Label gap: none

### #213 — Convert contracts/build.gradle from Groovy to the Kotlin DSL (ends the ADR 0003 exception)
- Type: - → Task
- Priority: P3 → P3 — a toolchain consistency exception, not a defect
- Milestone: E5 (weak fit: a build-toolchain item; none of E1–E7 names the build)
- Disposition: live-work — `contracts/build.gradle` is still Groovy. #443 WP02 and WP03 edit it heavily (`pythonClient_service-launch`, generator settings T018) but do not convert it.
- Evidence: `contracts/build.gradle` on main; #443 WP02 owned files (`contracts/build.gradle`, line 43), WP03 T018.
- Action proposed: P3, milestone E5; sequence it after #443 to avoid conflicts. Its byte-identical-bundle proof should use the lockstep `13.0.0-SNAPSHOT` bundle.
- Operator decision needed: none
- Label gap: none

### #217 — ADR-0007 D-2: verify that core.fsync=reference covers the reflog
- Type: - → Task
- Priority: none → none (closing)
- Milestone: close
- Disposition: superseded — ADR-0007 was superseded on 2026-12-25 by ADR-0010 ("Nothing below is current"). The services keep ledgers in their own storage and run no git, so D-2's fsync wording has no live decision.
- Evidence: `docs/adr/0007-write-service-commits-coordination-status-by-ref.md:3,19,25`; ADR-0010; commit `4bcf097e` ("runs no git").
- Action proposed: close as not planned, comment: "ADR-0007 superseded by ADR-0010 (#418); no git-ref writes remain".
- Operator decision needed: none
- Label gap: none

### #218 — Cutover records: tighten the runbook §7 note and drop the remaining "golden regeneration" mentions
- Type: - → Task
- Priority: P3 → P3
- Milestone: E6
- Disposition: live-work — partly delivered or superseded.
  - Delivered: `docs/adr/0002…` no longer mentions golden regeneration (`git grep -i "golden regeneration" origin/main -- docs/adr` = none); `ArtifactConformanceTest.java` is gone with the artifact routes (PR #416).
  - Retiring with #443: `charter.md:68`'s core-pin exception (FR-042; C-002 assigns the charter amendments).
  - Historical, leave unedited: the `kitty-specs/events-domain-services-home-01M64MSB/*` mentions (finished-Mission records; DIRECTIVE_056 "no unrelated historical cleanup").
  - Still present: the runbook §7 items, at `docs/guides/service-cutover-runbook.md:445-474`, `doc_status: active`.
- Evidence: the greps and lines above; #443 FR-042, C-002.
- Action proposed: narrow the body to the runbook §7 bullets.
- Operator decision needed: is the cutover runbook still an active guide? It describes importing from core and handing the first release to core, both overtaken by ADR-0010/0011. If it should be marked historical or retired under E6, this issue folds into that and closes.
- Label gap: none

### #219 — service.yml: test every build-tool pin (uv, Temurin, GraalVM CE) and fix the copied uv comment
- Type: - → Task
- Priority: P3 → P3
- Milestone: E5
- Disposition: live-work — partly superseded.
  - Still a gap: only the `gradle` job's `setup-java` is asserted (`tests/test_service_workflows.py:165-169`). The other `setup-uv` (0.13.6 at `service.yml:219-222,661-664,736-738`), `setup-java` (`:674`) and `setup-graalvm` (25.0.2 at `:400-402,545-547`) steps are unasserted.
  - Superseded: the copied comment now survives only in `lock-interop` (`:663`), which #443 FR-042 retires, and `nightly-corpus` is already gone.
  - Resolved: the scope note, since `ci.yml:39-41` now pins uv 0.13.6 and the harness workflow is retired.
- Evidence: the lines above; #443 FR-042, WP07 (owns `service.yml`, `tests/test_service_workflows.py`).
- Action proposed: narrow to the pin-coverage assertions, P3, milestone E5, after #443 (or fold into WP07, which owns both files).
- Operator decision needed: none
- Label gap: none

### #227 — Mission Status Read API: serve the read surface as an MCP server (Spring AI, resources per contract operation)
- Type: Feature → Feature
- Priority: P2 → P3 — no demonstrated consumer; not a Core-consumption need
- Milestone: close (none of E1–E7 fits an agent-facing adapter)
- Disposition: deferred — Reopen when: a demonstrated consumer needs MCP access to Events reads, and Wayfinder's Q-8 is settled. ADR-0011 D4 establishes interfaces "from demonstrated consumer needs". Wayfinder open-decisions Q-8 recommends "no adapter outside Charter", and `spec-kitty-mcp` was archived on 25 Dec. The mapping table is also stale: `/project`, `/drift`, `/ops/invocations`, the artifact routes and `/detail` were removed (PR #416), and the 4-target native parity includes macOS (FR-051).
- Evidence: wayfinder `docs/plans/open-decisions.md:1475` (Q-8) and `:1768-1771` (Orchestrator and `spec-kitty-mcp` archived); ADR-0011 D4; commit `4bcf097e` removed paths; #443 FR-051.
- Action proposed: close as not planned with a "Reopen when" comment, and drop the cross-repo parent core #5528.
- Operator decision needed: confirm deferral (close), or keep it open unprioritised. Remove the cross-repo parent link?
- Label gap: none (`status:deferred` exists if kept open)

### #228 — Mission Status Read API: an unscoped /events connect costs O(Missions) and is serialized under one lock
- Type: Feature → Feature
- Priority: P2 → P3 — measured only on windows-x64 over 588 Missions; NFR-004 sets no connect budget
- Milestone: E3
- Disposition: live-work — still reproduces from source: `subscribeAll()` calls `feed.connectUnscoped(list())` (`MissionStatusQueryService.java:379-380`), which runs `pollAll()` under the single `ReentrantLock` (`ChangeFeed.java:95,195-206`). The provisional `NFR004_OPEN_CEILING_SECONDS = 120` remains (`PerfBudgets.java:100`). #443 keeps `/events` (FR-014) and allows a ceiling change "only by a new measurement" (NFR-002). The fix shape in the 1 Nov comment still applies.
- Evidence: the lines above; #443 FR-014, NFR-002; the Operator ruling of 2026-11-01 (option B, fix in this repo).
- Action proposed: P3, milestone E3. Replace the cross-repo parent core #5528 with no parent (#157 is closing), or leave it as is.
- Operator decision needed: should cross-repo parents to core #5528 (#227, #228) be removed?
- Label gap: none

### #243 — Bump the core pin: retire R24 and move the session_pair fixtures to valid
- Type: Feature → Task
- Priority: P2 → none (closing)
- Milestone: close
- Disposition: superseded — both blockers were closed as not planned (#240, #241). `service/core-pin.json` is retired by #443 FR-042, the `session_pair_*` fixtures live in the retired conformance package (`src/spec_kitty_events/conformance/fixtures/status_append/…`, FR-040), and the service no longer computes `session_duration_s` (FR-027). R24 survives only as the Java rule in `docs/architecture/services/write-service-protocol.md:153,262`, restated by #443 FR-023.
- Evidence: #240/#241 closed `not_planned`; the paths above; #443 FR-023, FR-027, FR-040, FR-042.
- Action proposed: close as not planned now (its blockers are gone); a `Closes` in #443 is not needed.
- Operator decision needed: none
- Label gap: none

### #253 — Release-protection audit: check checksum files, release flags and the attested commit's ancestry
- Type: - → Task
- Priority: none → P2 — release integrity for the first `v13` tags; the audit currently skips `SHA256SUMS` by name
- Milestone: E5
- Disposition: live-work — all four items are still open:
  - `SHA256SUMS` and `*.sha256` are skipped (`release_protection_audit.py:231`);
  - there is no prerelease/latest or ancestry check;
  - `--signer-workflow` (a prefix check) is still in the consumer copies (`service-release.yml:172,213`, `docs/guides/running-the-service.md:65`, `docs/guides/python-client.md:62`, `service-cutover-runbook.md:438`, ADR-0003:167).
  #443 WP07 moves the audit's expectations to `v*` (FR-050), so items 2–3 must be restated for `v*` tags.
- Evidence: the lines above; #443 WP07 (owned `release-protection-audit.yml`, `scripts/release/**`), FR-050, C-006.
- Action proposed: set type Task, P2, milestone E5; restate for the `v*` line. Item 4 (consumer verify command) could fold into #443 WP06/WP07, which rewrite those docs and release notes.
- Operator decision needed: fold item 4 into #443 (WP06/WP07), or keep it here?
- Label gap: none

## Cross-issue findings

- **Close with #443** (propose adding `Closes` lines): #43, #132, #145, #146, #169 (+ epic #157), #180. None of them is named in #443's spec today.
- **Close now** (no dependency on #443): #217 (ADR-0007 superseded), #243 (blockers closed not_planned), #165 (record half delivered by #428).
- **Frozen write-API cluster** #163 + #164–#167: Events' part is done. The rest is Core's (accept, consolidate, gates) or Charter's (authorisation semantics in the action gate). I propose closing all five here with `home:core` pointers. The Operator has to decide whether frozen issues close or stay open "until Core takes it up", as their Event Horizon comments say.
- **Contract and release tooling that #443 makes load-bearing but does not run in CI:** #151 (`breaking_check` enforces FR-052 only locally), #149 (actionlint before the tag-only `v*` release), #253 (audit gaps on the new `v*` line). These are the strongest candidates for P1/P2; they could be folded into #443 WP02/WP07.
- **Do after #443, to avoid conflicts** (same files as WP02/WP07): #213 (`contracts/build.gradle`), #219 (`service.yml`, `test_service_workflows.py`), #153 (`service.yml`).
- **Read-service robustness cluster (E3):** #206, #228, #171. All survive the cut; P3.
- **Cross-repo parents:** #227 and #228 hang under core #5528, whose Events half was #157. With #157 closing, these links carry no tracking value here.
- **Deferred with Architect/Operator triggers:** #72 (Architect: keep open until Core moves to Events 13), #131 (no writer for `SignificanceEvaluated` in 13.0.0), #227 (Wayfinder Q-8; no consumer).
- **Stale labels:** #43 and #72 carry `status:ready`, which contradicts their dispositions.
- **Label gap:** no label marks "closes when #443 / 13.0.0 lands". `status:deferred`, `home:core` and `home:charter` already exist.
- **Doubt:** `scripts/check_version_not_amended.py` is not in #443 FR-040's retirement list but loses its purpose (#180). WP05 should name it.
# Slice B triage: open-kitty/spec-kitty-events (27 Dec 2026)

Baselines checked: `origin/main` = `c17dc18b` (2026-12-26 23:04 +0100), via `git show`/`git grep`. #443 branch
`origin/kitty/mission-events-13-full-cut-01MASNQX` = `9f1eaab0` (2026-12-27 06:30Z): I read spec.md, plan.md, tasks.md,
tasks/WP01–WP08 and research/interface-proposal.md. On that branch WP05 has not yet deleted `src/`, so
"#443 removes X" below is taken from the spec and plan text, not from the branch tree. I also used GitHub Actions run
history (GET only) for #296, #318, #341 and #363. I could not reach Core issues (open-kitty/spec-kitty: 403 from this
session), so every Core issue state below is unverified.

### #254 — Release-protection audit can be silenced by anyone with write access: decide sign-off or a heartbeat
- Type: none → Task
- Priority: none → P3 — residual risk with one maintainer; gates no release (roadmap §1) and asks for an Operator call, not code.
- Milestone: E5
- Disposition: live-work — all three bypasses are still present: no ref guard, and the concurrency group is fixed with `cancel-in-progress: false`. #443 keeps the audit (WP05 "What stays": `release_protection_audit`) and WP07 T058 retargets it to `v*`.
- Evidence: `.github/workflows/release-protection-audit.yml:15-25` at origin/main (schedule + `workflow_dispatch: {}`, `group: release-protection-audit`, no `github.ref` check); #443 WP07 T058.
- Action proposed: set type Task, P3, milestone E5. Option 3 (refuse non-`main` dispatch, per-ref concurrency) can be done after #443's WP07 lands, because WP07 edits the same workflow.
- Operator decision needed: Option 1 (sign off as accepted risk, D5-style) or Option 2 (external heartbeat)? Option 3 can go ahead either way.
- Label gap: none

### #255 — Release-protection audit: expected-file tooling and hardening minors
- Type: none → Task
- Priority: none → P3 — minor hardening of a kept tool.
- Milestone: E5
- Disposition: live-work — every item is still open on main: no `--print-live`/`--write-expected` flag, `expected` is not re-normalised, environment fields are allow-listed, an `OSError` on `--summary` escapes, and the workflow test pins nothing.
- Evidence: `scripts/release/release_protection_audit.py:486-490` (flags are only `--repo --expected --summary --skip-*`), `:522-524` (summary write not guarded), `:132-156` (allow-listed env fields), `:406` (`.lower()` digest compare); `tests/test_release_protection_workflow.py` has no `GH_TOKEN`/`persist-credentials`/cron assertion. #443 WP07 T058 rewrites `release-protection-expected.json` and the audit for `v*`.
- Action proposed: set type Task, P3, E5. Sequence it after #443 lands: WP07 regenerates the expected file by hand, which is the missing-tool case this issue describes. Raise that with WP07 as a reason to add `--write-expected` there.
- Operator decision needed: none
- Label gap: none

### #256 — Write service: two parity-corpus ack cases cannot run over HTTP (WP_NOT_FOUND without tasks file; annotation-first batch)
- Type: Task → Task
- Priority: P3 → none (close)
- Milestone: close
- Disposition: superseded — PR #387 (#380, "record-only write service") deleted `ProtocolCorpusTest.java` and `ack-bytes.json`. The corpus is Core-parity machinery (ruling 1, ADR-0011), and the issue is frozen under Event Horizon (write-side agreement with Core's authority).
- Evidence: PR #387 file list (`removed .../ProtocolCorpusTest.java`, `removed .../conformance/ack-bytes.json`, `removed scripts/conformance/extract_ack_bytes.py`); files absent at origin/main; ADR-0011 (`docs/adr/0011-events-becomes-java-only.md:121`, "parity assertions are not preserved"); #443 FR-046/NFR-004.
- Action proposed: close as not planned. Comment: "Corpus and test removed by #387 (#380); Core-parity is not an objective under ADR-0011; frozen need (write-side authority) belongs to Core."
- Operator decision needed: none
- Label gap: none

### #259 — [squad] MINOR findings on PR #257 (M2 write-fold and encoder parity)
- Type: Task → Task
- Priority: P3 → none (close)
- Milestone: close
- Disposition: superseded — PR #387 removed the surface of all three items: command-cli `EventOrdering` (dedup), the `TransitionId` classes (the `domain` floor is now 34), and `extract_ack_bytes.py` (core-pin SHA). #443 FR-042 also retires `service/core-pin.json`.
- Evidence: PR #387 file list (`removed .../commandcli/domain/authority/EventOrdering.java`, `removed scripts/conformance/extract_ack_bytes.py`, modified jacoco floor); `service/command-cli/src/test/resources/jacoco-class-floor.properties` at origin/main: `domain=34`, and there is no `TransitionId*` under `service/command-cli`; #443 FR-042, plan.md "Gone after the cut".
- Action proposed: close as not planned. Comment: "All three surfaces removed by #387; core-pin goes in #443 (FR-042)."
- Operator decision needed: none
- Label gap: none

### #261 — Event contract: add explicit agent (harness) and model provenance fields to mission events
- Type: Feature → Feature
- Priority: P2 → P2 — a ruled product need (attribution, kept under Event Horizon), but Core does not need it to consume the services.
- Milestone: E2
- Disposition: live-work — no Mission-level payload carries `agent`/`model` (`plan_completed_payload.schema.json` and `mission_created_payload.schema.json` have only `actor`). #443 does not add them: interface-proposal §3.4 `MissionCreatedRow` is `{event_type, at, payload}` with closed payloads, and WP08 mentions no provenance. **Timing risk:** FR-039 says "additions to closed forms wait for a major". So if #261 misses 13.0.0, it waits for 14.0.0.
- Evidence: `src/spec_kitty_events/schemas/plan_completed_payload.schema.json:11` (`actor` only, origin/main); #443 interface-proposal.md:263-285 (§3.4), spec FR-004, FR-039; operator ruling of 2026-12-01 in the issue (new optional fields). The ruling's target files (`src/.../schemas/`, producer contract) are retired by FR-040.
- Action proposed: keep P2, set milestone E2, and restate the body against `contracts/mission-write` (OpenAPI Mission row variants) instead of the retired package schemas.
- Operator decision needed: fold `agent`/`model` into #443 WP08 (13.0.0) or accept waiting for the next major (FR-039)?
- Label gap: none

### #262 — Mission Status contract: specify the read-surface degrade / fail-closed policy in contracts/mission-status
- Type: Task → Task
- Priority: P2 → none (close)
- Milestone: close
- Disposition: superseded — the read service no longer chooses between coordination and primary surfaces. #380 (PR #387) removed coordination-topology resolution, and #418 (PR #419) keeps ledgers by `mission_id` in the service's own storage (persistence ruling of 25 Dec). The unreadable and unparseable outcomes are now named contract states (`ledger: unreadable|unparseable`; #443 FR-014).
- Evidence: `contracts/mission-status/CHANGELOG.md:217-219` ("The service no longer resolves the Mission's coordination topology…") and `:93` (#418) at origin/main; `contracts/mission-status/examples/MissionOverview.unreadable.yaml`, `MissionOverview.mission-ledger-unparseable.yaml`; Wayfinder `architect-rulings-2026-12-25-events-persistence-and-checkout-independence.md`; #443 FR-014.
- Action proposed: close as not planned. Comment: "Read-surface selection was removed (#380, #418); ledger read states are in the contract. Core's port (core #5631) is Core's."
- Operator decision needed: none
- Label gap: none

### #264 — SemanticCheckEvaluated.recommended_action: decide and document whether it depends on strictness
- Type: Task → Task
- Priority: P3 → P3 (until closed)
- Milestone: close
- Disposition: superseded once #443 lands — `SemanticCheckEvaluatedPayload` exists only in the Python package (`glossary.py`), which FR-040 retires. It is not among FR-004's 32 Mission-level variants or the 3 work-package kinds, so Events 13 has no contract for it. The field's meaning is Core's glossary vocabulary (core #7202).
- Evidence: `src/spec_kitty_events/glossary.py` and `schemas/semantic_check_evaluated_payload.schema.json` at origin/main; no match in `contracts/`; #443 spec FR-004 (variant list in interface-proposal §3.4), FR-040; ruling 1 ("event types … not preserved automatically").
- Action proposed: add `Closes #264` to #443. Comment: "the payload retires with the package; the meaning of recommended_action is Core's (core #7202)."
- Operator decision needed: none
- Label gap: "superseded once #443 lands" (see below)

### #265 — docs-build: confirm the required check builds on a fork PR that touches the docs (GitHub Packages install)
- Type: Bug → Task
- Priority: none → P3 — a confirmation still waiting on its trigger; no failure has been seen.
- Milestone: E5
- Disposition: deferred — still unobserved. The only fork PR ever opened is #189, which predates the observation window. The install now pulls `@open-kitty/doc-toolkit` 0.9.1 and `@open-kitty/design` from GitHub Packages with `GITHUB_TOKEN`. Reopen when: the first fork PR touches a docs-build path (verify `npm ci`), or a 401/403 is seen.
- Evidence: `.github/workflows/docs-site.yml:75,133-144` and `site/.npmrc` at origin/main; `site/package.json:25-26`; PR list (GET pulls, state=all: only #189 is from a fork).
- Action proposed: set type Task, P3, E5, and label `status:deferred`.
- Operator decision needed: none
- Label gap: none

### #268 — Services: accept the 5-key profile_source status actor once core raises its spec-kitty-events floor
- Type: none → Task
- Priority: none → none (close on landing)
- Milestone: close
- Disposition: superseded once #443 lands — the read half is already done (PR #324, `service/CHANGELOG.md:38`). The write gate remains (`Actors.writable` refuses the 5-key actor). #443's typed `ActorRecord` carries `profile_source` as an optional member, and states "the `profile_source` vocabulary and the rule … are Core's own invariants. Events no longer checks them." FR-042 also retires the core-pin trigger.
- Evidence: `service/command-cli/src/main/java/org/speckitty/commandcli/domain/authority/Actors.java:42-49` (writer gate) at origin/main; #443 interface-proposal.md:162-178 (ActorRecord); spec FR-001, FR-042.
- Action proposed: add `Closes #268` to #443. Confirm in WP03 that `Actors.writable`'s gate is removed.
- Operator decision needed: none
- Label gap: "superseded once #443 lands"

### #271 — NthCallFaultyFileOps: inject faults on close() and size() (untested status-log branches)
- Type: none → Task
- Priority: P3 → P3 — a test-only gap with no observed failure.
- Milestone: E3
- Disposition: live-work — `Counting.size()` still passes through without `next(...)`. #443 WP03 T021 re-specifies the repair (FR-009), so the statuslog session may be rewritten.
- Evidence: `service/event-log/src/test/java/org/speckitty/missionstatus/adapter/out/statuslog/NthCallFaultyFileOps.java:104-106` at origin/main; #443 FR-009, WP03 T021.
- Action proposed: set type Task, P3, E3. Re-check after #443 lands; if WP03 replaces the session, close it or restate it against the new repair code.
- Operator decision needed: none
- Label gap: none

### #272 — NFR001 cold-ratio limit: record the contended-machine data and decide on an idle-machine rule or a re-measure
- Type: none → Task
- Priority: P3 → P3 — the local gate cannot tell load from a regression, and CI is fine.
- Milestone: E3
- Disposition: live-work — the limit is still 70 with no idle-machine rule. The data is recorded only in mission evidence. `testing-flakiness.md` does not exist in this repo, and core ADR 2026-10-05-2 is Core's. #443 NFR-002 keeps the budgets unchanged.
- Evidence: `service/src/test/java/org/speckitty/missionstatus/perf/PerfBudgets.java:51-53` at origin/main; `.kittify/evidence/01M6NRWWS9V8TDQTY59V84GJQA/evidence.md:68`; #443 NFR-002, WP04 Acceptance ("no ceiling changed").
- Action proposed: set type Task, P3, E3, and narrow it to "document the idle-machine rule next to `PerfBudgets`". Drop the Core-ADR recording step.
- Operator decision needed: none
- Label gap: none

### #273 — Charter: regenerate after the 2026-10-29 amendment (charter.md still dated 2026-04-20, charter.yaml framework: pytest)
- Type: none → Task
- Priority: P3 → P3
- Milestone: E6
- Disposition: deferred — still true on main: `charter.md:5` says `Generated: 2026-04-20T07:35:23Z` and `charter.yaml` says `framework: pytest`. #443 hand-amends the charter in WP02 T011, WP05 T048 (Testing and Languages policy) and WP07 T060, and `framework: pytest` becomes wrong once the Python package goes. Reopen when: #443 has landed. Then check once whether `charter generate` reproduces the amended charter.
- Evidence: `.kittify/charter/charter.md:5`, `.kittify/charter/charter.yaml:6` at origin/main; #443 WP05 T048, WP02/WP03/WP07 owned files list `charter.md`/`charter.yaml`.
- Action proposed: P3, E6, `status:deferred`. Comment that #443 rewrites the charter by hand, so the regenerate check follows it.
- Operator decision needed: none
- Label gap: none

### #274 — Mission records of events-domain-services-home cite unreachable commits; baseline anchor cannot be recorded (data point for core #4277)
- Type: none → Task
- Priority: P3 → P3
- Milestone: E6 (or close)
- Disposition: responsibility-question — the blocking work (an explicit-anchor option for multi-commit rebase landings) is in Core's `spec-kitty accept`/`migrate` (core #4277). The records here are historical Mission artefacts, and ruling 5 (no migration machinery) argues against a correction pass. Candidate owner: Core.
- Evidence: issue body; `kitty-specs/events-domain-services-home-01M64MSB/meta.json` present at origin/main. Core #4277 state is unverified (no access).
- Action proposed: add `home:core`. Either post the data point on core #4277 and close this as not planned, or keep it parked with `status:blocked`.
- Operator decision needed: are historical Mission records worth correcting at all, or should this close once the data point is on core #4277?
- Label gap: none

### #277 — Read service: artifact listing reads the content of every eligible file just to compute a `readable` flag
- Type: none → Bug
- Priority: none → none (close)
- Milestone: close
- Disposition: superseded — PR #387 (#380) removed `/missions/{missionId}/artifacts` and `/artifacts/content` together with `ArtifactQueryService`, under "records and factual views": these routes serve no ledger record.
- Evidence: PR #387 file list (`removed .../application/query/ArtifactQueryService.java`, `MissionArtifactQuery.java`, test); `contracts/mission-status/CHANGELOG.md:266-268` at origin/main; `contracts/mission-status/paths/` has no artifacts path.
- Action proposed: close as not planned. Comment: "route retired by #387 (#380)".
- Operator decision needed: none
- Label gap: none

### #296 — service.yml: recurring Maven Central 429s while resolving :build-logic plugins (add a dependency cache/mirror)
- Type: none → Bug
- Priority: P2 → none (close)
- Milestone: close
- Disposition: redundant — #363 restates the same symptom with a diagnosis. PR #343 added caching on the native legs, and PR #369 fixed the root cause (setup-gradle cleanup pruning the plugin classpath). The asked-for mirror and retry were deliberately not added.
- Evidence: `.github/workflows/service.yml:272,411,556,684` (`cache-cleanup: never`) at origin/main; PR #369 body (diagnosis runs 50622126898…50630011519); PR #343. Since 2026-12-20, I opened the logs of five failed `service.yml` runs (51662931029, 51922696039, 51869335281, 51787624756, 51998392177); none shows `status code 429`/`Too Many Requests`. The other eight failed runs I did not open.
- Action proposed: close as a duplicate of #363 (label `duplicate`), pointing to #369 and #370.
- Operator decision needed: none
- Label gap: none

### #300 — diary: order rows by the instant of 'at', not its string spelling
- Type: none → Bug
- Priority: none → none (close on landing)
- Milestone: close
- Disposition: superseded once #443 lands — `diary.py` is retired (FR-040). Record order becomes ascending `event_id` and `at` no longer orders records (FR-020). `at` must be `…+00:00` and is "compared as an instant wherever it is compared" (FR-026). The one fold replaces both Java folds (FR-010). That fixes the reported erase-by-spelling defect at the contract level.
- Evidence: #443 spec FR-010, FR-020, FR-026, FR-040; issue comment of 2026-12-19 (deferred to Events 13).
- Action proposed: add `Closes #300` to #443. Ask WP04's goldens to include a delayed or non-UTC-spelled case (SC-004 already covers a delayed observation).
- Operator decision needed: none
- Label gap: "superseded once #443 lands"

### #310 — scenario_contract: Examples cells, placeholder substitution and title trimming differ from Gherkin 28
- Type: none → Bug
- Priority: none → P3 — fails closed, and no feature hits it.
- Milestone: E5
- Disposition: deferred — still present: `_split_cells` unescapes only `\|`, and the reader uses `str.strip()`. #443 WP05 owns `scripts/ci/scenario_contract.py` and moves `acceptance` to "Gradle acceptance (scenario contract and `@jvm` scenarios)" (T047), but does not say whether the Python reader survives. Reopen when: #443 WP05 settles the checker's form; if the Python reader goes, close.
- Evidence: `scripts/ci/scenario_contract.py:277-281` (`_split_cells`), `:578` (`_substitute`) at origin/main; #443 WP05 owned files and T047. **Dangling parent:** native parent #121 is CLOSED.
- Action proposed: P3, E5, `status:deferred`. Remove the native parent link to closed #121.
- Operator decision needed: none
- Label gap: none

### #311 — scenario_contract: a Groovy include continued after a blank or comment-only line is not read
- Type: none → Bug
- Priority: none → P3 — a NIT that fails safe. This repo's settings are Kotlin.
- Milestone: E5
- Disposition: deferred — `_INCLUDE_RE` is unchanged. Same trigger as #310 (whether the checker survives #443 WP05).
- Evidence: `scripts/ci/scenario_contract.py:1977` at origin/main; **dangling parent #121 (CLOSED)**.
- Action proposed: P3, E5, `status:deferred`, remove the parent link. Consider closing as won't-fix: no Groovy settings exist or are planned.
- Operator decision needed: none
- Label gap: none

### #312 — events.scenarios: pin the Rule-prefixed and named-Examples pickle names against real Cucumber
- Type: none → Task
- Priority: none → P3 — fails closed.
- Milestone: E5
- Disposition: deferred — `junit_testcase_name` exists, and no `@jvm` feature under `tests/scenarios/` uses `Rule:` or a named `Examples:` (grep found none). Same trigger as #310. #443 WP08 adds `@jvm` scenarios, which could include one such shape cheaply.
- Evidence: `scripts/ci/scenario_contract.py:2247` at origin/main; `git grep 'Rule:' tests/scenarios/**/*.feature` gives nothing; #443 WP08 T030.
- Action proposed: P3, E5, `status:deferred`. Same cluster as #310/#311 (none of the three needs a parent).
- Operator decision needed: none
- Label gap: none

### #314 — service-release.yml: run changelog release-check --service-version before publishing
- Type: none → Bug
- Priority: P3 → P2 — #443 deletes `publish-release.yml` (FR-050), the only workflow that runs `changelog.py release-check`. That would leave the single v13 line with no changelog guard.
- Milestone: E1
- Disposition: live-defect — `service-release.yml` runs no `release-check` on origin/main or on #443's branch. #443 WP07 T057/T059 move `v*` to `service-release.yml` and change `changelog.py collect`/`release_check`. `contracts/tools/release_check.py` checks lockstep versions, not pending fragments. WP07 does not say that `service-release.yml` runs `changelog.py release-check`.
- Evidence: `git grep release-check .github/workflows` gives only `publish-release.yml:76` on both refs; #443 spec FR-050 ("`publish-release.yml` is deleted"), WP07 T057, T059, Acceptance.
- Action proposed: propose to #443 WP07 that `service-release.yml` runs `changelog.py release-check --version "$tag"` before any build on tag pushes (warning on rehearsal), with the workflow test, and add `Closes #314` to #443.
- Operator decision needed: fold into #443 WP07 (recommended), or accept a v13 line without the guard?
- Label gap: none

### #316 — Reducer: a partial later claim lets an earlier replant lose to an even earlier transition
- Type: none → Bug
- Priority: none → none (close on landing)
- Milestone: close
- Disposition: superseded once #443 lands — `AnnotationFold` was already deleted (PR #387) and `diary.py` retires (FR-040). Under #443 a claim is recorded only in an annotation (FR-038), and no slot is read from a transition. F7 sets each slot from the latest annotation in record order that carries it, and `null` clears it. That removes the transition-sourced stale slot in all three reproductions. FR-003 defines a claim as the full triple, and a release sends all three as `null`.
- Evidence: PR #387 file list (`removed .../AnnotationFold.java`); #443 spec FR-003, FR-038, interface-proposal.md:388 (F7); comment of 2026-12-19 (#317 consolidated here).
- Action proposed: add `Closes #316` (and so #317's case) to #443. Ask WP04 for a golden with a partial-triple annotation after an earlier full one, so the per-slot result is pinned.
- Operator decision needed: confirm that F7's per-slot rule (option (b) in this issue) is the intended answer. A Core writer that sends a partial triple can still pair two claimants' values; FR-003 puts the full-triple duty on Core.
- Label gap: "superseded once #443 lands"

### #318 — command-cli: ServiceLock.close() races a concurrent close (ClosedChannelException in DrainTest teardown)
- Type: Bug → Bug
- Priority: none → none (close)
- Milestone: close
- Disposition: delivered — commit 96694cee "closing the service lock twice is a no-op" (PR #419, merged 2026-12-26) made `close()` `synchronized` and idempotent. The race showed up in CI as recently as 24 to 26 Dec, before the fix: DrainTest `ClosedChannelException` in runs 51662931029, 51869335281 and 51922696039. I saw no recurrence in later failed runs. What remains of the issue's proposal: no two-thread unit test and no changelog fragment.
- Evidence: `service/launcher/src/main/java/org/speckitty/launcher/filesystem/ServiceLock.java:92-107` at origin/main; GET commits/96694cee/pulls gives #419; run logs as above.
- Action proposed: close as completed, citing PR #419 and ServiceLock.java:96. Optionally note that the concurrent-close unit test was not added.
- Operator decision needed: none
- Label gap: none

### #320 — Write-fold parity: an annotation's container wp_id/at spells differently in diary.reduce and command-cli
- Type: none → Bug
- Priority: none → none (close on landing)
- Milestone: close
- Disposition: superseded once #443 lands — the issue is Python↔Java parity (ruling 1). The fold-differential corpus is already deleted (PR #399). #443 deletes `WriteFold` and `StatusRowShape` (plan.md "Gone after the cut"), types `wp_id` as a string in closed rows (FR-001, FR-002), and reads lines through one strict reader (FR-030). So the Java read-back of a container `wp_id` does not survive either.
- Evidence: PR #399 (`removed scripts/conformance/generate_fold_differential.py`); #443 plan.md:146-150, spec FR-001, FR-010, FR-030, FR-046; ADR-0011:121.
- Action proposed: add `Closes #320` to #443.
- Operator decision needed: none
- Label gap: "superseded once #443 lands"

### #321 — Write-fold parity: diary.reduce reads a lone transition with an integer at that command-cli refuses
- Type: none → Bug
- Priority: none → none (close on landing)
- Milestone: close
- Disposition: superseded once #443 lands — this is the same class as #320. `StatusEvent.from_dict` retires (FR-040), and `at` becomes the fixed `YYYY-MM-DDTHH:MM:SS[.f]+00:00` string form (FR-026), so an integer `at` is refused by the contract.
- Evidence: #443 spec FR-026, FR-040, FR-046; PR #399.
- Action proposed: add `Closes #321` to #443.
- Operator decision needed: none
- Label gap: "superseded once #443 lands"

### #341 — Events CI independence under open-kitty (Clean Sweep CS-2)
- Type: none → Task
- Priority: none → none (close)
- Milestone: close
- Disposition: delivered — every row has a merged PR. #346 (whole suite on a GitHub-hosted runner, planning lane retired; `ci.yml:31` `runs-on: ubuntu-24.04`, no `SK_CI_APP`/blacksmith/`spec-kitty-planning` under `.github`). #342 (pr-pause-ci on `pull_request`; recent runs end `skipped`, not `startup_failure`). #343 (Gradle cache on the native legs). #344 (locked acceptance install). #345 (open-kitty commands and the rc attestation note). `pyproject.toml` URLs now point at open-kitty.
- Evidence: PRs #342-#346 (merged 2026-12-17, cross-referenced on #341); origin/main files above; Actions run history of pr-pause-ci.yml. Residue: a few `--repo spec-kitty/...` strings remain in historical release notes and ADR-0003:167, which are historical records.
- Action proposed: close as completed. **Separately (new, untracked):** `ci.yml` `suite` has been red on every `main` push since 2026-12-25 19:19Z (`ModuleNotFoundError: tomllib` in `scripts/release/python-client-wheel.py:47` under CPython 3.10, job 160827044705). File a new issue.
- Operator decision needed: none
- Label gap: none

### #356 — Own vulnerability auditing of released packages now that core cannot pip-audit Events
- Type: none → Task
- Priority: none → P2 — an Operator-ruled ownership with no scan in any workflow. It must be re-scoped for v13's artefacts.
- Milestone: E5
- Disposition: live-work (narrow) — the Python package it targets retires with #443 (FR-040). v13 publishes the Java natives and jar plus three generated Python client wheels (FR-050). The need ("each independently distributed product owns assurance of its own release") moves to those artefacts. The Operator's 2026-12-19 note deferring a Java scan was made while the package was still the product.
- Evidence: no `pip-audit`/OSV/dependency-check in `.github/workflows/*` at origin/main or on #443's branch; no `.github/dependabot.yml`; #443 FR-040, FR-050.
- Action proposed: P2, E5. Restate the body for the v13 artefacts: the client wheels' dependency lock and the services' Gradle dependency set, plus whether a finding blocks a release.
- Operator decision needed: does the 2026-12-19 deferral of the Java scan still hold now that Java is the sole product?
- Label gap: none

### #357 — Event-ledger page: native build is optional, not "native first"
- Type: none → Task
- Priority: none → P3 — a docs correction that Core relies on (Core ADR 2026-10-29-1 D-1 puts corrections here).
- Milestone: E6
- Disposition: live-defect (docs) — `event-ledger-writers-and-readers.md:223` still says "A native image runs first, with a JVM jar as fallback", unchanged on #443's branch. G-3 (`:253`) still carries the Lamport wording that #260's consolidation asks to correct. #443 WP06 owns `docs/architecture/**` but does not name this page. Much of the page describes Core's retired Python writers and may be stale as a whole after the cut.
- Evidence: `docs/architecture/services/event-ledger-writers-and-readers.md:223,245,253` on origin/main and on 9f1eaab0; #443 WP06 owned files; ADR-0009; FR-051.
- Action proposed: propose to #443 WP06 that it rewrites or retires this page (then `Closes #357`). Otherwise P3, E6, a docs PR after #443.
- Operator decision needed: none
- Label gap: none

### #363 — service.yml: Linux legs fail on Maven Central 429 resolving build-logic's kotlin plugin BOM despite cache hits (diagnose before fixing)
- Type: none → Bug
- Priority: none → none (close)
- Milestone: close
- Disposition: delivered — PR #369 diagnosed the cause (cleanup on `main` pruned the plugin classpath, about 239 files re-fetched) and set `cache-cleanup: never` on the six setup-gradle steps. The issue was reopened only to wait for #370's post-merge checks. Over 20–27 Dec, none of the five failed `service.yml` runs whose logs I opened (out of 13 failed runs listed) shows a 429. Their failures were DrainTest (#318), LockInteropSpikeTest and Windows test failures. I did not verify #370's explicit steps (first unpruned `main` save, the `diag-363` re-probe). #443 FR-042 retires the `lock-interop` leg that #370 asks to re-probe.
- Evidence: `.github/workflows/service.yml:272,411,556,684` at origin/main; PR #369 body; runs 51662931029, 51922696039, 51869335281, 51787624756, 51998392177 (grep `status code 429|Too Many Requests` = 0 each); #370 still open.
- Action proposed: close as completed (PR #369), and leave the remaining verification and growth-watch items to #370, which already carries them.
- Operator decision needed: accept the run-history evidence to close now, or wait for #370's `diag-363` re-probe?
- Label gap: none

## Cross-issue findings

- **Superseded once #443 lands (propose `Closes #N` in #443's body):** #264, #268, #300, #316, #320, #321. Each is matched to an FR in the blocks above. **Proposed for #443 to absorb rather than drop:** #314 (WP07: changelog release-check in `service-release.yml`; otherwise v13 has no fragment or notes guard), #357 (WP06: the event-ledger page), and possibly #261 (WP08: `agent`/`model` on Mission rows, or it waits for 14.0.0 under FR-039).
- **Already superseded or delivered on main, close now:** #256, #259, #277 (all PR #387); #262 (#380/#418); #318 (PR #419); #341 (PRs #342-#346); #363 (PR #369); #296 (duplicate of #363).
- **Cluster: scenario-contract reader (#310, #311, #312).** All fail closed and depend on whether `scripts/ci/scenario_contract.py` survives #443 WP05 (T047 says "Gradle acceptance (scenario contract and `@jvm` scenarios)" without saying which implementation). #310/#311 have a dangling native parent, #121 (CLOSED): remove the link. No new parent is needed.
- **Cluster: release-protection audit (#254, #255).** Both touch files that #443 WP07 T058 rewrites; sequence after #443. #255's missing `--write-expected` is exactly the tool WP07 needs.
- **Untracked main-red, for the Operator (outside this slice, no open issue found):**
  1. `service.yml` `native-command-cli (windows-x64)` has failed on every `main` push since 2026-12-26 09:32Z (first after PR #419), so required `service-gate` is red on main: `MissionRowFormTest.everyTypeHasAValidAndAnInvalidFixture` and `StorageDirectoryTest` path cases (run 51998392177, job 160772608669).
  2. `ci.yml` `suite` has failed on every `main` push since 2026-12-25 19:19Z: `tomllib` missing under CPython 3.10 in `scripts/release/python-client-wheel.py:47` (job 160827044705). Not a required check.
- **#443's FR-039 "adds only in a major"** makes closed-form additions after 13.0.0 breaking. Any accepted Feature that adds members to row forms (#261 here) should be decided before the v13.0.0 tag.
- **Label gap:** no label marks "superseded once #443 lands / close on landing" (candidates: `status:superseded-on-landing` or `blocked-by:#443`). `status:blocked` exists but means something else. The scenario-contract trio and #273 want a way to say "re-check after #443": `status:deferred` covers that.
- **Milestone fit:** every issue fit E1–E7 or close. No issue in this slice fits E4 or E7.
# Slice C triage: open-kitty/spec-kitty-events (27 Dec 2026)

Baselines verified: `origin/main` = `c17dc18b` (fetched 27 Dec, equal to local HEAD), and the #443 branch
`origin/kitty/mission-events-13-full-cut-01MASNQX` at `9f1eaab0` (spec, tasks.md, WP01–WP08 read;
#443 body: WP01–WP03 and WP08 done, WP04 in progress, WP05–WP07 not started). PR bodies read with
`gh api` GET: #443, #444, #408, #391, #428. All 29 issues currently have no type and no labels.
Nothing was written anywhere except this file.

### #365 — Docs: stale doc-toolkit pin, API pages missing validate_transition/profile_source, archived dossier page in the live nav (from doc-kitty#366)
- Type: – → Task
- Priority: – → P3 — docs accuracy. The remaining items go when WP05/WP06 retire the package and dossier pages.
- Milestone: E1 (closes with #443)
- Disposition: superseded (once #443 lands) — Item 1 is delivered: the pin is 0.9.1, the latest published version, and the guide no longer says "latest". Item 2: `validate_transition` was removed in #395. `profile_source` is now stated in the contract (`ActorRecord`), and `python-package.md` is retired with the package. Item 3: the dossier page goes with FR-044 (dossier retired) and WP06 (`docs/api/**`).
- Evidence: `site/package.json:26` `"@open-kitty/doc-toolkit": "0.9.1"` (#444; `npm view` lists 0.8.2–0.9.1); no "latest" in `docs/guides/docsite.md`; CLAUDE.md cites no toolkit version. The dossier page is still linked at `docs/api/README.md:38-40`, with `doc_status: active` at `docs/api/consumer-contract-dossier-v2.4.0.md:4`. `profile_source` is absent from `docs/api/*` on main, but on #443 it is at `contracts/mission-write/schemas/ActorRecord.yaml:45`. #443 spec FR-040, FR-044; WP06 owned_files `docs/api/**`.
- Action proposed: add `Closes #365` to #443. Name the dossier page (including its §7 review-rejection rules, which are legality content and frozen under Event Horizon) and `python-package.md` explicitly in WP06 T053, so nothing is missed. Comment that item 1 was delivered by #444.
- Operator decision needed: none
- Label gap: no label for "resolves with #443" (see cross-issue findings)

### #368 — Follow-ups from #364: nightly macOS lock-interop alerting; ADR-0009 amendment form
- Type: – → Task
- Priority: – → none (closing)
- Milestone: close
- Disposition: superseded — Item 1 is moot: #408 removed the macOS lock-interop leg and the nightly cron, and FR-051 rules out macOS CI. Item 2 was mostly done by #408: ADR-0009 now has an amendment status line and an amended `description`. Only the Deciders line still lists the 2026-12-18 decision alone.
- Evidence: PR #408 body ("The nightly `schedule` cron is removed"); `docs/adr/0009-macos-runs-the-service-jars.md:3` (description "Amended 2026-12-25…"), `:16-19` (status line), `:23` (Deciders: Operator 2026-12-18 only); #443 spec FR-051, C-007.
- Action proposed: close as completed. Comment: "Item 1 obsolete since #408 (no macOS CI, no cron). Item 2 done in #408's amendment header; the Deciders nit can ride along with any later ADR-0009 touch."
- Operator decision needed: none (optionally: should Deciders list the Operator's decisions of 2026-12-19 and 2026-12-25?)
- Label gap: none

### #370 — Follow-ups from #369: ci.yml/sonar.yml cleanup, post-merge cache verification, growth watch, upstream report
- Type: – → Task
- Priority: – → P3 — CI hygiene. No release or consumer depends on it.
- Milestone: E5
- Disposition: live-work — Item 1 is still live: `ci.yml` and `sonar.yml` use setup-gradle with the default cleanup, and only `service.yml` sets `never`. Items 2–3 are one-off observations that cannot be checked from an agent session (the cache API is unreachable). Item 4 (upstream report) is optional.
- Evidence: `.github/workflows/ci.yml:47` and `.github/workflows/sonar.yml:120` (setup-gradle, no `cache-cleanup`); `service.yml:272,411,556,684` `cache-cleanup: never`; the same holds on #443 (`service.yml:238…635`). #443 WP05 T047 rewrites `ci.yml`/`sonar.yml` (Java only) but does not mention cache cleanup.
- Action proposed: set type Task, P3, milestone E5. Narrow the body to item 1 plus a one-time item-3 cache-usage check. Drop item 2, since #369 has been on main for a week, unless the Operator wants the verification recorded.
- Operator decision needed: keep item 4 (report upstream to gradle/actions) or drop it?
- Label gap: none

### #373 — Follow-ups from #372: markdown-satteri split, token-free MCP route, docs detect safe.directory, cache-key test
- Type: – → Task
- Priority: – → P3 — docs-site tooling. Builds work today.
- Milestone: E6
- Disposition: live-work — #444 ("Refs #373") moved to 0.9.1 but resolved none of the four items. (1) The split persists: root `@astrojs/markdown-satteri` 0.4.4 beside a nested astro copy at 0.4.10. Fixing it needs doc-kitty to raise the peer. (2) The guide still says the MCP server "needs the same `read:packages` token" and names no token-free route. (3) The detect step has no `safe.directory`. (4) The cache-key test still hard-codes the version (now "0.9.1").
- Evidence: `site/package-lock.json:299-300` (0.4.4) and `:3256-3257` (`astro/node_modules/@astrojs/markdown-satteri` 0.4.10); `tests/test_docs_service_reference.py:49`; `docs/guides/docsite.md:93`; `.github/workflows/docs-site.yml:93-125` (no `safe.directory`); `tests/test_docs_site_workflow.py:98-101`; PR #444 body.
- Action proposed: set type Task, P3, milestone E6. Item 1 has a responsibility element: comment that it waits on doc-kitty's peer range (`home:open-packs` does not fit, and there is no doc-kitty home label). Not verified: whether the "dubious ownership" log line still appears in current docs-site runs. Item 3 is unchanged in the workflow, but no run log was read.
- Operator decision needed: none
- Label gap: no `home:doc-kitty` label for the item-1 dependency

### #375 — Conformance goldens should record the refusal category, not the Python exception class
- Type: – → Task
- Priority: – → none (closing)
- Milestone: close
- Disposition: superseded — The Operator's comment of 23 Dec makes this an observation for Core's Shattered Glass II, with "Do not change anything in Events". The Events-side consequence is tracked in #376, and ADR-0011 retires the Python reference goldens altogether.
- Evidence: the issue comment of 2026-12-23; ADR-0011 (`docs/adr/0011-events-becomes-java-only.md`); #443 FR-040, FR-046 (parity assertions retired); WP04 T040 (golden ledgers replace the Python corpora).
- Action proposed: close as not planned. Comment: "Per the Operator's direction of 23 Dec this was an observation for Core (Shattered Glass II); the Events side is #376, which the 13.0.0 cut (#443) removes."
- Operator decision needed: none
- Label gap: none

### #376 — Retire the Python class-name dependency in refusal goldens (next natural service release)
- Type: – → Task
- Priority: – → P2 — test-support debt, removed by the cut. P2 only so that WP04 confirms the removal.
- Milestone: E1 (closes with #443)
- Disposition: superseded (once #443 lands) — WP04 T040 replaces the Core-generated goldens with Events-owned golden ledgers, and FR-046 retires the parity assertions. The class-name switches go with them. They are still present on the branch, because WP04 is in progress.
- Evidence: on main and the #443 branch: `service/src/test/java/org/speckitty/missionstatus/testsupport/GoldenComparison.java`, `…/rest/GoldenRoutesTest.java`, `…/stream/StreamGoldenTest.java`, `…/conformance/golden/GoldenSuiteTest.java`; WP04 objective "replace the Python corpora with golden ledgers", T040; WP05 T046 "Java tests reading package fixtures re-pointed at WP04's goldens or deleted"; FR-046.
- Action proposed: add `Closes #376` to #443, and add a WP04 acceptance line: "no test maps a Python exception class name; refusal fixtures are selected from a literal table". The `--write` regeneration hazard becomes moot once the goldens are Events-owned.
- Operator decision needed: none
- Label gap: "resolves with #443"

### #383 — Backlog: coordination_ref_commit before migration step 4 (Core consumer finding D-E3)
- Type: – → Task
- Priority: – → none (closing)
- Milestone: close
- Disposition: delivered — The surface is gone. #416 removed `coordination_ref_commit`, #419 removed `WRITE_LOCATION_UNVERIFIED`, and ADR-0007 was superseded by ADR-0010 (ledgers are in the service's own storage, addressed by `mission_id`). No Mission topology blocks a write through the service any more.
- Evidence: `contracts/mission-write/CHANGELOG.md:191-193` ("`WRITE_LOCATION_UNVERIFIED` (422) is removed"), `:225-231` (`coordination_ref_commit` gone); `docs/adr/0007-write-service-commits-coordination-status-by-ref.md:3` ("Superseded 2026-12-25 by ADR-0010"); PRs #416, #419; ruling 4 (persistence, 25 Dec).
- Action proposed: close as completed. Comment: "Obsolete: coordination_ref_commit removed in #416, WRITE_LOCATION_UNVERIFIED in #419 (ADR-0010). Core writes every Mission by mission_id."
- Operator decision needed: none
- Label gap: none

### #384 — Backlog: read-service fault isolation: one unreadable ledger fails /missions and /project
- Type: – → Bug
- Priority: – → P1 — one bad ledger failing the whole listing counts as "broken software" for 13.0.0. #443 is planned to fix it.
- Milestone: E1 (closes with #443)
- Disposition: superseded (once #443 lands) — Still live on main: an unparseable status log throws `LEDGER_UNPARSEABLE` out of the per-Mission read, so the listing fails, while an Events 12 log is marked per Mission. #443 WP04 T038/FR-014 specify `ledger: unparseable` per Mission in `GET /missions`, which isolates the fault. The `.kittify/` header trigger is gone: since #419 the read service reads its own storage, `/project` is a 404, and `.kittify/` is never opened.
- Evidence: `service/src/main/java/org/speckitty/missionstatus/application/query/MissionStatusQueryService.java:695-703` (EVENTS_12 kept per Mission, otherwise `throw refuse(LEDGER_UNPARSEABLE…)`); `service/README.md:102` (".kittify/ … never opened"); `OutOfScopeRoutesTest.java:43` (`/project` 404); #443 spec FR-014 and WP04 T038 ("`GET /missions` with `ledger: unparseable`"); branch example `contracts/mission-status/examples/MissionOverview.mission-ledger-unparseable.yaml:21`.
- Action proposed: add `Closes #384` to #443, plus a WP04 golden: a listing with one unparseable ledger stays whole and marks that Mission.
- Operator decision needed: none. The contract change named in "To decide" is the one FR-014 makes.
- Label gap: "resolves with #443"

### #385 — Backlog: read-service detail routes and stream enrichment (rest of #957 / Core finding D-E2)
- Type: – → Feature
- Priority: – → none (closing)
- Milestone: close
- Disposition: delivered — The Mission and work-package detail routes have been served since #419 (#418). The `/events` transition event has carried the full history record (`reason`, `reviewVerdict`, `policyMetadata`) since #416. #443 FR-014 then serves the stored row unredacted.
- Evidence: `contracts/mission-status/paths/missions_missionId.yaml:1-6` and `missions_missionId_work-packages_wpId.yaml:1-6` ("served since spec-kitty-events#418; spec-kitty-events#385"); `contracts/mission-status/schemas/TransitionEvent.yaml:33-34` (`record: $ref HistoryTransitionRecord.yaml`, added in 4bcf097e/#416), `HistoryTransitionRecord.yaml:33-35` (`reason`, `reviewVerdict`, `policyMetadata` required); `OutOfScopeRoutesTest` now guards only `/detail`, `/drift`, `/ops/invocations`.
- Action proposed: close as completed. Comment citing #419 (detail routes) and #416 (stream record).
- Operator decision needed: none
- Label gap: none

### #386 — Follow-ups from #378: schema/model pattern, name normalisation, public API, persisted schema, read-service refusal
- Type: – → Task
- Priority: – → P2 — one surviving contract decision. A bound must ship in 13.0.0 or wait for 14 (FR-052 lockstep, majors only).
- Milestone: E2
- Disposition: live-work (narrowed). Superseded by #443 (FR-040, package retired): items 1, 3 and 4, the envelope `source` pattern and the `transition_row_plain.json` fixture. Delivered on main: item 5, because `RowClassifier` reads `definition` and refuses rows without it. Also delivered: the `RequestContext.yaml`/`WorkPackage.yaml` `.*$`/`.+$` patterns, which no longer exist. Two things survive into the Java-only contract. (a) Item 2: `StateName` has `minLength: 1` but no `maxLength` and no stated comparison rule (code point vs NFC). (b) Plain `^…$` ULID patterns have no `(?![\s\S])` guard (trailing-newline divergence against ECMA).
- Evidence: branch `contracts/mission-write/schemas/StateName.yaml` (only `minLength: 1`); `RowClassifier.java:79-81` on main; `git grep 'pattern:.*\.\*\$'` empty on main and branch; branch `contracts/mission-status/schemas/AnnotationEvent.yaml:27` `'^[0-9A-HJKMNP-TV-Z]{26}$'`; no bare `\s` outside `[\s\S]` in any `contracts/mission-*/schemas` on main or branch. #443 C-009's own example (`^[^\s\u0000-\u001f…]+$`) uses a bare `\s`, the divergence this issue fixed.
- Action proposed: set type Task, P2, milestone E2. Narrow the body to (a) and (b). Raise (a) with the #443 WP03/WP04 compatibility review. Suggest correcting the C-009 example in the #443 spec.
- Operator decision needed: should open state names get a length bound, and should comparison be stated as code point (no normalisation)? If yes, before v13.0.0; otherwise it waits for 14.0.
- Label gap: none

### #390 — Represent Mission-level step progression in the services (D-E5)
- Type: – → Feature
- Priority: – → none (closing)
- Milestone: close
- Disposition: delivered — #428 (#402) added the Mission-rows write route with step-progression rows (`MissionRunStarted`, `NextStepIssued`, `NextStepAutoCompleted`, …), with a `stale_from_step` continuity check, served through `/missions/{id}/history` and `missionPosition`. #443 WP08 keeps them as typed variants. The guard-outcome part is #393.
- Evidence: `contracts/mission-write/paths/missions_missionId_mission-rows.yaml:20-21`; `contracts/mission-write/schemas/MissionRow.yaml:7,52`; `contracts/mission-write/CHANGELOG.md:74` (`stale_from_step`); PR #428; #443 FR-004, US3.
- Action proposed: close as completed. Comment: "Delivered by #428 (Mission-rows route and history); guard outcomes continue in #393."
- Operator decision needed: none
- Label gap: none

### #393 — Record the guard outcomes of a Mission-level step transition (closed mission_next shapes)
- Type: – → Feature
- Priority: – → P1 — Core needs a carrier (roadmap §9), and the timing has changed: under #443 FR-039/FR-052 ("adds only in a major") a member added to the closed `NextStepIssuedRow` after v13.0.0 waits for 14.0.
- Milestone: E4
- Disposition: live-work — Still missing on main and on #443. `NextStepIssuedRow` is closed and has no `guard_outcomes`. The issue's "after 13.0.0" plan predates the lockstep, majors-only rule. Recording outcomes is fact recording, not adjudication, so it fits Event Horizon.
- Evidence: branch `contracts/mission-write/schemas/NextStepIssuedRow.yaml:5,33` (`additionalProperties: false`, payload closed; members `run_id, step_id, agent_id, actor, mission_slug, from_step, event`); `git grep -i guard` finds nothing on the step rows; `src/spec_kitty_events/mission_next.py:136-319` (`extra="forbid"`); #443 FR-039, FR-052; the existing shape to mirror is `OperationalFactRequest.progression-outcome.yaml:22` `guard_outcomes`.
- Action proposed: set type Feature, P1, milestone E4. Ask the Operator whether to fold it into #443 WP08 (optional `guard_outcomes` and a refused result on step rows) or to accept waiting for 14.0.
- Operator decision needed: include the step-row guard-outcome carrier in v13.0.0, or accept that it cannot ship in 13.x?
- Label gap: none

### #392 — Follow-ups from #391: fixture authoring ownership, read-side fold differential, charter wording, Core-checkout test
- Type: – → Task
- Priority: – → P3 — removed by the cut.
- Milestone: E1 (closes with #443)
- Disposition: superseded (once #443 lands). (1) Fixture authoring goes with the conformance package (FR-040). (2) The read-side fold differential is moot: there is one fold (FR-010) and the fold-differential corpus is retired (FR-046). (3) The charter wording is already amended on the branch by WP02 T011. (4) The Core checkout and pin are retired (FR-042), but the test's detection is still `with.path == "core"` only, so a Core checkout under another path would pass. (5) `scripts/conformance/` is retired (FR-040).
- Evidence: main `.kittify/charter/charter.md:68` still has "corpus oracle, golden regeneration"; the branch has no match. Branch `tests/test_service_workflows.py:246-260` (`_checks_out_core` path-only; asserts no Core checkout and no `core-pin.json`); #443 FR-040, FR-042, FR-046; WP02 T010, T011.
- Action proposed: add `Closes #392` to #443. Optionally widen `_checks_out_core` to match `with.repository` containing `spec-kitty`, since the test is the guarantee that the services have no Core coupling.
- Operator decision needed: none
- Label gap: "resolves with #443"

### #400 — Follow-ups from #399: non-dict payload as Events 12, reader agreement on duplicates and force/reason
- Type: – → Task
- Priority: – → P3 — every item is in the Python readers being retired.
- Milestone: E1 (closes with #443)
- Disposition: superseded (once #443 lands) — Items 1–5 are in `status.py`/`diary.py` (FR-040). In Java there is one fold (FR-010) and one stored-row equality (FR-025). A disagreeing duplicate is reported and marked rather than resolved by sort order (FR-016), which also covers item 4 (annotations sharing an `event_id`). Events 12 detection is removed (FR-029).
- Evidence: the issue cites `status.py:546-552`, `diary.py:1374,1658,938`; #443 FR-010, FR-016, FR-025, FR-029, FR-040, NFR-004.
- Action proposed: add `Closes #400` to #443.
- Operator decision needed: none
- Label gap: "resolves with #443"

### #403 — contracts/tools/breaking_check.py silently truncates findings at 20 per kind
- Type: – → Bug
- Priority: – → P2 — breaking-change detection (E2). #443 FR-052 makes `breaking_check` the enforcer of "adds only in a major", so silent truncation weakens a 13.x guarantee.
- Milestone: E2
- Disposition: live-defect — Still present on main and on #443. The second paragraph (the pre-final `1.0.Z` rule) is superseded by FR-052's lockstep versions (WP02 T009 teaches the tool the lockstep rule). No workflow runs `breaking_check` on main or on the branch.
- Evidence: `contracts/tools/breaking_check.py:141,821,840,897` (main); `:150,830,849,906` (branch); `git grep breaking_check .github Makefile` is empty on both; #443 FR-052, WP02 T009.
- Action proposed: set type Bug, P2, milestone E2. Narrow to the truncation: print all findings, or print a count and offer `--all`. Ask whether #151 (wiring the tool into CI) should be scheduled with it.
- Operator decision needed: should `breaking_check` run in CI? FR-052 relies on it, but nothing runs it.
- Label gap: none

### #406 — Follow-ups from #387: refusal precedence, WP-row secret denial, README path claims, cache key
- Type: – → Task
- Priority: – → P3 — nearly all items are delivered or removed by the cut.
- Milestone: E1 (closes with #443)
- Disposition: superseded (once #443 lands). (1) Refusal precedence: one line reader (F0, FR-030) and `EVENTS_12_LOG` removed (FR-029). (2) WP-row secret denial: settled by the ruling and #411/#419, and all redaction is then retired (FR-027/FR-043). (3) README path claims: `MissionDirectory.wellFormed` is gone on main and `service/README.md:102` states the allowlist. (4) Cache key: keyed by `MissionRef` (#419). (5) `OpenNames`/`PyText`: the `Py*` classes are deleted (FR-010). (6) Missing ledger: a Mission without a ledger is a 404 (#419). (7) Read fold vectors: one fold. (8) Malformed log fails the listing: see #384 (FR-014). (9) Nits: `mission-dropped` survives on the branch, and ADR-0002's "wayfinder ADR-0008" is still unlinked.
- Evidence: `ProjectionCache.java:67-70` (`Map<MissionRef,…>`); `git grep wellFormed` is empty on main; `contracts/mission-status/paths/missions_missionId.yaml:6-9` (no ledger means 404); `docs/adr/0002-events-domain-owns-its-services.md:195-196` (unlinked); #443 FR-010, FR-014, FR-027, FR-029, FR-030, FR-043.
- Action proposed: add `Closes #406` to #443 and put the two nits (ADR-0002 link, `mission-dropped` wording) in WP06.
- Operator decision needed: none
- Label gap: "resolves with #443"

### #409 — ci(service): keep the case-insensitive and process-test-floor checks on Linux after the macOS removal
- Type: – → Task
- Priority: – → P3 — CI evidence gap, low risk.
- Milestone: E5
- Disposition: live-work (narrowed) — The case-insensitive item is superseded. #419 (f8200367) removed `onACaseInsensitiveVolume…`, because ledgers are now keyed by `mission_id` in the service's own storage, so there is no caller-spelled directory to collide. The process-test floor is still missing. `command-cli`'s `check` runs `processTest`, but the `gradle` job has no floor, and floors exist only on the native legs.
- Evidence: `git show f8200367` removes `onACaseInsensitiveVolumeTheLedgerLockExcludesAWriterSpellingTheDirectoryInAnotherCase`; `service/command-cli/build.gradle.kts:14-15` (`check` depends on `processTest`); `.github/workflows/service.yml:462,465,576` (`native-tag-floor` only on native legs); the branch has the same shape. PR #408 removed `jar-journey`, which held the `--floor 10`.
- Action proposed: set type Task, P3, milestone E5. Narrow to "a processTest floor in the Linux gradle job". Comment that the casefold item is obsolete since #419.
- Operator decision needed: none
- Label gap: none

### #410 — docs(service): remove stale mentions of the retired nightly corpus run
- Type: – → Task
- Priority: – → P3 — doc-only stale line.
- Milestone: E6
- Disposition: live-defect (docs) — Half fixed. `service/README.md` no longer mentions a nightly run. `docs/guides/running-the-service.md:249-250` still says "nightly, compares it with core's Python reducer over core's corpus", on main and on the #443 branch.
- Evidence: `git grep -i nightly service/README.md` is empty on main; `docs/guides/running-the-service.md:249` on main and branch; #391 retired `nightly-corpus`; #408 removed the cron. #443 WP06 owns `docs/guides/**` and rewrites the running-the-service guide (T053).
- Action proposed: add `Closes #410` to #443 and name the line in WP06 T053, or make a one-line docs PR now if 13.0.0 is far off.
- Operator decision needed: none
- Label gap: none

### #412 — contracts: decide whether a schema title change is a breaking (client type rename) change
- Type: – → Task
- Priority: – → P3 — the Operator declined a rule on 25 Dec. It becomes sharper under FR-052 (strict clients, lockstep).
- Milestone: E2
- Disposition: deferred — Still undecided on main and on #443. The branch's `contracts/README.md` discusses stable type names (`:393-410`), but the versioning rule does not say whether a title change is breaking. Reopen when: a contract change renames a titled schema, or `breaking_check` gains a generated-client type diff (see #403).
- Evidence: branch `contracts/README.md:204,393-410`; `contracts/versioning-and-compatibility.md` has no title or rename rule (grep empty); the Operator decision of 2026-12-25 in the issue body; #443 FR-039, FR-052.
- Action proposed: set type Task, P3, milestone E2, label `status:deferred`.
- Operator decision needed: none now. If the Operator wants it closed out with the 13.0.0 versioning doc, it is a one-line rule in WP02's document.
- Label gap: none

### #413 — contracts: generate the Python clients without the model-view and template workarounds
- Type: – → Task
- Priority: – → P3 — simplification. Most of it is answered by WP01.
- Milestone: E2
- Disposition: live-work (narrowed). Delivered by #443: the enum-check template patch is deleted and the stock enum check is kept (FR-036 (1)). Answered by WP01: the model view is kept deliberately and extended (it hoists titled enums and `oneOf`s and derives discriminators, FR-036 (4)). Remaining: the 352-line stdlib wheel packer `scripts/release/python-client-wheel.py`, which WP05 keeps as tooling.
- Evidence: #443 spec FR-036 items (1) and (4); WP03 T018; `research/spike-findings.md:71,92-108` (model view chosen); WP05 context ("What stays … `scripts/release/python-client-wheel.py`").
- Action proposed: once #443 lands, narrow the body to the wheel-packer simplification. P3, E2.
- Operator decision needed: none
- Label gap: none

### #417 — Design: one Events service shared by several projects, with activation-based registration and selectable storage
- Type: – → Feature
- Priority: – → P3 — design first. Not a delivery prerequisite, and not in roadmap §9's outstanding objective.
- Milestone: E7
- Disposition: live-work (design) — A valid need under the persistence ruling ("Events owns persistence"). The registration half overlaps Charter's activation, so its ownership is shared.
- Evidence: issue body (Operator ruling of 25 Dec); ruling 4 (persistence); #443 Out of scope (Core's own changes) and Non-goals; Wayfinder roadmap §9.
- Action proposed: set type Feature, P3, milestone E7. Add `home:charter` as a secondary home for the registration question, or note it in a comment.
- Operator decision needed: none now. Later: whether one registration serves both Charter and Events (Architect).
- Label gap: none

### #423 — Services: hardening deferred from the #419 review (skewed-clock ids, lock inode, read-side root, torn-tail diagnostic)
- Type: – → Task
- Priority: – → P2 — "base case first" (Operator, 25 Dec). One item weighs more after #443: FR-016 treats two lines sharing an `event_id` that are not JCS-equal as a conflicting identity that none of the lines folds, so a duplicate id minted by two clones now blocks that work package's projection instead of being resolved.
- Milestone: E3
- Disposition: live-work — Unchanged on main and on the branch. The `LedgerAppend.next` minting is the same, and there is no inode check. "Replay and fsync" has moved out (the comment of 26 Dec), and #443 FR-036 removes `DurabilityAck.fsynced` anyway. #443 FR-009 (torn tail = last byte not `\n`) settles the "whitespace-only tail" open point.
- Evidence: `service/command-cli/src/main/java/org/speckitty/commandcli/application/write/LedgerAppend.java:129,140` (main), `:123,151` (branch); no `fstat`/`fileKey` under `service/*/src/main`; #443 FR-009, FR-016, FR-020, FR-036.
- Action proposed: set type Task, P2, milestone E3. After #443 lands, drop the fsync and whitespace-tail bullets, and lead with the skewed-clock id item because of FR-016.
- Operator decision needed: none
- Label gap: none

### #425 — Read service: Mission-level rows on the scoped change feed (deferred from #402)
- Type: – → Feature
- Priority: – → P3 — no consumer. Core reads once per operation.
- Milestone: E4
- Disposition: deferred — Explicitly out of scope of #443 ("The Mission ledger in the change feed (#425, unchanged)"). Reopen when: a consumer such as mission-ui needs Mission-level rows on `GET /events?missionId=…`. Check then whether the addition fits 13.x under FR-039: the `mission-event` event name already exists, so only its scoped emission and a cursor change would be new.
- Evidence: #443 spec Scope "Out of scope"; `contracts/mission-status/paths/events.yaml:9,15` (six event names including `mission-event`, main and branch); PR #428 body ("#425: … no consumer yet").
- Action proposed: set type Feature, P3, milestone E4, label `status:deferred`.
- Operator decision needed: none
- Label gap: none

### #429 — Transition rows: an optional authority record (Charter ADR-0097 d5)
- Type: – → Feature
- Priority: – → keep (none set; in-flight)
- Milestone: E1
- Disposition: in-flight — #443 WP03 adds `authority` (`AuthorityRecord {kind, basis, source}`) to `TransitionRow` and to annotations (FR-002, FR-003). Remaining: the issue also asks for authority "on Mission-level step rows, if #402's route carries them". The branch's `NextStepIssuedRow` has no `authority`. Under FR-039 that member cannot be added in 13.x after release. Also still to do: the WP03 compatibility review and the rc integration.
- Evidence: branch `contracts/mission-write/schemas/TransitionRow.yaml:128-130`, `AuthorityRecord.yaml`, `AssertedAuthority.yaml`, `VerifiedAuthority.yaml`; `NextStepIssuedRow.yaml` (no authority); #443 body ("WP03 done … compatibility review pending"); FR-039.
- Action proposed: keep it in #443 (already "Closes … remainder of #429"). Settle Mission-level step-row authority explicitly in WP08, together with #393.
- Operator decision needed: does the authority record also go on Mission-level step rows in 13.0.0? Otherwise it waits for 14.0.
- Label gap: no "in-flight" label

### #432 — Persisted-row schemas: express the follow-up and RACI conditional rules (MissionRowForm has no if/then)
- Type: – → Task
- Priority: – → keep (none set; in-flight; Operator: must land before 13.0.0)
- Milestone: E1
- Disposition: in-flight — Rule 1 is restated without conditionals on the branch. `FollowUpRecordedRow` uses a `oneOf` on the kind (`commit` requires `commit_sha`, `pr` requires `pr_number`), and FR-007 drops the package schemas, so `MissionRowForm`'s missing `if`/`then` no longer matters. Rule 2 was withdrawn ("Keep optional"). Remaining: WP08's compatibility review (pending per #443's body) and the services/client agreement check (SC-010/SC-013).
- Evidence: branch `contracts/mission-write/schemas/FollowUpRecordedRow.yaml:16,33-53,90-102`; #443 FR-005, FR-007; #443 body (WP08 "compatibility review pending").
- Action proposed: none beyond #443. It is already in "Closes … remainder of #432".
- Operator decision needed: none
- Label gap: no "in-flight" label

### #433 — Read service: Mission-ledger follow-ups from #428 (stream foreign-row check, diagnostic noise, participants redaction)
- Type: – → Bug
- Priority: – → P3 — item 1 is a narrow window (a foreign row appended while a watch is open). Item 2 is log noise only. Item 3 is done.
- Milestone: E3
- Disposition: live-defect — Items 1–2 are stated in #428's fragments. I did not re-verify them in code. #443 WP04 rewrites the read side (FR-014 keeps `/events`), so recheck after WP04. Item 3 was done in #428, and all redaction is retired by FR-027 anyway.
- Evidence: issue body; PR #428 body ("#433: read-service follow-ups"); #443 FR-014, FR-027, WP04 T038.
- Action proposed: set type Bug, P3, milestone E3. Remove item 3 from the body. After WP04, re-check items 1–2 against the new `ChangeFeed`.
- Operator decision needed: none
- Label gap: none

### #436 — Events becomes Java-only: contracts as source of truth, Core on generated clients (start before 13.0.0)
- Type: – → Feature
- Priority: – → keep (none set; in-flight)
- Milestone: E1
- Disposition: in-flight — This is #443, Mission `events-13-full-cut-01MASNQX`. Remaining: WP04 (one fold, read contract; in progress), WP05 (retire the Python package, re-home CloudEvents), WP06 (docs, Wayfinder drafts), WP07 (single `v13.0.0` release line), the compatibility reviews of WP03, WP04 and WP08, and Core S1b-α integrating an rc (SC-001). The Operator handles the tag ruleset (C-006).
- Evidence: PR #443 body (progress table); spec SC-001–SC-014, C-004, C-006; ADR-0011.
- Action proposed: none (already closed by #443). Consider adding to #443's body the "Closes" items proposed here: #365, #376, #384, #392, #400, #406, #410.
- Operator decision needed: none in this item. See #393 and #429 for the "adds only in a major" timing decisions.
- Label gap: no "in-flight" label

### #438 — CanonicalKey: Java omits idempotency_key, Python includes it (dedup can diverge)
- Type: – → Bug
- Priority: – → keep (none set; in-flight)
- Milestone: E1
- Disposition: in-flight — The rule is settled in the spec: FR-025 makes stored-row equality the JCS bytes of the whole stored row, `idempotency_key` included, and FR-010 deletes `CanonicalKey`. Remaining: the implementation. `CanonicalKey.java` is still on the branch (WP04 in progress).
- Evidence: #443 spec FR-010, FR-016, FR-025; branch still has `service/domain-model/src/main/java/org/speckitty/missionstatus/domain/model/CanonicalKey.java`.
- Action proposed: none (in #443's Closes).
- Operator decision needed: none
- Label gap: no "in-flight" label

### #440 — Write fold: a programming defect in the status-log fold surfaces as 409 LEDGER_UNPARSEABLE, not 500
- Type: – → Bug
- Priority: – → keep (none set; in-flight)
- Milestone: E1
- Disposition: in-flight — The contract part is on the branch: `SERVICE_FAULT` (500) is in `WriteRefusal`, with an example, and FR-030 says the line reader returns a sealed result and any other exception is a defect. Remaining: WP04 T035, which removes `WriteFold`'s catch-all (`WriteFold.java` is still on the branch) and adds the #440 golden ("the #440 defect answered 500"). The test nit (exact detail comparison) should be checked in WP04.
- Evidence: branch `contracts/mission-write/schemas/WriteRefusal.yaml`, `examples/WriteRefusal.service-fault.yaml`, `responses/WriteFailed.yaml`; `service/command-cli/src/main/java/org/speckitty/commandcli/domain/authority/WriteFold.java` still present; FR-029, FR-030; WP04 T035, T040; SC-004.
- Action proposed: none (in #443's Closes).
- Operator decision needed: none
- Label gap: no "in-flight" label

## Cross-issue findings

1. **"Adds only in a major" changes the timing of post-13.0.0 asks.** #443 FR-039/FR-052 make a member added to a served closed form a breaking change, so it waits for 14.0. #393 (step-row guard outcomes) and the Mission-level part of #429 (authority) were planned for "after 13.0.0" or "a later 13.x minor". Under the new rule they ship in v13.0.0 or wait for 14.0. A bound on state names (#386 (a)) is in the same position as a tightening. **Operator decision:** fold these into #443 WP08/WP03, or accept 14.0.
2. **Close now as delivered or moot (4):** #383 (#416/#419, ADR-0010), #385 (#419 detail routes, #416 stream record), #390 (#428 Mission rows), #368 (#408). #375 closes as not planned, by the Operator's 23 Dec direction.
3. **Add `Closes #N` to #443 (7):** #365, #376, #384, #392, #400, #406, #410 (with named WP04/WP06 checks so nothing is missed: the dossier page and `python-package.md`, `running-the-service.md:249`, the listing-isolation golden, the class-name switches).
4. **Narrow (4):** #370 (to item 1 plus a cache check), #386 (to state-name bound/comparison and `$` anchors), #409 (to the processTest floor), #413 (to the wheel packer).
5. **The breaking-change tooling is unwired.** FR-052 makes `breaking_check` the enforcer of lockstep and majors-only additions, but no workflow runs it on main or on #443 (#151), and it truncates silently (#403). #412 (title renames) belongs to the same gap. These three form one E2 cluster.
6. **PR #444 against #365/#373:** #444 delivered #365 item 1 (pin 0.9.1, the latest). It delivered none of #373's four items, despite "Refs #373". The satteri 0.4.4/0.4.10 split remains, and the cache-key test still hard-codes the version.
7. **#408/#391 against #409/#410:** #408 removed the jar-journey floor and the macOS leg. #419 then made the case-insensitive test moot. Only the processTest floor survives (#409). #391 retired the nightly corpus run. One stale line survives in `docs/guides/running-the-service.md:249`, on the #443 branch too (#410).
8. **#443 spec nit:** C-009's example pattern `^[^\s\u0000-\u001f…]+$` uses a bare `\s`, the Python/Java whitespace divergence #386/#401 removed. The branch's contracts do not use a bare `\s`; only the spec text does.
9. **Label gaps:** there is no label for "superseded once #443 lands" / "resolves with #443" (for example `resolves-with:13.0.0-cut`), none for "in-flight", none for the delivery line (package `v*` against `service-v*`), and none for a doc-kitty dependency (`home:doc-kitty`).
