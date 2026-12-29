# Changelog

All notable changes to the `mission-write` contract are recorded here, newest first. The module
version is the `info.version` of `openapi.yaml`.

## 13.0.0-SNAPSHOT

### A write names its project by its activation: `Activation-Id` (#461)

**Added.** The five write routes take an optional `Activation-Id` header (`ActivationIdText`: 1 to 128 of the
characters `A-Z a-z 0-9 . _ : -`), the id of the Charter activation the writer's project works under, so that ledgers
can be aggregated per project. The service stores it as the optional `activation_id` of every line the write appends
(`StoredWorkPackageRow`, `StoredMissionRow`), as sent. It is opaque: never resolved, compared or inferred, and a
line without it says only that its writer named none. A retry's equivalence ignores it, as it ignores `sent_at`. A
value not of the form is `REQUEST_MALFORMED`. The status-log repair takes no such header: it appends no row.

**Breaking against `13.0.0-rc.1` for a reader** (within the `13.0.0` major): the stored forms are closed, so an rc.1
client refuses a line that carries `activation_id`, and an rc.1 service finds its ledger unparseable. A request rc.1
accepted is accepted, and every line rc.1 stored is still read.

### A progression outcome names its attempt (#459)

**Breaking.** `ProgressionOutcomeFact` requires `attempt_id`, as `EmissionFact` does: the attempt of one move the fact
belongs to, named by Core (a ULID per attempt, or the consolidation id), in the form of `LandingFact`'s
`consolidation_id` (no whitespace or control character). It pairs an attempt's emissions with its progression
outcome across a refusal and a retry (Operator ruling of 28 December 2026). A progression outcome without it is
refused (`x-invalid-examples`: `OperationalFactRow.invalid-progression-without-attempt-id`). It is not the
Mission-level `run_id`, and the `Idempotency-Key` stays retry de-duplication of one write (ADR-0010 D-4).

### An operational fact records an authored event (#459)

**Breaking against `13.0.0-rc.1`** (within the `13.0.0` major). `OperationalFactPayload` gains a fifth variant,
`EmissionFact` (`fact_type: emission`): an event authored by an `emit` action of a work-package lifecycle
transition (Charter ADR-0096, `on_transition`), which the writer executes by recording this fact on
`recordOperationalFact`. Closed: `event` (`{namespace, type}`, the form the resolved definition serves),
`transition` (`{from, to, event?}`, the edge whose `on_transition` declared the emit), `action_index` (its position
in that list, from 0), `definition` (a `DefinitionReference`), `attempt_id` and an optional `authority` (`AuthorityRecord`),
beside the row's `mission_id`, `wp_id`, `at` and `actor`. It names no transition row: an action runs before the
progression is recorded, so the emission stands whatever follows it. The stored row is the event; its `event_id` is
the event's identity. The service checks the form only and never resolves the event type. The request form accepts
what it refused; the new `x-invalid-examples` pin what it still refuses: the joined event identifier, an undeclared
member (`data`) and an emission without `action_index`.

## 13.0.0-rc.1

### The contract states its licence

