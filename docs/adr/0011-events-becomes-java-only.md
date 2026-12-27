---
title: 'ADR-0011: Events 13.0.0 is a full cut to Java services with authoritative OpenAPI contracts; the Python Events domain package is retired'
description: 'Accepted: Java services are the sole Events implementation; OpenAPI contracts are authoritative; consumers use generated clients; the Python domain package retires in 13.0.0.'
doc_status: active
updated: 2026-12-27T00:00:00Z
type: ADR
kind: ADR
authors:
  - human:stijn
related:
  - adr/0001-cloudevents-envelope
  - adr/0002-events-domain-owns-its-services
  - adr/0003-gradle-build-and-service-release-line
  - adr/0004-dual-artifact-line
  - adr/0010-events-services-keep-ledgers-in-their-own-storage
---

# ADR-0011: Events 13.0.0 is a full cut to Java services with authoritative OpenAPI contracts; the Python Events domain package is retired

**Status:** Accepted; carried out by #436. WP05 of its Mission (27 December 2026) deleted the Python
Events domain package (`src/spec_kitty_events/`), its tests and generators, the upcasters, the Java binding
(`java/`) and the packaged conformance gate, re-homed the CloudEvents registry to `contracts/cloudevents/`
([ADR-0001](./0001-cloudevents-envelope.md), amended 2026-12-27) and amended the charter (Language Bindings,
Package Boundary, Policy Summary). `pyproject.toml` describes development tooling only. The release line that
carries 13.0.0 is #436's WP07; the Open points below record what was open when the decision was taken.

**Date:** 2026-12-26

**Deciders:** operator stijn-dejongh. The Operator gave two first-hand rulings on 26 December 2026 in the
Events implementer session, both quoted below: "Start before 13.0.0", then the full-cut ruling. The
second answered the plan options that session prepared. This ADR is written for
[#436](https://github.com/open-kitty/spec-kitty-events/issues/436).

## Context

Today the event contract has two implementations, and they must be kept in step.

- **The Python package** `src/spec_kitty_events/` (58 `.py` files, `v*` line,
  [ADR-0004](./0004-dual-artifact-line.md)) holds:
  - the Pydantic models;
  - the JSON Schemas generated from them;
  - the producer contract, whose Mission-level and fact `data` schemas
    `scripts/generate_mission_row_data_schemas.py` and `scripts/generate_fact_data_schema.py` derive
    from those models, and whose `composed/` forms Python code composes;
  - the conformance fixtures and the packaged conformance gate;
  - an upcaster;
  - the status diary fold.

  Core imports the package. Core main 05e5bdcb has 33 `src/` files that import `spec_kitty_events`,
  counted by a grep of `src/` for the package name. Core pins `spec-kitty-events>=12.0.0,<13`.
- **The Java services** (`service-v*` line, [ADR-0002](./0002-events-domain-owns-its-services.md),
  [ADR-0003](./0003-gradle-build-and-service-release-line.md)) are the write service and the read
  service.
  - The write service checks Mission-level rows against
    `src/spec_kitty_events/producer_contract/composed/legacy/<type>.legacy.schema.json`. `MissionRowForm`
    reads these from the classpath.
  - The write service re-implements the transition fold (`WriteFold`).
  - The read service folds too (`ReferencedFold`, `FactFold`).
  - Both services share the canonical key (`CanonicalKey`, in `domain-model`).
  - Their builds read further contract files and fixtures from inside the Python package tree.
- **The OpenAPI contracts** under `contracts/` (`mission-write`, `mission-status`) describe both
  services. Since #388/#405, Python clients are generated from them (ADR-0002, amendment of
  2026-12-24). The Java side generates only a Spring server stub, not a Java client. The contracts
  still leave the row payloads open (`MissionRow.payload`, most of `EventRow`, the read side's
  `MissionEventRecord.row`). Their `x-source` points back to the Python package, so the package is
  still the hidden source of truth for the row forms.

