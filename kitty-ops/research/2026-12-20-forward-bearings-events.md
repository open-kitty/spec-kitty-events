# Operation Forward Bearings: spec-kitty-events recommendations (2026-12-20)

This is a research record of Op `01MA96SWF9561WNK63X0GS9ZEP` (`architect-alphonso`, through
`spec-kitty dispatch`, RC9), commissioned by dispatcher Op `01MA96N88CATPBWYS4QZTM3R8W`.
It changes nothing. It recommends, and no issue, label, milestone or PR was touched.
The evidence below is as of `main` `7ed7ce4`, Wayfinder `main` `01ab24c` (plus draft #97 at
`pull/97/head`) and open-packs `89c55035`.

**Headline.** No substantial intervention is needed on the services or the Event Horizon
set. The package line that Core 4.0.0 consumes is real, but parts of its release assurance
are unqualified, and two Operator decisions about that line are pending.

## Recommendations

### 1. Qualify the released package as consumers get it: install the wheel, run the packaged conformance gate, audit it for vulnerabilities

- **Need.** Core 4.0.0 consumes this repository only as a library. Core `main`
  (`4.0.0rc10`, `pyproject.toml` L81) pins `spec-kitty-events>=12.0.0,<13` from the release
  index. Three gaps leave that journey unqualified:
  - **No conformance run on any PR.** `CLAUDE.md` calls `uv run pytest --pyargs
    spec_kitty_events.conformance` the conformance gate for "every PR", but no workflow
    runs it (`grep pyargs .github/ Makefile` finds nothing).
  - **The released wheel is never installed.** `acceptance.yml` builds a wheel and
    `publish-release.yml` builds, checksums and publishes one. Neither installs it, so
    nothing tests the artifact that consumers receive.
  - **No vulnerability audit.** The Operator ruled on 18 Dec that this repository owns the
    vulnerability auditing of its releases (#356), because Core's `pip-audit` now skips
    Events. No scan exists.
- **Also open.** `README.md` L145-147 installs a `v13.0.0` wheel that does not exist.
- **Outcome.** One job that builds the wheel, installs it in a clean environment and runs
  the packaged conformance suite, on PRs touching `src/` and at `v*` release. It is paired
  with the #356 scan of the package's dependency set. With both in place, the stated gate
  is enforced and the artifact consumers receive is the one tested. Fix the README line.
- **Rationale.**
  - Wayfinder ADR-0011/A3 keeps the existing use of the Events library for Core 4.0.0.
    That use is the only consumer journey that matters for 4.0.0.
  - ADR-0006 D1 leaves Events its envelope and delivery guarantees. The packaged
    conformance suite is how consumers verify them.
  - This qualifies an existing journey. It adds no new 4.0.0 prerequisite.
- **Evidence.**
  - `.github/workflows/acceptance.yml` and `publish-release.yml`.
  - #356, #339; `README.md` L145-155; release `v12.0.0` assets.
  - Release index `open-kitty.github.io/spec-kitty/simple/spec-kitty-events/` serves only
    `12.0.0`.
- **Dependencies.**
  - #356, #151 (contract-tooling CI; `breaking_check` runs nowhere), #253/#314 (release
    checks).
  - Core: the release index and the Core hash lock are Core's (spec-kitty#8319).
- **If deferred.** A packaging regression, for example a missing schema or fixture file in
  the wheel, ships unseen to Core's 4.0.0 line. A known-vulnerable dependency also goes
  unflagged, against an Operator ruling.
- **Mode, timing.** Implementation. Immediate. It is small, and the scan's tool choice
  belongs to the implementer.

### 2. Decide which Events line Core 4.0.0 stays on, and whether that line gets a fix path