`info.license` is `EUPL-1.2-or-later` (SPDX `EUPL-1.2+`), so the bundle in the release names the licence it is
distributed under (EUPL-1.2 Art. 5; the Operator's ruling "Before rc.1").

### No accepted write stores a line its reader refuses (#436, landing review M1)

**Breaking.** `REQUEST_MALFORMED` (400) now also refuses a write one of whose rows would be stored as a ledger line
that the ledger's own reader does not read, and appends nothing. The service reads every line it would append back
by the rule both services read the ledger by before it judges or appends anything. The case it closes: a stored row
carries the row one level deeper than a standalone annotation or operational-fact body does, and a transition
unit's annotation delta moves from the body's top into the stored row, so a body nested to the reader's limit of
500 levels (in an open member such as an annotation's `review`) was acknowledged (201) and left a line that made
every later read and write of its ledger answer 409. A batch unit and a Mission-level row are stored shallower
than they are sent and are not affected. No body of a depth below the limit is refused.

### A non-zero number that rounds to zero is refused (#436, landing review)

**Breaking.** `REQUEST_MALFORMED` (400) now also refuses a non-zero number that binary64 cannot hold and rounds to
zero, such as `1e-400`, wherever it stands in the body: JCS would store it as `0`, another value than the one
sent, which Q-23's rule (every accepted number is stored as the value sent) excludes. The ledger reader applies
the same rule to a stored line. A zero written in any form (`0e-400`, `-0.0`) and every subnormal binary64 holds
are accepted as before.

### Descriptions (#436, landing review)

**Clarified.** The `Idempotency-Key` parameter, the five write routes, `IdempotencyKeyReused` and `LedgerAppend`
say that a key names one logical write: the prefix rule cannot tell a retry of a write cut short from a different,
longer request under the same key, so reusing a key for one is the client's error, and it is completed as a retry
(the `IdempotencyKeyReused` response no longer says such a request is refused). `IDEMPOTENCY_KEY_REUSED` also
names its second case, two lines stored under the key that share an `event_id` and differ. `TransitionUnitRequest`,
`TransitionBatch` and `MissionRowsRequest` no longer say their rows land "together or not at all": they are
appended in one write, an acknowledged write holds them all, and only a keyed retry completes a write cut short.
`StatusLogRepairAck`'s conditional `quarantinedFile` refinements carry a description. `expectedPreviousEventId`
says what the service compares it with: the last record, so a conflicting identity's id is never the tail. No value
is accepted or refused differently.

### A keyed retry is recognised before the ledger checks; descriptions (#436 review)

**Clarified.** The `Idempotency-Key` parameter and the work-package transition and mission-rows routes now state what
the services already do: a keyed retry is recognised before any ledger check, the continuity check judges only what
the retry still appends (a unit none of whose rows is stored, on the work-package routes; the missing rows, on the
mission-rows route), and `expectedPreviousEventId` applies only to a write none of whose rows is stored, so an equal
replay is never refused as stale. `MissionRow` counts its 33 variants correctly (seven run-journal rows,
`StepTransitionRefused` among them); `StoredMissionRow` and `StoredWorkPackageRow` name `sent_at`; the `Sent-At`
parameter takes `Instant` by reference instead of a copy of its pattern, and `Instant` describes both of its uses.
`StatusLogRepairAck.movedBytes` carries the bound 2^53−1. No value is accepted or refused differently.

### Source citations removed (#436, Q-24)

No schema, property or parameter carries `x-source` any more, and the lint rule that required a citation on every
property of a resource schema is gone: the citations pointed at Python sources that retired with the package, or at
a Mission's scratch file, and the contract is itself the authority over the wire (ADR-0011). `x-derived` stays only
where it states a rule the description does not, its inputs naming a contract property or the Java class that
carries the rule. No validation changes; only `x-` annotations are removed.

### An `event_id` is a ULID: its first character is `0` to `7` (#436)

**Breaking.** `EventId`, and `expectedPreviousEventId` with it, now take the ULID form
`^[0-7][0-9A-HJKMNP-TV-Z]{25}`: 26 characters of base 32 hold 130 bits and a ULID 128, so a first character above
`7` names no ULID. Such an id would sort after every id the service mints and fix the record order and the Mission
position for good; a ledger line carrying one is now unparseable (409, corrected by hand), and a request naming
one is refused with 400. The service never minted one.

### A number JCS would write as an unsafe integer is refused (#436, Q-23)

**Breaking.** `REQUEST_MALFORMED` (400) now also refuses a number that is no integer literal but whose
magnitude lies above 2^53−1 and below 1e21, such as `1e16`, `9007199254740992.0` or `-1e20`, wherever it stands
in the body (an open member included). JCS (ES6) writes every such number as an integer literal, which lies
outside ±(2^53−1), and the ledger reader refuses that, so such a write was acknowledged (201) and left a line
that made every later read and write of its ledger answer 409. A number below that range, or from 1e21 up
(written `1e+21`), is accepted as before; the reader applies the same rule to a stored line. The rule is the
one `WireJson` states for both services.

### Every pattern ends with the anchor guard `(?![\s\S])` (#386 item (b), #436 WP09, Q-15)

**Breaking.** Every regular-expression `pattern` of the module now ends with `(?![\s\S])` ("no character
follows") in place of a bare `$`: `MissionId`, `EventId`, `WpId`, `StateName`, `TransitionRow`'s `from_lane`,
`Instant` and the `Sent-At` parameter, `IdempotencyKeyText` and the `Idempotency-Key` parameter,
`expectedPreviousEventId`, `VerifiedAuthority`'s `source`, the names of `LandingFact` and
`ContributionBoundaryFact`, and `StatusLogRepairAck`'s file names (the rest already ended so). In ECMA 262, the
dialect JSON Schema names, a bare `$` matches only at the end of the input; Python's `re` (`re.match`,
`re.search`) and Java's `Matcher.find` also match it before a final line break, so a validator on those engines
accepted, for example, a Mission id or a state name followed by `\n`. The guard means the same in every engine.
A value with a trailing line break is now refused by the generated Python clients, as the write service
(networknt 3, which rewrites a bare `$`) and the read side's own whole-text checks already refused it. The form
of every other value is unchanged; no `\p{…}` class is used (C-009). Examples
`TransitionUnitRequest.invalid-state-name-trailing-newline.yaml` and
`TransitionUnitRequest.invalid-mission-id-trailing-newline.yaml`.

### `StepTransitionRefused`: a step transition refused because no guard set passes (#393, #436 WP09, Q-13)

**Added.** A 33rd `MissionRow` variant, `StepTransitionRefused`, records a step transition the runtime refused
because no guard set passes (Core's `STEP_TRANSITION_NO_GUARD_PASSES`): payload `{run_id, from_step, event, actor,
guard_outcomes, authority?}`, closed. `run_id`, `from_step` (text, or `null` when no step was held), `event` and
`actor` (`RunActor`) have `NextStepIssued`'s types and patterns; `guard_outcomes` is a list of `GuardOutcome`,
required and never empty (`minItems: 1`); `authority` is the optional `AuthorityRecord`. It moves no position: the
Mission position is still the last `NextStepIssued` or `MissionRunCompleted`, and the row has no continuity check, so
its `from_step` is recorded as written. Core may write it when it refuses; Events records and serves it as written,
judges none of it, and no projection reads it. A client that knows the 32 earlier variants refuses this one, as any
new variant of the closed `oneOf`.

### Guard outcomes on the step rows that record a transition (#393, #436 WP09, Q-9)

**Added.** `NextStepIssued` and `MissionRunCompleted`, the two rows that record a step transition taken (from
`from_step` on `event` to `step_id`, or to the end), take an optional payload member `guard_outcomes`: the outcome
of each guard of that transition, as the writer evaluated it, a list of `GuardOutcome` (`{guard, result:
pass|fail|indeterminate, blocking?, findings?: [{message, path?, severity?}]}`, closed). `GuardOutcome` is now a
schema of its own, and `ProgressionOutcomeFact`'s `guard_outcomes` refers to it; its form is unchanged. The
definition the guards were evaluated under is the row's own `definition`. `NextStepAutoCompleted` records the
step left, not the transition, and takes none. Events records and serves the outcomes as written, judges none of
them, and no projection reads them. A refused step transition (no guard set passes) is recorded by its own row,
`StepTransitionRefused` (Q-13, above).

### `authority` on the step rows (#429, #436 WP09, Q-11)

**Added.** `NextStepIssued`, `NextStepAutoCompleted` and `MissionRunCompleted` take an optional payload member
`authority`, the `AuthorityRecord` a work-package transition carries (Charter ADR-0097 decision 5): `{kind,
basis: asserted}` or `{kind, basis: verified, source}`, closed, `source` a URI and present exactly when the basis
is `verified`. Absent when the step declares no authority; never `null`. Events records and serves it as written,
judges none of it, and no projection (the Mission position included) reads it. #429's work-package half shipped
earlier in this release on `TransitionRow` and `AnnotationRow`.

### `agent` and `model` beside `actor` on the Mission lifecycle rows (#261, #436 WP09, Q-8)

**Added.** The 13 Mission-level rows whose payload carries the handle `actor` (`MissionCreated`, `MissionStarted`,
`MissionClosed`, `MissionCompleted`, `MissionCancelled`, `PhaseEntered`, `SpecifyStarted`, `SpecifyCompleted`,
`PlanStarted`, `PlanCompleted`, `TasksStarted`, `TasksCompleted`, `WPCreated`) take two optional payload
members beside it: `agent`, the harness that ran the operation, and `model`, the model behind it as the harness
reports it. Each is text of at least one character, or `null`; absent or `null` means the writer does not know
it, and Events infers neither. `actor` keeps its meaning. They are the vocabulary of `ActorRecord`'s and
`RunActor`'s `tool` and `model` in another carrier; Events records and serves them as written and no projection
reads them. A row that leaves them out is unchanged.

### `StateName`: at most 64 code points, compared by code point (#386 item 2, #436 WP09, Q-10)

**Breaking.** `StateName` (`to_lane`, a subtask status, a progression's `from_state` and `transition.to`) and the
nullable `from_lane` of `TransitionRow`, which has its form, take at most 64 characters (`maxLength: 64`, as
`WpId`). A longer name is refused (`400 REQUEST_MALFORMED`), and the read side counts a stored line holding one as
unparseable (F0), as it does any state name not of the form. The length counts Unicode code points, as JSON
Schema does, not UTF-16 units. The schema now states the comparison rule: two names are the same exactly when
their code points are the same, with no Unicode normalisation and no case folding, so an NFC and an NFD spelling
of one name are two states. No state name Core writes today is longer than 13 characters (`uninitialized`).

### `Sent-At`: the client's send time, stored as `sent_at` (#436 WP04, Q-5)

**Breaking for every client.** Every write route (`work-package-transitions`, its `batch`,
`inner-state-annotations`, `operational-facts`, `mission-rows`; not `status-log-repairs`) requires a `Sent-At`
header (`parameters/SentAt.yaml`): the time the client says it sent the write, an `Instant` (RFC 3339, UTC as
`+00:00`, the form and pattern of `at`). A missing value, or one not of the form, is `400 REQUEST_MALFORMED`
and nothing is written.

- **One send time per request, not per row.** The service stores it as the `sent_at` of every line the write
  appends: `StoredWorkPackageRow` and `StoredMissionRow` are `{event_id, idempotency_key?, sent_at, row}`,
  closed, `sent_at` required. A stored line without `sent_at`, or with one not of the form, is unparseable (F0).
- **Served as sent, never judged.** The service never compares it with its own clock or with `at`, and no
  projection uses it. Beside `at` (when the fact occurred) and `event_id` (the order the service received the
  rows in), it answers "when was this write sent, allegedly?".
- **No part of a retry's equivalence.** Under an `Idempotency-Key`, the lines a retry finds stored keep the first
  attempt's `sent_at`; the lines appended to complete a prefix carry the retry's own. A retry with a fresh
  `Sent-At` is still recognised.
- **`recorded_at` is removed** from the payloads of `DecisionPointOpened`, `DecisionPointResolved`,
  `DecisionPointDeferred`, `DecisionPointCanceled` and `FollowUpRecorded` (both variants): the writer's record
  time is the request's `Sent-At`. A row that still sends `recorded_at` is refused, as any unknown member of a
  closed payload. `created_at` on the rows that carry it is unchanged.
- A generated client takes `Sent-At` as a required argument of each write operation (`sent_at` in the Python
  client).

### Typed Mission-level rows, one envelope (#436, #432)

**Breaking.** `POST .../mission-rows` takes typed, closed Mission-level rows (FR-004 to FR-007, FR-033,
FR-045, FR-047):

- **One row form, `MissionRow`**, a `oneOf` of 32 closed variants (`<Type>Row`) discriminated by an `event_type`
  tag (`{type: string, const: ...}`, no `discriminator` keyword). Each variant is the envelope `event_type`,
  `mission_id`, `at` (`Instant`), `definition` (`MissionDefinition`: a `MissionDefinitionReference` or a
  `DefinitionMarker`) and its own closed `payload`, hand-written from the package's `.v2` payloads with
  `mission_id` and `definition` moved to the envelope. The journal, lifecycle and decision envelopes go:
  `row_version`, `timestamp`, `aggregate_id`, `aggregate_type`, `schema_version`, `project_uuid` and
  `project_slug` are refused. The 29 types of 13.0.0's Mission ledger are kept (the 10 with no Core writer
  as enablers) and `RetrospectiveCaptured`, `RetrospectiveCaptureFailed` and `RetrospectiveSkipped` are added,
  their payloads the `.v1` members without `lamport`, `wp_id`, `force`, `execution_mode` and
  `schema_version`. `MissionNextInvoked` and `ProjectInitialized` are no variant: refused as unknown types.
- **`FollowUpRecorded`'s payload** is a `oneOf` of `FollowUpCommit` (requires `commit_sha`) and
  `FollowUpPullRequest` (requires `pr_number`) on `follow_up_type` (#432).
- **Open objects** (`x-open: writer-vocabulary`): `MissionReopened`'s `cleared_merge`, the `significance_score`
  of `SignificanceEvaluated` and `DecisionTimeoutExpired`, each item of `DecisionPointResolved`'s
  `actual_participants`, and the Retrospective rows' `policy_source`. Everything else is closed:
  `DecisionTimeoutExpired`'s `raci_snapshot` is the typed `ResolvedRaciSnapshot`.
- **The stored form is `StoredMissionRow`**, `{event_id, idempotency_key?, sent_at, row}`, closed, `row` the request's row
  unchanged; the Mission ledger holds it as one JCS line (RFC 8785), as the work-package ledger does.
- **Retries** on the mission-rows route follow FR-037 as the work-package routes do: a strict prefix under the key
  is completed, not refused.

### Typed work-package rows, nested stored rows and the Events 13 wire (#436)

**Breaking.** The work-package routes take and store typed, closed rows (FR-001 to FR-006, ADR-0012):

- **One row form, `WorkPackageRow`**, a `oneOf` of `TransitionRow`, `AnnotationRow` and `OperationalFactRow`
  discriminated by a `kind` tag (`{type: string, const: ...}`, no `discriminator` keyword). Every form is closed
  except the named open objects (`x-open: writer-vocabulary`): `policy_metadata`, `evidence`, `review_result` and
  `review`. `EventRow`, `TransitionUnit`, `AnnotationRequest`, `OperationalFactRequest`, `OperationalFactType` and
  `_shared`'s `WpWindow*` are removed.
- **The stored form is `StoredWorkPackageRow`**, `{event_id, idempotency_key?, sent_at, row}`, closed, `row` the request's
  row unchanged; the ledger holds it as one JCS line (RFC 8785).
- **`POST .../work-package-transitions` takes `TransitionUnitRequest`** `{transition, annotation?}`: a claim is
  recorded only by the annotation, written after the transition with its `mission_id`, `wp_id`, `at` and `actor`;
  a transition has no claim member (FR-038). The batch takes `{units: [TransitionUnitRequest]}`.
- **Operational facts** carry `payload: OperationalFactPayload`, a `oneOf` of `AdmissionFact`,
  `ContributionBoundaryFact`, `LandingFact` and `ProgressionOutcomeFact` on `fact_type`; a progression outcome
  requires its `definition`. Their values are closed.
- **`AnnotationRow` gains `policy_metadata` and `authority`** (FR-003): recorded as written, projected into no slot,
  accepted on a terminal work package. `AuthorityRecord` is a `oneOf` of `AssertedAuthority` and
  `VerifiedAuthority` (which names its `source`); `AuthorityBasis` is removed.
- **Requests are I-JSON and validated against these schemas**: a duplicate member, a non-finite number, an unpaired
  surrogate, an undeclared member or a request row with an `event_id` is `400 REQUEST_MALFORMED`.
- **`at` is the occurrence time** (`Instant`, RFC 3339 with an offset), never compared with the service clock or
  another row's: the `at_regressed` reason and the clock-ahead check are gone. Continuity folds in `event_id`
  order (`stale_from_lane`).
- **Retries (FR-037).** `Idempotency-Key` stays optional. A keyed write is recognised from the ledger: equal rows
  under the key append nothing and answer the first ids; a strict prefix (a write cut short) appends the
  remainder once; otherwise `422 IDEMPOTENCY_KEY_REUSED`. A write without a key appends again.
- **`DurabilityAck` is `{eventIds}`** and `BatchDurabilityAck` `{units}`: `fsynced`, `appendedLines` and
  `replayed` are removed, so every answer to the same keyed write is byte-identical.
- **`WriteRefusal`** carries the reason in a `reason` member (`WriteRefusalReason`: `stale_from_lane`,
  `stale_from_step`, `stale_previous_event`), not in the `type`. `WriteRefusalCode` and `WriteRefusalReason` are
  open enums (`x-enum-open`): a client keeps a value it does not know. `EVENTS_12_LOG` is removed and
  `SERVICE_FAULT` (500, a defect) added. `_shared`'s `Problem` gains the optional `reason`.
- **Status-log repair** always quarantines a torn tail to `<ledger>.torn`; it never completes a torn line.
- The generated Python client refuses an unknown member of a closed form and an unknown value of a closed enum,
  and keeps absent apart from `null` in a delta.

### The write protocol's major is `2` (#436)

**Breaking.** The `Spec-Kitty-Write-Protocol` header's major moves from `1` to `2` (FR-052): this contract
describes the Events 13 wire, on which a client of major `1` must not write. The service speaks major `2`
only: its handshake and endpoint file list `[2]`, and a write, repair or shutdown with major `1` is refused
with `400 PROTOCOL_VERSION_UNSUPPORTED`, whose detail lists the supported majors. A client negotiates `2`
from the handshake and sends it. The read service's major stays `1`.

### The launch routes move to `service-launch` (#436)

**Breaking for a generated client.** `GET /handshake`, `GET /health` and `POST /shutdown`, with `Handshake`,
`Health`, `HealthStatus` and `LAUNCHER.md`, move to the new [`service-launch`](../service-launch/openapi.yaml)
contract, which both services share (FR-035); this contract carries the ledger routes only. The service
serves the routes unchanged, at the same paths. A client generated from this contract loses its
`ServiceApi`; it takes the handshake, the health and the shutdown from the
`openkitty-events-service-launch-client` wheel. `ProtocolVersion` moves to `_shared/` (the write protocol
header and the handshake both use it); its form is unchanged.

### Full lockstep: the module carries the release version (#436)

**Breaking for a version reader.** The module's `info.version` moves from `1.0.2-SNAPSHOT` to `13.0.0-SNAPSHOT`: every
contract module now carries exactly the release version (`13.0.0-SNAPSHOT` on `main`, then `13.0.0-rc.N`, then
`13.0.0`; Operator ruling "Full lockstep", [`../versioning-and-compatibility.md`](../versioning-and-compatibility.md)).
The per-module `1.0.Z` line is closed, and the entries below, recorded under `1.0.2-SNAPSHOT`, which was never released,
are part of `13.0.0`. The generated Python client's version moves with it (`13.0.0.dev0`). No schema changes.

### `LAUNCHER.md`: the endpoint file names its contract and storage (#434)

No schema changes. The write service's `endpoint.json` gains two keys after `started_at`: `contract`
(`{"name": "mission-write", "version": <info.version>}`) and `storage_dir` (the real path of the storage
directory the service bound, with forward slashes). The read service's endpoint file has the same keys, so one
reader parses both ([`../mission-status/LAUNCHER.md`](../service-launch/LAUNCHER.md)). A reader that refuses
unknown keys must accept the two new ones. The launcher code moves to the shared `service/launcher` module; the
write service's command line, exit codes and other endpoint keys do not change. Two behaviours do: `binding.json`
records the service (`command-cli`) beside the root and the storage directory, so a start of the read service on
the write service's state directory, or the reverse, exits 3 with `STATE_DIR_ROOT_MISMATCH`, as does a start on a
`binding.json` without a service (only development builds since #418 wrote one; remove it to rebind); and the
bearer check accepts the scheme name in any case (`bearer <token>`, RFC 9110), where it accepted `Bearer` only.

### `LAUNCHER.md`: Core does not seed Missions in progress

Documentation only; no schema changes. By the Operator's ruling of 26 December 2026 ("Ask Events to reword"),
the section on Missions in progress at the upgrade no longer says Core seeds them. Only `agent mission create`
writes a Mission's first row (Core refuses a `mission_id` with no ledger with its own
`MISSION_LEDGER_NOT_FOUND` and writes nothing); the default is to finish open Missions before upgrading, and
Core 4.0 closes and keeps a Mission made by an earlier Core
([open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)). Seeding work packages
from `null` and re-logging Mission-level rows are consumer guidance only, never automated. The 25 December
decision "No migration, Core seeds" is superseded where it describes Core's behaviour.

### `LEDGER_UNPARSEABLE` on the work-package routes (#431)

By the Operator's ruling of 26 December 2026 on #428 ("Keep, make consistent"). Still within
`1.0.2-SNAPSHOT`; no schema shape changes and no enum gains a value (`LEDGER_UNPARSEABLE` is already in
`WriteRefusalCode`, from #402 below):

- **An intentional break** (behaviour only; the generated types are unchanged). **The work-package routes refuse a
  complete unparseable line of the status log with `409 LEDGER_UNPARSEABLE`**, as the Mission-level route refuses one of the Mission's own ledger. A complete
  line of `status.events.jsonl` that is no row the status reader can read (not JSON, not an object,
  invalid UTF-8 or a raw line separator, an object of no known kind, or a row whose fields the reader
  refuses) refuses every unit, batch, annotation and fact write; nothing is written and the detail
  echoes no line. The read service reports the same kinds of line as `ledger_unparseable` (a 500 on its read routes); the two
  services implement the rule separately. It was
  a bare `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`. A client that routed this condition on the
  `500` now gets the `409`, and a client that routes a `409` on its status alone would re-read and retry for ever.
- **A client routes a `409` on its `code`, never its status:** `TRANSITION_REJECTED` means re-read the
  record and decide again; `LEDGER_UNPARSEABLE` means the ledger needs a fix by hand, which the
  status-log repair does not make (it reports `readableAfterRepair: false`). Documented on
  `WriteRefusalCode`, the shared 409 response and the work-package and repair routes.
- **A torn tail keeps its meaning.** An unterminated last line of either ledger is not yet written: the
  write still answers `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`, and the status-log repair
  completes or quarantines it.

### Mission-level rows through the write service (#402)

By the Operator's rulings of 25 December 2026 for #402 ("Events is a simple ledger"; continuity is
state-valued and per Mission; the expected tail is optional). Still within `1.0.2-SNAPSHOT`. **Breaking for
a generated client**: the shared response enums `WriteRefusalReason` and `WriteRefusalCode` gain values every
route can now answer with, and a value a client was generated without is a change to a closed response. The
work-package routes keep refusing Mission-level rows:

- **`POST /missions/{missionId}/mission-rows` (new, `recordMissionRows`, tag `Missions`).** Body
  `MissionRowsRequest`: `rows` (1 to 64 `MissionRow`s, written together or not at all), `context`, and
  an optional `expectedPreviousEventId`. The rows go to the Mission's own ledger,
  `<storage>/<missionId>/mission.events.jsonl`, with its own lock, never to the status ledger. The answer
  is one `DurabilityAck` naming the minted ids in row order; the `Idempotency-Key` works as on the other
  routes. A refused row is named as `#/rows/<index>`.
- **`MissionRow` (new):** one of the 29 Mission-level row types in the package's `.v2` persisted-row
  form without `event_id` (the journal envelope for the six step-progression rows, the lifecycle envelope
  for `MissionCreated`, and the further rows below); `MissionNextInvoked`, any other `event_type` and every work-package row are
  `REQUEST_MALFORMED`. The payload's `mission_id` (and `MissionCreated`'s `aggregate_id`) must be the
  path's; the `timestamp` is gated as a transition row's `at`.
- **`WriteRefusalReason` gains `stale_from_step`** (a `NextStepIssued` or `MissionRunCompleted` whose
  `from_step` is not the Mission's recorded position; the detail is fixed text and names no step, so the
  client re-reads `missionPosition`) **and `stale_previous_event`** (an `expectedPreviousEventId` that is not
  the ledger's last `event_id`), both under `TRANSITION_REJECTED` (409). The reason enum is shared by every
  route (`WriteRefusalReason`, the `WriteRefusal.type` URNs): **a generated client's enum gains the two values**.
- **The status-log repair reaches the Mission's own ledger.** `StatusLogRepairRequest` gains the optional
  `ledger` (`status`, the default, or `mission`): with `mission` the repair acts on
  `<storage>/<missionId>/mission.events.jsonl` under its own lock, completing a tail that is one Mission-level
  row of the Mission and quarantining any other to `mission.events.jsonl.torn`
  (`StatusLogRepairAck.quarantinedFile` now matches `^(status|mission)\.events\.jsonl\.torn$`). One request
  repairs one ledger. A torn tail of the Mission's ledger refused every Mission-level write (500) and the repair
  reached only the status log, so such a Mission was blocked for good. A request without `ledger` repairs the
  status log, as before.
- **`StatusLogRepairAck.ledger` (new, required: `status` or `mission`) echoes the ledger the repair acted on**
  (Operator ruling of 26 December 2026), `status` when the request named none: the ack's other members describe
  that ledger only, and a condition of the schema pairs `quarantinedFile` with it (`mission.events.jsonl.torn`
  only with `mission`, `status.events.jsonl.torn` only with `status`). **A client that validates the closed ack
  must accept the member.**
- **A row of another Mission in either of a Mission's ledgers refuses every write and repair of it**
  (`404 MISSION_NOT_FOUND`; Operator ruling of 26 December 2026, "Write routes too"), as the read service
  answers 404 for the Mission on every route: one in the status event log refuses a `mission-rows` write and a
  repair of the Mission's own ledger, and one in the Mission's own ledger refuses every work-package write
  (unit, batch, annotation, fact) and a repair of the status event log. **An intentional break:** such a
  write or repair was accepted before. The other ledger is read without its lock (the service never writes a
  row of another Mission, so the check guards the record's integrity, not a race), before the ledger written
  is locked or read; an absent or unreadable other ledger has nothing to contradict.
- **`WriteRefusalCode` gains `LEDGER_UNPARSEABLE` (409, protocol-only):** the Mission's own ledger holds a
  complete line that is no Mission-level row of the Mission (not JSON, `{}`, a row of another `event_type`,
  without its Mission, or an unreadable move). Nothing is written, and the detail echoes no line. The read
  service refuses the same ledger by the same rule (`ledger_unparseable`). It was a bare `500
  STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`; **a generated client's code enum gains the value**. A client
  routes a 409 on its `code`, not its status (Operator ruling of 26 December 2026): `TRANSITION_REJECTED` means
  re-read the record and decide again; `LEDGER_UNPARSEABLE` needs a correction by hand, and retrying or
  re-reading changes nothing. The WP routes answer the same condition of the status log with this code
  since [#431](https://github.com/open-kitty/spec-kitty-events/issues/431) (above).
- **`MissionRow.event_type` gains the ten lifecycle-envelope rows of a Mission's history** (Operator rulings
  of 26 December 2026, #427): `SpecifyStarted`, `SpecifyCompleted`, `PlanStarted`, `PlanCompleted`,
  `TasksStarted`, `TasksCompleted`, `WPCreated`, `ReviewerSelfApproval`, `MissionReopened` and
  `FollowUpRecorded`, each in the package's `.v2` persisted-row form (it requires `definition` and the
  Mission's ULID `mission_id`). Form checks only: none moves the position. Their `aggregate_id` must be
  the path's `missionId`, except on `WPCreated` and `ReviewerSelfApproval`, whose `aggregate_id` stays
  their work package. **A generated client's enum gains the ten values.** The `DecisionPoint*` rows
  are below.
- **`MissionRow.event_type` gains the four decision-envelope rows** (#427, #428): `DecisionPointOpened`,
  `DecisionPointResolved`, `DecisionPointDeferred` and `DecisionPointCanceled`, each in the package's `.v2`
  persisted-row form (`decision.opened.v2`, `decision.resolved.v2`, `decision.deferred.v2`,
  `decision.canceled.v2`; `definition` and the Mission's ULID `mission_id` required). A deferral and a
  cancellation are their own rows: `decision.resolved.v2` means resolved only (Operator ruling, 26 December
  2026, "One form: own rows"). They are written in the decision envelope (`at`, `event_type`, `payload`), so
  **`MissionRow` no longer requires `timestamp`**: a row names its time in exactly one of `timestamp` and `at`,
  and a decision row's `at` is checked as `timestamp` is. Form checks only: no decision ordering, resolve-once
  rule or finality, and none moves the position. **A generated client's enum gains the four values.**
- **`MissionRow.event_type` gains eight further Mission-scope rows** (#428; Operator ruling of 26 December
  2026, "Bring into #428"): `SignificanceEvaluated`, `DecisionTimeoutExpired` and `DecisionAuthorityDenied` in
  the journal envelope (`run.significance.evaluated.v2`, `run.decision.timeoutexpired.v2`,
  `run.decision.denied.v2`), and `MissionStarted`, `MissionClosed`, `MissionCompleted`, `MissionCancelled` and
  `PhaseEntered` in the lifecycle envelope (`mission.started.v2`, `mission.closed.v2`, `mission.completed.v2`,
  `mission.cancelled.v2`, `mission.phase.entered.v2`), each requiring `definition` and the Mission's ULID
  `mission_id`; the lifecycle rows' `aggregate_id` must be the path's `missionId`. Form checks only: none
  moves the position (`PhaseEntered` records a phase, not a step). **A generated client's enum gains the eight
  values**; with them the route takes 29 types.
- **Missions in flight at the upgrade** (Operator ruling of 26 December 2026): finish a Mission's open work
  before upgrading; a Mission whose history was written for Events 12 is not re-logged by the service. A
  consumer that must carry one across may log it again through this route, as guidance only (see
  `LAUNCHER.md`).

### The service mints `event_id`; retries name an `Idempotency-Key` (#418)

By the Operator's rulings of 25 December 2026 relayed on #402 and #418 ("IDs aren't minted by the client, but
by the events service and are returned on accepting a PUT / POST call"; "All routes, in #418"; "Yes, key on
all routes"; the key kept "In the row"). Still within `1.0.2-SNAPSHOT`; **every change is an intentional
break**:

- **The service mints every row's `event_id`.** `EventRow` and `OperationalFactRow` no longer have
  `event_id`; a request row that carries one, or an `idempotency_key`, is `400 REQUEST_MALFORMED`. Each id
  is a ULID greater, as text, than every id the Mission's ledger held before it (the clock's millisecond and
  random bits, or the ledger's greatest id plus one), so a ledger's ids increase in append order; the time
  part is the service's clock, not the row's `at`. The acknowledgement's `eventIds` are the minted ids, in
  row order (per unit in a batch). A client that needs a row's id (an operational fact's `lane_event_id`)
  takes it from the acknowledgement of the write that appended the row.
- **`Idempotency-Key` (new, optional request header) on the four write routes.** 1 to 128 of
  `A-Z a-z 0-9 . _ : -`. The service stores it as the `idempotency_key` of every row the write appends, so
  the ledger alone recognises a retry, after a restart and in a clone. A request whose key the ledger
  holds, with that write's rows, is answered `201` with that write's acknowledgement (`replayed: true`, the
  same `eventIds`, `appendedLines: 0`, `fsyncs: 0` for a batch) and appends nothing; before it answers, it
  forces the ledger as it stands, since the write that appended the rows may have ended before its sync. The
  key names a whole batch. A request without a key is always new. The status-log repair route takes no key: it appends no row.
- **`IDEMPOTENCY_KEY_REUSED` (422, new):** the key names an earlier write whose rows are not this request's
  rows; nothing is written. New response `IdempotencyKeyReused`. A replay must repeat the rows byte for
  byte, `at` included, so a retry that re-stamps `at` is refused. When the ledger holds only the first rows
  of the request under the key (a keyed write cut short, or the key reused for a longer request), the refusal's
  detail says so.
- **`EVENT_ID_CONFLICT` and `BOOKKEEPING_DOUBLE_EVENT_ID` (409) are removed:** a client sends no id, so no
  id of a request can repeat or conflict; replay by `event_id` is gone.
- **`DurabilityAck.replayed`** is no longer provisional: true exactly for a replay under the same key.

### Ledgers addressed by `mission_id` in the service's own storage (#418)

[spec-kitty-events#418](https://github.com/open-kitty/spec-kitty-events/issues/418), by the Operator's
rulings of 25 December 2026, "Land #416, follow up" ("a PR in 13.0.0 makes both contracts address a ledger
by `mission_id`, with storage the service configures") and "Repository folder for now. We will add options
( and event service side git interaction if required ) later on.", and the Operator/Navigator direction of
that day relayed on #418 (Events owns its storage arrangement; no compatibility layer for `missionDirectory`;
the consumer-checkout location check goes). Still within the unreleased `1.0.2-SNAPSHOT`. **Every change
below is an intentional break**, read against the #404 state of this SNAPSHOT:

- **`RequestContext` is `actor` only.** `missionDirectory` is removed; the context stays closed, so a
  client that still sends it is `REQUEST_MALFORMED`. The Mission is the request path's `missionId`, and the
  service keeps its ledger at `<storage>/<missionId>/status.events.jsonl` in the storage directory it was
  started with. No compatibility layer reads the former location.
- **Every row must carry `mission_id`, equal to the path's `missionId`.** A row without it (absent, `null`
  or not a string), or naming another Mission, is `400 REQUEST_MALFORMED`; in a batch, `instance` names the
  unit. No write can land in another Mission's ledger. The path's `missionId` must be an upper-case ULID
  (it names the ledger's folder); anything else is `400 REQUEST_MALFORMED`.
- **The first write of a Mission creates its ledger.** There is no Mission-creation route: a write to a
  Mission the storage does not hold yet is judged against the empty record and, when accepted, creates the
  Mission's folder, ledger and lock; a refused first write creates nothing.
- **`WRITE_LOCATION_UNVERIFIED` (422) is removed**, with its status binding and the response
  `PlacementRefused`: no request names a location to verify. A Mission folder found replaced by a link
  under the ledger lock fails the write with `500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`.
- **`MISSION_NOT_FOUND` changes meaning:** a status-log repair of a Mission with no ledger (nothing is
  created), or a ledger holding a row of another Mission. A write never answers it for a Mission without a
  ledger.
- **`status-log-repairs`:** a Mission with no ledger is `404 MISSION_NOT_FOUND`, no longer a healthy
  `200 none`.
- **`STATUS_LOCK_HELD`** names `<storage>/<missionId>/status.events.jsonl.lock`.
- **`TransitionBatch`:** the units no longer share a `missionDirectory`; every row names the path's Mission.
- **`Handshake.repositoryId`** cites how it is derived (the root's digest) instead of Core's former
  git-common-dir digest.
- **The examples** carry `mission_id` on every row and no `missionDirectory`; the batch example's rows
  carry the members a row needs to be read back (`force`, `execution_mode` and the nullable ones), which
  the #404 state never reached because it refused the example's absent directory first.
- **[`LAUNCHER.md`](../service-launch/LAUNCHER.md):** `--storage-dir` (default `<root>/kitty-events`); the root and the state
  directory every checkout of a repository names (the main working tree; `<git common dir>/spec-kitty-write-service`);
  the state directory's binding and exit 3 `STATE_DIR_ROOT_MISMATCH`; a state directory others can reach, or
  one inside the storage directory, is refused and never re-permissioned; every Core status write goes through
  the service, and nothing enforces that order; the protocol major stays `1`, and older clients fail closed.
  Also (review of #419, Operator decisions of 25 December 2026): a storage directory that is a symbolic
  link exits 1; the service writes a `.gitignore` (`*.lock`, `*.torn`) into the storage when it has none;
  the user's ordinary commits carry the storage folder, neither Core nor the service (this replaces #404's
  "committing the log is the caller's", below); there is no migration, and Core seeds a Mission in
  progress with one row from `null` per work package in progress (superseded 26 December 2026: Core does
  not seed; seeding is consumer guidance only, `LAUNCHER.md`); the git hazards of the folder and the
  standing rule that mitigates them; clients send an `Idempotency-Key` to make retries safe.

### The caller names the ledger; no Git commit or publication (#404)

[spec-kitty-events#404](https://github.com/open-kitty/spec-kitty-events/issues/404), by the Operator's
rulings of 25 December 2026 ("Configured root", "From the rows", "Events lock by the ledger") and the
architect disposition of that day ("The caller supplies the ledger location within the service's
authorised storage boundary"; "Service-backed recording does not transfer Git commit or publication
responsibilities to Events"). Still within the unreleased `1.0.2-SNAPSHOT` (no SNAPSHOT bump: nothing
of it has shipped). **Every change below is an intentional break.** Read against `1.0.1-SNAPSHOT`:

- **`RequestContext` is `actor` and `missionDirectory`.** `checkout`, `writeSurface` and
  `destinationRef` are removed, and the schema `WriteSurface` (and its enum pin) with them.
  `RequestContext` stays closed, so a context that still sends any of them is `REQUEST_MALFORMED`.
  `writeSurface` had one value left once `coordination_ref_commit` went (`checkout_append`), and no
  consumer branches on it, so the member is removed rather than kept as a one-value enum;
  `checkout` named the caller's checkout relative to the repository root, which the configured root
  makes meaningless. `missionDirectory` is relative to the root the service was started on (a path
  into a checkout under it, such as `.worktrees/<name>/kitty-specs/<mission>`, included).
- **`DurabilityAck.statusCommit` is removed.** The service commits nothing; committing and publishing
  the log are the caller's. `BatchDurabilityAck.fsyncs` counts synced appends only.
- **`WriteRefusalCode` loses ten codes:** `COORDINATION_REF_MOVED`, `COORDINATION_REF_CHECKED_OUT`,
  `COORDINATION_LEDGER_UNREADABLE`, `PROTECTED_BRANCH_REFUSED`, `DESTINATION_REF_NOT_FOUND`,
  `DESTINATION_REF_INVALID_SHAPE`, `DESTINATION_REF_NOT_LOCAL`, `COORDINATION_BRANCH_DELETED`,
  `OWNED_MISSION_PATH_REFUSED` and `BOOKKEEPING_COMMIT_FAILED`, with their status bindings and the
  examples `DurabilityAck.ref-commit`, `WriteRefusal.coordination-ref-moved` and
  `WriteRefusal.protected-branch`. None was ever answered.
- **`MISSION_NOT_FOUND` changes meaning:** the Mission directory does not exist under the root, or
  its status log holds a row whose `mission_id` is not the request's `missionId`. Mission identity
  is read from the ledger's rows, never from `meta.json` or a `kitty-specs/` scan; an empty or
  absent log has nothing to contradict, and the first write creates it.
- **`WRITE_LOCATION_UNVERIFIED` changes meaning:** the Mission directory resolves, after every link
  is followed, outside the root, or to something that is not a directory. It is no longer
  provisional.
- **`STATUS_LOCK_HELD`** names the ledger's own lock (`<missionDirectory>/status.events.jsonl.lock`),
  no longer Core's `feature_status_lock`. A Core writer that appends to the log directly is no
  longer excluded by the service.
- **`TRANSITION_REJECTED`** (and `WriteRefusalReason` `stale_from_lane`) now say what a client does:
  re-read the record and decide again, never retry the same row.
- **`Handshake.repositoryId`** is the SHA-256 of the root's real path, no longer of the git common
  dir's.
- **[`LAUNCHER.md`](../service-launch/LAUNCHER.md):** the command line is
  `serve --root <absolute directory> --state-dir <absolute path> [--idle-timeout <seconds>]`
  (`--git-common-dir` is gone); the single-instance lock, the endpoint and the log are in the state
  directory; the ready check compares `repositoryId` with the root's digest.

### Ledger checks only (#380)

The write service as a ledger ([spec-kitty-events#380](https://github.com/open-kitty/spec-kitty-events/issues/380)),
shipping with package `13.0.0` ([#377](https://github.com/open-kitty/spec-kitty-events/issues/377),
[#379](https://github.com/open-kitty/spec-kitty-events/issues/379)). By the Operator's rulings of
24 December 2026, "Recorder only" and "Operational facts in Events 13", and of 25 December 2026,
"Ledger checks only" and "Require definition, we will not support 12.x versions anymore": Events
checks the representation and the continuity of the record and does not adjudicate legality
(wayfinder ADR-0008 section 3), and it records and reads Events 13 rows only. Not yet
released. `1.0.1-SNAPSHOT` shipped inside `service-v0.1.0-rc.5`, so by the versioning rule in
[`contracts/README.md`](../README.md) this change opens `1.0.2-SNAPSHOT` instead of rewriting it.

**What it breaks.** Read against `1.0.1-SNAPSHOT`, for every client:
- The request members `TransitionUnit.operation` and `TransitionUnit.implementationEvidencePresent`
  are removed, with the schema `WriteOperation` (and its pin): they fed only the claim rules and the
  implementation-evidence guard. `TransitionUnit` stays closed, so a unit that still sends either is
  `REQUEST_MALFORMED`.
- `WriteRefusalCode` loses `WP_ALREADY_CLAIMED` and `DEPENDENCIES_NOT_SATISFIED`, and
  `WriteRefusalReason` keeps only `stale_from_lane`: `unknown_lane` (see below), `illegal_transition`,
  `force_requires_actor_and_reason`, `actor_required`, `dependencies_unsatisfied`,
  `workspace_context_required`, `implementation_evidence_required`, `reason_required`,
  `review_ref_required`, `reviewer_approval_required`, `review_evidence_invalid`,
  `force_note_required`, `done_evidence_incomplete`, `claim_held_by_other_actor` and
  `start_rejected` are removed. The service no longer runs the lane state machine, its guards, the
  claim rules or dependency gating on any row; it reads no task file. A move those rules refused is
  now recorded when it continues the record, so **a client that relied on the service to refuse an
  illegal move must judge every move itself**: legality is the CLI's. Done evidence the package's
  reader cannot read is still refused, as a row that cannot be read back (`REQUEST_MALFORMED`).
- **Events 12 is not supported.** A transition row must carry a non-null `definition`: a row
  without one (an Events 12 row, which `1.0.1-SNAPSHOT` judged with the lane state machine) is
  `REQUEST_MALFORMED`. A Mission whose log already holds a transition row without a definition is
  refused whole with the new code `EVENTS_12_LOG` (409), for a write and for a
  status-log repair, and nothing is written; its detail says to use `service-v0.1.0-rc.5`, the last
  write service release that serves Events 12. The closed 12.x lane vocabulary is gone from the write side, and with it
  `WriteRefusalReason.unknown_lane`: `stale_from_lane` is the only reason left.
- Every transition row gets the `at` gate (an RFC 3339 instant written with `T` and `+00:00`, at most
  five minutes ahead of the service clock; otherwise `REQUEST_MALFORMED`) and record continuity
  without exemption: its `from_lane` names the state held (`null` when none is), and it comes after
  the work package's last transition row in `(at, event_id)` order; otherwise `TRANSITION_REJECTED`
  with `stale_from_lane`. No `force` or actor is exempt.
- `WriteRefusalCode` loses `WP_NOT_FOUND` (404), with its status binding in `WriteRefusal`
  (Operator ruling of 25 December 2026, "Drop it"). The service no longer reads Core's `tasks/`
  folder: a well-formed `wpId` (`WpId`) is the work package's identity, so a write for a work
  package that has no task file is recorded like any other. `TargetNotFound` now answers
  `MISSION_NOT_FOUND` only; the Mission is still located by its `meta.json` identity. **A client
  that relied on the service to refuse a mistyped work package must check the id itself.**

Examples: `WriteRefusal.illegal-transition.yaml` becomes `WriteRefusal.stale-from-lane.yaml`,
`WriteRefusal.batch-unit.yaml` names a stale unit, `WriteRefusal.events-12-log.yaml` is new,
`TransitionUnit.start-implementation.yaml` is removed with `operation`, and the transition rows of
`TransitionUnit.claim*.yaml` and `TransitionBatch.two-units.yaml` now carry a definition.

### Added

- `POST /missions/{missionId}/operational-facts` (`recordOperationalFact`): one operational fact of
  a work package, persisted like a standalone annotation. The row is checked exactly as the
  package's `OperationalFactRow` checks it, and nothing more: the service does not judge a fact and
  does not refuse record-consistency issues (a `lane_event_id` naming no lane row), which the reader
  reports. New schemas `OperationalFactRequest`, `OperationalFactRow` and `OperationalFactType`
  (pinned in `enum_pins.json`), with the examples `OperationalFactRequest.landing.yaml` and
  `OperationalFactRequest.progression-outcome.yaml`. The request is held to the strict model (the
  producer's side): an unknown member, `fact_type` or closed value is `REQUEST_MALFORMED`. The
  vocabulary is not tied to software: an admission carries `content_revision` and an opaque
  `basis.kind`; a landing carries `consolidation_id`, `content_revision`, `target` and the optional
  `target_revision` and `strategy`. `wp_id` and `lane_event_id` refuse blank and zero-width text, `at`
  is range-checked, and a structured actor's `profile_source` is null exactly when `profile` is.
- `DefinitionReference` and `EventRow.definition`: a transition row carries a non-null definition,
  with open state names and a `from_lane` that may be null (no state held). Its patterns and
  `OperationalFactRow`'s name patterns spell whitespace out and anchor the end with `(?![\s\S])`, as
  the producer contract does, so Python and Java validators agree. Example
  `TransitionUnit.referenced-first-row.yaml`.
- `WriteRefusalCode.EVENTS_12_LOG` (409), with the example
  `WriteRefusal.events-12-log.yaml`.

### Changed

- The document description, `TransitionUnit`, `EventRow.definition`, `WriteConflict` and
  `POST /missions/{missionId}/work-package-transitions`: the service is a ledger. It no longer claims
  to own the lane state machine, the guards and dependency gating; it checks the form, identity and
  location of every row, and the `at` and record continuity of every transition row, and nothing
  else.
- `REQUEST_MALFORMED` also answers a transition row without a definition, a transition row whose
  `at` is out of form or too far ahead, a definition or state names that are malformed, and an operational fact whose
  structure is not `OperationalFactRow`.
- `WriteRefusal`: `type` is present only on a `TRANSITION_REJECTED` refusal, and names
  `stale_from_lane`; `EVENTS_12_LOG` is bound to 409.
- An annotation's `delta.subtasks` statuses are open names, checked as the package checks them
  (`diary.open_state_name`, [#382](https://github.com/open-kitty/spec-kitty-events/issues/382)): a
  non-empty name with no whitespace and no non-printable character is recorded as written. The
  closed subtask vocabulary and the `skipped`/`not_applicable` aliases are gone; a status such as
  `drafted` was `REQUEST_MALFORMED` and is now recorded, and a log holding one stays writable.
- `TransitionUnit`: `force` and `reason` are recorded as written, and no row is refused because of
  them; a forced row with a null or blank `reason` is recorded (Operator ruling of 25 December
  2026; whether a forced move needs a reason is the CLI's write policy). The service already
  refused no such row; the description now says so.

### Compatibility

This is a deliberate break, not preserved compatibility. A Mission whose log holds Events 12 rows is
served by `service-v0.1.0-rc.5` (the last write service release that serves Events 12) and by no
`1.0.2-SNAPSHOT` service. A log of Events 13
rows that holds operational facts stays writable: the write fold reads the facts already in the log
tolerantly, as the package's reader does, so a fact a later producer wrote (an unknown member,
`fact_type` or closed text value) does not make the log unwritable; a fact the reader refuses still
does.

## 1.0.1-SNAPSHOT

The coordination write without a coordination worktree (spec-kitty/spec-kitty#7284, epic
spec-kitty/spec-kitty#7276; [ADR-0007](../../docs/adr/0007-write-service-commits-coordination-status-by-ref.md)).
Not yet released. `1.0.0-SNAPSHOT`
shipped inside the `service-v0.1.0-rc.1` and `rc.2`
pre-releases, so by operator ruling of 2026-11-06 it is treated like a release candidate: this
change opens `1.0.1-SNAPSHOT` instead of rewriting it, and a new `service-v*` release candidate
can carry it. The change removes enum values, so read against a released `1.0.0` it would be a
major; no `1.0.0` was ever cut. The versioning rule in [`contracts/README.md`](../README.md)
records the pre-final-release line `1.0.Z`, and `breaking_check.py` accepts `1.0.Z[-SNAPSHOT]`
with its CHANGELOG heading while no release exists (`NO_BASELINE_INITIAL_VERSION`; still not run
by a workflow, #151). A consumer pinned to `service-v0.1.0-rc.1` or `rc.2` keeps the old bundle
until it moves its pin.

Write-service cut-over readiness (#236) adds, inside the same unreleased version, an explicit
status-log repair, the implementation-evidence wire input and operator-facing wording, all needed
before spec-kitty/spec-kitty#6195 removes core's status-log writer. These additions are additive.

The window-opening record `policy_metadata.wp_window` (spec-kitty/spec-kitty-events#229) is typed in
the same unreleased version, for `service-v0.1.0-rc.3`. It documents a key the CLI already sends and
the service already relays. The service refuses no request it accepted before. The schema does narrow
the documented request type (a malformed `wp_window` now falls outside `EventRow`), inside an unreleased
snapshot; the description states the type is not to be enforced on requests, because the service must
never refuse on it (W-4).

### Added

- `EventRow.policy_metadata.wp_window`, typed by the closed `_shared` schemas `WpWindow`,
  `WpWindowGap`, `WpWindowGapReason` (`capture_failed`, `lane_branch_missing`) and `WpWindowGapCause`
  (`git_error`, `probe_error`), exactly as core's
  `kitty-specs/consolidation-window-provenance-01M6Y84D/contracts/status-event-wp-window.md` states
  `schema_version` 1. The rest of `policy_metadata` stays untyped. The service relays the value
  unchanged and never refuses, delays or retries a unit because of it, even a value outside the
  schema (contract rules W-4, W-7); it takes no lane-head reading of its own. Example
  `TransitionUnit.claim-wp-window.yaml`; both gap vocabularies are pinned in `enum_pins.json`
  (#229).
- `POST /missions/{missionId}/status-log-repairs`: an explicit, operator-invoked and locked repair,
  separate from the write path, with the closed `StatusLogRepairRequest`, `StatusLogRepairAck` and
  `StatusLogRepairAction` schemas. The actions are `none`, `completed` and `quarantined`; examples
  cover the request and all three actions, and `enum_pins.json` pins the action vocabulary
  (#236; #222).
- Optional `TransitionUnit.implementationEvidencePresent` (boolean or null): the unforced
  `in_progress` to `for_review` guard uses an explicit boolean verbatim and infers only when the
  field is absent or null. It is request-only and never persisted (#236; #224).
- `WriteOperation`: the values `transition` (core's emit pipeline, as `move-task`, `mark-status` and
  `status emit` use it), `start_implementation` and `start_review` (core's lifecycle starts, which
  carry the claim rules). A start from `planned` travels as two units of a batch (spec-kitty/spec-kitty-events#160,
  #161 and #155).
- Optional `TransitionUnit.operation`, referencing `WriteOperation`; absent means `transition`. The
  field is additive, and a client that omits it is unaffected (spec-kitty/spec-kitty-events#160, #161
  and #155).
- Example `TransitionUnit.start-implementation.yaml`, a claimed work package resumed by
  `start_implementation` with one `claimed` to `in_progress` row (spec-kitty/spec-kitty-events#160,
  #161 and #155).
- The `WriteOperation` enum pin (spec-kitty/spec-kitty-events#160, #161 and #155).
- `WriteSurface` value `coordination_ref_commit`: the service commits the appended event log
  straight onto the coordination branch named by `destinationRef`, from git objects, with a
  compare-and-swap update of the ref; no coordination worktree is read or written.
- `RequestContext`: `destinationRef` is a non-empty string whenever `writeSurface` is
  `coordination_ref_commit` (an `if`/`then` in the schema).
- Three protocol-only refusal codes: `COORDINATION_REF_MOVED` (409, the compare-and-swap lost;
  nothing written, no retry), `COORDINATION_REF_CHECKED_OUT` (409, the coordination branch is
  checked out in a worktree) and `COORDINATION_LEDGER_UNREADABLE` (500, the event log in the tree
  of the branch tip cannot be read or parsed). They are marked provisional in their descriptions
  until migration step 4 serves the surface.
- `TransitionBatch`: every unit names the same `missionDirectory`, `writeSurface` and
  `destinationRef`, since a batch is one write (one commit for `coordination_ref_commit`);
  `command-cli` refuses a mixed batch as `REQUEST_MALFORMED`.
- Examples `WriteRefusal.coordination-ref-moved.yaml` and `DurabilityAck.ref-commit.yaml`.
- `WriteRefusalReason.stale_from_lane` (`TRANSITION_REJECTED`): a unit's `from_lane` is not the
  work package's current lane, and `WriteRefusal` binds its `type` to `TRANSITION_REJECTED`. This
  is an events-side addition with no core equivalent (spec-kitty/spec-kitty-events#160, #161 and
  #155).

### Changed

- `WriteRefusalReason.workspace_context_required` records that no wire request can produce it: every
  wire door supplies or synthesises a context, while core retains its fail-closed batch-API guard
  (operator decision 2026-09-07, #946, DRIFT-3) so the vocabulary mirrors core (#236; #223).
- `WriteRefusalReason.implementation_evidence_required` names both reachable halves of the handoff
  guard: the roster supplies the subtask half and `implementationEvidencePresent: false` supplies
  the evidence half (#236; #224).
- `REQUEST_MALFORMED` includes read-back verification before append: JSON nesting beyond 256, an
  integer beyond 4300 digits, an actor object the fold cannot decode, or a unit the fold rejects;
  a batch refusal carries `instance` (#236; #231).
- `SERVICE_DRAINING` in `ServiceBusy` and `/shutdown`, together with
  [`LAUNCHER.md`](../service-launch/LAUNCHER.md), now says that a write or repair still waiting for the turn or
  Mission lock when draining begins answers 503 and writes nothing, while one holding the lock
  finishes. The 5 s drain and 10 s SIGTERM timings are unchanged (#236; #231).
- `STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED` also describes a torn tail (refused, not repaired),
  a log the write fold cannot reduce, and a failed write or sync after which the append was cut
  back (spec-kitty/spec-kitty-events#160, #161 and #155).
- `WRITE_LOCATION_UNVERIFIED` also describes a `coordination_ref_commit` refusal before migration
  step 4, ahead of any Mission lookup, and the `checkout_append` mismatches of `checkout`,
  `destinationRef` and `missionDirectory` (spec-kitty/spec-kitty-events#160, #161 and #155).
- `TRANSITION_REJECTED` carries `WriteRefusalReason.stale_from_lane` for a stale unit whose
  `from_lane` is not the work package's current lane (spec-kitty/spec-kitty-events#160, #161 and
  #155).
- `REQUEST_MALFORMED` also describes a row of the wrong kind for its position, a lane alias or
  non-canonical lane spelling, a non-finite number, and a session-time pair that cannot be
  subtracted (spec-kitty/spec-kitty-events#160, #161 and #155).
- `SERVICE_BUSY` names the 10 s budget shared by the in-process turn and the Mission lock
  (spec-kitty/spec-kitty-events#160, #161 and #155).
- `DEPENDENCIES_NOT_SATISFIED` records that a dependency is satisfied when `approved`, `done`, or
  `canceled` with operator provenance (spec-kitty/spec-kitty-events#160, #161 and #155).
- `WriteRefusalReason.dependencies_unsatisfied` records the same `approved`, `done`, or
  operator-provenanced `canceled` satisfaction rule (spec-kitty/spec-kitty-events#160, #161 and
  #155).
- `WriteRefusalReason.unknown_lane` names the persisted `Lane` vocabulary of 11 values, not the nine
  display lanes (spec-kitty/spec-kitty-events#160, #161 and #155).
- `WriteRefusalReason` records that the CLI raises the core-derived reasons as text today, and that
  the events-side `stale_from_lane` addition is provisional (spec-kitty/spec-kitty-events#160,
  #161 and #155).
- `checkout_append` names the repository root checkout only; a lane worktree is never a status
  surface (operator rulings of 2026-11-06 on spec-kitty/spec-kitty#7276).
- `RequestContext.checkout` names the caller's checkout; `missionDirectory` is, for
  `coordination_ref_commit`, the Mission directory's path in the tree of `destinationRef`.
- `DurabilityAck`: durability of a `coordination_ref_commit` means the commit's objects and the
  moved ref are synced; `statusCommit` is always the commit the ref moved to (the surface is
  served from migration step 4), and stays null for `checkout_append` until that step.
  `statusCommit` stays provisional until migration step 4 of core ADR 2026-10-22-1.
  `BatchDurabilityAck.fsyncs` counts durable writes (a synced append or a synced commit), and its
  two-unit example now names the batch's one commit.
- The operation, batch, `PlacementRefused` and `WriteConflict` descriptions name the ref write;
  `WriteRefusalCode` says the coordination write changes codes on purpose.
- `COORDINATION_BRANCH_DELETED` names the `destinationRef` of a `coordination_ref_commit`.
- The example batch `TransitionBatch.two-units.yaml` uses `coordination_ref_commit`.

### Removed

- `WriteSurface` value `coordination_transaction_append` (an append in the coordination
  worktree), replaced by `coordination_ref_commit`.
- The five refusal codes that presuppose a coordination worktree:
  `COORD_STATUS_SURFACE_DIVERGED`, `COORD_STATUS_SURFACE_UNREADABLE`,
  `BOOKKEEPING_WORKTREE_MISSING`, `FALLBACK_COORD_WORKTREE_UNRESOLVED` and
  `COORDINATION_WORKTREE_UNMATERIALIZED`. With no working tree, the committed tree is the only
  state, so divergence cannot occur and there is nothing to materialize. `WriteRefusalCode` has
  27 codes: 15 are the CLI's codes verbatim and 12 are protocol-only.

### Provisional

- `WriteOperation` is provisional: its three values are settled, but its closure is not because the
  vocabulary follows core's operation doors and a new door adds a value. Consequently the enum of
  `TransitionUnit.operation` leaves `breaking_check` coverage when provisional elements are stripped,
  but the property itself does not: it only references the provisional schema, so its presence and its
  requiredness stay compared (D11, 2026-11-10). `enum_pins.json` still guards the three values (#236; #231).
- The protocol-only codes `COORDINATION_REF_MOVED`, `COORDINATION_REF_CHECKED_OUT` and
  `COORDINATION_LEDGER_UNREADABLE` are provisional until migration step 4 serves the surface.
  As with the provisional codes of `1.0.0-SNAPSHOT`, an enum value cannot
  carry `x-provisional`, so they are marked in their descriptions only and `provisional_check.py`
  does not see them.
- `WriteRefusalReason.stale_from_lane` is a provisional events-side addition with no core
  equivalent. As with the provisional codes above, an enum value cannot carry `x-provisional`, so
  it is marked in its description only and `provisional_check.py` does not see it.
- `statusCommit` of `DurabilityAck` stays provisional until migration step 4 lands.

### Compatibility

- The protocol major stays 1: a client of the `rc.1`/`rc.2` bundle sending
  `coordination_transaction_append` gets `REQUEST_MALFORMED`, not
  `PROTOCOL_VERSION_UNSUPPORTED`. Accepted because no client transport exists yet, and
  `coordination_ref_commit`, the surface that changes, is refused until migration step 4
  (ADR-0007 D-7).
- Core is unaffected until it moves its pin (`service-v0.1.0-rc.1` today). That one tag also
  carries the read-service build, so a read-service pin bump takes this contract change too.
  Core then changes:
  - `src/specify_cli/status/write_service_protocol.py`: `WriteSurface` and the surface-by-target
    map; `WriteRefusalCode`, the status families and `PROTOCOL_ONLY_CODES` (five codes out, three
    in); `transition_unit_from` sets `destination_ref` and a tree-relative `mission_directory`
    for `coordination_ref_commit` (core ADR 2026-10-27-1 D-3 changes; core C-1 records it);
  - `tests/contract/fixtures/mission_write_refusal_parity.yaml`: five `cli` rows out, three
    `protocol` rows in;
  - `tests/contract/test_mission_write_contract.py`: the refusal-example code list gains
    `COORDINATION_REF_MOVED`; the `DurabilityAck` example lookup with `replayed=False` now
    matches two examples; the hard-coded surface list; the unit built for the coordination
    surface; the lane-worktree checkout case.

## 1.0.0-SNAPSHOT

Initial entry (#6675, ADR 2026-10-27-1). This version is not yet released: it becomes `1.0.0` in
the release commit, and per
[ADR-0003](../../docs/adr/0003-gradle-build-and-service-release-line.md) the release ships as this
module's bundle in `contract-bundles-<ver>.tar.gz` on a `service-v*` release; the standalone
`contract-mission-write-v1.0.0` tag line is retired. `breaking_check.py` resolves
baselines only from that retired tag line, so it has no baseline and reports
`NO_BASELINE_INITIAL_VERSION`; no workflow runs it yet (#151).

### Added

- The bearer security scheme `writeToken`, required by every operation (the token is the one in
  the endpoint file of the git common dir).
- `GET /handshake`: the protocol majors the service speaks, its version, its instance id and the
  identity of the clone it serves (`Handshake`). It needs no protocol header.
- `GET /health`: `ready` or `draining`, and the instance id (`Health`, `HealthStatus`). Like the
  handshake it needs no protocol header.
- `POST /missions/{missionId}/work-package-transitions`: one transition unit (`TransitionUnit`:
  the rows in order, the request context) acknowledged after one synced write (`DurabilityAck`).
- `POST /missions/{missionId}/work-package-transitions/batch`: up to 64 units in one write and
  one `fsync`, all or nothing (`TransitionBatch`, `BatchDurabilityAck`).
- `POST /missions/{missionId}/inner-state-annotations`: one standalone annotation
  (`AnnotationRequest`).
- `POST /shutdown`: drain and exit.
- The header parameter `Spec-Kitty-Write-Protocol` (`ProtocolVersion`), required by every
  operation except `handshake` and `health`.
- `EventRow`: the row shape is the spec-kitty-events envelope (spec-kitty/spec-kitty-events#92),
  referenced, not redefined; only `event_id` is required here.
- `RequestContext` and `WriteSurface`: the actor, the caller's checkout and the resolved write
  location the service verifies.
- `WriteRefusal`, `WriteRefusalCode` (29 codes; 20 are the CLI's codes verbatim and 9 are
  protocol-only) and `WriteRefusalReason` (15 guard reasons as URNs, each bound to its code), with
  one response per status family. A refused batch names the failing unit in `instance`.
- [`LAUNCHER.md`](../service-launch/LAUNCHER.md): the launcher contract, the process lifecycle around this API
  (start with `serve --git-common-dir`, the single-instance lock, the three-part readiness check,
  stop through `/shutdown` with a `SIGTERM` fallback). The operator accepted it on 2026-10-29; it is
  recorded here at the cutover (spec-kitty/spec-kitty-events#147). Prose only: the bundle is unchanged.

### Changed

- `POST /shutdown` and the `draining` value of `HealthStatus` are settled, no longer provisional:
  `command-cli` implements them (spec-kitty/spec-kitty-events#156; operator rulings of
  2026-10-31). The operation's `x-provisional` and the schema's are removed; the shapes are
  unchanged.
- `HealthStatus` names `SERVICE_DRAINING` (503, no Retry-After) as the refusal of a write while
  draining; it said `SERVICE_BUSY`, which contradicted `WriteRefusalCode` and `ServiceBusy`.
- [`LAUNCHER.md`](../service-launch/LAUNCHER.md): "Stop" is no longer provisional; the paths are under
  `/api/v1` (core's client follows in spec-kitty/spec-kitty#6910); the idle timeout defaults to
  1800 s; the service logs to stdout and stderr, which the launcher redirects into
  `service.log`. Prose only: the bundle changes only by the removed markers and texts.

### Removed

- Nothing yet.

### Provisional

- `statusCommit` and `replayed` of `DurabilityAck`: when the status commit joins the unit, and
  idempotent retry.
- `WriteRefusalReason`: the guard reason vocabulary and its carriage in `type`.
- The protocol-only codes `EVENT_ID_CONFLICT`, `SERVICE_BUSY`, `REQUEST_TOO_LARGE` and
  `WRITE_LOCATION_UNVERIFIED` are provisional (`SERVICE_DRAINING` was settled with `/shutdown`). An enum value cannot carry
  `x-provisional`, so they are marked in their descriptions only, and `provisional_check.py` does not
  see them: removing one of them later is a breaking change.
- Every provisional element is settled before the first release (`1.0.0`): after it, a change to
  a closed response is a major version.
