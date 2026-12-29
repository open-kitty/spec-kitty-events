---
section: Security
---

- The services run on Spring Boot 4.1.4 (was 4.1.1), so they ship Tomcat 11.0.30 and Jackson 3.1.9 instead of Tomcat
  11.0.24 and Jackson 3.1.5, which carried known advisories (#356): five critical in Tomcat, in features the services
  do not use, and seven high or moderate in Jackson, judged from the code (not tested) reachable only by a local client holding the bearer token.
- The three client wheels require `urllib3>=2.8.0` (was `>=2.7.0`), leaving out a urllib3 with three known
  advisories (PYSEC-2026-4175, -4176, -4177). The hashed lock `scripts/ci/python-client/requirements.txt` already
  pinned 2.8.1.
