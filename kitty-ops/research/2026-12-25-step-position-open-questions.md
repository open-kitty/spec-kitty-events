# Who owns an undertaking's step position? Open questions

- **Date:** 25 December 2026.
- **Prepared in:** the #402 research Op (`01MAPNZZBTBZF7SAK1Y76S98M8`), spec-kitty-events.
- **Sources:**
  - Wayfinder `b45b2f2`;
  - Events `main` `39ec1d2` and #387's head `200b321`;
  - Core rebuild S1b's reply of 25 Dec.
- **Standing:** a question paper. It answers nothing. Code and incumbent stores are cited as evidence, never as intent.

## 1. The question as Wayfinder holds it

> Is the position reached in an undertaking's steps a fact of the undertaking, of each unit of work, or of both; and so whose record holds it?
> — `docs/plans/open-decisions.md:1340-1342`, "Who owns step position"

**Standing: Deferred.** It waits "until Core's receiving-side investigation (Undertaking II) needs a decision on it". The direction of 22 Dec, relayed as row Q4 and not separately confirmed first-hand by the Architect, reads:

> "Defer until actual consumption work requires a decision. A fresh clone must not silently imply a new undertaking history. Do not choose a storage technology by inference."
> — `open-decisions.md:1330-1336`

- Operation Crossroads records the question as unresolved requirement **U-1** (`docs/research/operation-crossroads-2026-12/needs-and-definition-semantics.md:329`).
- **Holder:** "The Architect; the definition contract's owners".
- **Evidence:** "Favours two levels (S3 and S4)".

**Why it is due now.**
- On 25 Dec the Operator ruled "Settle Wayfinder first" for #402: no Mission-level write route is designed until this question and the Events write port are settled.
- Core's rebuild (S1b) has now stated a consuming need, which is the trigger the deferral named.

## 2. What is already settled around it

These are the constraints any answer must hold to:

| Settled | Source |
|---|---|
| An undertaking without Work Packages is legitimate; Work Package decomposition is contextual | `operational-coordination.md:330-335`; ruling 4 of 17 Dec |
| An undertaking's progression and completion are the definition's steps, transitions and declared completion conditions. A Work Package lifecycle is separate, and "one does not imply the other" | `operational-coordination.md:330-334` |
| Mission-level progression and Work Package progression "need not share an identical state machine" | ADR-0008 (Proposed; substance Decided through Keystone D8) `:218-220` |
| Core interprets the definition and owns the operational decision; Charter supplies definitions; Events records without adjudicating | Keystone D8; ADR-0008 §3 |
| State vocabulary belongs to the authored definition; nobody owns a universal one | ADR-0008 §4 |
| A fresh clone must not silently imply a new undertaking history | `open-decisions.md:1335` (relayed direction) |
| **Operator, 25 Dec:** Events runs ledger checks only; every row carries `definition` (Mission-level rows included); the caller names the ledger location; once a route exists, Mission-level rows are written through the services only | #402 research record; AskUserQuestion |

## 3. The evidence

### Journeys (Crossroads)
- **S3: progression is not a line.**
  - Undertakings go back: re-framing, challenged findings, reopened acceptances.
  - They can end at their first step (triage).
  - (`needs-and-definition-semantics.md:208`)
- **S4: units of work keep their own pace.**
  - One work package is approved while another is still in review and then sent back.
  - 28.8% of 4,762 work packages were sent back at least once.
  - Research lenses each sit at their own stage.
  - **Unresolved:** whether "the current step" belongs to the undertaking, to each unit, or to both (`:209`).
- **S5:** units may not exist at all, or may be added later (`:210`).

### Incumbent stores, as evidence only (`surviving-implementation.md` §3.6)
- **Work-package state:** committed, in `status.events.jsonl`. It rebuilds from the log alone.
- **Undertaking step position:** in `.kittify/runtime/runs/`, which git ignores.
  - A fresh clone of an undertaking without WPs "answers that it has not started and issues its first step again" (`open-decisions.md:1343-1347`).
  - The step trace `mission-events.jsonl` is committed but "a trace, not read back".
- **Acceptance and landing:** held as dates in `meta.json`, not as recorded facts.

