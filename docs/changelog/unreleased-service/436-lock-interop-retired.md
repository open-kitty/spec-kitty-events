---
section: Removed
---

- **Lock interop with core is retired** (#436, FR-042; the Operator's ruling "Retire it"). `service.yml` loses the `lock-interop` job and the `detect` step's reading of `service/core-pin.json`; the pin, `PythonPeer` and `LockInteropSpikeTest` (with the spike's other test code) are deleted. No CI job checks out core: the services have no test-time coupling to core ([ADR-0002](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0002-events-domain-owns-its-services.md) decision 4 and the charter's Package Boundary and Services rules, amended). `service-gate` keeps its name and needs the remaining jobs. `LedgerLockProcessTest`, the Events-owned ledger lock across two processes, stays and runs in `verifyAll` on Linux.
- **The Windows run of the ledger lock test is kept as its own job** (#436; the Operator's ruling "Keep it"). `service.yml` gains `ledger-lock (windows)`, which runs only `./gradlew :event-log:test --tests '*LedgerLockProcessTest'` on `windows-2025` with no core checkout and no Python, checks that the class ran with nothing skipped, and is needed by `service-gate`.
