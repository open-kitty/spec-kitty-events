---
section: Fixed
---

- The write service's usage text names `--storage-dir`, which it requires since 13.0.0 (#468); it already refused
  a start without it, and the read service's usage text already named it.
