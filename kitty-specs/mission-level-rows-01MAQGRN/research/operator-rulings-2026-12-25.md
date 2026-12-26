# The Operator's rulings for #402, 25 December 2026

These are the questions and answers as this Mission's session (session_019C2Tk5MbVqgVHD9eqd4Mj6) put them to the Operator through AskUserQuestion, and as the tool returned them. The questions, headers and options are the session's own. Each block quotes the tool's question text and the answer exactly as returned.

The options are summarised in brief.

The earlier answers to Q1–Q4, given the same morning, are recorded in `kitty-ops/research/2026-12-25-402-mission-level-rows-grounding.md`, section "Operator rulings on Q1–Q4", on branch `issue-402-mission-level-rows-research`.

## 1. Rows with no executable definition (about 21:10 UTC)

```text
Question: #402: what does `definition` carry on a Mission-level row for an undertaking with no executable definition? Disposition D1 says don't fabricate a reference; your ruling 2 says every row carries `definition`. You suggested standard values like 'user-defined' or 'ungoverned' (recorded only as a suggestion).
Options offered: "Declared standard values" | "Defer; #402 covers defined" | "Marker plus free label" — A declared kind (`ungoverned` / `user-defined`) plus an optional caller-supplied label naming the undertaking's own convention; Events never interprets the label.
Answer: Marker plus free label
```

## 2. Row shape and tail check (about 21:40 UTC)

```text
Question: #402 Mission-level progression row: disposition B2 asks rows to record source, destination and triggering event; your continuity ruling is 'state-valued from/to'. Core's existing mission_next rows (NextStepIssued, NextStepAutoCompleted, Decision*, MissionRun*) carry only `step_id`, no from/to, no event_id. Which shape should #402 record?
Options offered: "Extend existing rows" — Recover the mission_next rows and add what's missing: event_id, mission_id, definition, and on the step-moving row a from_step/to_step/event. Mission continuity checks last to_step vs from_step. No new kinds. | "New transition row" | "Existing rows, tail only"
Answer: Extend existing rows

Question: S1b needs Events to refuse a Mission-level row whose previous-row id doesn't match the ledger's recorded tail (guards two performers advancing one Mission at once; Core re-reads and decides again). Disposition E2 allows this where a real consumer needs it. Which scope should #402 apply it to?
Options offered: "Mission ledger, required" | "Mission ledger, optional" — A row may name the expected previous event_id; when present it is checked, when absent the row is appended without the guard. | "Not in 13.0.0"
Answer (the Operator's own text): ledger, optional. validity of transition / ledger tail is done primarily by state , not by ID. IDs aren't minted by the client, but by the events service and are returned on accepting a PUT / POST call. Requiring each client to keep track of those IDs seems overly restrictive for our current purposes.
```

## 3. Id minting and retries (shortly after 21:40 UTC)

```text
Question: You said event IDs are minted by the Events service and returned on accepting a write, not by the client. Today the WP routes take a client-supplied ULID `event_id`, and duplicate detection (replay vs EVENT_ID_CONFLICT) is keyed on it. How far does service-minting reach in 13.0.0?
Options offered: "Mission rows only (#402)" | "All routes, in #418" — Every write route mints ids server-side; tell the #418 implementer, since it reshapes their contract too. | "All routes, later"
Answer: All routes, in #418

Question: With service-minted ids, a client retry after a lost ack (timeout) can't be recognised by event_id and would append the row twice. How should the Mission route treat retries?
Options offered: "State check suffices" | "Client idempotency key" — The client may send an optional idempotency key; a repeat with the same key and body returns the original ack and id, without appending. | "Decide in plan"
Answer: Client idempotency key
```

## Later, in the Events implementer's session