Parity tests are meant to hold the two implementations together, but the implementations have
diverged. Java's `CanonicalKey` omits `idempotency_key`, which Python's `diary._canonical_key`
includes. None of `CanonicalKeyParityTest`'s rows carries the member, so the parity test does not
catch the difference ([#438](https://github.com/open-kitty/spec-kitty-events/issues/438); found
during #429's implementation).

Earlier in the Events 13 work of December 2026, the Operator gave this direction to the Events
implementer session:

> "No ports. The events service is a java backend ( read and write api ), and to author an openAPI
> spec, same as charter does. it generates a client in the dame [sic] manner, which core may use."

On 26 December 2026, while ruling on #429, the Operator asked:

> "What Python bindings remain? I want the events service to be java only, with an OpenAPI contract
> published, which geberated [sic] clients. Is there a parallel python project that we are keeping in
> sync constantly?"

The Events implementer session answered yes, with the facts above. The Operator ruled
**"Start before 13.0.0"**, then asked for a plan with options. A three-lens scoping squad (Core's use of
the package, the Events source-of-truth map, and an opposed lens) prepared three options:
- A: declare the change and freeze the package;
- B: ship a usable generated client;
- C: make the full cut in 13.0.0.

The Operator ruled on 26 December 2026 (excerpts; the full text is kept outside the repository):

> "Option C confirmed … Events 13.0.0 is a deliberate architectural break. We are not undertaking
> another gradual migration or maintaining an intermediate compatibility architecture."

## Decision

The Operator ruled the following. Wording in quotation marks is the Operator's.

1. **Target architecture: "Follow the approach established by Charter".**
   - Java-based services are the sole Events implementation.
   - Published OpenAPI contracts are the authoritative service interfaces.
   - Clients are generated from those contracts.
   - Consumers interact with Events through those interfaces.
2. **The Python Events domain package is retired in 13.0.0.** This covers "its independent models,
   reducers, schema generation and associated obsolete assurance and release machinery".
   - "Do not publish another transitional Events domain wheel or defer its retirement to 14.0.0."
   - "Generated Python clients and incidental Python-based development tooling remain perfectly
     acceptable."
3. **Responsibilities and factual projections.**
   - Charter supplies definitions, applicable governance and authorisation semantics.
   - Core executes undertakings, evaluates guards, interprets facts and determines legitimate
     progression.
   - Events records, persists and retrieves operational facts, "including useful factual projections".
   - Events "may provide the recorded current state, claims, recorded reviews, annotations and
     relevant progression history". It "must not determine which methodology applies, whether a
     review is required, or whether the recorded evidence satisfies an undertaking's requirements".
   - "The proposed relocation of the status fold into Core is rejected." "Do not replace the existing
     Python reducer with another consumer-owned implementation."
4. **Contracts and consumption.**
   - The required service interfaces are established "from demonstrated consumer needs".
   - The hidden dependency on Python models and package-local schemas is removed.
   - Wire semantics are specified "independently of programming-language implementation details".
     Historical serialisation quirks, refusal messages, event types and parity assertions are not
     preserved automatically.
   - Generated clients are the default, and custom API clients remain permissible.
   - Process-launching concerns stay separate from ledger communication.
   - Dossier rows: establish whether a legitimate consumer exists, and retire unused functionality.
5. **Compatibility.** "Backwards compatibility is explicitly not an objective of this reconstruction."
   - Not commissioned: transitional domain packages, legacy compatibility adapters, duplicate
     reducers or writers, fallback implementations, historical data migration machinery, or
     continued maintenance of superseded contracts.
   - Breaking changes are documented honestly. History is preserved "without preserving its
     authority over the contemporary implementation".
6. **Execution.**
   - The Events charter, this ADR and the relevant Wayfinder decisions are reconciled.
   - The Events implementation and Core's consumption are coordinated through their existing owners,
     using coherent mainline changes and avoiding circular release dependencies.
   - "The intended end state is actual service consumption, not an architectural declaration
     accompanying another release of the incumbent implementation."
   - Delivery: "Reduce unnecessary scope, not engineering quality. … We are prepared to accept
     breaking changes. We are not prepared to accept broken software. Deliver a coherent, functioning
     implementation. Take the time genuinely required to do so."

## Consequences

**Positive.**
- There is one implementation of each fold, of the canonical key and of the row checks. Parity work
  and drift such as #438 end.
- Consumers depend on published contracts and generated clients, not on a library's internals. This
  is the same arrangement Charter uses.
- Events' projections become explicit service capabilities, not a library fold that each consumer
  runs.

**Negative and costs.**
- 13.0.0 waits for a working cut:
  - typed row forms and factual projections in the contracts;
  - the Java services serving them;
  - the contract files and fixtures moved out of the Python tree;
  - the Python domain package and its gates removed.
- Core's adoption (S1b-α) changes substantially. Core stops importing the package and uses the
  generated clients and the read service's projections. The Core owners agree the scope with the
  Operator.
- Rules that live only in Python today are lost unless they are restated as language-neutral
  contract rules or as Java tests. Examples are the composed-schema generation, the upcast corpus
  generator, the total-order and lifecycle replay checks, and the CPython serialisation quirks the
  services replicate. Each one is kept only where a consumer needs it.
- The `v*` package release line, the Python binding's place in the charter, and the packaged
  conformance gate are retired or reshaped.

**Until they are amended, the existing rules stay in force.** These are the charter (its Language
Bindings, Package Boundary, Deployment Constraints and Quality Gates), ADR-0001, ADR-0004, and this
repository's required checks, including the packaged conformance gate. This ADR records the decision;
it does not by itself relax them. Each is amended in the change that retires what it governs.

## Open points

- **The plan.** It is a Spec Kitty Mission covering the interfaces derived from Core's consumption
  inventory (being compiled by Core S1b-α), the order of the mainline changes, and how the in-flight
  work is trimmed (#432 and #429 carry Python-side changes the cut deletes).
- **Release order.** Proposed and agreed with Core S1b-α: Events publishes the contracts and the
  generated client wheels on the service line first, and Core 4.0 adopts them. Core pins no Events
  domain wheel, and no Events release depends on a Core release. What "13.0.0" names once the `v*`
  wheel line is retired is still to be set.
- **The ordered, per-work-package history Core needs.** Core S1b-α reports that its consolidation
  guarantees need an ordered, unredacted per-work-package history, not only a current-state projection.
  The contracts are shaped from that need.
- **Dossier rows:** retired unless Core's inventory shows a consumer.
- **The canonical key** ([#438](https://github.com/open-kitty/spec-kitty-events/issues/438)): settled
  once, on the Java side, as a wire rule.
- **Wayfinder.** The Wayfinder lander records the ruling and dates notes on the records it narrows,
  among them the in-process library binding of "one contract, two bindings".
