# Op 01MA9MZV: #363 diagnostic CI runs (second pass)

Observed on 2026-12-20, with the Operator's go-ahead in this session.

**Workflow:** `.github/workflows/diag-363.yml`, on branch `issue-363-gradle-429-diagnosis` only and never merged. It mirrors `service.yml`'s `native-command-cli (linux-x64)`. On this branch setup-gradle is read-only, as on a PR, so the job restores `main`'s saved entries.

**Runs:**
- 50621960644: my summary step broke on an empty `grep`, so only the inspection and the offline probe count.
- 50622126898: complete.

## Established

1. **The restored cache is incomplete for the root build's plugin classpath.**
   - Run 50622126898 restored home `…native-command-cli[63f59f…]-7ed7ce4…` and dependencies `gradle-dependencies-v2-93e87455…`, both saved by `main` push run 50594540175.
   - `--offline` configuration then failed with "Plugin [id: 'org.springframework.boot', version: '4.1.1'] was not found".
   - The home has the metadata descriptor `org.springframework.boot.gradle.plugin`, but not the marker's files.
2. **The real build re-downloads that classpath every time.** With `--info`, the build succeeded in 6 min 12 s after **239 downloads**.
   - Every download was through the plugin repository (`plugins.gradle.org/m2`, which redirects to Maven Central).
   - The files were the Spring Boot, dependency-management and GraalVM buildtools plugins and their POMs, modules and BOMs.
   - 7 of the requests were answered with 429.
   - So each job that restores this set makes about 239 requests to Maven Central. Whether the job fails depends on how many 429s it draws and when.
3. **Metadata without files counts as uncached.** I reproduced this locally on Gradle 9.8.1 with a complete home. Removing only `files-2.1/org.springframework.boot/spring-boot-gradle-plugin`, while keeping its metadata descriptor, made `--offline` fail with "No cached version of org.springframework.boot:spring-boot-gradle-plugin:4.1.1". Restoring the files made it pass (negative control).
4. **`main` saves the incomplete set.** Run 50594540175 (`native-command-cli (linux-x64)`, 7ed7ce4):
   1. restored dependencies `d98c05e…`;
   2. ran setup-gradle's cleanup, which logged "Removing Gradle User Home content that was not used during the build";
   3. computed the dependency set as `93e87455…`. That key already existed, so the save was skipped.

   The home entry it did save points at `93e87455…`, which is the set the diagnostic run restored and found incomplete.
5. **The entries alternate.**
   - On 17 Dec, run 50147743649 restored `93e87455…` and computed `d98c05e…`.
   - On 20 Dec, run 50594540175 restored `d98c05e…` and computed `93e87455…`.

   So the content-keyed dependency set flips between a larger and a smaller variant, and the restored state depends on which variant the last `main` run happened to compute.

## Not established

- **Why the cleanup counts the plugin-classpath files as "not used".** One hypothesis is that a run with the complete set never touches those files in a way the cleanup records as use, perhaps because the transformed or instrumented plugin jars are used instead. They then get purged, and the next run downloads them again. This would explain the alternation, but I have not verified it.
- **Gradle's exact retry behaviour on 429.** The diagnostic build drew 7 responses with 429 and still succeeded, so some 429s are survived. I could not read the full `--info` log to see whether by retry: the artifact host is refused by this session's proxy.
- **Whether other jobs** (`gradle`, `native`, `lock-interop`) show the same pattern. Their dependency keys showed the same "already exists" save failures on `main`.

## Generating constraint, and a candidate (not implemented)

The 429 is a symptom. The generating constraint appears to be setup-gradle's post-build cleanup on `main` dropping files the next build needs. That turns roughly 239 cached requests per job into live Maven Central traffic.

A candidate within the existing tool is setup-gradle's `cache-cleanup` setting, for example `never`. It would need:
- a decision weighing cache growth;
- one `main` run to save;
- a re-run of this diagnostic, expecting 0 plugin-repository downloads.

A mirror or retry would only mask the constraint.

**Cost of this pass:** two linux-x64 runs of about 7 minutes. No macOS.
