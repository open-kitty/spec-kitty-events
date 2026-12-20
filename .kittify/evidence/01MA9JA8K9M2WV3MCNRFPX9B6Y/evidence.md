# Op 01MA9JA8: #363, Gradle cache and dependency resolution in service.yml (first pass)

Observed on 2026-12-20. This is an investigation only: no workflow or build changes.

## Established

1. **A complete Gradle home needs no network.** I ran `./gradlew help` locally on Gradle 9.8.1 with this build and a fresh `GRADLE_USER_HOME`, until the cache was complete. Then:
   - a warm run with `--info` logged 0 download or HTTP lines;
   - `--offline` succeeded.

   Control: the cold run's `--info` log has 63 such lines, so the grep detects downloads. It follows that on CI, any request for `kotlin-gradle-plugins-bom` means the restored Gradle home lacked something that build needed.
2. **Maven Central's 429 is intermittent throttling, not a block.**
   - From this container, a cold resolution got 429s on several attempts, and the same URL answered 429 and then 200 seconds apart, whatever the user agent.
   - Each retry kept what it had already downloaded. The home was complete after 10 attempts.
   - This matches the CI pattern: on the same commit (b8a594e), the same restored dependency entry `gradle-dependencies-v2-2dbb2e3…` gave a pass for `native (linux-x64)` in run 50244677556 and a failure in run 50090489567.
3. **The dependency entry alone does not decide the outcome.** With an identical restored dependency entry, one run passed and another got the 429. Their restored `gradle-home` entries differed, though: `…-10644cb…` against `…-b86c695…`. So this does not prove that both runs reached the network.
4. **Main runs never write a dependency entry; they only reuse existing ones.**
   - In main run 50147743649 (7193f17), every service job's post step logged `Failed to save cache entry … gradle-dependencies-v2-…: ReserveCacheError: … another job may be creating this cache`. Each still saved its `gradle-home` entry.
   - Dependency keys are shared across jobs and operating systems: for example, `7c68987…` for both lock-interop macOS and Windows, and `0fea10d…` for both native-command-cli linux-arm64 and macos-arm64.
   - So the dependency entries a job restores were written once, by whichever job first saved that key.
5. **The PR jobs are read-only.** They restore `gradle-home` by partial match, such as `…native-command-cli[…]-7193f17…`, from a `main` save (`cache-read-only: true`).

## Not established

- **What exactly is missing** from the restored home of a failing job. The candidates:
  - the artifact under `modules-2/files-2.1`, in the dependency entry;
  - its metadata under `modules-2/metadata-*`, in the home entry;
  - an interaction of setup-gradle's cleanup ("Removing Gradle User Home content that was not used during the build") with the build-logic included build's plugin resolution.
- **Whether every CI run reaches the network,** or only some.
- **Whether Gradle 9.8.1 retries a 429.** The failing logs show a single attempt per artifact before "Repository … is disabled".
- Why the content is missing.

I could not read the cache contents. The Actions cache API (`/actions/caches`) is refused through this session's proxy, so I couldn't list or download the entries.

## Next step (not taken): one diagnostic CI run

Run the failing leg's Gradle command on a topic branch with `--info`, and count the `Downloading https` lines.
- This needs one edit on a branch that is not for merging, and one PR or dispatch run.
- A PR run would also start the macOS legs, because `service.yml` is in `MACOS_PATHS`. A narrower option is to add `--info` only to the `native-command-cli` step and pause the other jobs.
- Either way it spends shared runner time, so it is the Operator's call.

What the result would show:
- **Downloads present:** the restored home is incomplete. Look next at the save side, meaning the cleanup and the "first saver wins" dependency keys.
- **No downloads:** the network use is per run but intermittent. Look next at resolution, for example dynamic or changing modules.

No mirror, retry or other infrastructure is proposed before that result.
