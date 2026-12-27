---
section: Changed
---

- The documentation no longer requires a SaaS consumer or the CLI↔SaaS contract (#420). The
  Operator ruled on 2026-12-25 to drop the remaining SaaS requirements before 13.0.0
  ("The SaaS system is gone and will not be maintained any longer"). `COMPATIBILITY.md` drops
  SaaS from the 13.0.0 prerequisites, the CLI↔SaaS contract migration step, the list of consumers
  the policy covers and the cross-repo release gates; the charter's "Central CLI-SaaS API Contract"
  no longer binds payload changes to `spec-kitty-saas`.
