---
section: Breaking
---

- **The Mission Status API serves records and factual views only** ([#380](https://github.com/open-kitty/spec-kitty-events/issues/380);
  Operator rulings of 25 December 2026, "Records + factual views" and "Require definition, we will not support
  12.x versions anymore"). Events remembers what happened; it does not decide what should happen. Every item below
  is an intentional behaviour change; the shapes the read routes serve in 13.0.0 are #436's entry ("One fold serves
  both services") and the
  [`mission-status` CHANGELOG](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/mission-status/CHANGELOG.md).
  - **No coordination topology.** The service no longer resolves Core's coordination topology: `ReadDirResolver`
    (the stored `topology`, `coordination_branch`, `lanes.json` and the `.worktrees/<slug>-<mid8>-coord`
    directory) is removed, with its resolver cases and the coordination fixtures. Where the service reads a
    Mission's ledgers is #418's entry (ADR-0010).
  - **No Events 12 log is read.** The 12.x lane fold, the seed and force rules, the approved-departure lift and the
    implicit definition are removed. `force` and `reason` are served as written (Operator ruling of 25 December
    2026).
  - **No judgement in the overview.** Removed: `lifecycleStatus`, `progress`, `nextAction`, `statusLaneCounts`,
    `blockedCount`, `topology`, `lastActivityAt`, `acceptedAt`, `mergedAt` and `discardedAt` (no ledger records an
    acceptance, a merge or a discard as a row). A work package's state is its record: a transition applies when
    its `from_lane` names the state the record holds, and no row outranks another, so a review rejection gets no
    precedence over an approval and a stale rejection can no longer reopen completed work
    (open-kitty/spec-kitty#8177, #331).
  - **Removed routes.** `GET /api/v1/project`, the two artifact routes (`/missions/{missionId}/artifacts` and
    `.../artifacts/content`), and from the contract `/drift`, `/ops/invocations` and
    `/missions/{missionId}/work-packages/{wpId}/detail`. The service reads no `.kittify/` file, no git `HEAD` and
    no planning artifact any more.
  - **New routes:** `GET /api/v1/missions/{missionId}/history` (the Mission-level rows as recorded) and
    `GET /api/v1/missions/{missionId}/work-packages/{wpId}/history` (the rows the record keeps for the work
    package, applied or not, and the anomalies reported for it).
  - **A complete change feed.** `GET /api/v1/events` forwards every appended row, and `mission-dropped` says with
    a code why the stream stopped carrying a Mission; `status-transition` and `mission-lifecycle` are removed. A
    row's `at` is served as written.
