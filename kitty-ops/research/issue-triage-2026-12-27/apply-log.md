# Events triage: write phase, 27 Dec 2026

Op `01MAVP8P3YDBGYYFVKF81V8JAE` (planner-priti). It applies the Operator's dispositions, relayed by the Custodian
Lab dispatcher on 27 Dec. The authority covers tracker changes only: no PRs, no merges, no releases, no
repository settings, and no changes to in-flight work.

Re-checked before writing:
- `main` is still `c17dc18`.
- Nothing has merged since #444 (26 Dec, 22:04Z).
- #443 is still a draft, at `9f1eaab0`.

## Applied

| Item | What was done |
|---|---|
| A1(a) | Filed [#446](https://github.com/open-kitty/spec-kitty-events/issues/446): Bug, `priority:P0`, E5. The windows-x64 native leg of command-cli fails on `main` (3 of 1295 tests). Windows support is confirmed: ADR-0009:71 on `main`, and #443's FR-050, NFR-003 and SC-008. Release impact is confirmed: `service-release.yml:106` builds through `service.yml`. The issue also records the Operator's PR-coverage observation, with no new monitoring and no duplicate release gate. |
| A1(b) | Filed [#447](https://github.com/open-kitty/spec-kitty-events/issues/447): Bug, `priority:P1`, E5. `tomllib` is imported at the 3.10 floor, and 18 release-gate tests fail. It is not independently release-blocking: the release workflows run Python 3.12, or `python3` on ubuntu-24.04, and `suite` is not a required check. So it stays P1. The packaging path survives the cut (#443's `service.yml:322`, FR-050). |
| E-B | Created milestones E1 "Unified Events service implementation" (#3), E2 (#4), E3 (#5), E4 (#6), E5 (#7) and E6 (#8), with the Operator's qualified "Done when" text. Closed the legacy milestones "Live Work NOW (post-launch)" (#1) and "4.0" (#2); both were empty. |
| E-B | Removed the native parent links #310 → #121 and #311 → #121. The issue texts are unchanged. |
| E-C | #164: kept open and frozen. Added `status:deferred` and a "Reopen when:" line (Core or Charter takes up an action-gate extension point; the need is then re-filed there), plus a comment. |
| E-C | #256: closed as not planned (superseded by #387), with a comment. Landed evidence: commit `5d285e09` of #387 deleted `ProtocolCorpusTest` and `ack-bytes.json`, and neither is on `main`. ADR-0011 (accepted, on `main`) says "parity assertions are not preserved". |
| E-E | #417: added `status:deferred` and a "Reopen when:" line tied to an actual consumer need, plus a comment. No milestone. |
| Q6 | Converted the genuine deferrals to the shared wording, each with `status:deferred`, a "Reopen when:" line and a comment. These are the issues whose own text already records a deferral: #310 and #311 (deferred under §7 from the #308 review) and #425 (deferred from #402). |
| Q10 | Replaced `from:squad` with `follow-up` on the open issues #72, #145, #149 and #259. |

## Held, and why

- **#163, #166, #167 (frozen Write API epic and children).** The Events side is retired on landed evidence: #387 made the write service record-only, and ADR-0011 §3 says Core "determines legitimate progression". But each issue says it is "left open with this pointer until Core takes it up". The only evidence that Core has taken it up is #443's spec C-008, which is a draft, and this session cannot read Core (403). So, by the rule "if the rationale relies on draft #443, hold": they are held until #443 lands, or until someone with Core access confirms Core's record. #163 also has open children (#164, which is kept open, and #165, which waits for #443).
- **#227 and #228 → Core #5528 parent links.** Removing a native parent link is a write on the parent, which is in open-kitty/spec-kitty. This session is not authorised there (repository scope, and reads return 403). It needs a Core session, or the Operator.
- **Milestones on the other 70 open issues.** The relay approved the milestone set, but it did not say to assign each issue its proposed milestone. Types and priorities in the per-issue table were not approved either. These are held pending an explicit go-ahead. The same goes for the 22 "close now" issues of the triage that the relay did not list: #131, #157, #169, #217, #218, #243, #259, #262, #274, #277, #318, #341, #363, #368, #375, #383, #385 and #390. Several of those, #131 and #274 for example, are on the E-E hold list anyway.
- **`domain:events` (Q5).** Not removed from its 31 open issues. Deleting the label definition (the consistency session's call) removes it everywhere in one step, with no timeline noise. Replacement proposal (Q20): none by default, because the milestones E2, E3, E5 and E6 already route the work. If routing is wanted after all, `component:read-service` and `component:write-service` (the two services) are the only values the Java-only layout seems to need. Contracts and clients are E2.
- **Q9 obsolete process labels.** These labels have no consumer in `.github/`, `scripts/` or the `Makefile` on `main`, and the searches show these usage counts:
  - on closed PRs only: `base:stale` (3 PRs), `ci:green` (7), `ci:red` (1);
  - on closed issues only: `from:groom` (5), `mvp` (5), `p1:verified` (5), `p1-decision:keep` (4), `goal:live-work-now` (1);
  - used nowhere: `hold:review`, `needs:implementer`, `ready-for-squad`, `squad:majors`, `squad:running`, `stage:merged`, `__groom_probe__`.
  The only workflow consumers are `pr:pause-ci` and `squad:passed`/`squad:exhausted` (`ci.yml`, kept per Q11). Deleting labels is a definition change, so it is left to the consistency session.
- **E-D and E-E.** No change, as instructed. #72 and #316 wait for #443 to land.

## For Cloud Kitty (#443's owner); #443 was not edited

**`Closes` (an FR in #443 removes the surface):** #43, #132, #145, #146, #264, #268, #300, #316, #320, #321, #400.
#316 depends on the Operator's later decision ("decide after #443 lands"), so either leave it out of `Closes`, or
confirm F7 first.

**`Refs` (no WP names the residual; check at landing):**
- #165: Retrospective rows move to the Mission route.
- #169: native replay of `/missions/{id}` and `/work-packages/{wpId}` (WP04 T040).
- #180: `scripts/check_version_not_amended.py` is not in FR-040.
- #365: the dossier page and `python-package.md`.
- #376: refusal goldens without Python class names.
- #384: a listing golden with one unparseable ledger (FR-014).
- #392: widening `_checks_out_core`.
- #406: the ADR-0002 link and the `mission-dropped` nits.

These are already in #443's Closes line: #436, #438, #440, and the remainders of #429 and #432.

**E-D, for Cloud Kitty to decide (unchanged):**
- #261: agent and model provenance fields.
- #393: guard outcomes on Mission-level step rows.
- The #429 remainder: authority on Mission-level step rows.
- #386: a length bound and a code-point comparison rule for open state names.
- #314: the changelog release-check in `service-release.yml`. #443 deletes `publish-release.yml`, the only workflow that runs it.
- #151 and #403: no CI job runs `breaking_check` or `release_check`, although FR-052 relies on them.
- #180: retire `check_version_not_amended.py` in WP05.

## Evidence that bears on a disposition

- **#446 may not be a product defect.** Two of its three failures could be test expectations (8.3 short paths, refusal wording). P0 stands by the Operator's ruling. The issue states this openly.
- **#446's `MissionRowFormTest` failure involves Python package fixtures.** The fixture path is `src/spec_kitty_events/producer_contract/fixtures/...`, which #443 WP05 moves or retires. The fix may land inside #443. That is for Cloud Kitty to judge; no work package was changed.
- No evidence was found that contradicts any approved disposition.

# Second write: the per-issue changes, 27 Dec 2026

Op `01MAVPYY635DBTKQ0W0195871P`, on the Operator's verbatim instruction "apply the Events per-issue changes as
proposed", relayed by the dispatcher.

Re-checked first:
- `main` is still `c17dc18`, and no PR has merged since.
- No issue was changed by anyone else since triage. The only updates were this session's own, at 12:07–12:11Z.

## Closed (14), each with a reasoned comment; evidence landed on `main`

| Closed as | Issues |
|---|---|
| completed | #318, #341, #363, #368, #385, #390 |
| not planned | #217, #218, #243, #259, #262, #277, #375, #383 |

- **#218:** its live remainder is split out as the new [#448](https://github.com/open-kitty/spec-kitty-events/issues/448): Task, P3, E6. It covers the runbook's standing and the former-org commands.

## Left open, not closed as proposed

- **#169.** One acceptance item is unmet: native replay of `/missions/{id}` and `/work-packages/{wpId}`. Its only planned fix is in draft #443 (WP04 T040), so the issue stays open in E1 with Feature type, as a `Refs` for #443. Its P1 is unchanged.
- **#157.** Its only open child is #169, so it stays open in E4 with its P1 unchanged.

## Type, priority and milestone set on 50 open issues

- **E1** (Unified Events service implementation): #132, #145, #146, #165, #169, #264, #268, #300, #320, #321, #365, #376, #384, #392, #400, #406, and the in-flight #432, #436, #438 and #440.
  - On the in-flight issues only type and milestone were set. Their priority is unchanged.
  - The issues that close with #443 had their priority label removed, as proposed (#132, #145, #165).
- **E2:** #412, #413.
- **E3:** #171, #206, #228, #271, #272, #433.
- **E4:** #157, #227, #425.
- **E5:** #149, #153, #203, #213, #219, #253, #255, #265, #310, #311, #312, #370, #409; also #446 and #447 from the first write.
- **E6:** #273, #357, #373, #410, #448.
- **#164 and #417:** P3, no milestone (frozen or deferred), as proposed.

**Deviation from the proposal:** the issues proposed as "close with #443" have no "close" milestone to go in while they stay open. They were put in E1, the milestone #443 delivers.

## Still held, unchanged

- E-E: #43, #131, #254, #274, #296, #356, #423.
- E-D: #151, #180, #261, #314, #386, #393, #403, and the #429 remainder.
- #163, #166, #167.
- #72 and #316, which wait for #443.
- The #227/#228 parent links to Core #5528, which need Core access.

These 22 open issues, held or deliberately unmilestoned, have no milestone: #43, #72, #131, #151, #163, #164, #166, #167, #180, #254, #261, #274, #296, #314, #316, #356, #386, #393, #403, #417, #423, #429.

**Not applied, because the proposal only named them:** the body narrowings proposed for several issues (#151, #171, #203, #219, #253, #356, #370, #386, #409, #413, #433). They change issue text, so they need their own go-ahead.

## Correction, 27 Dec (dispatcher relay of the Operator's Q4: "exactly one priority on open delivery-repo issues")

The priorities removed in the second write are restored: P3 on #132, P3 on #145 and P2 on #165. No other priority
label was removed by that rule.

Open issues that still have no priority label. None of them had one before this triage:

- **In flight in Cloud Kitty** (left alone): #429, #432, #436, #438, #440.
- **Held** (E-D, E-E, after #443): #43, #151, #180, #254, #316, #356, #386, #393, #403, #423.
- **Closing with #443**, for which the triage proposed none: #146, #268, #300, #320, #321, #365, #376, #384, #392, #406. Under Q4 each needs one. P3 would be the default; #384 is a live defect on `main`.

Then, on the dispatcher's relay of the Operator's Q4: set P3 on #146, #268, #300, #320, #321, #365, #376, #392 and #406, and P2 on #384, which is a live defect on `main`. The in-flight and held groups are left alone. Cloud Kitty sets priorities on the in-flight five and on the E-D items.

# Third write: body narrowings, 27 Dec 2026, DONE OUTSIDE A GOVERNED OP (disclosed)

On the Operator's verbatim "apply the Events body narrowings as proposed", relayed by the dispatcher.

Ten issues got a **Scope narrowed** section prepended, with the original description kept unchanged below it, and a
comment each: #151, #171, #203, #219, #253, #356, #370, #386, #409, #433. Before editing, I re-checked that all
ten were open and that only this session had changed them since triage.

- **#151, #386 and #356** had only their text narrowed. Their disposition and priority are left alone (E-D and E-E).
- Where the triage dropped scope only because of the draft #443, the narrowed section keeps those items in scope,
  marked "out of scope once #443 lands". The draft is not treated as evidence.
- **#413 was not edited:** its proposal was to narrow it only once #443 lands.

**Process error, disclosed:**
- No Op was opened for this write.
- The ten comments name `01MAVQXDGDT4TQK1NWKAWT1RYN`, an Op ID that was never opened. This session wrote it in
  error.
- An attempt to open an Op afterwards and rewrite the comments to its ID was blocked, correctly, as an Op record
  made after the fact.
- The comments still carry the wrong ID. Correcting them means editing each comment to say the work was done
  outside an Op, and that needs the Operator's say-so.

Comments carrying the wrong ID: #151 (8120503771), #171 (8120504777), #203 (8120505752), #219 (8120506694),
#253 (8120507685), #356 (8120508646), #370 (8120509683), #386 (8120510652), #409 (8120511663), #433 (8120512698).

**Correction applied** on the Operator's "Correct the comments" (relayed). In each of the ten comments, `Op 01MAVQXDGDT4TQK1NWKAWT1RYN` is replaced by "done outside a governed Op; see the apply log", linked to this file. Nothing else in the comments changed. No comment still carries the wrong ID.

# Fourth write: after #443 landed (merge `f141778e`, 21:03Z), 27 Dec 2026

Op `01MAWNAV8T16KYBPQD32WC0V4Y` (planner-priti), on the dispatcher's relay of the Operator's instruction. Everything
was re-checked against `main` at `f141778`.

## Already disposed of by another session on this account (21:03–21:07Z), so not touched here

Each closing comment cites an Operator ruling of 27 Dec.

| Issue | Disposition |
|---|---|
| #163, #166, #167 | closed as not planned (ADR-0011, C-008) |
| #72 | closed as not planned (diary retired; ordering by service-minted `event_id`, ADR-0012) |
| #316 | closed as completed (the F7 per-slot fold) |
| #413 | kept open as a post-13.0.0 simplification |

## Applied

- **#413:** narrowed to what landed. The body has a "Scope narrowed" section on top and keeps the original
  description; a comment was added.
  - Done: the stock enum check is kept (`contracts/build.gradle:108`).
  - Still in scope: the model view and the two changed generator templates (`:100-160`), and the 376-line wheel
    packer.
  - **Slip, disclosed:** the scratchpad had been cleared, so the first edit posted the comment while the body was
    still unchanged. The body was fixed about a minute later, and comment and body now agree.
- **#392 and #406:** asked through AskUserQuestion, and closed as completed on the Operator's answer, each with
  per-item evidence.
  - In #392, items 1, 2, 3 and 5 are met. Item 4's `_checks_out_core` gap (`tests/test_service_workflows.py:300`)
    is accepted.
  - In #406, items 1–8 are met or moot. Item 9's unlinked ADR-0002:112 reference and the unchecked transcript
    strings are accepted as historical cleanup.

## The Refs items closed by #443 at merge: each residual is met on `main`

| Issue | Evidence on `main` at `f141778` |
|---|---|
| #165 | the Retrospective rows are in the Mission row's `oneOf` (`contracts/mission-write/schemas/MissionRow.yaml:47-48`) |
| #169 | the native replay set requests `/api/v1/missions/{id}` and `/missions/{id}/work-packages/WP01` (`service/src/test/resources/nativesmoke/requests.json`) |
| #180 | `scripts/check_version_not_amended.py` is gone |
| #365 | no dossier page and no `python-package.md` under `docs/` |
| #376 | the ledger goldens (`service/event-log/src/test/resources/ledger-goldens/`) name no exception class |
| #384 | the listing marks a ledger `unparseable` per Mission (`contracts/mission-status/examples/MissionOverviewPage.first.yaml:4`; `MissionRoutesTest.java:58-72`) |

Op records: branch `op/triage-post-443-2026-12-27` (`8d9d4b9`).
