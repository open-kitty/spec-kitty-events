# Events 13.0.0 full cut: the service interfaces Core needs

**Status:** revision 2, design only; nothing is implemented. This revision applies the Operator's rulings of 26 December 2026 (verbatim in the Appendix) and fixes every finding of the opposed review.

**What binds it:**
- the Operator's full-cut ruling (`events-13-ruling-full-cut-2026-12-26.md`);
- ADR-0011;
- the Wayfinder record `docs/context/architect-ruling-2026-12-26-events-full-cut.md` at wayfinder `612f2bf` (wayfinder#169). This includes the answer on the "simple ledger" ruling: **"Projections, not judgement"**.

**Sources and citations:**
- Core's inventory (`core-core-projection-needs.md`, written against Core lane-q `8367022c05` and `spec-kitty-events==12.0.0`) and Core S1b-α's addenda.
- `path:line` citations are to Events `main` at `ba656773`.
- Main is now `2c1b8976` with #439 (#431) landed. That change affects only the refusal for an unparseable line (§3.3, §4.1).

---

## 0. Findings that change the starting point

1. **Events 13 already dropped the methodology rules Core lists.** Core's inventory describes 12.0.0. The rules no longer on main are:
   - the #4941 approved-departure lift;
   - the `planned→claimed` claim sidecar;
   - the #7794 later-claim guard, which nothing triggers any more;
   - clearing `review_result` on a forced exit from `in_review`.

   On main:
   - `diary._fold_continuity` applies a row when its `from_lane` names the state held, with "no terminal set, rollback family, approval lift, seed authority or `force` exemption" (`src/spec_kitty_events/diary.py:1443-1464`).
   - `_continuity_wp_state` has "No slot rule keyed on a state name" (`diary.py:1417-1440`).
   - Only annotations set the claim triple (`diary.py:1224-1236`, `1274-1342`).
   - `review_result` is kept until a later transition carries a new one (`diary.py:1435-1438`).
   - The Java read fold matches (`StatusReducer.java:33-37`). See also `docs/changelog/unreleased/377-open-state-names.md:8` and `8177-unforced-review-rejection.md:7`.

   **What the cut still has to do:**
   - serve the slot projection from Java;
   - fold in `event_id` order (§4.1);
   - leave every lane-keyed rule with Core.

2. **The Java read service does not serve what Core reads.**
   - `WorkPackageSummary` has only `state`, `definition`, `lastEventId` and `lastTransitionAt` (`contracts/mission-status/schemas/WorkPackageSummary.yaml:1-16`).
   - `actor` is reduced to three handles, which loses `model` and `profile_source` (`Actor.yaml:1-8`; `HistoryTransitionRecord.yaml:87-91`).
   - Values are redacted (`HistoryTransitionRecord.yaml:9-21`).
   - History is ordered by `(at, eventId)` (`WorkPackageHistory.yaml:30-39`).
   - `reason_source` is not served, and neither are annotations (`WorkPackageHistory.yaml:6-7`).

3. **Ids already follow append order.**
   - ADR-0010 D-4 mints each `event_id` greater than every id already in the ledger (`docs/adr/0010-…md:107-115`).
   - Continuity is checked in `(at, event_id)` order (`contracts/mission-write/schemas/TransitionUnit.yaml:25-28`).

   So in a ledger only the service has written, `event_id` order is append order. Unlike file position, `event_id` order survives a git merge, pull or reset that moves lines around. The Operator ruled `event_id` order to be the record order (Appendix, "By event_id").

4. **Python serialisation is part of today's wire behaviour.**
   - `PythonJson` accepts NaN and Infinity, and the last duplicate key wins (`service/event-log/.../codec/PythonJson.java:17-23, 51`).
   - `PyIsoDateTime` follows CPython 3.11's `fromisoformat` (`domain-model/.../PyIsoDateTime.java:13-16`).
   - `CanonicalKey` copies `json.dumps(sort_keys=True)`, and leaves out `idempotency_key`, which Python includes (`CanonicalKey.java:28-55` against `diary.py:1373-1375`; this is #438).
   - `StatusRowShape` copies CPython's `int()` digit limit and ULID `$` semantics (`StatusRowShape.java:42, 46-51`).
   - `StatusRowSanitizer` strips host and developer keys at any depth. It also turns `session_started_at` and `session_ended_at` into `session_duration_s` (`StatusRowSanitizer.java:14-27, 74`).
   - `TornTailRepair` "does what the Python repair does", byte for byte (`TornTailRepair.java:17-26`).

5. **The client generator is set up against typed forms.**
   - `bundle.py` inlines every `$ref` (`contracts/tools/bundle.py:8, 30`).
   - The model view hoists only titled object schemas (`contracts/build.gradle:138-160`).
   - The Python template deletes the enum check (`build.gradle:95-103`).
   - The global normalizer `REMOVE_ANYOF_ONEOF_AND_KEEP_PROPERTIES_ONLY` strips every `oneOf` (`build.gradle:41, 48`).

---

## 1. Principles applied

- **From Core's demonstrated needs.** Three capabilities with no current consumer are **kept as enablers**, by ruling (Appendix, Q3/Q4/Q6): operational facts, the ten Mission-level types that Core does not write, and CloudEvents as an envelope convention. Each is re-specified in the language-neutral contracts and served by Java. No new feature work on them is commissioned.
- **"Projections, not judgement".**
  - Events serves rows as written, the last recorded value of each slot under a rule the contract states, and counts.
  - No Events rule names a state, a row type's meaning, an actor prefix or a value from Core's vocabulary.
  - Core interprets: the approval bound, windows, review independence, implementer of record, the decision index and run replay (ruled, "Core interprets").
- **One fold.** A single Java fold in `domain-model` serves the write service's continuity check and every read projection.
- **No compatibility machinery.**
  - No Events 12 reading, no migration reader, no parity tests, no upcasters, no transitional wheel.
  - Breaking changes are listed in `COMPATIBILITY.md` and the changelog fragments.

---

## 2. Wire semantics, independent of any language

| Topic | Rule | Replaces |
|---|---|---|
| JSON | RFC 8259, UTF-8, I-JSON (RFC 7493). An unpaired surrogate is refused. | `PythonJson` (`PythonJson.java:17-23`) |
| Duplicate member names | Refused. A request gets `400 REQUEST_MALFORMED`. A stored line with one is an unparseable line (§3.3). | the last one wins (`PythonJson.java:20`) |
| Numbers | Finite values only. A member typed `integer` must lie within ±(2^53−1). A number inside an open object is kept as its binary64 value. | NaN and Infinity accepted; `PythonFloatRepr` |
| Stored line | The service writes each line in **JCS** form (RFC 8785), followed by `\n`. | sorted keys with `ensure_ascii` (`TransitionUnit.yaml:6-9`) |
| What JCS changes for a writer | **Numbers:** written in ECMAScript shortest round-trip form (`1.0`→`1`, `1e2`→`100`, `-0`→`0`, `1e21` stays `1e+21`). **Members:** sorted by UTF-16 code units. **Strings:** non-ASCII text stays as UTF-8, with no `\uXXXX`. Only `"` and `\` and control characters are escaped, with `\b \f \n \r \t` short forms and `\u00XX` for the rest. A client never has to send JCS: the service canonicalises what it receives. | — |
| Reading a line | A line is parsed, then canonicalised for comparison. A line that is valid JSON but not in JCS form (for example, edited by hand) is **read, not refused**. | — |
| Row equality | Two rows are equal when their JCS forms are equal byte for byte, every member counted, `event_id` and `idempotency_key` included. **This settles #438:** the whole stored row is the key. | `CanonicalKey` |
| `at` | Written `YYYY-MM-DDTHH:MM:SS[.f{1,9}]+00:00`: upper-case `T`, offset `+00:00` only, every field range-checked, at most 5 minutes ahead of the service clock. Compared as an instant. | `PyIsoDateTime`; text order (`HistoryTransitionRecord.yaml:58-66`) |
| Ids | `event_id` is minted by the service (D-4) and matches `^[0-9A-HJKMNP-TV-Z]{26}$` exactly. A request row that carries one is refused. | `ULID \n?\z` (`StatusRowShape.java:42`) |
| Closed forms | §3.0 states the single policy. | — |
| Host and developer values | **Never stripped, redacted or refused for what they are**, at any depth. This covers `machine_name`, `hostname`, `workspace_path`, `developer_name` and `developer_email`. What a writer sends is the writer's responsibility (ruled: "refusal/redacting is over-compensation"). Inside an open object (§3.0) they are stored and served as sent. The forms single out no member name: a closed form refuses an undeclared member whatever it is called, so a writer that wants such a value recorded puts it in an open object. `session_started_at` and `session_ended_at` are not members of any form, and the service computes no `session_duration_s`. A writer that wants to record them puts them in `policy_metadata`, where they are stored as sent. | `StatusRowSanitizer` stripping and rewriting (`StatusRowSanitizer.java:14-27, 74`) |
| Absent and `null` in an annotation delta | An absent member means "no change". A member set to `null` clears the slot. | `release_runtime_claim`; the `ReviewOverride` sentinel; `""` as a no-op (`diary.py:1274-1342`) |
| Idempotency | As D-4. A replay must repeat the rows exactly, compared by JCS. | — |
| Redaction | None, on any route (ruled, "Unredacted"). Ledgers are not to be published, and the docs say so. | D-8 redaction, and `domain/redaction/*` |
| Nullability in the schemas | A scalar uses `type: [X, 'null']`. A nullable object member references a schema whose `type` includes `'null'`. No `oneOf` with `{type: 'null'}` is used, because the generator turns it into a wrapper class. | `oneOf: [ … , {type: 'null'}]` throughout today's contracts |

---

## 3. Write routes and row forms (`contracts/mission-write`, version 13.0.0)

### 3.0 The closed-form policy

- **Every object Events defines is closed** (`additionalProperties: false`). That covers row envelopes, every payload, the annotation delta, `Actor`, `AuthorityRecord` and every fact payload.
- **Open objects** hold a writer's own vocabulary and are named in the contract, each marked `x-open: writer-vocabulary`:
  - in transition rows: `policy_metadata`, `evidence` and `review_result`;
  - in annotation deltas: `review`;
  - in Retrospective payloads: `policy_source`;
  - in Mission payloads: `MissionReopened.cleared_merge`, `significance_score` in `SignificanceEvaluated` and `DecisionTimeoutExpired`, and each item of `DecisionPointResolved.actual_participants`. These are exactly the members `MissionEventRecord.yaml:53-60` names as Core-populated today.
- Inside an open object, every member is stored and served as sent.

### 3.1 Routes

| Route | Body | Ledger |
|---|---|---|
| `POST /missions/{missionId}/work-package-transitions` and `/batch` | `TransitionUnit` / `TransitionBatch` | status |
| `POST /missions/{missionId}/inner-state-annotations` | `AnnotationRequest` | status |
| `POST /missions/{missionId}/operational-facts` (**kept**, ruled) | `OperationalFactRequest` | status |
| `POST /missions/{missionId}/mission-rows` | `MissionRowsRequest` | mission |
| `POST /missions/{missionId}/status-log-repairs` | unchanged, but re-specified (§3.7) | both |
| `/handshake`, `/health`, `/shutdown` | moved to `contracts/service-launch` (§5) | — |

The headers are unchanged. The protocol header's major version becomes `2`.

### 3.2 Work-package rows: three kinds

Every work-package row carries `kind`. The rule that a transition is "a row with no `kind`" goes (`WriteFold.java:62-64`). The fact kind keeps today's value `operational_fact` (`OperationalFactRow.yaml`); nothing is gained by renaming it.

```yaml
WorkPackageRow:
  oneOf: [ {$ref: TransitionRow}, {$ref: AnnotationRow}, {$ref: OperationalFactRow} ]
  discriminator: {propertyName: kind,
                  mapping: {transition: TransitionRow, annotation: AnnotationRow, operational_fact: OperationalFactRow}}

TransitionRow:             # request form; StoredTransitionRow adds event_id and idempotency_key?
  type: object
  additionalProperties: false
  required: [kind, mission_id, wp_id, from_lane, to_lane, at, actor, force, definition]
  properties:
    kind: {const: transition}
    mission_id: {$ref: MissionId}                 # = path missionId
    wp_id: {$ref: WpId}                           # = unit wpId
    from_lane: {type: [string, 'null'], pattern: '^[^\s\p{Cc}]+$'}   # an open state name; null = none held
    to_lane: {type: string, pattern: '^[^\s\p{Cc}]+$'}
    at: {$ref: Instant}
    actor: {$ref: Actor}
    force: {type: boolean}
    definition: {$ref: DefinitionReference}
    reason: {type: [string, 'null']}
    reason_source: {type: [string, 'null']}       # new: Core writes it (Core's vocabulary)
    review_ref: {type: [string, 'null']}
    execution_mode: {type: [string, 'null']}      # Core's vocabulary; not checked
    review_result: {type: [object, 'null'], x-open: writer-vocabulary}
    evidence: {type: [object, 'null'], x-open: writer-vocabulary}
    policy_metadata: {type: [object, 'null'], x-open: writer-vocabulary}
    authority: {$ref: AuthorityRecord}            # optional; #429 (§3.6)

Actor:
  oneOf:                                          # a string or an object: no null branch, no discriminator needed
    - {type: string, minLength: 1}                # a handle, e.g. "claude" or "migration:…", kept as written
    - $ref: ActorRecord
ActorRecord:
  type: object
  additionalProperties: false
  required: [role, profile, tool, model]
  properties:
    role: {type: [string, 'null']}
    profile: {type: [string, 'null']}
    tool: {type: [string, 'null']}
    model: {type: [string, 'null']}
    profile_source: {type: [string, 'null']}      # optional; Core's vocabulary
```

- **Actor.** The `profile_source` vocabulary and the rule "null exactly when `profile` is null" (`diary.py:330-383`) are Core's own invariants. Events no longer checks them.
- **`policy_metadata`** declares no members. Core's keys are listed for information only, and their meanings are Core's: `lane_head`, `lane_head_presync`, `wp_window`, `attestation`, `pre_review_gate`, the approver `{tool, profile, model}`, `merge_phase` and `target_branch`. `_shared/schemas/WpWindow*.yaml` leaves Events' contract. Core S1b-α has accepted an open `policy_metadata`.
- **Removed members:** `mission_slug` and `feature_slug`, because the Mission is identified by `mission_id` (D-2).

```yaml
AnnotationRow:
  type: object
  additionalProperties: false
  required: [kind, mission_id, wp_id, at, actor, delta]
  properties:
    kind: {const: annotation}
    mission_id: {$ref: MissionId}
    wp_id: {$ref: WpId}
    at: {$ref: Instant}
    actor: {$ref: Actor}
    delta: {$ref: AnnotationDelta}

AnnotationDelta:           # absent = no change; null = clear
  type: object
  additionalProperties: false
  minProperties: 1
  properties:
    agent:                 {type: [string, 'null'], minLength: 1}
    shell_pid:             {type: [integer, 'null'], minimum: 0}   # was text or integer (StatusRowShape.java:46-51)
    shell_pid_created_at:  {type: [string, 'null'], minLength: 1}
    assignee:              {type: [string, 'null'], minLength: 1}
    role:                  {type: [string, 'null'], minLength: 1}
    agent_profile:         {type: [string, 'null'], minLength: 1}
    agent_profile_version: {type: [string, 'null'], minLength: 1}
    model:                 {type: [string, 'null'], minLength: 1}
    provider:              {type: [string, 'null'], minLength: 1}
    implementer:           {type: [string, 'null'], minLength: 1}  # new: recorded by Core at claim time (accepted by S1b-α)
    subtasks:              {type: object, additionalProperties: {type: string, minLength: 1}}
    review:                {type: [object, 'null'], x-open: writer-vocabulary}
    note:                  {type: string, minLength: 1}            # recorded and served in history; not projected
```

- **Claims.** A claim is the claim triple sent in an annotation, in the same unit as the transition (Core S1b-α accepted this). A release sends the three members as `null`.
- **Retired delta members:** `tracker_refs` and `tracker_refs_replace` (no reader; the tracker is retired), and `release_runtime_claim`, which `null` replaces.

```yaml
OperationalFactRow:        # kept (ruled); fact data written by hand here, no longer generated from Pydantic
  type: object
  additionalProperties: false
  required: [kind, mission_id, wp_id, at, actor, fact_type, payload]
  properties:
    kind: {const: operational_fact}
    mission_id: {$ref: MissionId}
    wp_id: {$ref: WpId}
    at: {$ref: Instant}
    actor: {$ref: Actor}
    fact_type: {$ref: OperationalFactType}       # open named enum: admission, contribution_boundary, landing, progression_outcome
    definition: {$ref: DefinitionReference}      # required exactly when fact_type = progression_outcome
    payload: {type: object}                      # one of the four payloads below, selected by fact_type
  allOf:                                          # fact_type picks the payload; spike WP01 checks generator support
    - if: {properties: {fact_type: {const: admission}}}
      then: {properties: {payload: {$ref: AdmissionPayload}}}
    # … likewise contribution_boundary, landing, progression_outcome (which also requires definition)
AdmissionPayload:      {required: [decision, content_revision, basis], properties: {decision: {enum: [admit, exclude]}, content_revision: …, basis: {required: [kind], properties: {kind: …, ref: …}}, lane_event_id: …}}
ContributionBoundaryPayload: {required: [contribution_id]}
LandingPayload:        {required: [consolidation_id, content_revision, target], properties: {target_revision: …, strategy: …}}
ProgressionOutcomePayload: {required: [occurrence, transition, result], properties: {from_state: …, transition: {required: [to, event]},
                        result: {enum: [taken, refused]}, reason: …, guard_outcomes: [{guard, result: pass|fail|indeterminate, blocking?, findings?: [{message, path?, severity?}]}], lane_event_id: …}}
```

- **Where the fact shapes come from.** They are written by hand from the closed shapes that `OperationalFactRow.yaml:14-20` states in words today. They replace `src/spec_kitty_events/schemas/operational_fact_row.schema.json` and `scripts/generate_fact_data_schema.py`.
- **Payload selection.** The payload is chosen by `fact_type`. WP01 decides how: either `if`/`then`, or `payload` as a nested discriminated `oneOf` with `fact_type` moved inside it.
- **Strict for the writer.** Every fact payload is closed. Its closed values (`decision`, `result`, guard `result`) are open named enums for readers (§3.5).

### 3.3 Write checks: the ledger's own checks only

1. **Form:** §3.0, §3.2, and §2.
2. **Identity:** `mission_id` equals the path's Mission, and `wp_id` equals the unit's work package.
3. **Continuity.** The row's `from_lane` must equal the state held, folded in **record order (`event_id`)**. A new row receives the greatest id, so it folds last. Otherwise the answer is `409 TRANSITION_REJECTED`, reason `stale_from_lane`.
4. **Time.** A transition whose `at` is earlier, as an instant, than the `at` of the work package's last applied transition gets `409 TRANSITION_REJECTED`, reason **`at_regressed`** (new). Today this case is part of "after in `(at, event_id)`" under `stale_from_lane` (`TransitionUnit.yaml:25-28`).
5. **Unparseable lines.** A ledger holding a complete line that is not a valid row is refused with `409 LEDGER_UNPARSEABLE` on every route (#439 on main). The read side gives the same answer (§4.1).
   - `EVENTS_12_LOG` is removed: a row from Events 12 is now just an unparseable line.
   - The rule is decided **once**, by the shared line reader in `domain-model`. Today the read side answers `500` for the same lines (#439 note).
6. **Defects are not refusals (#440).** A programming defect is answered `500 SERVICE_FAULT` (new code), never `409`.
   - Today `WriteFold.fold` catches every `RuntimeException` and turns it into `UnreducibleLog`, hence a 409 (`WriteFold.java:44-52`).
   - In the one fold, decoding a line returns a sealed result: a row, or `Unparseable(reason)`.
   - `OperationalFactReader.Unreadable` (`OperationalFactReader.java:38`), which is a `RuntimeException`, becomes one of those results instead of an exception.

### 3.4 Mission-level rows: one envelope, 32 variants

The three envelopes of today (`MissionRow.yaml:6-22`) become one:

```yaml
MissionRow:                # request form
  oneOf: [ {$ref: MissionCreatedRow}, … ]          # 32 titled variants
  discriminator: {propertyName: event_type, mapping: {MissionCreated: MissionCreatedRow, …}}

MissionCreatedRow:         # every variant has this shape
  type: object
  additionalProperties: false
  required: [event_type, at, payload]
  properties:
    event_type: {const: MissionCreated}
    at: {$ref: Instant}
    payload: {$ref: MissionCreatedPayload}         # closed (§3.0); mission_id = path missionId; definition required

StoredMissionRow:          # served (§4.3, CloudEvents data): a variant plus the service's members
  allOf:
    - $ref: MissionRow
    - type: object
      required: [event_id]
      properties:
        event_id: {$ref: EventId}
        idempotency_key: {type: string, pattern: '^[A-Za-z0-9._:-]{1,128}$'}
```

- **Members removed from the envelope:** `aggregate_*`, `project_*`, `schema_version` and `row_version`. Core reads `aggregate_id` only where it duplicates `mission_id` or `payload.wp_id`.
- The stored forms of work-package rows follow the same pattern: `StoredTransitionRow`, `StoredAnnotationRow` and `StoredOperationalFactRow`, with `StoredWorkPackageRow` as their discriminated `oneOf`.

**The 32 variants**

| Family | Types | Writer |
|---|---|---|
| lifecycle (11) | `MissionCreated`, `SpecifyStarted`, `SpecifyCompleted`, `PlanStarted`, `PlanCompleted`, `TasksStarted`, `TasksCompleted`, `WPCreated`, `ReviewerSelfApproval`, `MissionReopened`, `FollowUpRecorded` | Core |
| decision (4) | `DecisionPointOpened`, `DecisionPointResolved` (Core); `DecisionPointDeferred`, `DecisionPointCanceled` (no writer, kept) | Core / none |
| `mission_next` (6) | `MissionRunStarted`, `NextStepIssued`, `NextStepAutoCompleted`, `DecisionInputRequested`, `DecisionInputAnswered`, `MissionRunCompleted` | Core |
| Mission scope, kept as enablers (8) | `SignificanceEvaluated`, `DecisionTimeoutExpired`, `DecisionAuthorityDenied`, `MissionStarted`, `MissionClosed`, `MissionCompleted`, `MissionCancelled`, `PhaseEntered` | none (ruled: kept) |
| retrospective (3, **added**) | `RetrospectiveCaptured`, `RetrospectiveCaptureFailed`, `RetrospectiveSkipped` | Core |

- **The payloads.** These are today's `.v2` payloads, written by hand into `contracts/mission-write/schemas/payloads/`. Their source is the 29 `composed/legacy/*.v2.legacy.schema.json` `payload` members, which replace the Pydantic generation (`scripts/generate_mission_row_data_schemas.py`). The legacy files are not moved; they are deleted in WP05.
- **Retrospective rows** move to `mission.events.jsonl`. `seq` and `event_id` replace Core's `lamport`, and `wp_id: null`, `force` and `execution_mode` are dropped. Their payloads are the `.v1` member sets plus `mission_id` and `definition`:

```yaml
RetrospectiveCapturedPayload: {required: [mission_id, definition, findings_status, record_path, generator_version,
  provenance_kind, proposal_count, evidence_ref_count, policy_source, actor]}
RetrospectiveCaptureFailedPayload: {required: [mission_id, definition, failure_category, failure_message,
  remediation_hint, attempted_provenance_kind, missing_artifacts, policy_source, actor]}
RetrospectiveSkippedPayload: {required: [mission_id, definition, skip_reason, skip_reason_source,
  bypassed_provenance_kind, would_have_attempted, policy_source, actor]}
```

- **#432 (`FollowUpRecorded`).** The payload is a discriminated `oneOf` on the follow-up kind: the `commit` variant requires `commit_sha`, and the `pr` variant requires `pr_number`. The `anyOf` workaround (choice D1) existed only because of `MissionRowForm`'s limits, and it is gone. The upcaster fix is moot because the upcasters are retired.
- **Not in the set:**
  - **`ProjectInitialized`** is a project-level row, written to `.kittify/canonical-events.jsonl` (`status/lifecycle_events.py::emit_project_initialized`). No Mission route serves it. Its retirement is **Core S1b's decision**, on S1b-α's statement; it is not an Operator ruling.
  - **`MissionNextInvoked`** has its retirement **to be confirmed with the Core owner.** It was retired as Core S1b's call, but Core's inventory lists readers for it (§1(c)): display (`status.py::_read_mission_events`), audit (`classify_mission_events_jsonl`) and the merge union (`consolidation/drivers.py::_union_mission_event_rows`). If Core keeps those readers, it becomes a 33rd variant.
- **Position checks are unchanged** (`stale_from_step`).

### 3.5 Refusal codes and other enums

```yaml
WriteRefusalCode:
  type: string
  enum: [TRANSITION_REJECTED, LEDGER_UNPARSEABLE, MISSION_NOT_FOUND, STATUS_LOCK_HELD, IDEMPOTENCY_KEY_REUSED,
         STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, REQUEST_MALFORMED, PROTOCOL_VERSION_UNSUPPORTED,
         WRITE_TOKEN_INVALID, REQUEST_REFUSED, REQUEST_TOO_LARGE, SERVICE_BUSY, SERVICE_DRAINING, SERVICE_FAULT]
  x-enum-open: true
WriteRefusalReason: {type: string, enum: [stale_from_lane, at_regressed, stale_from_step, stale_previous_event], x-enum-open: true}
```

- `EVENTS_12_LOG` is removed, and `SERVICE_FAULT` (500, a defect) is added.
- The reason moves out of the `type` URN into a `reason` member.
- `instance` stays a JSON pointer. `title` and `detail` are not part of the contract.
- Open enums (`x-enum-open: true`) are used for:
  - the read refusal codes;
  - `FoldAnomalyReason`;
  - `OperationalFactType` and the fact payloads' closed values;
  - `AuthorityBasis`.

### 3.6 Folded in from #429 and #432 (contract and service side only)

**#429:** the authority record.
- `AuthorityRecord {kind, basis: asserted|verified, source}`, closed.
- `source` is present if and only if `basis` is `verified`, and it is a URI.
- Carried in `TransitionRow.authority`, and served as written in history and in `lastTransition` (choice E2).

**#432:** see §3.4.

### 3.7 Status-log repair, re-specified without Python rules

**When a tail is torn:** the ledger file is not empty and its last byte is not `\n`.

**What a repair does,** under the ledger's own lock (`<ledger>.lock`):
1. Re-read the tail.
2. Append the bytes after the last `\n` to `<ledger>.torn`, then fsync it.
3. Truncate the ledger to its last `\n`, then fsync it.
4. Answer `StatusLogRepairAck` (`none`, `quarantined` or `completed`).

**What a repair leaves alone:** a complete line that is not a valid row. That is `LEDGER_UNPARSEABLE` (§3.3), which is repaired by hand.

**Timeout:** the lock wait is the service's write bound, the same 10 s that produces `SERVICE_BUSY`. It is no longer "the Python repair's timeout" (`TornTailRepair.java:55`).

**Tests:** the goldens in `torn-tail/repair-cases.json` are kept as Java test cases of this rule, with no comparison to Python.

---

## 4. Read projections and history (`contracts/mission-status`, version 13.0.0)

### 4.1 The one fold

**Input and positions.**
- The input is the terminated lines of the status ledger. A torn last line counts as not yet written.
- Each terminated line has a **`seq`**: its 1-based line number in the file. Blank lines are numbered too; they are never served, so their `seq` values are gaps.
- `seq` is the served position and the change-feed cursor. **It is not the record order.**

**The rules the contract states.**

| # | Rule | Today |
|---|---|---|
| F0 | **Line reading:** one rule in `domain-model`. A complete line is a row of a known kind, or it is unparseable. An unparseable line answers `409 LEDGER_UNPARSEABLE` on a write route and `409 ledger_unparseable` on a read route. | write 409 (#439), read 500 |
| F1 | **Record order:** rows fold in ascending `event_id` (ULID text order). Ruled: "By event_id". | `(at, event_id)` (`diary.py:1795`; `StatusReducer.java:128-129`) |
| F2 | **Duplicates:** lines sharing an `event_id` fold once, taking the line with the lowest `seq`. Any line not JCS-equal to it is reported as `duplicate_event_id_disagrees`, with its `seq`. History still serves every line (§4.2). | canonical minimum (`ReferencedFold.java:36-58`; `diary.py:1389-1414`) |
| F3 | **Continuity:** a transition applies when its `from_lane` equals the state held (`null` meaning none held). Otherwise it is reported as `discontinuous`, with the state held. | same (`diary.py:1443-1464`) |
| F4 | **An applied transition sets** `state = to_lane`, `definition`, and `lastTransition`, which holds `eventId`, `seq`, `at`, the full `actor`, `force`, `reason`, `reasonSource`, `reviewRef`, `executionMode` and `authority`. | partial (`diary.py:1417-1440`) |
| F5 | **`forceCount`:** the number of applied transitions with `force: true`. | same |
| F6 | **`reviewResult`:** the `review_result` of the latest applied transition that carried one, with that transition's `eventId`, `seq` and `at`. A later transition never clears it. | same, without provenance (`diary.py:1435-1438`) |
| F7 | **Replace slots** (`agent`, `shellPid`, `shellPidCreatedAt`, `assignee`, `role`, `agentProfile`, `agentProfileVersion`, `model`, `provider`, `implementer`): the latest annotation in record order that carries the member wins. `null` clears the slot. | the latest by `(at, event_id)`, after all transitions (`diary.py:1816-1821`) |
| F8 | **`subtasks`:** merged by id; the latest in record order wins. | same |
| F9 | **`review`:** the latest wins; `null` clears it. | the sentinel clears it |
| F10 | **One pass:** transitions, annotations and facts fold in a single pass in record order. A work package that has only annotations or facts has `state: null`. | separate passes |
| F11 | **Facts:** kept per work package, in record order, as written. Nothing reads their meaning. | `diary._fold_facts`, `FactFold.java` |
| F12 | **Fact consistency** (reported, never refused): `lane_event_id_unknown` when `payload.lane_event_id` names no transition of the same work package that comes **earlier in record order** (this restates ADR-0010 D-6: "names the seed's id or a later one"); `taken_without_lane_event_id`; `refused_with_lane_event_id`; `event_id_shared_with_lane_row`. | `FactFold.java:128-166`, but checking only that the id exists anywhere in the log |
| F13 | **Tolerant fact reading:** a fact with an unknown `fact_type` or an unknown closed value is served as written and reported once (`fact_type_unknown`, `value_unknown`). It is never fatal. | same (`FactFold.java:118-126`) |
| F14 | **Mission aggregates:** `stateCounts` (by state name, as written); `wpTotal`; `transitionCount`; `lastTransition` (the applied transition latest in record order); `lastSeq`; and `missionPosition` (unchanged, read from the Mission ledger). `transitionCount` is the number of distinct transition `event_id`s in the status ledger, applied or not; annotations and facts are not counted. | partial (`MissionHead.yaml:136-145`) |

**What changes for Core.** Transitions and annotations write disjoint slots, so folding them in one pass changes nothing by itself. The visible change is the order: two annotations of the same slot whose `event_id` order differs from their `at` order now resolve by `event_id`. In a ledger only the service has written, `event_id` order is append order.

**How Core's rules divide.** These follow the rulings "Core interprets" (Q1 and OQ7) and "Projections, not judgement".

| Core rule | Classification | Where it goes |
|---|---|---|
| dedup, order, continuity, latest annotation wins, subtask merge, claim release, review-override clear | factual | Events, F0–F10 |
| #4941 approval lift; clearing the verdict on a forced exit from `in_review`; the claim sidecar | judgement (keyed on lane names) | Core, over history. The lift and the clear are already gone from Events 13. The sidecar is replaced by claim annotations. |
| `cancellation_reason` / `reason_source` (`reducer.py:94-117`) | factual. The *selection* is keyed on `canceled`; the facts are those of the transition that entered the state now held. | Events serves `lastTransition.reason` and `lastTransition.reasonSource`, and Core reads them when it interprets `state` as cancelled. Core's code can also pick an unapplied row; the projection never does. |
| `implementer_of_record` (`reducer.py:142-205`) | interpretation (`planned→claimed`, the `migration:` prefix, #6093) | Core records `implementer` at claim time (S1b-α accepted), and Events projects it (F7). The seed rule falls away. |
| the retrospective block | factual where it has a source. `retrospective.*` `event_name` rows have no 4.0 writer. | The latest Retrospective row is a history query (§4.3). Core drops the block. |
| the decision index (`decisions/index_fold.py`), run replay (`engine.py::recorded_transition_target`) | interpretation (ruled, "Core interprets") | Core folds the ordered rows of §4.3. |
| approval bound, windows, review independence, review range, evidence windows, cancelled-content attribution, hollow-review warning, arbiter classification, `validate_*` | interpretation (ruled, Q1) | Core, over §4.2. Core does not re-derive F0–F14. |
| actor display string; `mission_slug`, `mission_number`, `mission_type` | presentation, or Core's own data | Core |

### 4.2 Work-package history: record order, unredacted

```text
GET /missions/{missionId}/work-packages/{wpId}/history?after=&limit=
GET /missions/{missionId}/work-packages/history?after=&limit=&wpId=…      # all work packages, one order
```

```yaml
WorkPackageHistoryPage:
  type: object
  additionalProperties: false
  required: [missionId, rows, lastSeq, anomalies, next]
  properties:
    missionId: {$ref: MissionId}
    rows:
      type: array
      items:
        type: object
        additionalProperties: false
        required: [seq, row]
        properties:
          seq: {type: integer, minimum: 1}        # the line's position (§4.1)
          row: {$ref: StoredWorkPackageRow}       # transition, annotation or fact, exactly as stored
    lastSeq: {type: integer, minimum: 0}
    anomalies: {type: array, items: {$ref: FoldAnomaly}}   # F2, F3, F12, F13 for the rows of the page; each names eventId and seq
    next: {type: [string, 'null']}                # opaque cursor: the last event_id served
```

- **Order and paging.** Rows are served in record order (`event_id`, then `seq`), so a duplicate follows the line it duplicates. **Every terminated, non-blank line is served**, duplicates included; F2 says which line folded. Pages continue after the last `event_id` served, which makes paging robust to git rewrites.
- **Content.** Rows are typed and unredacted (ruled), with every member as stored. That includes the full actor, `policy_metadata`, `evidence`, `review_result`, `reason`, `reason_source`, `review_ref`, `authority`, annotations and facts.
- **`commit_introducing_status_event` stays Core's concern.** Core knows no ledger path and no git (ADR-0010, ruling 8). **Proposed to the Core owner, and accepted by S1b-α:** stamp `policy_metadata.lane_head` on every transition, planning moves included. Events adds nothing for this.
- **Core's row-set guards** cover `status_surface_guard`, `_refuse_status_log_loss`, the merge driver and the landing union. **A proposal to the Core owner, not a prescription:** these guarded files Core owned in git. Under ADR-0010 the ledger is Events' storage, and the git hazards are covered by D-7's standing rule. Whether Core keeps, adapts or drops the guards is Core's call.

### 4.3 Mission-level rows

```text
GET /missions/{missionId}/history?after=&limit=&eventType=<repeatable>&order=asc|desc
```

- **What is served:** rows of `mission.events.jsonl` as `{seq, row: StoredMissionRow}`, in record order (`event_id`), or the reverse with `order=desc`.
- **What Core uses them for:**
  - `mission_next` rows by run, for replay (Core folds them);
  - decision rows, for the index (Core folds them);
  - lifecycle rows;
  - `MissionCreated`;
  - the latest Retrospective row, with `?eventType=RetrospectiveCaptured&eventType=RetrospectiveCaptureFailed&eventType=RetrospectiveSkipped&order=desc&limit=1`.
- **Rules carried over:**
  - Duplicates and line reading follow F0 and F2.
  - Status-ledger rows are no longer merged in (`MissionHistory.yaml:22-25`).
  - The row is no longer an open object (`MissionEventRecord.yaml:50-60`).

### 4.4 Current state

```text
GET /missions/{missionId}                        # MissionOverview: F14 plus workPackages[]
GET /missions/{missionId}/work-packages/{wpId}   # WorkPackageState
```

```yaml
WorkPackageState:
  type: object
  additionalProperties: false
  required: [wpId, state, definition, lastTransition, forceCount, reviewResult, slots, subtasks, review, factCount, anomalyCount]
  properties:
    wpId: {$ref: WpId}
    state: {type: [string, 'null']}                  # an open state name as written
    definition: {$ref: NullableDefinitionReference}  # type: [object, 'null']
    lastTransition: {$ref: LastTransition}           # type: [object, 'null']; eventId, seq, at, actor, force, reason, reasonSource, reviewRef, executionMode, authority
    forceCount: {type: integer, minimum: 0}
    reviewResult: {$ref: RecordedReviewResult}       # type: [object, 'null']; value, eventId, seq, at
    slots: {$ref: WorkPackageSlots}                  # agent, shellPid, shellPidCreatedAt, assignee, role, agentProfile, agentProfileVersion, model, provider, implementer
    subtasks: {type: object, additionalProperties: {type: string}}
    review: {type: [object, 'null']}
    factCount: {type: integer, minimum: 0}
    anomalyCount: {type: integer, minimum: 0}
```

**Where each of Core's snapshot fields comes from**

| Core snapshot field | Served field |
|---|---|
| `lane` | `state` |
| `actor` | `lastTransition.actor` |
| `last_transition_at` / `last_event_id` | `lastTransition.at` / `lastTransition.eventId` |
| `force_count` | `forceCount` |
| runtime slots | `slots`, `subtasks`, `review` |
| `review_result` | `reviewResult.value` |
| `implementer_of_record` | `slots.implementer` |
| `summary` | `stateCounts` |
| `event_count` | `transitionCount` |
| `materialized_at` | Mission `lastTransition.at` |

### 4.5 The listing and the change feed

Both are kept by the ruling of 25 December ("leave them for now"). No Core code reads them. Both are re-specified to the new model.

- **`GET /missions`:**
  - enumerates the Mission folders of the storage (ADR-0010 D-3), ordered by `missionId`, descending;
  - pages with the existing `PageCursor`;
  - each entry is a `MissionOverview` (F14), without `workPackages`; `GET /missions/{missionId}` serves those;
  - a Mission whose status ledger holds an unparseable line is listed with `ledger: unparseable` and null aggregates, the same treatment `missionLedger` already gets;
  - `ledger: events_12` is gone.
- **`GET /events`:**
  - the change feed of the status ledgers, with one event per appended row (transition, annotation or fact), as `{missionId, seq, row: StoredWorkPackageRow}`, unredacted;
  - the `StreamCursor` stays as it is today: a byte offset plus a prefix digest;
  - a rewritten prefix is answered `LogTruncated` as today;
  - the Mission ledger is not carried yet; that is #425, unchanged;
  - `Events12Refusal` and `MissionDroppedEvent.events-12` are gone.

### 4.6 What Events does not serve

Events does not serve any of the following:
- a verdict cleared by a forced exit;
- cancellation as a classification;
- readiness;
- terminal acceptability;
- legality;
- the approval bound;
- windows;
- the decision index state;
- a run's replayed position (other than `missionPosition`);
- any "is it done".

---

## 5. Launching, kept apart from the ledger

- **`contracts/service-launch/`** holds:
  - `/handshake`, `/health` and `/shutdown` for both services;
  - the `endpoint.json` schema (`contract`, `storage_dir`; #434);
  - one `LAUNCHER.md`.
- The ledger contracts carry ledger routes only.
- Core's launcher may use the generated launch client, or a hand-written stdlib client tested against this module (NFR-001). Custom clients are permitted.
- #434 is referenced unchanged.

---

## 6. CloudEvents: a convention of the contract

**The ruling:** CloudEvents stays as the contract's envelope convention, and the upcasters go.

- **`contracts/cloudevents/`** holds the ADR-0001 envelope schema (`envelope.schema.json`) and the type registry, both moved from `src/spec_kitty_events/producer_contract/`. Both are written by hand from now on.
- **One registry entry per stored row form, 35 in all:**
  - 3 work-package kinds: `lane.transitioned.v2`, `wp.innerstate.changed.v1`, `wp.fact.recorded.v1`;
  - 32 Mission variants, under their current type names.
- **Each entry's `dataschema`** is a `$ref` to the OpenAPI component: `StoredTransitionRow`, …, `StoredMissionRow`'s variant. The row schemas therefore have **one representation**, and the second, disagreeing schema the registry carried (`data/`, `composed/`) goes.
- **Not served.** No service route speaks CloudEvents. A contract check, run in Gradle and by the contract tools, proves that every registry `$ref` resolves and that every stored row form has exactly one type.
- **Retired:**
  - the Python and Java upcasters;
  - the unpublished `java/` binding, which holds only the upcaster;
  - the Python-generated upcast corpus (347 cases, `scripts/generate_upcast_corpus.py`);
  - `envelope.read.schema.json`, `composed/{rows,read,legacy}` and `data/`.
- **ADR-0001** is amended, not superseded: CloudEvents is a convention of the contract, with no upcaster, and the registry lives in `contracts/cloudevents/`.

---

## 7. The client generator change

1. **The model view hoists named enums and `oneOf` variants.**
   - Named enums: `WriteRefusalCode`, `WriteRefusalReason`, the read refusal codes, `FoldAnomalyReason`, `OperationalFactType`, `AuthorityBasis`, and the fact payloads' closed values.
   - `oneOf` variants: the 3 work-package kinds, the 32 Mission variants and the 4 fact payloads.
   - Each discriminator `mapping` points at the hoisted component (`build.gradle:138-200`).
2. **The `REMOVE_ANYOF_ONEOF_AND_KEEP_PROPERTIES_ONLY` normalizer is removed** (`build.gradle:41, 48`). It existed only for `WpWindow`, which is retired.
3. **Open enums.** A `model_enum.mustache` override adds `_missing_`, which returns a pseudo-member that keeps the raw value, for every enum marked `x-enum-open`. It replaces the deletion of the enum check (`build.gradle:95-135`). `enumUnknownDefaultCase=true` stays. `DurabilityAck.fsynced` (`const: true`, always true) is removed.
4. **Discriminated `oneOf`** relies on per-variant `const`, which is enforced once the enum check is kept. The spike also tries `useOneOfDiscriminatorLookup=true`, which selects the variant by the discriminator alone instead of trying every variant.
5. **Java:**
   - the services validate requests against the bundled schemas with a JSON Schema 2020-12 validator;
   - Gradle packages the bundle from `contracts/`;
   - `MissionRowForm` stops reading `spec_kitty_events/producer_contract/composed/legacy/` (`MissionRowForm.java:86, 105`);
   - the Spring stub is generated as today.

---

## 8. Retired, kept, and the consumer of each

| Item | Consumer | Action |
|---|---|---|
| Dossier rows, models, schemas and `reduce_mission_dossier` | none (inventory §3) | retired (ruling: retire unless a consumer exists) |
| `ProjectInitialized` | project-level; no Mission route | retired (Core S1b's decision) |
| `MissionNextInvoked` | Core's display, audit and merge-union readers (inventory §1(c)) | **to confirm with the Core owner** (§3.4) |
| Operational facts | none today | **kept** (ruled): third row kind, hand-written payloads, F11 to F13 |
| 10 Mission-level types with no writer | none today | **kept** (ruled): typed variants |
| CloudEvents envelope and registry | none today | **kept** as a convention (ruled; §6) |
| Python and Java upcasters, `java/` binding, upcast corpus | none | retired (ruled) |
| `contracts/lane-vocabulary.md`, `contracts/total-order.md`, `total_order` fixtures | none | retired |
| `x-source`/`x-derived` inputs into `src/spec_kitty_events` (128 of 174), `citation_check.py` | — | removed |
| `EVENTS_12_LOG`, `Events12Refusal`, `MissionDroppedEvent.events-12`, `ledger: events_12` | — | retired |
| Read redaction, `StatusRowSanitizer` | — | retired (ruled) |
| `reviewVerdict`, the three-handle `Actor` | — | replaced by the stored row |
| Lock-interop: the `service.yml` job, `service/core-pin.json`, `PythonPeer`, `LockInteropSpikeTest` | tested coordination with Core's old direct writers | retired (ruled). `LedgerLockProcessTest` is kept. |
| `GET /missions`, `GET /events` | no Core reader | kept (25 December ruling), re-specified (§4.5) |
| `status-log-repairs` | Core does not use it yet | kept, re-specified (§3.7) |

---

## 9. Questions

**For the Operator:** none open. The rulings in the Appendix settle Q1 to Q7 and the review's follow-ups.

**For the Core owner** (a coordination list, not prescriptions; "accepted" means S1b-α has already agreed):
1. Write claims as annotations, and release them with `null` (accepted: absent/null).
2. Stamp `lane_head` on every transition (accepted).
3. Record `implementer` at claim time (accepted).
4. Send `kind` on every row (accepted); stop sending `mission_slug`; send `shell_pid` as an integer.
5. Move retrospective rows to the Mission route; drop `lamport` and the `retrospective.*` block.
6. Drop `tracker_refs` and `release_runtime_claim`.
7. Confirm `MissionNextInvoked` (§3.4).
8. Confirm whether any writer sends `session_started_at`/`session_ended_at` at the top level; if so, put them in `policy_metadata`.
9. Keep the `profile_source` invariants Core-side.
10. Decide about the row-set guards (§4.2).
11. Read history in record order (`event_id`).
12. Fold the decision index and run replay over §4.3 (ruled).
13. Core does not seed. Re-logging a pre-13 Mission is consumer guidance only, done with the generated client (ADR-0010 D-6 as reworded).
14. Delete `dossier/events.py`.
15. Wire `status-log-repairs` into Core's doctor.
16. Choose the generated or a hand-written launch client (NFR-001).

Core S1b-α reports that JCS does not affect Core.

---

## Appendix: the Operator's rulings, as recorded

## Operator rulings on the open questions (26 Dec 2026, first-hand through AskUserQuestion in the Events implementer session)

- **Q1, the boundary: "Core interprets".** Core's walks over the history are Core interpreting facts, not a consumer-owned reducer, provided Core does not re-derive the generic projection Events serves. The walks are the approval bound, work windows, review independence and implementer of record.
- **Q2 and Q7, history: "Unredacted, log order".** Read-side redaction is retired; ledgers are not to be published. `seq` (the log position) becomes the record order, replacing `(at, event_id)`. This revises the consequence recorded with choice A2.
- **Q3, Q4 and Q6, the things with no consumer:** *"we will keep these as enablers for future features, we needn't deete [sic] good ideas"*. The answer covers three things, which are **kept**:
  - operational facts;
  - the 10 Mission-level types with no Core writer;
  - the CloudEvents producer contract, together with the Java upcaster and binding.
  
  Reading applied: they stay supported capabilities, re-homed and specified in the language-neutral contracts and served by the Java services. Only their Python implementations go, with the package. No new feature work is commissioned on them. Dossier rows, `ProjectInitialized` and `MissionNextInvoked` stay retired, by the earlier ruling.
- **Q5, release: "One v13.0.0 line".** The `v13.0.0` tag covers the services, the contract bundles and the generated client wheels, all at 13.0.0. The `service-v*` line ends and ADR-0004 is superseded. The order is `v13.0.0-rc.N`, then Core integrates, then `v13.0.0`.

## Operator rulings after the opposed review (26 Dec 2026, first-hand through AskUserQuestion)

- **CloudEvents.** The Operator asked: "Is CloudEvents a python-only thing? I thiught [sic] it was a semantical convention on the contract. the upcaster goes away for sure." The answer given: CloudEvents is a CNCF convention, and no service route speaks it today. The Operator then confirmed:
  - CloudEvents stays as the contract's envelope convention.
  - The ADR-0001 envelope schema and the type registry move into `contracts/`, and each event's `data` `$ref`s the OpenAPI row components.
  - The upcasters (Python and Java) and the `java/` binding are retired.
- **Log order: "By event_id".** The record order is `event_id` order. In a ledger written only by the service it is identical to append order, and it is robust to git rewrites. `seq` stays as the served position and the cursor.
- **Host and developer values: "accept and serve. what is being sent is the operator/consumer's responsability. refusal/redacting is over-compensation."** No stripping, no refusal and no redaction at any depth. The contract and docs say so.
- **Lock-interop: "Retire it".** Delete the job, `core-pin.json` and the Python peer. Keep `LedgerLockProcessTest`. Amend ADR-0002 D4 and the charter's Package Boundary test-only exception.
- **Contract versioning: "Full lockstep".** Every contract module carries exactly the release version (13.0.0, then 13.1.0, and so on). This replaces the per-module semver in `contracts/versioning-and-compatibility.md`.
- **Tag ruleset and release environment for `v*`: "I'll do them myself".** The Operator changes these settings. The plan lists what is needed and does not prepare or apply it.
- **The decision index and run replay: "Core interprets".** Events serves the ordered rows, and Core folds them.
