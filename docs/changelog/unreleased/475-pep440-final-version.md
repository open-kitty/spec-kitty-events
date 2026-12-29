---
section: Fixed
---

- The Python clients generate at a final version (#475). The build gave the generator a final version, such as
  `13.0.0`, as a Groovy string rather than a `String`, and generation failed. A release candidate or a `-SNAPSHOT`
  never took that path, so the first final release found it in its rehearsal.
