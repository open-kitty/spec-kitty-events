---
section: Removed
---

- **The contracts no longer cite a source for every property** (#436, Operator ruling Q-24). The lint rule `resource-property-cited` and every `x-source` member are removed: the citations pointed at the Python sources that retired with the package, at Core's sources, or at an unfilled Mission template, and the contract is itself the authority over the wire (ADR-0011). `x-derived` stays only where it states a rule the description does not, naming a contract property or the Java class that carries the rule; the false `inputs: [row]` on `event_id`, `idempotency_key` and `sent_at` are gone. Only `x-` annotations change; no value is accepted or refused differently.
