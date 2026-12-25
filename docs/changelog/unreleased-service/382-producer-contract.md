---
section: Changed
---

- The lane-vocabulary contract states the 13.0.0 package rule of #382 ([`contracts/lane-vocabulary.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/lane-vocabulary.md)): no recordable payload names the closed `Lane` enum. The sync-lane mappings are removed; the harness observation's `lane`, the subtask statuses and the producer contract's `lane.transitioned.v2` carry open state names; `Lane` stayed only as the parity corpus's coverage target, and #380 removes both in this release. The services' code and contracts are not changed by this entry.
