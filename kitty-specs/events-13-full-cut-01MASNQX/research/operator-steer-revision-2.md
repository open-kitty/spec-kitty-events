# Operator response: Events 13 full-cut Mission, revision 2 (26 December 2026)

The Operator gave this first-hand to the Events implementer session (`session_019C2Tk5r51pcGV4wfDCWWnD`). The text is verbatim.

---

Operator response — Events 13 full-cut Mission, revision 2

The architectural direction, work-package structure and release sequencing are approved, subject to the focused corrections below.

This is substantially better aligned with the intended ecosystem.

1. Critical clarification for Core

Removing hardcoded methodological rules from Events does not constitute a commission to reproduce them in Core.

The proposal's instruction to leave every lane-keyed rule with Core is rejected.

Our intended division remains:

- Charter: provides authored definitions, applicable governance and authorisation semantics.
- Core: executes those definitions, evaluates declared guards and interprets recorded facts against applicable requirements.
- Events: records, persists and serves operational facts and factual projections.

Establish the legitimate guarantee behind each incumbent mechanism before deciding whether it deserves preservation.

This applies particularly to:

- Approval lifts.
- Hardcoded review-state behaviour.
- Approval bounds and evidence windows.
- Claim sidecars and special transition rules.
- Cancellation and review-independence assumptions.

Where a guarantee is necessary, realise it through the appropriate definition-driven execution capability. Where the mechanism merely preserves incumbent methodology, retire it.

Do not mechanically port these rules into Core.

The dispatcher must explicitly relay this clarification to the Core rebuild session.

2. Contract corrections

Address the following within the existing work packages.

Stored-row composition

The proposed "allOf" composition extends a closed request schema with service-minted fields. A minimal JSON Schema 2020-12 experiment confirms that "additionalProperties: false" rejects the added "event_id".

Resolve this during WP01 and exercise both request and stored-row schemas. Maintain one authoritative contract.

History pagination and duplicate identities

A cursor containing only the last "event_id" cannot guarantee retrieval of every row when a page boundary splits duplicate IDs.

Reconcile ordering, identity and pagination.

Furthermore, selecting the first physical occurrence of conflicting records sharing an event ID undermines the claim that projections are unaffected by line reordering.

Identical duplicates may be deduplicated. Conflicting identities require explicit treatment.

Timestamp semantics

Distinguish occurrence time from authoritative recording order.

Challenge "at_regressed" and clock-based refusal conditions. Do not prohibit legitimate delayed observations merely because timestamps are non-monotonic, unless a demonstrated guarantee requires it.

Idempotency

Distinguish equality of stored rows from equivalence of retried requests.

Exercise the actual lost-response-and-retry journey, including service-minted identities, consistent acknowledgement and prevention of duplicate logical appends.

Tolerant reading

Ensure the OpenAPI schemas, Java implementation and generated clients agree on supported unknown values.

Retain deliberately required tolerance, not speculative compatibility machinery.

3. Generator experiment

WP01 is justified.

Its objective is to establish a maintainable generated client satisfying actual consumer needs, not to demonstrate that the generator can accommodate unnecessarily elaborate schema constructions.

Simplify the interface where appropriate.

Exercise the transition-plus-claim arrangement under normal execution, interruption and retry. We should not reproduce RC9's contradictory claim behaviour in the reconstructed system.

4. Proceed

Incorporate these corrections into the existing Mission.

No additional research undertaking, wholesale redesign, compatibility project or release qualification programme is commissioned.

Coordinate with the Core rebuild owner and use coherent mainline changes throughout.

Preserve necessary guarantees, not historical implementations.

Proceed.
