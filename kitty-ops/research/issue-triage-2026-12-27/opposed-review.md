# Opposed review of the issue-triage proposal (slices.md, 85 issues)

Reviewer: single opposed reviewer, read-only. Baselines checked myself: `origin/main` = `c17dc18b`;
#443 branch `origin/kitty/mission-events-13-full-cut-01MASNQX` = `9f1eaab0` (spec, plan, tasks, WP01–WP08,
interface-proposal read from the branch). GitHub: GET only (issues, sub-issues, PRs, Actions runs and job
logs). Not reachable: open-kitty/spec-kitty (403), so any Core issue state is unverified here too.

What I did: I read every block. I re-checked from source or CI every close-now claim, and the divergences the
brief named. I pulled the logs of all 20 failed non-gate jobs of `service.yml` since 20 Dec, the failing
Windows job on main, and the latest `ci.yml` suite failure. The FR/WP citations I relied on are quoted below.
Not done: I did not rerun the per-line code claims for #171, #203, #206, #219, #228, #253, #255, #271, #272 or
#433. I spot-checked those only where a finding depended on them.

## Findings

### [MAJOR] New, untracked: the Windows `native-command-cli` leg has failed on every `main` push since #419. It blocks every release, and #443's PR runs cannot see it.
- **Evidence:**
  - `service.yml` on `main` failed in six runs, 51928694091 (26 Dec 09:32, merge of #419) through 51998392177. Each time the only failing job is `native-command-cli (windows-x64)`, and `service-gate` turns red with it.
  - Run 51928694091 fails `StorageDirectoryTest.anExistingIgnoreFileIsLeftAsItIs` and `...ThroughADotSegmentIsRefused...`. The test expects 8.3 short paths (`C:\Users\RUNNER~1\...`) and gets long ones, and it gets the "is a symbolic link" refusal instead of "not where its path names it".
  - From #428 on, `MissionRowFormTest.everyTypeHasAValidAndAnInvalidFixture` (`[decision.deferred.v2]`) also fails, which looks like a Windows path-separator match.
  - `service.yml:141-161` runs PRs on linux-x64 natives only. The comment says that a windows-x64 regression "is caught on main after the merge, not on the PR". It was caught six times and never filed.
  - `service-release.yml:106-107` builds through `service.yml` with all three targets. A `v13.0.0-rc` or `service-v*` tag therefore cannot publish while this fails.
  - #443's PR runs (for example 52069227774) run no Windows native leg. Its body says "CI (the native legs, the Windows ledger-lock job…) runs on every WP", which does not cover the windows-x64 command-cli tests.
  - #443 FR-042 promises "`service-gate` stays green".
- **What is wrong:** slice B mentions it only "for the Operator, outside this slice". No issue, priority or milestone is proposed.
- **Corrected proposal:** file a Bug, "Windows command-cli tests fail on main since #419 (StorageDirectoryTest 8.3 paths; MissionRowFormTest fixture matching)".
  - Flag it to the Operator as a **P0 candidate**: it blocks the release of the only product line. P1 at minimum.
  - Milestone E1, because 13.0.0 cannot be tagged without it.
  - Recommend a `workflow_dispatch` of `service.yml` on #443's branch, which runs all three targets, before #443 is marked ready.
  - Unverified: whether the product behaves wrongly on Windows, or only the tests' path spelling is wrong. The 8.3-versus-long-path difference could be either.

### [MAJOR] New, untracked: the `ci.yml` suite has been red on every `main` push since 25 Dec 19:19Z. The release-gate tests run nowhere green.
- **Evidence:**
  - Every `ci.yml` main push since run 51835493400 failed. The last green one is 51829787173.
  - Job 160827044705: "18 failed, 3700 passed". Every failure is in `tests/test_service_workflows.py` and every one is `ModuleNotFoundError: tomllib` (`scripts/release/python-client-wheel.py:47`) under CPython 3.10.21. `pyproject.toml` has `requires-python = ">=3.10"`.
  - The failing tests are the release gate's: `test_a_release_refuses_a_snapshot_contract_before_building`, `test_the_release_gate_takes_only_released_contract_versions[*]`, `test_script_refuses_a_missing_native` and others.
  - The release itself runs `python3` on ubuntu-24.04, so it is not blocked. But the snapshot-refusal guarantee that FR-052 depends on is unverified at the floor.
  - #443 does not mention 3.10 or `tomllib` (grep of its spec, plan and WPs).
- **Corrected proposal:** file a Bug, P1, milestone E5.
  - Fix: raise the floor to 3.11 now that the package is retiring (WP05 makes `pyproject.toml` tooling-only), or add a `tomli` fallback.
  - The suite job is not a required check, so this is not a P0. But it is the only whole-suite run, and it has been masking regressions for two days.

### [MAJOR] #164 (action-gate plugin): "close here as not planned" would discard a live proposal
- **What is wrong:** the issue is frozen with the Operator-confirmed instruction "Left open with this pointer until Core takes it up".
  - Its origin, spec-kitty/spec-kitty#6159, "is closed with a pointer here". Closing #164 therefore closes the proposal everywhere.
  - Unlike #165–#167, which ported existing Core commands, #164 is a new capability: an out-of-process authorize/confirm/release gate. No Core or Charter carrier is shown.
  - #443 C-008 names Charter #897 and Open Packs #531 as the homes of declared guards. Whether they cover a plugin gate is unverified.
  - Brief ruling 2: "Do not discard legitimate problems merely because their proposed solutions belong in the wrong component."
- **Corrected proposal:** keep it open and frozen. Add `home:charter` and `home:core`, drop `priority:P2` to P3, and set no milestone. Operator decision: re-file it in Charter or Core (then close it here with the link), or close it as not planned by an explicit ruling.

### [MAJOR] #423 (hardening deferred from the #419 review): P2 live-work overrides an explicit Operator deferral
- **What is wrong:** the Operator ruled "let's not add complicated edge case systems now. Base case first" on 25 Dec, and restated it on 26 Dec: "The rest of this issue stays hardening deferred under the Operator's 'base case first' ruling". The proposal raises it to P2 live-work with "Operator decision needed: none".
- **About the FR-016 argument:** it is real. Under #443 a conflicting duplicate `event_id` blocks a work package's projection. The default storage is `<root>/kitty-events` (commit f8200367), so a merge of two clones can produce such duplicates. But that is a reason to ask the Operator, not to re-prioritise.
- **Corrected proposal:** disposition `deferred`, P3, milestone E3, `status:deferred`. Reopen when two clones or processes append to one storage in real use, or when the Operator lifts "base case first". Put the FR-016 consequence to the Operator as the question.

### [MAJOR] #393 (step-row guard outcomes): P1 is inflated against the Operator's own timing ruling
- **What is wrong:** the Operator's decision of 24 Dec is in the issue: "Core records the step transition only … for now. Guard outcomes … once Events provides a carrier. … after 13.0.0". Core consumes the services without the carrier, so roadmap §9 is not blocked.
- **About FR-039:** "adds only in a major" (26 Dec) does move the earliest landing from 13.x to 14.0. That is a question for the Operator, not grounds for P1. The proposal treats the identical case #261 as P2, which is inconsistent.
- **Folding it into #443:** asking for it to be folded into #443 WP08 would widen in-flight Cloud Kitty work (ruling 8). Keep that strictly as a question.
- **Corrected proposal:** P2, milestone E4, Operator decision "include in 13.0.0 (WP08), or accept 14.0". Raise it to P1 only if the Operator chooses 13.0.0.

### [MAJOR] #296 (Maven Central 429s): closing it as a duplicate of #363 drops a Done-when item that is still open
- **What is wrong:** #296's Done-when includes "A cold `service.yml` run … survives a 429 without failing the job" and "release runs still build from a clean resolution".
  - #369 fixed the warm cache only. Release runs are `cache-disabled: ${{ inputs.release-version != '' }}` (`service.yml:264,409,554`). The first v13 release run resolves cold from Central on about seven legs.
  - #369 deliberately added no mirror and no retry.
- **Corrected proposal:** keep #296 open, narrowed to "cache-less release runs survive a Central 429". P3, milestone E5. Operator option: close it as accepted risk, with re-running failed jobs as the mitigation. Do not label it `duplicate`.

### [MINOR] #363 close and #370 item 2: the two slices contradict each other
- **What is wrong:** slice B closes #363 and "leave[s] the remaining verification … to #370". Slice C drops #370 item 2, the verification. #363's reopening comment makes "close it once [#370's checks] pass" the close condition. Following both slices, the condition simply disappears.
- **Evidence for closing anyway (stronger than slice B's 5 of 13 runs):** I grepped all 20 failed non-gate jobs of `service.yml` since 20 Dec. Every one has 0 `status code 429|Too Many Requests` lines. The failures are DrainTest (#318), lock-interop and the Windows tests.
- **Corrected proposal:** close #363 as completed (PR #369) with that evidence, and state on it that the `diag-363` re-probe is waived because its `lock-interop` target retires (FR-042). Keep #370 narrowed to item 1 (`ci.yml:47`/`sonar.yml:120` cleanup) and item 3. The first pass's "keep #363 at P2" is not supported: no 429 since the fix.

### [MINOR] Systemic: "Add `Closes #N` to #443" auto-closes issues whose residuals no WP names
- **What is wrong:** GitHub closes a `Closes` issue on merge, done or not. Several proposed Closes depend on residual work that no WP of #443 names:
  - #169: native replay of `/missions/{id}` and `/work-packages/{wpId}`. T040 says only "the read native golden requests updated".
  - #365: the dossier page and `python-package.md`. WP06 owns `docs/api/**`, but T053 names neither.
  - #357: the event-ledger page is not named.
  - #376: no WP04 acceptance line.
  - #384: a listing golden with one unparseable ledger is not in T040's list.
  - #392: widening `_checks_out_core`.
  - #406: the ADR-0002 link and the `mission-dropped` nits.
  - #180: `check_version_not_amended.py` is not in FR-040.
  - Adding WP acceptance items to an in-flight Cloud Kitty Mission is a scope change for its owner (ruling 8).
- **Corrected proposal:** for these, propose `Refs #N` plus a close-at-landing check, or a WP acceptance line accepted by #443's owner. Use `Closes` only where the FR itself removes the surface: #43, #132, #145, #146, #264, #268 (Actors.java already gone on the branch, FactForm takes `profile_source`), #300, #316, #320, #321, #400.

### [MINOR] #151: P1 is arguable, P2 fits
- **What is wrong:** "adds only in a major" constrains changes after 13.0.0, so the 13.0.0 baseline itself does not need `breaking_check` in CI.
- **The real gap:** FR-052 says `breaking_check` and `release_check` "state and enforce" lockstep. No workflow runs either on main (`git grep breaking_check|release_check origin/main -- .github Makefile` is empty), and #443 runs them only as local V-CONTRACT (plan.md:404).
- **Corrected proposal:** P2, milestone E2, "before the first contract PR after 13.0.0". Ask #443's owner whether WP02 or WP07 wires `release_check` into `service-release.yml`.

### [MINOR] #384: P1 on an issue the proposal itself calls "superseded once #443 lands"
- **What is wrong:** FR-014 (`ledger: unparseable` per Mission in `GET /missions`) does cover it, and the defect is live on main: `MissionStatusQueryService.java:703` throws for the status log. The Mission-ledger half is already isolated on main (`MissionLedgerState.yaml`).
- **Corrected proposal:** follow the same convention as the other #443-absorbed items: no new priority, milestone close-with-#443. Use `Refs` until a WP04 golden names the case.

### [MINOR] #376 and #392: priority P2 and P3 on items that close with #443
- **Corrected proposal:** no priority for either, the same as #43, #132 and the rest.

### [MINOR] The milestone field is used inconsistently across slices
- **What is wrong:** slices A and B write `close` for "superseded once #443 lands" (#43, #264, #300…). Slice C writes "E1 (closes with #443)" (#365, #376, #384, #392, #400, #406).
- **Corrected proposal:** one rule. Items that close with #443 take E1 if they need a WP check at landing, otherwise `close`.

### [MINOR] #163: close as not planned, not completed
- **What is wrong:** its scope ("accept; consolidate; … the action gate", and #161's "lane state machine, guards") was superseded by the record-only write service (#387) and Event Horizon. Only part of it was done.
- **Corrected proposal:** close as not planned, with the comment "Events' record half delivered: #155, #156, #160, #428; command takeover superseded (ADR-0011, #443 C-008)". This matches the first pass.

### [MINOR] #165, #166, #167: the "unverified whether Core holds it" doubt is answerable
- **Evidence:** #443 spec C-008 records Core S1b-α's settled guarantee review. Core is "not commissioned to reproduce the methodology Events retires"; one invariant is kept; the interim checks wait on Charter #897 and Open Packs #531. Spec line 261 records that Core moves Retrospective rows to the Mission route.
- **Corrected proposal:**
  - Disposition `superseded` for #166 and #167, closed as not planned and citing C-008. Those needs are existing Core commands, so nothing is discarded.
  - #165: do not close it now. Retrospective rows land only with #443 (FR-004); lifecycle and decision rows are on main via #428. Use `Refs #165` in #443, or close it now as completed with that split stated.

### [MINOR] #383: the disposition is superseded, not delivered
- **What is wrong:** nothing the issue asked for, `coordination_ref_commit` support, was built. The gap went away because ADR-0010 redesigned storage.
- **Corrected proposal:** close as not planned, with the comment "gap gone: every Mission writes by mission_id (#416, #419, ADR-0010)". The difference is cosmetic.

### [MINOR] #218: close rather than narrow
- **What is wrong:** every remaining item polishes §7 "Issue moves", the account of November's cutover. That is historical cleanup (DIRECTIVE_056).
- **The live part:** the runbook is `doc_status: active` and CLAUDE.md cites its §5. It also carries `gh api repos/spec-kitty/...` commands in §7 (lines 483-499).
- **Corrected proposal:** close #218 as not planned. Take the runbook's standing (mark §1–§4 and §6–§8 historical, keep §5 and §10) to E6 as part of #443 WP06, which owns `docs/guides/**`, or as a new docs issue.

### [MINOR] #274: close, and give it no milestone
- **What is wrong:** historical Mission records are not "docs describe the current system" (E6), and ruling 5 is against a correction pass.
- **Corrected proposal:** close as not planned once the data point is posted on Core #4277. That posting needs Core access, so it is an Operator or Lander step.

### [MINOR] #417: the Architect's question should be stated now
- **What is wrong:** the issue is "design first". Its open questions include how Charter's activation and Events' registration relate, which is the Architect's call (R-5: "Specific ownership decisions remain open").
- **Corrected proposal:** P3, `status:deferred`, Operator or Architect decision "commission a Wayfinder design or park". On the milestone, see the recommendation below. The "migration from the single-root launcher" question should be restated under ruling 5.

## Confirmed (checked and found sound)
- **#43:** superseded via `AnnotationDelta` role/agent_profile/model/provider. The Operator question about the approved 26 Dec scope note is correctly flagged.
- **#72, #131, #132, #145, #146:** sound.
- **#157:** the only open child, #169, is delivered (`MissionController.java:27,32`); #170 is closed as completed.
- **#169:** delivered. `/detail` was removed by #416, and the native-replay residual is shown in `requests.json`.
- **#217:** the ADR-0007 header says "Superseded 2026-12-25", and no git use remains in `service/`.
- **#243:** #240 and #241 are closed not_planned.
- **#256, #259, #277:** the surfaces are gone on main. #259's read-side `EventOrdering` survives in `event-log`, but FR-010 deletes it.
- **#262, #264, #268, #300, #316, #320, #321:** sound.
- **#318:** `ServiceLock.close()` is `synchronized` and idempotent on main, via PR #419.
- **#341:** every row has a merged PR, #342–#346.
- **#365:** item 1 is delivered (pin 0.9.1).
- **#368, #375:** sound. #375 matches the Operator's 23 Dec direction.
- **#385:** the detail routes are served, and `HistoryTransitionRecord` requires reason, reviewVerdict and policyMetadata on `/events`.
- **#390:** sound. The mission-rows path is on main and the guard-outcome part moves to #393.
- **#400, #403, #406, #409:** sound. For #409, f8200367 removes the case-insensitive test.
- **#410, #413, #425:** sound.
- **In-flight items #429, #432, #436, #438, #440:** priority kept, which complies with ruling 8. The first pass breaks that ruling by setting P1 and P2 on them.
- **#149, #153, #171, #180, #203, #206, #213, #219, #227, #228, #253, #254, #255, #261, #265, #271, #272, #273, #310, #311, #312, #314, #356, #357, #370 (as narrowed above), #373, #386, #412, #433:** plausible, not fully re-verified.
- **Wind-down and lifecycle rulings:** no proposal extends lifecycle semantics in Events. The only wind-down residue is the runbook's spec-kitty commands (see #218).

## Milestone-set recommendation
Use the proposal's E1–E6, with these changes. The first pass's set is less functional:
- "Records say who decided" cuts across contracts and Core needs.
- "Docs and contracts tell the truth" overlaps both E2 and E6.

The proposal's set with the changes:
- **E1 Java-only Events 13.0.0 released.** Done when #443 has merged, v13.0.0 is tagged, and every required check is green on `main` on all three native targets. Holds the Windows-red bug, #314, and the `Refs`/`Closes` items that need a check at landing.
- **E2 Contracts and generated clients.** Unchanged.
- **E3 Ledger services correct and robust.** Unchanged. Holds #423 (deferred), #206, #228, #171, #271, #272 and #433.
- **E4 Every Core need has an Events carrier.** Done when each need that Core demonstrates (`research/core-projection-needs.md`, and Core-filed gaps #393, #261, #425) is served by a contract route or row, or explicitly deferred to a named major. Reword the proposal's "Core's rebuild reads and writes every fact": Events cannot close it alone.
- **E5 CI and release integrity.** Add "the whole suite is green at the supported Python floor" to Done-when. Holds the tomllib bug, #296 (narrowed), #149, #151 if not E2, #153, #253–#255, #356 and #370.
- **E6 Docs and records accurate.** Unchanged.
- **Drop E7.** A single design-first issue with no delivery date does not need a milestone. Park #417 as `status:deferred` with no milestone, and recreate a milestone if the Architect commissions the design.

With E7 dropped, every issue fits E1–E6 or `close`. Delete or close the two legacy milestones ("Live Work NOW (post-launch)", "4.0"), which are empty.
