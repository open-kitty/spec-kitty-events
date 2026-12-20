---
section: Fixed
---

- `service.yml`'s Gradle jobs no longer fail at random on Maven Central's 429 (#363).
  - The cause was setup-gradle's post-build cleanup. It dropped the root build's plugin classpath (the Spring Boot, dependency-management and GraalVM buildtools plugins) from the cache that `main` saves, as "not used".
  - Every job that restored that cache then fetched about 239 files from Maven Central, and Maven Central throttles bursts with 429.
  - The jobs now set `cache-cleanup: never`. In a diagnostic run, restoring a cache saved this way took the build from 239 downloads to none.
