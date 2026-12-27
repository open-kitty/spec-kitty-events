# Wayfinder drafts: notes for Wayfinder's lander (#436 WP06, T055, FR-062)

**What this is.** Draft notes for the Wayfinder session that lands Events 13.0.0 in `open-kitty/wayfinder`. They are
written to Wayfinder's practice as read at `open-kitty/wayfinder` `612f2bf` (`AGENTS.md`,
`docs/operations/ways-of-working.md`): evidence cited by repository, path and commit and marked as evidence; what a
source says kept apart from what is concluded; dated notes beside earlier wordings, which stay; no page marked
`active` and no ADR marked `Accepted`; source records not edited. This Events work package does not push to
Wayfinder. The lander decides placement, wording and whether each note is wanted at all.

**Readers.** The Wayfinder lander (persona `kitty-maintainer`), and through the notes, `architect` and
`software-engineer`.

**Standing of the content.** Nothing here is a ruling. The notes report what Events 13.0.0 built and the Operator's
rulings that shaped it. The rulings are recorded in the Mission's spec (`kitty-specs/events-13-full-cut-01MASNQX/spec.md`,
"Operator questions" Q-1 to Q-28, and the Governing sources table). The spec records each ruling's provenance: those of
27 December 2026 were given first-hand to the Events implementer session (`session_019C2Tk5r51pcGV4wfDCWWnD`); those of
26 December 2026 after WP01 ("Keep it optional", "Adds only in a major") were relayed by the coordinator, as spec.md's
Governing sources table records ("first-hand, relayed by the coordinator"). For Wayfinder they are
**relayed** unless the lander confirms them first-hand; only the full-cut ruling itself is already confirmed
(`docs/context/architect-ruling-2026-12-26-events-full-cut.md`).

**Evidence revision.** Cite the commit of `main` that carries #443, in place of `<landing commit>` below. The paths
are stable.

---

## Note 1: "One contract, two bindings" is realised as one implementation and generated clients

**Where.** `docs/plans/open-decisions.md`, entry "The Events write port and Core's append module", directly after the
paragraph that begins "*Since 26 December 2026*". A second, shorter note fits
`docs/architecture/observed-implementation.md`, after the paragraph "*Divergence, as the pull request reports it*"
(three folds of one status history).

**Draft for `open-decisions.md`:**

