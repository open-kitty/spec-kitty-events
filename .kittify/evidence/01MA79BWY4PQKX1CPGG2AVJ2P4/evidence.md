# Op 01MA79BW: Events #337, CI signal and macOS qualification placement (Clear Bearings §3.1)

This is an assessment only. It changes nothing in the workflows. The data covers `service.yml` runs from 2026-12-12 to 2026-12-19 (57 non-schedule runs), read through the GitHub API on 2026-12-19.

## What has already landed or is in flight

- **#352 / PR #353 (merged 18 Dec):** dropped the macos-arm64 natives. These were `native (macos-arm64)` (median 27 min, max 45) and `native-command-cli (macos-arm64)` (median 20 min). They were the expensive macOS jobs and caused most of the runner-not-acquired cancellations.
- **#359 / PR #360 (open, all checks green on 0094381, awaiting merge):** `jar-journey (macos)` would run on PRs that touch `MACOS_PATHS`, on dispatch, and in every release run, where it gates. It would no longer run on `main` pushes. Today on `main` it runs on push and release but never on PRs. #360 also adds the case-insensitive APFS test. The Operator's decision on #359 keeps `lock-interop (macos)` unchanged.

The commitment to a qualified macOS journey stands. The release run still gates on `jar-journey (macos)`.

## What each job verifies, and what it costs

Times are median run minutes:

| Job | Verifies | Run time | Where |
|---|---|---|---|
| gradle | `verifyAll`: binding, services, contracts, Cucumber `@jvm` | 8 | PR + main |
| native / native-command-cli (linux-x64) | GraalVM image, golden replay, launcher-contract smoke | 7–8 | PR + main; other targets main/release only (#341) |
| lock-interop (linux/windows) | Java ledger lock against core's Python `fcntl`/`msvcrt` writers at the pinned core | 2–3 | PR + main |
| **lock-interop (macos)** | the production `LedgerLocks.forThisOs()` (`FlockLedgerLock`, Darwin constants) against core's `fcntl.flock` on macOS | **3** | PR + main |
| jar-journey (macos) | both jars on Temurin 25: launcher contract, stop budget (#354), replay | 3–5 | main + release (PR via #360) |
| write-core-parity | core-generated oracles have not drifted at the pin | 1 | PR + main |

**Finding:** the remaining macOS jobs are cheap. They run for 3–5 minutes. What they cost is availability: when GitHub cannot acquire a hosted macOS arm64 runner, the job is cancelled after 19–36 minutes, and `service-gate` turns that into a red. Moving work to the release path takes it off the PR and `main` path. It does not make the macOS runners easier to acquire.

## Why `main` is red now

- `50352294871` (aa456ca, 18 Dec 17:42): `lock-interop (macos)` was cancelled after 19 min with "The job was not acquired by Runner of type hosted even after multiple attempts" and the macOS arm64 capacity notice. `service-gate` failed. Every other job passed.
- `50322138245` (298158e): the `native-command-cli (macos-arm64)` leg was not acquired. #352 has since removed that leg.
- The schedule run of 19 Dec 09:36 is green, but it runs only `nightly-corpus`.

So the last red on `main` had one remaining cause, `lock-interop (macos)` runner acquisition. Under the red-main procedure, that red does not point at a defect.

PRs show the same pattern: `50322350850` had `lock-interop (macos)` not acquired after 28 min, and it passed on rerun.

## A second, separate cause: Maven Central 429 during Gradle plugin resolution (Linux)

- In `50254863657` and `50244677556` (`native-command-cli (linux-x64)`), `50090489567` (`native (linux-x64)`), and `50292890250` and `50004399420` (`lock-interop (linux)`), resolving `kotlin-gradle-plugins-bom:2.4.10` for build-logic's `kotlin-dsl` returned `Received status code 429` from repo.maven.apache.org. Gradle then disabled the plugin repository and the build failed.
- In the failing job checked (`50254863657`), setup-gradle reported cache hits for `gradle-dependencies`, `gradle-home` and the other cache entries. Gradle still went to the network.
- **Not established:** why a run with a dependency-cache hit still resolves this POM remotely, and whether Gradle 9.8.1 retries a 429. This needs a `--info` run or a reading of Gradle's transport code. Until then a mirror or retry would be a compensating mechanism without a diagnosed generating constraint.

## What remains unverified

- I did not trigger reruns or experiments. All figures come from existing runs.
- #360's behaviour after merge, on `main` and on its first release, has not been observed.
- The root cause of the 429 is not established (see above).
- Queue times above include waiting on `needs`. They are not pure runner queue times.

## Recommendations (none implemented)

1. **Merge #360.** This needs the Operator. It already carries the shift-left and release-gate decision.
2. **Choose a placement for `lock-interop (macos)`.** This is an Operator decision. The #359 ruling kept it unchanged, so I have not touched it. The options:
   - **a.** Gate it like #360's `jar-journey`: run it on PRs touching `MACOS_PATHS` plus `service/core-pin.json` (the Python peer), and at release. One complication: today it never runs in release runs, because it executes core's Python. Under (a) the release qualification would instead need its own non-release-run step, for example on the release PR or by dispatch.
   - **b.** Keep it on every build-touching PR and on `main`, and accept occasional red from runners that are not acquired. Recovery is to rerun the leg, or to use the admin bypass under the Architect's interim rule of 16 Dec.
   - **c.** Keep it as it is on PRs, and drop it from `main` pushes only. This would give an honest `main` signal, and the PR already verified the same SHA's surface.

   My recommendation is **(a)**, with `core-pin.json` added to the paths. Its guarantee, Java/Python lock exclusion on Darwin, can only break when the lock code, the core pin or the toolchain changes. Those are exactly the paths it would watch.
3. **Diagnose the 429 before fixing it.** Open a narrow issue, or reuse #337: one `--info` run of a failing leg, to see why the cached plugin POM is fetched. Then decide between correcting the cache scope and adding a mirror. A mirror is a supply-chain change; `verification-metadata.xml` would still verify the checksums.
4. **#337 can close** once (1) and (2) land and the 429 has its own issue. The `acceptance.yml` PyPI drift point it raises is a separate concern.

## Decisions needed from the Operator

- Whether to merge #360.
- Where `lock-interop (macos)` runs: (a), (b) or (c) above. Note that this revisits the #359 ruling that kept it "unchanged".
- Whether macOS runner non-acquisition at release time is acceptable as "rerun until acquired". It is a release blocker, not a correctness signal.
- Whether Wayfinder ADR-0010's Q5 (#89) needs to settle anything here. I found no dependency: #360 records it, and this assessment does not depend on Q1, Q2 or Q5.
