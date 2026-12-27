---
section: Changed
---

- One rule for a definition string in both services, the contract's (#402), a widening: the strings of a
  `definition` (a lane row's, an operational fact's, a Mission row's) are non-empty, with no surrounding
  whitespace and no C0 or C1 control, DEL or line or paragraph separator. A soft hyphen, a NO-BREAK SPACE or another
  format character inside one is now recorded by the write service and read by the read service, where the former
  `str.isprintable` rule refused it.
