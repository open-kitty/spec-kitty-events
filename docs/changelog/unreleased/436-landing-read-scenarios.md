---
section: Added
---

- The required `acceptance` check now covers the read service (#436, landing review): three `@jvm-only` scenarios
  under `tests/scenarios/status-read/` (a Mission's overview, a work package's history paged by its cursor, and the
  event stream resumed from the all-zero ULID), bound by a new `:mission-status-api` runner that `./gradlew scenarios`
  runs against the read service over HTTP.
