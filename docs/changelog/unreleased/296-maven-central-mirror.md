---
section: Changed
---

- **The Gradle build no longer depends on Maven Central's rate limit** (#296). It asks Google's mirror of Maven Central
  first, then the plugin portal or Maven Central, and tries a refused download five times. Cucumber's `query` library is
  pinned to 12.2.0, so no version range is looked up. Every artifact is still checked against its SHA-256.
