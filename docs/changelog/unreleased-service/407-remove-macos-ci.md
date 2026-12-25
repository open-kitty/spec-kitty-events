---
section: Removed
---

- The service pipeline no longer runs on macOS. `jar-journey (macos)`, the macOS `lock-interop`
  leg and the nightly schedule that ran that leg are removed from `service.yml`, and
  `service-gate` needs no macOS job. On #387 (head `c61a736`) the hosted macOS runner was not
  acquired three times in a row, so `service-gate` stayed red although the same tree had passed at
  `f52592a`. The Operator, 2026-12-25: "stop retrying, disable the MacOs builder in a separate
  PR, same as for charter. the Mac builder seems slow/flaky."
  - The lock-interop legs are Linux and Windows on every event.
  - The read service's golden replay against `java -jar` of its boot jar, which only the macOS jar
    journey ran, now runs on Linux in the `gradle` job of every `service` run, release runs
    included. A release run otherwise loses only the macOS jar journey.
  - The release guide's "Qualify on macOS" step is gone: the lock-interop check of the commit to
    tag is its `service` run's `service-gate`, with the Linux and Windows legs.
  - On macOS the jars are expected to run on Java 25, but CI no longer qualifies them there. The
    product code keeps its macOS paths, so the checks can still be run on a Mac by hand.

  Recorded in
  [ADR-0009](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0009-macos-runs-the-service-jars.md),
  amendment 2026-12-25 (#407).