- **Need.**
  - `main` declares `13.0.0` (#331, a breaking change to unforced review rejection) and is
    untagged. Core 4.0.0 is on `12.x`.
  - `main` has moved to 13, so a `12.0.x` fix has no release path today. Only
    `release/events-4.0.0`, a stale April branch, exists.
  - The question is already recorded on #331 (comment of 2026-12-19). Wayfinder's Event
    Horizon questions reopen only "when Core adopts Events 13".
- **Outcome.** The Operator states, with Core, that the 12.x line is Core 4.0.0's line.
  They also decide whether a fix on 12.x is cut from a `release/12.x` branch or whether
  12.x takes no fixes.
- **Rationale.** Under A3, 4.0.0 needs nothing new from Events. Moving Core to 13 would
  pull Event Horizon lifecycle semantics into 4.0.0 by implication, which the commission
  forbids. A defined fix path keeps the decision to stay on 12.x cheap.
- **Evidence.**
  - `pyproject.toml` L3, `COMPATIBILITY.md` L135-160.
  - Core `pyproject.toml` L70-81, 285-290 (raw `main`).
  - #331 and its 19 Dec comment.
  - Wayfinder `docs/plans/open-decisions.md` L542-586.
- **Dependencies.** Core #8319 and the Core release owner. The Captain's 18 Dec "keep
  forcing" interim arrangement.
- **If deferred.** A defect found in 12.x during 4.0.0 stabilisation forces one of two
  choices. Either Core takes a breaking 13.0.0, or Events improvises a branch under time
  pressure.
- **Mode, timing.** Operator decision, plus qualification if a branch is chosen.
  Immediate decision. Implementation only if the ruling asks for it.

### 3. Services: settle housekeeping on current evidence, and put the line's standing to the Architect

- **Need.**
  - #337 (P0) still says the required `service-gate` "cannot pass". On `main` HEAD it is
    green: `lock-interop` passes on linux, macos and windows, and so do the natives. The
    macOS natives were dropped (#352/#353, ADR-0009) and the jar journey was qualified
    (#359/#360). What remains open is #296 (Maven Central 429s).
  - Separately, the line's cost does not match its consumer base:
    - about 64k LOC in `service/` and 26k in `contracts/`, against 23k in `src/`;
    - an 859-line `service.yml` and a required check;
    - rc.1 to rc.5 with no confirmed production consumer;
    - the write epic #163 frozen;
    - Core pins the read service for CI only (`docs/architecture/services/read-write-split.md` L54).
- **Outcome.**
  - (a) Refresh #337 with the current evidence, then close it or narrow it to #296. Fix
    #296's root cause: the Clear Bearings Op `01MA79BW` recommended an `--info` diagnosis
    before adding a mirror.
  - (b) Ask the Architect, in Wayfinder, what standing the read and write services hold
    until successor work begins:
    - keep releasing rcs;
    - keep the code and the JVM-journey qualification but pause the `service-v*` cadence;
    - or something else.
- **Rationale.**
  - A3 makes Events services integration successor work.
  - The Wayfinder 19 Dec direction retains "qualification of the supported JVM consumer
    journey" while asking to "reconsider the necessity and frequency of release gating".
  - Nothing yet licenses retiring or demoting the gate. ADR-0010 is Accepted, ADR-0011 §6
    does not prohibit JAR distribution, and Events ADR-0002 holds. Demoting a passing
    required check would be enforcement change without a need.
- **Evidence.**
  - Check runs on `7ed7ce4`; `.github/workflows/service.yml`.
  - #337, #296, #163-#167, #157/#169/#227/#228.
  - Wayfinder `docs/context/architect-direction-2026-12-19-jlink-and-events-gating.md`
    L55-78.
  - Unmerged evidence branch `op/337-ci-signal-assessment` (`957e9944`).
- **Dependencies.** Wayfinder ADR-0010 Q1/Q5 (what "qualified" means; whether macOS gates
  a release); the pending Events gating analysis that the 19 Dec direction names.
- **If deferred.** (a) A P0 that is not true distorts the tracker, and 429s keep
  producing red PRs that need an admin bypass. (b) Maintenance continues at the current
  rate on a line with no consumer, but nothing breaks.
- **Mode, timing.** (a) housekeeping, immediate. (b) investigation and an Architect
  question, subsequent, deliberately not blocking anything.

### 4. Hold the Event Horizon and lifecycle work deferred as ruled; no new work

- **Need.** None now. The Architect's 18/19 Dec direction is "no new work" until Core
  adopts Events 13. It covers #72, #300, #316 and the parity issues #320/#321. Transition
  legality in Events is "intended for retirement": Wayfinder disposition 2026-12-17 L65,
  and ADR-0008 §8 freeze (Proposed).
- **Outcome.** Nothing is built. When ADR-0008 is accepted, or Core adopts 13, run one
  classification pass of the open lifecycle issues against ADR-0008 §8. Do it then, not
  issue by issue.
- **Evidence to carry into that pass, not acted on now.**
  - #300 (ordering by the `at` string) falls under "ordering", a record-level duty that
    ADR-0008 §3 leaves with Events. It is not a lifecycle-semantics duty.
  - Core's emitter writes UTC (`now_utc_iso()`, RC9 `status/emit.py`). Even so, mixing
    `Z` and `+00:00` spellings within one second can misorder in a string sort. This is
    reasoned and has not been tested.
- **Mode, timing.** Deliberately deferred.

### 5. Reconcile the charter with decisions already taken (#273)

- **Need.** `.kittify/charter/charter.md` feeds every governed agent through
  `spec-kitty charter context`. It still:
  - binds a `../spec-kitty-saas` CLI-SaaS contract (L6-10, L60-64), although the Operator
    said on 18 Dec there is "no server-side SaaS read or ingestion planned";
  - promises per-OS natives, which ADR-0009 drops for macOS;
  - cites `PROGRAM.md` exceptions that open-kitty sessions cannot read;
  - carries `pr_approvals: 1`, which contradicts the approval process as `CLAUDE.md` states
    it.

  The git-SHA test-pin exception still backs `service/core-pin.json` and stays.
- **Outcome.** The Operator rules on the SaaS clause, which #258 put to them. The charter
  is then regenerated once.
- **If deferred.** Governed sessions receive guidance that contradicts the rulings. Low
  harm per session, recurring.
- **Mode, timing.** Governance qualification (an Operator ruling). Subsequent, P3.

## Capabilities to preserve

| Capability | Classification |
|---|---|
| Envelope, schemas, payload contracts, packaged conformance fixtures, record integrity, attribution, ordering, continuity | **Stays** (ADR-0006 D1, ADR-0008 §3, Wayfinder `observed-implementation.md` L133-135) |
| Python transition legality (`validate_transition`, lane tables) and Java lifts | **Stays for now, implementation goes**: retirement after ADR-0008 acceptance; the legality *meaning* moves to operational coordination (Core) and lifecycle definitions to Charter/Open Packs |
| `diary.reduce` interim correction (#331) | **Stays, needs qualification**: interim, "not evidence that Events owns transition legality"; the Java folds are to receive the equivalent removal |
| Read and write services, `service-v*` line | **Stays, standing needs an Architect ruling**: successor work (A3); Core integration later |
| JVM consumer journey qualification (locking, replay, shutdown) | **Stays, needs qualification**: what "qualified" means is ADR-0010 Q1 |
| macOS natives | **Disappeared** (ADR-0009); natives stay optional per Wayfinder ADR-0010 |
| Write-side domain refusals | **Moves elsewhere** (coordination), per Wayfinder open-decisions L1831-1836 |
| Release provenance, `SHA256SUMS`, attestation, protection audit | **Stays**; #356 adds auditing |

## Cross-repository dependencies

- **Core.**
  - #8319 and the release index (owned by Core's `build_simple_index.py`).
  - The decision on Events 13 adoption, and the "keep forcing" interim arrangement.
  - Core's CI pin of the read service, `service-v0.1.0` in Core's `pins/`, judged against
    A3: "no pin without consumer need".
  - Core's own install route for RC9: F-25 in Wayfinder draft #97, and open-packs'
    "RC9 accommodation". Not Events' to fix.
- **Wayfinder.**
  - Acceptance of ADR-0008 (Architect).
  - ADR-0010 Q1/Q5.
  - "Who describes the Events contract" (open-decisions L1215-1255).
  - The Events gating analysis named on 19 Dec.
  - Open Reach (#97) already rules out an Events MCP. Do not duplicate it; #227 waits on
    it.
- **Charter/Open Packs.** Lifecycle definitions that receive the legality meaning.

## Questions for the Architect and the Operator

1. **Operator.** Is 12.x Core 4.0.0's Events line, and does it get a fix branch
   (recommendation 2)?
2. **Architect.** What is the standing of the read and write services until successor
   work starts: keep the rc cadence, or pause it while keeping qualification
   (recommendation 3b)?
3. **Architect.** Is ADR-0008 to be accepted, and with it the scope of the §8 freeze over
   this repository's open lifecycle issues?
4. **Operator.** The SaaS charter clause: retire it or keep it (recommendation 5, #258)?
5. **Operator (from Clear Bearings #7, still open).** Should a `v*` release show evidence
   that Core still works against it, beyond the packaged conformance gate?
6. **Operator.** May `CLAUDE.md`/`AGENTS.md`'s "Purpose before proxy" text shrink to a
   pointer at `DIRECTIVE_056`, now that the catalog carries it (#358)?

## Limitations and independence

- **Sources not read directly.**
  - Core's tracker could not be read: `gh api` to `open-kitty/spec-kitty` returned 403.
    Core facts come from raw `main` files and the installed RC9 package.
  - The 19 Dec Wayfinder records are themselves relayed, "not confirmed in a public
    record".
  - Draft #97 is unmerged.
  - Clear Bearings' own report did not survive. Its conclusions come from the 20 closure
    comments of 19 Dec and the unmerged branch `op/337-ci-signal-assessment`.
- **How the review was done.**
  - One session, `architect-alphonso`, gathered the evidence through three parallel
    subagent readers: Wayfinder intent, Clear Bearings traces, and repository state.
  - A fourth subagent took an opposed lens, oriented to `reviewer-renata`, and challenged
    whether each draft undertaking was needed.
  - All four share this session's model and briefing, and I wrote their briefs, so the
    review is not independent in any strong sense.
- **What the opposed lens changed.** It overturned two draft recommendations whose
  premises were stale: "Core 4.0.0 ships Events 11.5.0 from PyPI" (true only of the RC9
  instrument) and "service-gate cannot pass" (green on `main` HEAD). I verified both
  corrections myself, from Core's raw `pyproject.toml` and from the check runs on
  `7ed7ce4`. It also removed a proposed split of #300 that contradicted the Architect's
  ruling.
- **Not verified.**
  - Whether any Core caller passes a non-UTC `at`.
  - Whether #341 is complete.
  - Core's hash-lock behaviour against the release `SHA256SUMS`.
- **Disclosure.** The two `add_repo` read clones (Wayfinder, open-packs) and the
  release-index and PyPI index reads were made inside this Op. Nothing was done outside
  the Op.
