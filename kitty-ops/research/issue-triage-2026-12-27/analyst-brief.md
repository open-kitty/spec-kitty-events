# Triage brief: open-kitty/spec-kitty-events open issues (27 Dec 2026)

You are a read-only triage analyst inside a governed Op (planner-priti, invocation 01MAV6X4W20EA6M52PNEA95MDS).
**Make no change anywhere**: no GitHub writes (no labels, comments, milestones, edits), no git commits/pushes. Only `gh api` GET calls, git reads, and writing your output file.

## Inputs (already downloaded)
- Issue bodies + comments: `/tmp/claude-0/s/229829180247/scratchpad/data/issues/<N>.md` (header line shows type, labels, sub-issue/parent).
- Merged PRs (165 most recent): `/tmp/claude-0/s/229829180247/scratchpad/data/merged_prs.tsv`. For a PR's body/closing refs use `gh api repos/open-kitty/spec-kitty-events/pulls/<n>`.
- Repo checkout: `/home/user/spec-kitty-events` (local HEAD == origin/main == c17dc18, 2026-12-26). Baseline for "is it still live / already done": **`origin/main`** — use `git show origin/main:<path>`, `git grep <needle> origin/main`. Confirm "delivered" by positive presence of the fix, not by absence.
- Second baseline: the open draft PR **#443** "Events 13.0.0: full cut to Java services", branch `origin/kitty/mission-events-13-full-cut-01MASNQX` (spec at `kitty-specs/events-13-full-cut-01MASNQX/spec.md`, plus plan.md, tasks.md, tasks/WP0*.md). It closes #436, #438, #440 and the remainder of #429, #432. WP05 retires the whole Python package `src/spec_kitty_events/` (models, reducers, diary, scenario_contract, schema generation, conformance, old assurance/release machinery). An issue whose surface #443 removes is **"superseded once #443 lands"** (propose adding `Closes #N` to #443's body, not an early close). Check the spec/tasks to see if #443 deliberately covers, removes or leaves the issue's surface; quote the FR/WP id.
- Wayfinder (intended architecture): `/home/user/open-kitty/wayfinder/docs/plans/roadmap.md`, `docs/plans/open-decisions.md`, `docs/context/architect-ruling-2026-12-26-events-full-cut.md`, `docs/context/architect-rulings-2026-12-25-*.md`, `docs/context/architect-disposition-2026-12-17-event-horizon*.md`. Events ADR-0011 at `docs/adr/0011-events-becomes-java-only.md` in the repo.

