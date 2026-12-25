# Executive summary

**Bottom line.** Events still carries a large body of code, tests and guidance written for the hosted SaaS product, its per-team Zeitgeist relay and Team Kitty. Core has removed its own side (#6164, #8576), and Team Kitty / Multiplayer Mode is retired. Seven Python modules, about 4,100 lines, exist only to serve that hosted world. Core uses exactly one thing from them: a single number, `ZEITGEIST_ATTRS_MAX_BYTES`. The hosted text that does the most harm is not code. It is governance: the Events charter still binds every payload change to a contract file in the dead `spec-kitty-saas` repository, and the 13.0.0 compatibility notes still tell Core to update that contract before it writes new rows. Nothing here changes what the Java services do at runtime: their code holds no hosted concept.

| Measure (Events `main` at d82c9175) | Value |
|---|---|
| Python modules that exist only for the hosted product | 7 (4,113 lines) |
| Of those, symbols Core imports | 1 constant (`ZEITGEIST_ATTRS_MAX_BYTES`) |
| Packaged Zeitgeist codec fixtures | 78 |
| Open issues and PRs (all) | 83 (1 PR) |
| Open issues that assume a hosted consumer | 3 (#43, #57, #259) |
| Files the in-flight #402 branch touches | 253, of which 23 are Zeitgeist codec files |

**What happened.**

1. **The hosted side left Core but not Events.** The Zeitgeist codec (`zeitgeist_attrs`), live-work and harness observation, coordination messages, Ops-invocation timeline events, connector provisioning and the multiplayer collaboration identities all remain, with their schemas, fixtures and count gates. Core imports none of them except one constant.
2. **Governance still points at the dead repository.** The charter's "Central CLI-SaaS API Contract" section, ADR 0001, `COMPATIBILITY.md` (which lists `spec-kitty-saas` as a supported consumer) and the 13.0.0 migration notes all route payload changes through `spec-kitty-saas/contracts/cli-saas-current-api.yaml`.
3. **The 13.0.0 notes contradict themselves.** `COMPATIBILITY.md:782` quotes the Operator: "The SaaS system is gone and will not be maintained any longer." Lines 621 and 625–628 of the same release section still require SaaS to read with 13 and the CLI↔SaaS contract to represent the new payloads.
4. **Current docs present the relay and the SaaS journal as live consumers.** The README, the system-context and durability pages, the glossary and the event-family pages describe Zeitgeist, the SaaS journal and the Team Kitty dossier as readers to design for.
5. **Active 13.0.0 work is still extending the codec.** The #402 branch adds Mission-level `definition` fields to `zeitgeist_attrs.UNBROADCAST_FIELDS` and edits 23 codec files. This is an observation, not a judgement of that branch's scope.

**Still open.** The relay codec cannot be deleted while Core imports its constant; see Open risks.

**What we need from leadership.**

- **Retire the charter's CLI-SaaS contract rule before 13.0.0 ships**, because the 13.0.0 notes repeat it and contradict the Operator's own ruling in the same section.
- **Decide whether 13.0.0 ships the Zeitgeist codec and the other hosted-only modules**, because #402 is extending the codec right now and the 13.0.0 wheel packages its 78 fixtures.
- **Choose the order of the Core and Events changes**, because Core must stop importing `ZEITGEIST_ATTRS_MAX_BYTES` (or Events must keep the constant) before the module can go.

# Part A. Code

Observed at Events `main` d82c9175. Core is open-kitty/spec-kitty `main` after #8576. A symbol counts as used by Core when Core's `src/` imports it.

## A1. Modules that exist only for the hosted product

| Module | Lines | What it is | Core use | Class | Recommendation |
|---|---|---|---|---|---|
| `zeitgeist_attrs.py` | 1,430 | Codec for each team's Zeitgeist relay (`to_/from_zeitgeist_attrs`, `VolatileMoment`, `VOLATILE_EVENT_TYPES`) | One constant, `ZEITGEIST_ATTRS_MAX_BYTES` (`lifecycle_events.py:620`) | Residue, except the constant | Retire; move or inline the constant first |
| `coordination_message.py` | 499 | Volatile relay chat frames; forbids `team_id`, `token` "server-derived at the relay" | None | Residue | Retire |
| `ops_invocation.py` | 222 | Ops events "on the same Team Kitty timeline"; docstring says no CLI emitter, no SaaS view | None | Residue | Retire |
| `harness_observation.py` | 267 | Harness presence for the Zeitgeist ingress | None (reachable through `strict.SUPPORT_MATRIX`) | Residue | Retire with its support-matrix rows |
| `work_observation.py` | 1,262 | Live-work events for "SaaS durable ingestion saas#1814, relay fan-out zeitgeist#304" | None | Residue | Retire |
| `work_replay.py` | 218 | Replay for "saas#1814 ingestion, saas#1816 projections" | None | Residue | Retire |
| `connector.py` | 215 | Connector provisioning with `endpoint_url` and `credentials_ref`; never says SaaS | None | Residue (interpretation: hosted integration provisioning) | Retire, after a check that no ledger holds these rows |

## A2. Hosted-shaped parts of modules that stay live

- **`collaboration.py`.** `ParticipantExternalRefs.teamspace_member_id` and `slack_team_id` (63–80), "SaaS-minted" `participant_id` and "SaaS-issued" `session_id` (83–94), `AuthPrincipalBinding` (100–112), `SessionLinkedPayload.link_type: Literal["cli_to_saas", "saas_to_cli"]` (296) and 14 multiplayer presence event types. Core imports nothing from the module. `ParticipantIdentity` is still the element type of two decision-point payloads, which Core builds with empty participant lists. *Residue for the event types and auth fields; unclear for `ParticipantIdentity`. Reconcile: drop the presence types, keep a neutral participant identity only if decisions need it.*
- **`decision_moment.py` / `decisionpoint.py`.** `TeamspaceRef` "Slack-connected teamspace" (96–102), `ThreadRef.slack_team_id` (119) and `DecisionPointWidenedPayload` (196–217). Core imports only `OriginFlow`, `OriginSurface` and `TerminalOutcome`, and preserves historical `DecisionPointWidened` rows as a string (`lifecycle_events.py:146`). *Unclear: no producer left, but Core deliberately keeps old rows. Reconcile with Core before retiring.*
- **`strict.py`.** The `durability` column ("journal", "volatile", "durable") of `SUPPORT_MATRIX` (187, 222–235, 272–277) cites saas#1814 and zeitgeist#304. Nothing in Events or Core reads the column. *Residue data; retire with the modules above.*
- **`conformance/validators.py:270–281`.** Seven "SaaS-bound" event types whose producer was Core's deleted `sync/emitter.py`. *Residue for production; unclear only for validating old journals.*
- **`mission_next.py:93–95`.** Optional `mission_id`/`mission_slug` fields kept because the removed sync emitter injected them. The module is live (Core `engine.py:27`). *Reconcile: keep the fields only if old journals need them, and reword the reason.*

## A3. Prose inside live modules

About 14 sites in 11 files carry hosted wording only: `__init__.py:1–48` ("canonical TeamSpace event vocabulary", the Team Kitty repo dossier), `models.py:65–71` and `conformance/timestamp_semantics.py:4–14` ("SaaS ingestion … sync drains"), `diary.py:5, 14, 263, 347`, `status.py:241, 250`, `lifecycle.py:206, 354`, `validation_errors.py:76–77`, `forbidden_keys.py:24, 40, 49`, `project_lifecycle.py:4`, and the generated schema descriptions (`teamspace_ref`, `participant_identity`). *Reword at the source; the schema pages regenerate from it.*

## A4. Java, service, contracts and packaging

- **The Java and service code under `src/main` holds no hosted concept.** Every "drain" there is the write service's own graceful shutdown (`SERVICE_DRAINING`, `/api/v1/shutdown`), and every token is the local loopback write token. Both are live and unrelated.
- **Contracts prose.** `contracts/README.md:154–201` ("Teamspace Projection Inputs", "SaaS-specific states"), `contracts/coordination-message.md` (whole file), `contracts/durable-work-observation.md:6–35, 169–178` and the TeamSpace-ingress half of `contracts/versioning-and-compatibility.md:98–113`. Neither service reads these files. *Residue; retire with their modules.*
- **Packaging.** `pyproject.toml:104–106` ships the 78 `zeitgeist_attrs` fixtures in the wheel. `scripts/schema_pages_map.json:159` publishes the `teamspace_ref` schema page. `site/astro.config.mjs:18` and `site/src/pages/llms.txt.ts:7` describe the package as "The canonical TeamSpace event vocabulary". *Residue; these change what 13.0.0 ships and publishes.*
- **No cross-repo gate reads `spec-kitty-saas`.** CI uses only `github.token`, `GITHUB_TOKEN` and `SONAR_TOKEN`, and the only cross-repo checkout is Core for the lock-interop peer.

## A5. Live, not residue

`project_uuid` is live. Core mints it locally (`identity/project.py`, `generate_project_uuid()` returns `uuid4()`); the SaaS never assigned it. The Java `Upcaster` maps it too. *Retain.*

# Part B. Tests and gates

28 test files have real findings (26 Python, 2 Java). Thirteen hold gates that would block a removal.

## B1. Gates that keep hosted concepts in place

| Gate | What it pins | Blocks removal of |
|---|---|---|
| `tests/test_zeitgeist_attrs_conformance.py:153–157, 218, 239` | Exactly 78 codec fixtures; a manifest guard ("zeitgeist_attrs codec fixtures vanished") | The codec and its fixtures |
| `tests/unit/test_zeitgeist_attrs.py` (107 tests; :1011) | Bounds "match the zeitgeist frame contract" | The codec |
| `tests/test_support_matrix.py:123, 152, 355, 424, 457` | 55 rows (16 volatile, 25 durable WorkObservation) and their consumers saas#1814 and zeitgeist#304 | Every hosted support-matrix row |
| `tests/unit/test_strict.py:126` | `STRICT_EVENT_TYPES` has exactly 26 members, including `HarnessObservation` and `WorkObservation` | The observation modules |
| `tests/test_producer_contract.py:109, 238, 471` | Exactly 37 producer types, including `harness.observed.v1` and `work.observed.v1` | The observation modules |
| `tests/integration/test_schema_drift.py:19, 98` | Generated schemas match the models; the widening schema must exist | Any model, until the schemas are regenerated |
| `tests/test_harness_observation_conformance.py:28`, `tests/test_connector_conformance.py` | Exactly 11 and 10 fixtures | Harness and connector modules |
| `conformance/test_pyargs_entrypoint.py:82–92, 131–147` (packaged) | The codec category is excluded and guarded in the shipped conformance suite | The codec |

These gates are doing their job: they make a removal explicit. They are not reasons to keep the code.

## B2. Tests that only exercise residue

`tests/unit/test_coordination_message.py:304–378`, `tests/unit/test_status_definition_reference.py:107` (a status payload through the codec), `tests/unit/test_collaboration_*.py` (auth principal, teamspace member, `cli_to_saas` link types), `tests/unit/test_work_observation.py` and `test_work_replay.py` (fixture data names `spec-kitty-saas` and `spec-kitty-zeitgeist`), `tests/unit/test_harness_observation.py:420–445` ("zeitgeist FIELD_MAX") and `tests/unit/test_connector.py`. *Residue; they go with their modules.*

`tests/test_zeitgeist_forbidden_keys_drill.py:56` compares constants against a sibling checkout of the retired relay repository and skips when it is absent, so in practice it never runs. *Retire.*

## B3. Java tests

`ReadOnlyFlowTest.java:76–99` and `FilesystemMissionEventSourceAllowlistFlowTest.java:183–200` prove that the read service gives byte-identical answers whether the old `[hosted] drain` key is true, false or absent, and never reads the personal `config.toml`. *Unclear. The hosted key is residue, but "the personal config is never read" is a guarantee worth keeping. Reconcile: keep the assertion, drop the hosted key from the fixture.*

## B4. Comment-only mentions

`tests/unit/test_validation_errors_codes.py:6`, `tests/unit/test_lifecycle.py:449, 653`, `tests/unit/test_project_lifecycle.py:55`, `tests/integration/test_quickstart.py:269, 309`, and provenance slugs naming `teamspace-event-contract-foundation`. The tests are live; only the wording is residue. *Reword when touched.*

# Part C. Documentation

## C1. Governance (current, binding)

- **Charter, `.kittify/charter/charter.md:60–64`, "Central CLI-SaaS API Contract".** It binds every payload change that "crosses the live CLI↔SaaS boundary" to `../spec-kitty-saas/contracts/cli-saas-current-api.yaml`. Lines 21 and 45 set performance targets for "SaaS event volumes", and line 71 says "CLI and SaaS consume this package". *Retire the section; reword the rest.* The boundary rule at line 69 ("must not depend on `spec-kitty-saas`") is harmless.
- **`COMPATIBILITY.md:20–24`** names `spec-kitty-saas` as a consumer the policy serves. Lines 2556–2640 and 2714–2780 are standing policy on TeamSpace ingress and on `spec-kitty-saas` emitting canonical envelopes. *Reword: drop `spec-kitty-saas`; mark the ingress policy as historical.*
- **ADR 0001 (CloudEvents envelope, Accepted, active).** Lines 199–205 and 233 name `spec-kitty-saas` ingestion and the charter's CLI-SaaS rule; line 358 asks whether SaaS ingress keeps the old shape. *Reconcile: add an amendment that records the SaaS reader as retired.*

## C2. Current guidance that presents hosted consumers as live

| Page | What it says | Recommendation |
|---|---|---|
| `README.md:17, 30–42, 56, 208` | Team Kitty dossier and SaaS ingress as consumers (diagram nodes too) | Reword; remove the nodes |
| `docs/README.md:20–21`, `docs/context/README.md:28–61` | Team Kitty as "the gateway and the paid, team-facing surfaces"; SaaS ingress nodes | Reword |
| `docs/context/system-context.md` | Built around the Zeitgeist relay and the SaaS durable journal | Rewrite or retire |
| `docs/architecture/durability-and-relay.md` | The whole page: transports "Zeitgeist relay" and "SaaS durable journal" | Rewrite or retire, matching the codec decision |
| `docs/glossary/README.md:85–87` | A "Zeitgeist relay" entry | Retire the entry |
| `docs/api/*` (strict profile, envelope, python package, ledger write contract) | The strict profile gates "the durable journal and TeamSpace ingress" | Reword to "the durable journal" |
| `docs/events/*` (mission lifecycle, runtime observation, collaboration, work and status) | "Consumed by the SaaS journal"; projection onto the "volatile Zeitgeist relay" | Reword |
| `docs/architecture/cloudevents-envelope.md:44, 577, 592–594` | Mirrors ADR 0001 ("saas rejects shape A") | Reconcile with ADR 0001 |

`docs/architecture/services/event-ledger-writers-and-readers.md` already says "nothing hosted lives in open-core". *Retain.*

## C3. Historical records

About 90 hits in released `CHANGELOG.md` sections, released `COMPATIBILITY.md` sections, dated changelog pages, `kitty-specs/` (41 Missions, about 12 heavy; none in flight on hosted work) and `kitty-ops/` (finished CloudEvents reviews). *Retain as history.* Three Missions are unclosed but stale: `canonical-producer-contracts-legacy-envelope-01KS7JM3`, `wpstatuschanged-backward-transition-contract-01KRV7SC` and `014-mission-contract-cutover`. Their hosted motivation is gone.

# Part D. Issues, pull requests and branches

| Ref | Title | What assumes a hosted consumer | Recommendation |
|---|---|---|---|
| #43 | 6.2.0: publish the `WPResolvedBindingChanged` contract | "Define and test the observable SaaS outcome … link the ingestion/projection work" | Reconcile: restate without a SaaS outcome, or close |
| #57 | [squad] MINOR findings on PR #56 (durable live-work contracts) | Findings on the live-work contracts (`work_observation`) | Close with the module's retirement |
| #259 | [squad] MINOR findings on PR #257 | Refers to "the central CLI↔SaaS contract" (its companion #258 is closed) | Drop that item |

Of the 83 open items, one is a pull request (#415, a security-position pointer) and it does not touch these concepts. The other open hits (#169, #171, #341, #376) are false positives: an "open-core only, no hosted surface" note, the service's shutdown drain, hosted CI runners and a relayed message.

Two old remote branches carry hosted vocabulary and look abandoned: `refactor/team-kitty-terminology` (last commit 2026-08-02, "make Team Kitty workspace vocabulary canonical") and `repair/teamspace-mission-state-history` (2026-05-11). *Retire both branches.*

# Part E. The 13.0.0 release and work in flight

**Already at 13.0.0.** `pyproject.toml:3`, `java/build.gradle.kts:16` and `src/spec_kitty_events/__init__.py:74` say 13.0.0, while `CHANGELOG.md` has an empty `[Unreleased]` and no 13.0.0 section yet. The 13.0.0 notes live in `COMPATIBILITY.md` and in `docs/changelog/unreleased/` fragments.

**Hosted text in what 13.0.0 ships, for the lander to decide:**

- `COMPATIBILITY.md:621` and `:625–628` require SaaS readers on 13 and the CLI↔SaaS contract update. They contradict the Operator quote at `:782` in the same section. *Remove.*
- `COMPATIBILITY.md:921–980` repeats that "the SaaS … was not checked" as a consumer, and `:109` and `:286` speak of Zeitgeist attrs and strict ingress. *Reword to "SaaS retired; not applicable".*
- The fragment `docs/changelog/unreleased/397-factual-reducers.md:5` treats SaaS as a possible consumer. *Reword.* The fragment `394-remove-validate-transition.md:5` already records SaaS as shut down. *Retain.*
- The wheel packages the 78 codec fixtures (`pyproject.toml:104–106`), and the docs site publishes the TeamSpace description and the `teamspace_ref` schema page.

**Overlap with sessions in flight.**

- **#402** (Mission-level rows) touches 253 files, including `COMPATIBILITY.md`, `zeitgeist_attrs.py` (it adds `definition` to `UNBROADCAST_FIELDS` for seven event types) and 21 codec fixtures. Any codec retirement collides with this branch; a decision on the codec should reach #402 before it lands.
- **#418** (ledgers by `mission_id`) and **#411** (read service fields) are open issues. No remote branch carries their numbers, so their file overlap could not be checked from here.
- None of this report's recommendations has been acted on; this Op changed nothing in code, tests or docs.

# Open risks

| Risk | Why it matters | Issue | Owner |
|---|---|---|---|
| 13.0.0 ships notes that tell Core to update a SaaS contract | A release note contradicts the Operator's ruling in the same section; an agent following it would chase a dead repository | none filed | Events lander |
| Deleting `zeitgeist_attrs` breaks Core | Core imports `ZEITGEIST_ATTRS_MAX_BYTES` at `lifecycle_events.py:620` to cap the actor email | none filed | Core and Events, in order |
| #402 extends the codec while its retirement is open | Work in flight may be spent on a module the Operator retires | #402 | Events implementer for #402 |
| The charter binds every payload change to `spec-kitty-saas` | Agents that read the charter first are told to update a contract that no one maintains | none filed | the Operator |
| Hosted-only modules ship in the 13.0.0 wheel | Consumers read 4,113 lines of API that no maintained system produces or consumes as current | none filed | the Operator |

# Appendix: method, sources and caveats

**Method.** Read-only. Events `open-kitty/spec-kitty-events` `main` at d82c9175, read through a shallow clone; Core `open-kitty/spec-kitty` `main` after #8576 (e1ff192f) for consumer checks. Four parallel read-only surveys (Python `src/`; Java, service, contracts and packaging; tests; docs) each searched case-insensitively for saas, hosted, zeitgeist, teamspace, team kitty, multiplayer, event-router, tenant, drain, ingress, ingestion, relay, auth and token, and read every hit in context. I spot-checked the load-bearing claims at the source: the charter section, the 13.0.0 compatibility lines, the module line counts, the packaged fixtures, Core's import and the #402 diff. Open issues and PRs come from the GitHub API on 2026-12-25; the counts come from a script over the saved results. The Op is `01MAQNP2S30ENE6NPX52THWQ5S`.

**Definitions.**

- *Live*: a maintained consumer (Core, Charter, or the Events services) uses it.
- *Residue*: no maintained consumer uses it.
- *Unclear*: the evidence does not settle it.
- *Core use*: an import in Core's `src/`. A string or a comment does not count.

**Data files** (kept beside the report; not committed): `facts.txt` (line counts, fixture count, open-item counts, #402 overlap), `open-items.json` and `open-items-hits.json` (open issues and PRs and the keyword hits), `branch-402-files.txt` (files the #402 branch touches).

**Caveats.**

- Charter, the Charter provider, was not available locally, so Charter's use of these modules is unverified. No other local open-kitty repository imports `spec_kitty_events`.
- Live journals were not inspected, so it is unknown whether any project's ledger holds connector, collaboration or widened rows. That decides whether old rows must still validate.
- The #418 and #411 branches could not be found by name, so their overlap is unchecked.
- Line numbers are for d82c9175; work landing on `main` will shift them.
- Classifications rest on consumer searches in Core. A consumer outside the repositories searched would change a residue verdict.

**Side finding in Core.** `src/specify_cli/cli/commands/agent/tasks_finalize.py:616` calls `_tasks.emit_error_logged(...)` inside `contextlib.suppress(Exception)`, but no `emit_error_logged` exists in Core. The call fails silently on every `finalize-tasks` error. It is residue of the removed SaaS emitter.