As that session reported, not seen here: "Yes, key on all routes", with the key recorded "In the row" (#418).

## 4. Versioning, and `mission_id` on `mission.created` (about 22:00 UTC)

These were raised by WP01's implementer against ADR 0001, as amended for #382.

```text
Question: #402 WP01: Mission-level rows (run.started/step.issued/step.autocompleted/decision.requested/decision.answered/run.completed, mission.created) gain required `definition`, `from_step`/`event` and non-null `mission_id`. ADR 0001 (amended for #382) makes such a change a new .v2 type and keeps v1 only while the package still reads old rows. Mission rows reach Events only through the new service ledger; old ones live in Core's own mission-events.jsonl. How should they version?
Options offered: "Remove v1, ship v2 (Recommended)" — Same as lane.transitioned in #382: new .v2 types, v1 removed in 13.0.0; pre-13 journals are read with a 12.x package. Java binding and upcaster updated in WP01. | "v2 beside v1" | "Edit v1 in place"
Answer: Remove v1, ship v2 (Recommended)

Question: `mission.created` today has a valid fixture without a mission id (a project-scoped fallback, 'unresolved_mission'). Under mission_id addressing every Mission-level row names its Mission. Should mission.created require a non-null `mission_id`?
Options offered: "Required (Recommended)" — Every Mission-level row, mission.created included, carries a non-null mission_id; the unresolved fallback is dropped from the Mission-ledger form. | "Keep the fallback"
Answer: Required (Recommended)
```

## 5. A Mission that ends from no step (26 Dec, about 00:20 UTC)

This was raised by the opposed-lens review of WP02 and WP03.

```text
Question: #402 continuity edge (review finding): a Mission's first-ever move could be `MissionRunCompleted` with `from_step: null` (ended without ever being at a step). Then 'ended from X counts as X' (X = null) collides with 'null from_step only when nothing is held': today a later move from null is accepted. Core always issues a step before completing. Which rule?
Options offered: "from_step required on end (Recommended)" — Form rule: MissionRunCompleted must carry a non-null from_step (it always leaves a step). The collision can't arise; null from_step exists only on a first NextStepIssued. | "Ended counts as held" | "Keep as is, state it"
Answer: from_step required on end (Recommended)
```

## 6. Core's other Mission-level rows: scope, ledger and `definition` (26 Dec, about 00:30 UTC)

This followed a correction relayed from the #418 session ("the 'deferred' answer was a misclick"). The scope was confirmed first-hand here. Core S1b's list is from Core main `05e5bdcb`, `AUTHORITATIVE_NON_LANE_EVENT_TYPES`.

```text
Question: Relayed from the #418 session as your correction: #402's Mission route must also accept Core's other Mission-level rows in 13.0.0 — DecisionPointOpened/Resolved/Deferred/Canceled and SpecifyStarted/Completed, PlanStarted/Completed, TasksStarted/Completed, WPCreated, ReviewerSelfApproval, MissionReopened, FollowUpRecorded (14 types, Core S1b's list). Confirm for #402?
Answer: Yes, all 14 in #402

Question: Which ledger file holds these 14 types once written through the service? Today they live in status.events.jsonl; #402's run/mission rows go to mission.events.jsonl beside it.
Answer: mission.events.jsonl (Recommended)

Question: Your ruling: every row carries `definition`, Mission-level rows included. None of these 14 carries it today; adding it makes each a new .v2 type (ADR 0001), as with the seven. Apply it?
Answer: Yes, all become .v2 (Recommended)
```

## 7. The two decision kinds with no Events type (26 Dec, about 11:30 UTC)

`DecisionPointDeferred` and `DecisionPointCanceled` were found to have no model, schema or v1. Core emitted deferral and cancellation as `DecisionPointResolved` with a `terminal_outcome`.

```text
Question: #402/#427: DecisionPointDeferred and DecisionPointCanceled are not Events types — no model, no schema, no v1; the registry lists them as kinds with no emitter, and Core (main d6be4e70) emits only Opened and Resolved, with deferral/cancellation travelling as DecisionPointResolved + terminal_outcome. Your earlier ruling put all 14 types (incl. these two) in #402. What should #402 do with them?
Options offered: "Drop them (Recommended)" | "Accept via resolved" | "Define new v2 types" — Mint decision.deferred.v2 and decision.canceled.v2 with new payload shapes; someone (Core S1b) must specify the shape first.
Answer: Define new v2 types
```

**Confirmed first-hand.** Core S1b first reported the "One form: own rows" ruling, given in S1b's session: deferral and cancellation are their own rows, and `decision.resolved.v2` means resolved only. The Operator then confirmed it first-hand to the Events lander on 26 Dec ("Confirm resolved-only"; see section 8). S1b supplied the payload shape, implemented in `cf96e30`.

## 8. The landing-pass rulings (26 Dec, given first-hand to the Events lander)

The Events lander (session_019C2Tk3EnRSHcD2ygLMssMk) reports these rulings. The Operator gave them first-hand in the lander's session after its four-lens review of `1fd736f`. They were not seen first-hand in this session.

1. **"Confirm resolved-only".** `decision.resolved.v2` is resolved-only; deferral and cancellation are their own rows.
2. **Missions in flight at the upgrade.** In the Operator's words: "both, the default being: 'finish your open work before upgrading'. The 'log them again' path being documented, as consumer guidance, but not automated."
3. **"Bring into #428".** Eight more Mission-scope types become `.v2`, with `definition` and a ULID `mission_id`:
   - `run.significance.evaluated`, `run.decision.timeoutexpired`, `run.decision.denied`;
   - `mission.started`, `mission.closed`, `mission.completed`, `mission.cancelled`, `mission.phase.entered`.

   That brings the total to 29 Mission-level types.
4. **"Keep, make consistent" on the three unruled choices:**
   - (a) `409 LEDGER_UNPARSEABLE` stays. The WP route follows in #431.
   - (b) A foreign Mission's row in either ledger makes the Mission unknown on every route.
   - (c) The repair `ledger` selector stays, and the repair ack echoes it.

## 9. The delta-review rulings (26 Dec, given first-hand to the Events lander)

The Events lander reports these rulings, given first-hand by the Operator in the lander's session after its delta review of `1fd736f..8a93a46`. They were relayed to the remediation session and not seen first-hand there.

1. **"Write routes too".** Before a write or a repair of either ledger, the write service checks the rows of both: a row of another Mission in either refuses with `MISSION_NOT_FOUND`, matching the read side (work-package unit and batch writes, `mission-rows`, and the repair of both ledgers).
2. **"Keep optional".** `run.significance.evaluated.v2` and `run.decision.timeoutexpired.v2` keep `actor_id` optional and nullable and `raci_snapshot` as open as in `.v1`; the models, data schemas and composed schemas agree, the models relaxed where derivation needs it. #131 stays open.
3. **#432 lands before the 13.0.0 release, in its own pull request**, not in #428; #428 states that it must.
4. **The lifecycle envelope for the five `mission.*` types is accepted** as it is.
