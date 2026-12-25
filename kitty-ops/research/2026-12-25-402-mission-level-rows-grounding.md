# #402 research and grounding: Mission-level rows

- **Op:** `01MAPNZZBTBZF7SAK1Y76S98M8`, run with profile `researcher-robbie` on branch `issue-402-mission-level-rows-research`.
- **Scope:** research only; no design.
- **Revisions read:**
  - Events `main` at `39ec1d2`;
  - PR #387's head at `200b321`;
  - Wayfinder at `b45b2f2`.

## Method

- **Squad.** Three lenses ran in parallel, each loaded with its profile:
  - Wayfinder intent (`architect-alphonso`);
  - incumbent contracts as evidence (`researcher-robbie`);
  - an opposed lens (`reviewer-renata`).
- **Verification.** The coordinator checked the load-bearing citations first-hand: the Wayfinder lines quoted below, and the routes, `StatusRowShape`, `WriteFold`, the README location checks, the history contract and `operational_fact.py` at `200b321`.
- **Consumer input.** The consumer's needs were asked of Core's rebuild (S1b, session_019C2Tk3Ai76yPcSxrPgCnHz), not designed here.
- **Code as evidence.** Code is cited as evidence of what happens today, never as intent.

## Findings

### F1. Wayfinder legitimises undertakings without work packages, but defines no Mission-level fact catalogue

- "an undertaking without Work Packages is legitimate" (`docs/architecture/domain/operational-coordination.md:330-335`).
- An undertaking's "progression and completion are the definition's steps, their transitions and its declared completion conditions; one does not imply the other" (work-package lifecycle).
- The meanings Wayfinder recognises are commencement, step progression, completion, ending with a reason, and a fulfilment judgement held by the accountable party (`operational-coordination.md:273-276`). It specifies none of them as a row kind.
- **Standing:** ADR-0008 is **Proposed**, but its substance is Decided direction through Keystone D8 and the 24 Dec Events 13 answers.

### F2. Who decides and who records

- Core decides: "Core owns the operational decision" (Keystone consolidated handover, D8).
- Charter supplies the definitions.
- Events records: it keeps "record form, identity, attribution, provenance, ordering, correlation and continuity where justified by ledger semantics", and "must not duplicate lifecycle guards or adjudicate business legality" (ADR-0008 §3).
- State vocabulary belongs to the authored definition (ADR-0008 §4).
- Wayfinder has not described Events' *semantic* contract yet (`docs/architecture/logical-architecture.md:990-992`).

### F3. Core's needs, as S1b stated them

**S1b itself writes no Mission-level row** (Operator ruling: WP state log only).

**The rebuild already writes Mission-level rows through Core, not the services:**
- `MissionCreated`;
- step-progression rows in `mission-events.jsonl`;
- decision-point rows.

