# Op 01MA9RPN: #363, verifying `cache-cleanup: never` (third pass)

Observed on 2026-12-20, with the Operator's go-ahead in this session.

**Setup:** `diag-363.yml` on branch `issue-363-gradle-429-diagnosis`, with `cache-read-only: false`. The branch saves its own cache, so each run restores what the previous run saved.

| Run | cache-cleanup | Restored home / dependencies | files-2.1 | `--offline` configure | Downloads (`--info`) | Saved dependencies |
|---|---|---|---|---|---|---|
| 50628562986 | never | `main`'s `…-7ed7ce4` / `93e87455…` | 552 | fails (Spring Boot plugin) | 239 | `ff81b2bf…` (saved) |
| 50629254448 | never | branch `…-26c8250` / `ff81b2bf…` | 791 | succeeds | **0** | unchanged |
| 50630011519 (control) | on-success | branch `…-2607fd3` / `ff81b2bf…` | 791 | succeeds | 0 | **`d98c05e…`**, after "Removing Gradle User Home content that was not used during the build" |

## Established

- **A cache saved without cleanup suffices.** Restoring it, the build configures offline and makes no network request: 239 downloads drop to 0.
- **Cleanup shrinks a complete set.** In the control run, after a restore that needed nothing from the network, cleanup reduced the saved set from `ff81b2bf…` to `d98c05e…`. That is the smaller set `main` has been saving. So the purge is caused by the cleanup alone, not by the dependency versions or the build.

## Not established

- **Why cleanup counts those files as unused.** It is setup-gradle's (Gradle's) access tracking. The fix does not depend on the reason.
- **The other jobs** (`gradle`, `native`, `lock-interop`, `jar-journey`, `nightly-corpus`). They use the same setup-gradle step and showed the same "already exists" save pattern, but I did not run a diagnostic for them.
- **Growth of the Actions cache without cleanup.** Superseded entries age out under GitHub's cache eviction. I have not measured it.
- **Gradle's retry on 429** stays unknown. It does not matter once the plugin classpath is cached.

**Cost:** three linux-x64 runs of about 6 minutes each.
