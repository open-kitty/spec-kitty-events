---
section: Removed
---

- The `contracts/` policy documents no longer carry the discontinued hosted product's contracts (#421; Operator: "The SaaS system is gone and will not be maintained any longer"). `contracts/coordination-message.md` and `contracts/durable-work-observation.md` are removed with the package modules they governed, and `contracts/README.md` loses their rows and its "Teamspace Projection Inputs" section. `contracts/versioning-and-compatibility.md` replaces the TeamSpace-ingress validity domain with what is still checked once the strict profile is gone, and `contracts/lane-vocabulary.md` drops the removed harness observation's `lane`. The OpenAPI modules, the services and their behaviour are unchanged; the read service's flow tests keep proving that an unknown config key changes no answer and that the personal `config.toml` is never read, with a neutral key in place of the hosted `[hosted] drain`.
