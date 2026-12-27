# Operator ruling: Events 13.0.0 is a full architectural cut (26 December 2026)

Given first-hand to the Events implementer session (`session_019C2Tk5r51pcGV4wfDCWWnD`) through AskUserQuestion, in answer to the plan options in `events-java-only-plan-options-2026-12-26.md`. The text below is verbatim.

---

Operator ruling — Events 13.0.0: Full architectural cut

Option C confirmed, with the following corrections and clarifications.

Events 13.0.0 is a deliberate architectural break. We are not undertaking another gradual migration or maintaining an intermediate compatibility architecture.

1. Target architecture

Follow the approach established by Charter:

- Java-based services as the sole Events implementation.
- Published OpenAPI contracts as the authoritative service interfaces.
- Generated clients.
- Consumers interacting with Events through those interfaces.

Retire the existing Python Events domain package, its independent models, reducers, schema generation and associated obsolete assurance and release machinery.

Generated Python clients and incidental Python-based development tooling remain perfectly acceptable.

Do not publish another transitional Events domain wheel or defer its retirement to 14.0.0.

2. Responsibilities and factual projections

The proposed relocation of the status fold into Core is rejected.

- Charter: supplies definitions, applicable governance and authorisation semantics.
- Core: executes undertakings, evaluates guards, interprets facts and determines legitimate progression.
- Events: records, persists and retrieves operational facts, including useful factual projections.

Events may provide the recorded current state, claims, recorded reviews, annotations and relevant progression history.

It must not determine which methodology applies, whether a review is required, or whether the recorded evidence satisfies an undertaking's requirements.

Do not replace the existing Python reducer with another consumer-owned implementation. That would recreate the architectural liability we are removing.

3. Contracts and consumption

Establish the actual required service interfaces from demonstrated consumer needs.

Remove the hidden dependency on Python models and package-local schemas. Specify necessary wire semantics independently of programming-language implementation details.

Do not automatically preserve historical serialisation quirks, refusal messages, event types or parity assertions.

Generated clients are the default. Custom API clients remain permissible. Process-launching concerns should remain separate from ledger communication.

For dossier rows, establish whether a legitimate consumer exists. Retire unused functionality.

4. Compatibility

Backwards compatibility is explicitly not an objective of this reconstruction.

Previous releases and Git history already preserve the historical system. Users who wish to continue using those versions may do so.

We are not commissioning:

- Transitional domain packages.
- Legacy compatibility adapters.
- Duplicate reducers or writers.
- Fallback implementations.
- Historical data migration machinery.
- Continued maintenance of superseded contracts merely because they previously existed.

Document the breaking changes honestly.

Preserve history without preserving its authority over the contemporary implementation.

5. Execution and coordination

Reconcile the Events charter, ADR-0011 and relevant Wayfinder decisions.

Coordinate the Events implementation and Core consumption through their existing owners. Use coherent mainline changes and avoid circular release dependencies.

The intended end state is actual service consumption, not an architectural declaration accompanying another release of the incumbent implementation.

Proceed with the full cut. Reflect this ruling in the authoritative Wayfinder repository.

No additional compatibility design or release qualification programme is commissioned.

---

Clarification — Delivery priorities

Events 13.0.0 is our immediate delivery objective. Prioritising the critical path means concentrating our efforts on the capabilities necessary to realise that objective.

It does not mean:

- Compromising architectural integrity.
- Deferring necessary implementation behind transitional machinery.
- Accepting known defects to accelerate publication.
- Substituting declarations of capability for working functionality.
- Creating avoidable debt under the assumption that a subsequent release will resolve it.

Reduce unnecessary scope, not engineering quality.

We are prepared to accept breaking changes. We are not prepared to accept broken software.

Deliver a coherent, functioning implementation. Take the time genuinely required to do so.