## Rulings that decide many issues
1. **Full cut (26 Dec, ADR-0011):** Java services are the sole Events implementation; OpenAPI contracts authoritative; generated clients (custom permitted); the Python Events domain package is retired with no transitional wheel; compatibility is **not** an objective — no adapters, parity machinery, duplicate reducers, migration machinery; "Historical quirks, refusal messages, event types and parity assertions are not preserved automatically." Python↔Java parity issues are therefore superseded unless they describe a defect that survives in Java.
2. **Event Horizon:** Events records facts (integrity, attribution, ordering, continuity) and does not adjudicate lifecycle legality; state names are open identifiers. Issues labelled `status:frozen-event-horizon`, and any proposal that extends Events' operational lifecycle semantics (guards, legality, accept/consolidate decisions in Events), are frozen; classify by the underlying need and say who should own it (Core / Charter / Events). "Do not discard legitimate problems merely because their proposed solutions belong in the wrong component."
3. **"Projections, not judgement":** Events may serve factual projections (recorded current state, claims, reviews, annotations, history).
4. **Persistence (25 Dec):** Events owns ledger layout/persistence; Core addresses Missions by `mission_id` through the clients; no git publication of status by Core. ADR-0007/0008 (git-ref coordination status) were superseded by ADR-0010.
5. **No migration:** open Missions are finished before upgrading; no automated migration.
6. **Wind-down:** references to private/non-MIT spec-kitty repos (event-router, EXPERIMENTAL planning, PROGRAM.md, spec-kitty-saas, the hosted product) are removed by default. Operation Ghost Town (#426) retired the hosted product, Zeitgeist codec and strict profile. Core is `open-kitty/spec-kitty`; references to "core #NNNN" are that repo.
7. **macOS:** no macOS native build and no macOS CI (#407/#408, ADR-0009, FR-051).
8. **In-flight Cloud Kitty work (do NOT re-prioritise; flag as in-flight):** 13.0.0 Mission (#436/#443, #438, #440, #429 remainder, #432 remainder), and the ledger-service line (#387, #405, #404, #402/#428 merged). Mark these `in-flight` and keep their priority as is.

## Classify each issue
Disposition, exactly one of:
- `live-defect` — a real defect still present on origin/main and not removed by #443 (in Java code, contracts, CI, docs, release).
- `live-work` — valid planned Feature/Task still needed.
- `superseded` — overtaken by a ruling or by #443's removal (say which), incl. "superseded once #443 lands".
- `delivered` — already done on main (cite PR + file:line).
- `redundant` — duplicate of another open issue (name it).
- `deferred` — legitimate but parked until a stated trigger ("Reopen when: …").
- `responsibility-question` — the need is real but belongs to another component (Core/Charter/Open Packs/Wayfinder) or ownership is undecided; name the candidate owner.
- `in-flight` — part of Cloud Kitty's active 13.0.0 / ledger work.
A follow-up issue bundling several items may be partly delivered/superseded: say which items survive and propose narrowing.

## Type / priority
Native type: `Bug` | `Feature` | `Task` (many issues lack one). Priority label `priority:P0..P3`:
- P0 on Bug = release-blocking defect (corruption, silent wrong result, core workflow broken, security). Never set, only flag for the Operator.
- P1 = next-up: needed for Events 13.0.0 to be correct ("not broken software") or for Core's rebuild to consume the services (the only outstanding Events objective on Wayfinder's roadmap §9: "Core writes and reads Events facts only through the Events services' clients…", which gates no release).
- P2 = planned work worth doing soon.
- P3 = backlog / needs reconfirmation.
State the reason in one clause, tied to the roadmap/rulings where possible. Events integration gates no Core release (roadmap §1, A2/A3), so do not inflate.

## Proposed functional milestones (Events has none; the two existing ones, "Live Work NOW (post-launch)" and "4.0", are legacy and empty)
Use exactly one per issue (or `close` if the disposition closes it). If none fits, say so — that is evidence the set is wrong.
- **E1 Java-only Events (13.0.0 cut)** — Done when: the Java services are the sole implementation, OpenAPI contracts are authoritative, the Python package is retired and v13.0.0 is released (#436/#443).
- **E2 Contracts and generated clients** — Done when: every wire rule is stated once in an OpenAPI contract, breaking-change detection is trustworthy, generated clients need no workarounds, and conformance evidence is language-neutral.
- **E3 Ledger services correct and robust** — Done when: the write and read services record and serve facts without known defects, with fault isolation, lock/concurrency and durability hardening done.
- **E4 Core consumes Events through the clients** — Done when: Core's rebuild reads and writes every fact it needs through the services (projections, detail routes, streams, Mission-level progression), with no in-process parsing of ledgers.
- **E5 CI and release integrity** — Done when: CI runs independently under open-kitty without flaky external deps, workflows are linted and pinned, and every release is audited (checksums, provenance, vulnerability audit).
- **E6 Docs and records accurate** — Done when: docs site, charter, ADRs and runbooks describe the current system with no stale or wind-down references.
- **E7 Shared multi-project Events service** — Done when: one Events service can serve several projects by activation-based registration with selectable storage (#417; design first, not a delivery prerequisite).

## Label gaps
Use only existing labels. If you notice a missing label you would want (e.g. something to mark "superseded once #443 lands"), note it as a **label gap** for the separate cross-repo label session; do not invent one.

## Output
Write `/tmp/claude-0/s/229829180247/scratchpad/data/slice-<X>.md` with one block per issue, in this exact shape:

```
### #N — <title>
- Type: <current> → <proposed>
- Priority: <current> → <proposed> — <reason>
- Milestone: <E1..E7 or close>
- Disposition: <one of the above> — <one or two sentences>
- Evidence: <file:line at origin/main or #443 branch, PR numbers, ruling/ADR citations>
- Action proposed: <e.g. "set type Task, P2, milestone E3" / "close as completed, comment: …" / "add Closes #N to #443" / "narrow body to items 2,4">
- Operator decision needed: <none | the question>
- Label gap: <none | …>
```
Finish the file with a short "Cross-issue findings" section (duplicates, clusters, things for the Operator). Then return a summary of at most 25 lines: counts by disposition, the issues needing an Operator decision, and any doubts. State which baseline refs you verified against. Be evidence-grounded; flag rather than guess.
