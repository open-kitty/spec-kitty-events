---
section: Fixed
---

- A non-zero number that binary64 rounds to zero, such as `1e-400`, is now refused with 400 `REQUEST_MALFORMED`
  wherever it stands in a write body, and a stored line holding one is unparseable (#436, landing review). The write
  service stored it as `0`, another value than the one sent; Q-23's rule is that every number accepted is stored as
  the value sent. A zero in any form is accepted as before.