### Consumer need (S1b, 25 Dec, its own words)
- Step progression is the only record a WP-less undertaking has. S6 must read it back from a fresh clone.
- Wanted on a step-progression row:
  - actor and `at`;
  - from-step, to-step and the event;
  - the run id and the previous row's id, for replay;
  - later, guard outcomes (events #393).
- S1b itself writes no Mission-level row today.

## 4. Open questions

### A. Whose fact is it? (the core of U-1)
- **A1.** Is step position a fact of the undertaking, of each unit of work, or of both? If both, are they two separate positions, or one position seen from two levels?
- **A2.** When units exist, does the undertaking still have its own position (for example "Review" while WPs are at different stages)? Or is the undertaking's position only a view over its units?
- **A3.** When no units exist, is the undertaking's position the only record of progress? (S1b assumes yes.)
- **A4.** Can a unit of work have a step position of its own under the undertaking's definition, or only a lifecycle state under its WP lifecycle? Is that the same thing?

### B. Is position a recorded fact or a derived one?
- **B1.** Is "position" recorded, as rows saying "now at step X"? Or derived from recorded progression facts, as the last transition taken?
  - If derived: who derives it? The 25 Dec ruling forbids Events from calculating states.
  - If recorded: is a "position" row a state claim that Events must check for continuity?
- **B2.** Does a step-progression fact state a from-step and to-step (a transition)? Or only an event ("step completed")?
  - This decides whether record continuity (A→B then C→D needs C) applies at all, or whether any precondition becomes lifecycle logic in disguise.
- **B3.** What does the record hold for parallel or concurrent steps, if a definition allows them? Is position then a set?

### C. Whose record holds it?
- **C1.** Is the undertaking's progression held in the same ledger as its WP rows (today `status.events.jsonl`), or in a separate undertaking-level ledger?
- **C2.** What must travel with a clone to satisfy "a fresh clone must not silently imply a new undertaking history"? Is the committed record enough, or must run state travel too?
- **C3.** The "run" (`run id` in S1b's row): is it part of the undertaking's identity, or an execution attempt beneath it? Can one undertaking have several runs, and whose position is then authoritative?
- **C4.** The storage direction says "Do not choose a storage technology by inference". Does the answer to C1 have to wait for the open custody and default-placement questions (`open-decisions.md:118-125, 2017-2031`)?

### D. How does it meet the definition?
- **D1.** Ruled 25 Dec: every Mission-level row carries `definition`. What does it name for an undertaking with no executable definition, which Wayfinder allows ("a Governed Operation may need none", `operational-coordination.md:277-280`)?
- **D2.** When running work moves to another definition (U-8, `open-decisions.md`, "Whether work in flight keeps its definition"), what happens to the recorded position? Who authorises it?
- **D3.** When is a step finished (U-3: "no declared signal")? A position fact cannot be recorded before its moment is defined.
- **D4.** Going back and reopening (S3): is a reopen a progression fact like any other, or something distinct such as an override (U-6, deferred by ruling 5 of 17 Dec)?

### E. Boundary with Events (#402)
- **E1.** Which ledger checks apply to position or progression rows without becoming lifecycle logic? Form, identity, replay and conflict, the timestamp gate, and lock/append/repair/acks clearly do. Continuity applies only if B2 answers "transition".
- **E2.** S1b's row carries the "previous row's id". Is that a ledger continuity check (chaining) or a Core replay aid? If a chain, is Events to verify it?
- **E3.** How do Mission-level facts reach Events? The Events write port and Core's append module are Deferred (`open-decisions.md:1387-1397`). The 25 Dec "services only" ruling now partly answers this. Does it close that item?
- **E4.** What the read side serves, and whether that is a fact view or a forbidden calculated state:
  - the undertaking's current position;
  - or only its progression history.

## 5. Who would answer what

| Questions | Proposed holder | Basis |
|---|---|---|
| A, B1, C1, C3 | The Architect (Wayfinder) | U-1 holder; "Who owns step position" |
| B2, B3, D3, D4 | Charter, as the definition contract's owner, with the Architect | U-1 to U-6 holders; D8 |
| C2, C4 | The Architect, with Core (Undertaking II) | Deferral trigger; custody questions |
| D1 | Operator (ruling of 25 Dec), with Charter | The ruling is given; its meaning for definition-less undertakings is not |
| E1–E4 | Events, within the answers above; E3 the Architect | ADR-0008 §3; write-port deferral |

## 6. Options seen in the evidence (none chosen)

| Option | Main tension |
|---|---|
| **One level:** the undertaking owns position; units have only lifecycle state | S4: units keep their own pace |
| **Units only:** undertaking position is a view over units | S5: undertakings with no units would have no position |
| **Two levels:** both record their own progression, linked by reference | Matches "favours two levels"; needs C1, C3 and E2 answered |
| **Derived only:** progression facts are recorded and position is never stored | Moves the derivation to a reader. Who, if not Events (B1)? |

## 7. Not verified here

- Core's current writers of step rows: taken from the Crossroads evidence and S1b's statement.
- The Charter ADRs cited through Wayfinder (ADR-0050, ADR-0089) were not read first-hand.
- The 22 Dec direction is relayed, without separate first-hand confirmation by the Architect.
