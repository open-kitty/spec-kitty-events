---
section: Changed
---

- **The read service's fold judges `from_lane` continuity only: no lane row outranks another**
  (open-kitty/spec-kitty#8177, [#331](https://github.com/open-kitty/spec-kitty-events/pull/331),
  [#380](https://github.com/open-kitty/spec-kitty-events/issues/380)). `StatusReducer`
  (`service/event-log`) ports the package's 13.0.0 `diary.reduce_parsed`: canonical-minimum
  deduplication of an `event_id`, `(at, event_id)` text order, and a row applies when its
  `from_lane` names the state the record holds. A review rejection gets no precedence over an
  approval and is not exempt from continuity, so a stale rejection can no longer reopen completed
  work; a row that does not continue the state held is reported, never applied. There is no seed,
  force or rejection rule left to weigh: the 12.x fold is removed with Events 12 support (#380,
  #396). `StatusReducer.PORTED_EVENTS_VERSION` and `conformance/manifest.json` name `13.0.0`, so
  the release gate accepts a tag cut against the 13.0.0 package. The write service's continuity
  check is recorded in its own entry (#380, "Ledger checks only").
