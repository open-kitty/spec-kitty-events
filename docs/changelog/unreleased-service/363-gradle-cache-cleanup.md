---
section: Fixed
---

- `service.yml`'s Gradle jobs no longer re-download the plugin classpath that setup-gradle's post-build cleanup purged from the cache entry `main` saves; those downloads were the source of the Maven Central 429 bursts traced in #363.
  - The cleanup dropped the root build's plugin classpath (the Spring Boot, dependency-management and GraalVM buildtools plugins) from that entry as "not used", so every job that restored it fetched about 239 files from Maven Central, which throttles bursts with 429.
  - The jobs now set `cache-cleanup: never`. In a diagnostic run, restoring a cache saved this way took the build from 239 downloads to none.
  - Only `native-command-cli (linux-x64)` was diagnosed.
  - The effect starts once a `main` run has saved an entry without cleanup.