**Facts needed later, in order of need:**
1. creation and step progression (the only record of an undertaking without WPs; S6 must read them back from a fresh clone);
2. landing and acceptance (with S4);
3. undertaking outcome (once Charter #883 can express it).

**Each fact needs, beyond `definition`:**
- actor and `at`;
- creation: the Mission Type with its definition revision, and the target branch;
- step progression: from-step and to-step, the event, the run id and the previous row's id;
- landing: refs and revisions, strategy and the content claim;
- acceptance: verdicts or a reference to them, and any waiver;
- outcome: the authored outcome id.

Core decides every one of these facts.

### F4. Incumbent write service (`200b321`) has no route a Mission-level row can use

- **Routes.** All four routes are `/missions/{missionId}/work-package-*`, `inner-state-annotations` or `operational-facts` (`WriteController.java:39-57`).
- **Request.** Every request requires `wpId` (`^WP[0-9]{2,}$`).
- **Edge refusal.** The edge refuses any row carrying `event_type` (`StatusRowShape.nonLaneMarker`, `:115-121`).
- **WP-neutral checks:** location, lock, append, fsync, read-back, repair, acks, `EVENTS_12_LOG`, and `event_id` replay with `EVENT_ID_CONFLICT`.
- **WP-specific checks:** `wpId` and `wp_id` equality, continuity (the held state per WP), and the `at` gate, which runs on transition rows only. Envelope rows use `timestamp`.

### F5. The read side already serves Mission-level rows, as a leftover category

- **What counts as Mission-level.** Any row with `event_type` (or a retrospective marker) and no `kind` (`diary._is_non_lane_row`, `RowClassifier`).
- **How it is served.** These rows go out unfolded and undeduplicated through `GET /missions/{id}/history`, and as `mission-event` on `GET /events`.
- **No closed list.** The history contract keeps no list of Mission-level types: it serves `MissionCreated`, `WPCreated`, `DecisionPointOpened` and others alike (`missions_missionId_history.yaml:5-9`).
- **A new row `kind` would break every reader.** The package raises `DiaryError`, `WriteFold` raises `UnreducibleLog`, and the read service classifies it as `UNUSABLE_ROW`.

### F6. Tension: "`definition` on every row" against the incumbent Mission-level shapes

- **No Mission-level shape carries `definition`:**
  - neither `lifecycle_envelope`, `decision_envelope` nor `journal_envelope`;
  - `mission.created.v1` doesn't either.
- **Operational facts:** among them, only `progression_outcome` carries `definition`. An admission fact *with* `definition` is a deliberate invalid fixture (`wp.fact.recorded.v1.definition_on_admission.json`).
- **Enforcement today:** the `EVENTS_12_LOG` detector exempts non-lane rows (`WriteFold.events12Row`), so `definition` is enforced only on lane rows.
- **Wayfinder:** it allows that "a Governed Operation may need none" (an undertaking definition; `operational-coordination.md:277-280`). It does not say what `definition` names then.
- **Consequence:** applying the ruling to Mission-level rows is a package `v*` contract change, with fixtures and the charter's compatibility review. It is not service-only work.

### F7. Tension: the location ruling against #387's Mission lookup

- **Write side.** The write service locates a Mission by scanning `kitty-specs/*/meta.json` for its `mission_id`. It verifies the caller's `missionDirectory` against that result, and refuses coordination-routed Missions (`service/command-cli/README.md:24-31,150-158`).
- **Lock key.** The lock key follows Core's convention (`spec-kitty-locks/<basename>.status.lock`).
- **Read side.** The read service lists `kitty-specs/` and `.worktrees/`, and stats coordination copies of `meta.json` (`service/README.md`, "Read allowlist").
- **What follows for #402.** The caller does name the location, but the services also resolve and verify it against Core's layout. A Mission-level route would inherit this. Whether it is compatible with "never resolve it from Core's layout" is for the Operator. Raised as a question; not a #387 blocker from here.

### F8. Ledger checks that keep meaning for event-shaped Mission rows

- **Without lifecycle logic:** form, `event_id` identity and replay/conflict, a timestamp gate, lock, append, read-back, repair and acks.
- **Continuity** (A→B then C→D needs C) has meaning only for rows that state a from-state and a to-state, such as S1b's step progression. Any precondition on acceptance or conclusion would be lifecycle logic in disguise: "after creation", "once only", or "nothing after a terminal row" (ADR-0008 §3; `decisions-and-operational-history.md:490-498`).
- **Duplicate handling.** The read side does not deduplicate Mission-level rows. The write side's canonical-minimum rule would have no counterpart there.

## Open questions that shape or block design

**Wayfinder** (owner: Architect):
- **Who owns step position** — the undertaking, each unit of work, or both? Deferred until Core's receiving side needs it (`docs/plans/open-decisions.md:1328-1351`). Note: S1b now states that need.
- **Representation of progression facts, overrides and refusals** — Open (`open-decisions.md:212-227`).
- **The Events write port and Core's append module** — Deferred until a boundary decision on how facts reach Events (`open-decisions.md:1387-1397`). Today Core appends directly.

**For the Operator** (Q1–Q4):
- **Q1. Does #402 go ahead now?** Its timing turns on the deferred step-position question; S1b states a need for step progression, but S1b itself writes no Mission-level row.
- **Q2. Does "`definition` on every row" apply to Mission-level rows?** If so, what does `definition` name for an undertaking with no executable definition?
- **Q3. Does #387's `meta.json`/`kitty-specs` resolution satisfy the location ruling** for a new route?
- **Q4. Who writes Mission-level rows?** Through the service only, or Core directly as today? If both, two writers share one log and its lock.

## Operator rulings on Q1–Q4 (25 Dec, first-hand, AskUserQuestion in this session)

- **Q1 → "Settle Wayfinder first".** Resolve "who owns step position" and the Events write port in Wayfinder before #402 is designed.
- **Q2 → "Yes, all Mission rows".**
  - Every Mission-level row carries `definition`. That is a package `v*` contract change.
  - What `definition` names for a row with no executable definition stays open.
- **Q3 → "Remove before #402".** The services must stop resolving the ledger location from Core's layout first. Filed as #404; it does not block #387.
- **Q4 → "Services only".** Once a route exists, Core writes Mission-level rows only through the write service.

## Options observed (not chosen)

- **(a)** A generic Mission-level route: open `event_type`, `definition` required, WP-neutral checks only, with continuity only where a row states from/to.
- **(b)** Make `wp_id` optional on operational facts.
- **(c)** Core keeps appending directly; Events only reads.

**Risks:**
- (a) and (b) are package `v*` contract changes.
- A closed list of kinds would make Events choose which Mission facts exist, which is not its call.

## Unverified

- Core's actual writers (only the registry descriptions and S1b's statement were read).
- Whether Core sends `definition` on envelope rows today.
- Why the `mission.completed`, `closed` and `cancelled` data schemas are not in the registry's `types`.
- The full text of the 25 Dec rulings (taken from the brief and #387's PR body).
- No tests or demonstrations were run.