> *Evidence, 27 December 2026* (`open-kitty/spec-kitty-events` at `<landing commit>`, read first-hand; evidence, not
> intent). Events 13.0.0 carries out the full cut as follows. The Python Events domain package is deleted, with its
> models, schemas, conformance gate, reducers, upcasters and the Java binding (`COMPATIBILITY.md`, section `13.0.0`;
> Events ADR-0011). The contracts are three OpenAPI modules under `contracts/`, `mission-write`, `mission-status` and
> `service-launch`, at one lockstep version. The two Java services are the only implementation; they share one line
> rule and one fold (`LedgerFold`, `service/domain-model`), so the write service's continuity check and the read
> projections cannot disagree. Every release ships one generated Python client per module; Core's launcher client
> is hand-written by Core against `service-launch`, as the ruling permits custom clients (spec C-008, Core S1b-α's
> answer of 26 December 2026, relayed). The clients are strict: they refuse an unknown member of a closed form and
> keep an unknown value only where the contract marks an enum or object open, so a member added to a served closed
> form waits for a major release (the Operator's ruling "Adds only in a major", 26 December 2026, relayed). So the
> in-process binding of "one contract, two bindings" has no Events realisation left; the contract has one, the
> services, and its clients.

**Draft for `observed-implementation.md`:**

> *Note, 27 December 2026.* The three folds described above are gone in Events 13.0.0: one fold in
> `service/domain-model` serves both services, and the Python package is retired (`open-kitty/spec-kitty-events`
> `COMPATIBILITY.md` at `<landing commit>`, section `13.0.0`; evidence). The paragraph above is kept as the record of
> the divergence.

---

## Note 2: ADR-0008's ordering, and the record's projections, as Events 13 realises them

**Where.** `docs/architecture/domain/decisions-and-operational-history.md`, beside the paragraph
"*Evidence, 24 December 2026*" (Events 13's interim record semantics), which it updates: that evidence named a
"canonical-minimum row" for a disagreeing duplicate, which Events 13.0.0 no longer chooses. A short pointer fits
ADR-0008 (Proposed) as a further `[!NOTE]` under its Status, in the form of the note of 18 December already there.

**Draft for `decisions-and-operational-history.md`:**

> *Evidence, 27 December 2026* (`open-kitty/spec-kitty-events` at `<landing commit>`: Events ADR-0012 and
> `docs/architecture/ordering-and-reduction.md`, read first-hand; evidence of one realisation, not intent). Events
> 13.0.0 settles its record-level semantics for the four cases above as follows, and states them in its contract:
>
> - **Established order.** The record order is the order the write service received the rows in: a ULID `event_id`
>   it mints above every id the ledger holds. `at` is the time the writer says the fact occurred; it orders nothing
>   and is compared with no clock, so a fact reported late is recorded where it was received (Events ADR-0012 D-2;
>   the Operator's revision 2, relayed). A third time, `sent_at`, is the client's claim of when it sent the write,
>   served as sent and used by no projection (Q-5, relayed). No line position is served (Q-4, relayed): the same lines
>   in any order fold to the same state.
> - **A missing predecessor.** A transition whose `from_lane` is not the state the history established is refused by
>   the write service (`stale_from_lane`) and, should a ledger hold one, is reported as discontinuous and not applied.
> - **A duplicate.** Lines that share an `event_id` and are byte-equal in their RFC 8785 form are one fact and fold
>   once.
> - **Competing writes / conflicting identity.** Lines that share an `event_id` and differ are none of them applied,
>   none chosen by its position, reported by that id, and the projection they touch is marked (`conflicts`). Two
>   moves from the same state with different ids are serialised by the ledger lock: the second is refused as
>   discontinuous.
> - **Historical recovery.** Events builds none: no migration, no upcaster, Core does not seed. Logging a pre-13
>   Mission again is consumer guidance, and such a row is told from a real move only by its `reason`.
>
> The projections Events serves (a work package's state, last transition, force count, recorded review result,
> claim slots, subtasks and review; a Mission's counts and its position) are folded from those rows and judge
> nothing, as "Projections, not judgement" has it. Whether these choices answer the open item is the Architect's;
> they are recorded here as evidence.

**Draft for ADR-0008, under Status:**

> [!NOTE]
> **Note, 27 December 2026.** Events 13.0.0 realises section 3's "ordering" and "record-level continuity" without
> naming any lifecycle: the record order is the `event_id` the write service mints, and continuity compares a
> transition's source with the state the history established
> ([decisions and operational history](../architecture/domain/decisions-and-operational-history.md), evidence of
> 27 December 2026). The text below is left as drafted; this note decides nothing and accepts nothing.

---

## Note 3: CloudEvents is a convention of the Events contract, not a wire format

**Where.** `docs/architecture/observed-implementation.md`, as an evidence note. ADR-0006 is Accepted and is not
edited, and nothing is added beside its evidence table (line 176 at `612f2bf`): citing a new realisation is no
editorial correction. If the lander judges a pointer from ADR-0006's subject needed, it is a new note of its own
(in `observed-implementation.md`, citing ADR-0006 and Events ADR-0001), which the lander proposes under Wayfinder's
practice.

**Draft:**

> *Evidence, 27 December 2026* (`open-kitty/spec-kitty-events` at `<landing commit>`: `docs/adr/0001-cloudevents-envelope.md`,
> amendment of 2026-12-27, and `contracts/cloudevents/`, read first-hand; evidence, not intent). Events keeps
> CloudEvents 1.0 as a convention of its contract and retires the machinery that carried it: no route of the
> services speaks CloudEvents, and the Python and Java upcasters, the Java binding and the 347-case upcast corpus are
> deleted (the CloudEvents ruling of #436's appendix, as Events ADR-0001 records it: the convention stays and the upcasters go; relayed). The envelope
> schema (`urn:org.open-kitty:schema:envelope.v2`) and a hand-written registry of 36 types, one per stored row form,
> live in `contracts/cloudevents/`; each entry refers by `$ref` to the OpenAPI stored-row schema, so a row has one
> definition. The `lamportclock` and `nodeid` attributes are dropped with the total order they served: record order
> is the ULID `event_id`, carried as `id` (the Operator's ruling Q-17, 27 December 2026, "Drop them", relayed).
> `schemaversion` and the project scope (`ProjectInitialized`) are gone too. Core emits no CloudEvents and no
> consumer of the convention is known.

---

## Note 4: retired mechanisms are not moved to Core

**Where.** `docs/architecture/domain/operational-coordination.md`, near the paragraph that names the Events
package's second copy of the edge table (line 531 at `612f2bf`), or wherever the lander keeps the incumbent
mechanisms Events carried.

**Draft:**

> *Note, 27 December 2026.* Events 13.0.0 no longer applies the incumbent mechanisms it carried (an approval lift;
> review-state behaviour, including clearing a verdict on a forced exit from review; approval bounds and evidence
> windows; claim sidecars and special transition rules; cancellation and review-independence assumptions; lane-name
> keying and `doing`), and its contract names none of them (`open-kitty/spec-kitty-events` `COMPATIBILITY.md` at
> `<landing commit>`, "Retired mechanisms are not moved to Core"; evidence). The Operator's revision 2 of
> 26 December 2026 (relayed; Events `kitty-specs/events-13-full-cut-01MASNQX/research/operator-steer-revision-2.md`)
> says this "does not constitute a commission to reproduce them in Core": a guarantee behind one is established
> first and, where necessary, realised through definition-driven execution in Charter and Core; a mechanism that
> merely preserves incumbent methodology is retired. Core's settled outcome is Core's (Core S1b-α's guarantee
> review, relayed in Events spec C-008): Core retired those mechanisms, keeps one invariant of its own (only content
> covered by a recorded acceptance lands, read from Events' history) and two interim checks
> (`REVIEW_NOT_INDEPENDENT`, `IMPLEMENTATION_MISSING`) until definitions declare them as guards.

---

## What the lander should check first-hand

- The rulings Q-1 to Q-28 are recorded in the Events spec with their provenance (first-hand to the Events session,
  or relayed by the coordinator); for Wayfinder all of them are relayed. Confirm any the lander quotes as **Decided**.
- The `<landing commit>`: the evidence above was read on the Mission branch before landing.
- Whether Note 2 belongs beside the 24 December evidence or replaces nothing and stands alone; Wayfinder's practice
  keeps the earlier text either way.
