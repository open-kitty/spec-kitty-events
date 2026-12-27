---
section: Fixed
---

- The write service no longer acknowledges a write whose stored line its own ledger reader refuses (#436, landing
  review M1). A stored row carries the row one level deeper than a standalone annotation or fact body, or a
  transition unit's annotation, so a body nested to the JSON reader's limit of 500 levels was acknowledged (201) and
  left a line that made every later read and write of that ledger answer 409. The service now reads every line it
  would append back by the ledger's own line rule first, and refuses the write with 400 `REQUEST_MALFORMED`,
  appending nothing, when one does not read back.
