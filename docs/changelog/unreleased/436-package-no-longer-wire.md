---
section: Compatibility
---

- **The package no longer describes the services' wire** (#436, FR-060). The services now read and write the stored rows of the OpenAPI contracts under `contracts/`, as JCS lines ordered by `event_id` ([ADR-0012](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0012-events-13-wire-semantics-record-order-and-factual-projections.md)); this package's models, schemas and fixtures describe the earlier flat rows. `README.md` carries a notice and `COMPATIBILITY.md` a known gap until the package retires in 13.0.0 ([ADR-0011](https://github.com/open-kitty/spec-kitty-events/blob/main/docs/adr/0011-events-becomes-java-only.md)).
