---
section: Changed
---

- The contracts' prose (`mission-write` path and schema descriptions, `LAUNCHER.md`, the shared
  `WpWindow` schema, `coordination-message.md`, `durable-work-observation.md`, `total-order.md`,
  `contracts/README.md`) and the service docs cite `open-kitty/spec-kitty` and
  `open-kitty/spec-kitty-events` instead of the former `spec-kitty` org, and drop the citations of
  the former org's private planning tracker. Descriptions only; every contract is still at its
  `-SNAPSHOT` version, so no released bundle digest changes (#341).
- `coordination-message.md` and `durable-work-observation.md` state their authority basis and
  ordering rules without citing the former private planning tracker or its records (#341).
