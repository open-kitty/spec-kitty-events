---
title: 'ADR-0010: the Events services keep the status ledgers in their own storage, addressed by mission_id'
description: 'Supersedes ADR-0007 and the #404 amendments of ADR-0008: ledgers at <storage>/<mission_id>/, ids minted by the service, retries by Idempotency-Key.'
doc_status: active
updated: 2026-12-29T00:00:00Z
type: ADR
kind: ADR
authors:
  - human:stijn
related:
  - adr/0002-events-domain-owns-its-services
  - adr/0007-write-service-commits-coordination-status-by-ref
  - adr/0008-read-service-reads-coordination-ledger-from-git-objects
---

# ADR-0010: the Events services keep the status ledgers in their own storage, addressed by mission_id

**Status:** Accepted

**Date:** 2026-12-25

**Deciders:** operator stijn-dejongh (rulings of 25 December 2026, quoted below); written for
[#418](https://github.com/open-kitty/spec-kitty-events/issues/418) and
[#411](https://github.com/open-kitty/spec-kitty-events/issues/411).

**Supersedes:** [ADR-0007](./0007-write-service-commits-coordination-status-by-ref.md) as a whole (the
#404 amendment that withdrew it included), and the two amendments of 25 December 2026 of
[ADR-0008](./0008-read-service-reads-coordination-ledger-from-git-objects.md) ("the caller names the
ledger" and #404's "identity from the rows"). ADR-0008's D-2 to D-4 stand.

**Architectural discussion:** [open-kitty/wayfinder#154](https://github.com/open-kitty/wayfinder/issues/154), cited
on #418, holds the shared architectural thread this record answers for the Events services.

## Context and Problem Statement

[#404](https://github.com/open-kitty/spec-kitty-events/issues/404) made both services read and append the
ledger a caller names: the write context carried `missionDirectory`, a path under the root, and every
per-Mission read took the same parameter. That left Core holding Events' storage layout, made the location a
request input the services had to verify (`WRITE_LOCATION_UNVERIFIED`, the containment checks), and kept the
read service's listing on Core's `kitty-specs/` and `meta.json`. The findings on #418 named what followed:
writes that could land in another Mission's directory, a root that differs between worktrees, a lock note
that no longer described the lock, and documentation that described three layouts at once.

The Operator ruled on 25 December 2026:

1. "Land #416, follow up": both contracts address a ledger by `mission_id`, with storage the service
   configures, in a pull request for 13.0.0.
2. "Repository folder for now. We will add options ( and event service side git interaction if required )
   later on."
3. The Mission listing and the unscoped stream list "The service's own storage".
4. `GET /missions/{missionId}` and `GET /missions/{missionId}/work-packages/{wpId}` are served in 13.0.0.
5. #411: the history serves `evidence`, `review_ref`, the whole `review_result` and `execution_mode` as written.
6. "Redact the value": a secret-shaped value is served as null and the rest of the row is served.
7. Relayed on #402 and #418: "IDs aren't minted by the client, but by the events service and are returned on
   accepting a PUT / POST call", on "All routes, in #418"; retries use an optional client idempotency key on
   all routes ("Yes, key on all routes"), kept "In the row".
8. Relayed from the Operator and Navigator on #418: Core reaches the services only through their clients and
   knows no ledger path, git or topology; Events owns its storage; there is no compatibility layer for
   `missionDirectory`; the 422 `WRITE_LOCATION_UNVERIFIED` goes; storage scope, identity checks, the Events lock
   and record integrity stay.
9. Operator decisions of 25 December 2026 on the review of #419: "No migration, Core seeds" (D-6, amended 2026-12-26: Core does not seed, see below); for the
   storage in git, "Harden and document", the base case first, with a repository standing rule for the git
   hazards rather than service machinery (D-7); and "Drop secret-named members" (D-8).
10. Confirmed first-hand by the Operator on 25 December 2026: the idempotency key travels as a CloudEvents
    `data` member, not an extension attribute, and the ids follow append order, not `at` (D-4). The key is
    kept in the row by the ruling on [open-kitty/wayfinder#159](https://github.com/open-kitty/wayfinder/issues/159).
11. Operator decisions of 26 December 2026 on the second review of #419: the ledger worktree is "Opt-in,
    documented" (D-7); "Also drop secret-ish names" (D-8); and the replay's sync lands "In #419 now" (D-4).

## Decision Outcome

### D-1: one storage directory, one folder per Mission

The write service is started with `serve --root <root> --state-dir <dir> [--storage-dir <dir>]`. *(Since the
[amendment of 2026-12-29](#amendment-of-2026-12-29-the-launcher-always-names-the-storage-directory-465),
`--storage-dir` is required and there is no default.)* The storage directory defaulted to `<root>/kitty-events`: a visible folder of the repository, beside Core's `kitty-specs/`
and `kitty-ops/` and outside `.kittify/`, so a repository can commit it like any other file (ruling 2). A
Mission's ledger is `<storage>/<mission_id>/status.events.jsonl`, and its lock the empty sibling
`status.events.jsonl.lock`, one per ledger file. The folder name is the Mission's id under the strict grammar
`[0-9A-HJKMNP-TV-Z]{26}`, so no request text becomes a path. The read service reads the same storage
(`mission-status.storage-dir`, same default). Of the repository, the services read and write only the storage
directory; the write service's own files (`binding.json`, `endpoint.json`, `service.lock`, `service.log`) are
in its state directory (D-5), which Core's launcher places in the git common dir. Other subjects than work
packages ([#402](https://github.com/open-kitty/spec-kitty-events/issues/402)) were foreseen here as rows of the
same Mission ledger; #402 keeps them in a second ledger file of the Mission's folder instead (see
[Amendment of 2026-12-26](#amendment-of-2026-12-26-a-second-ledger-file-for-mission-level-rows)). The subject
of a row is checked in one place. (In the current implementation the layout is `LedgerLayout` and
`LedgerLockPath`, and the subject check `RowSubject`; the decision is the layout and the single check, not the
class names.)

### D-2: a Mission is addressed by its id alone

Every write and every per-Mission read names the Mission in the path, and nothing else locates it:
`RequestContext` is `{actor}`, and the read routes take no location parameter. Every row a client sends must
carry the path's `mission_id` (`REQUEST_MALFORMED` otherwise), so no write lands in another Mission's ledger.
The first write of a Mission creates its folder, ledger and lock; a first write that is refused creates nothing
(it is judged against the empty record before anything is made). A ledger holding a row of another Mission is
`MISSION_NOT_FOUND` to the writer and an unknown Mission (`404`, `mission_id_mismatch`) to the reader.

### D-3: the listing is the storage's

`GET /missions` and the unscoped stream enumerate the storage's Mission folders (ruling 3). A Mission's
identity is its folder name and its rows' `mission_id`; no `meta.json` is read anywhere. The display members
that came from `meta.json` (`slug`, `friendlyName`, `displayNumber`, `missionType`, `targetBranch`,
`createdAt`) leave the API until a storage-domain decision says where Mission display data lives; the listing
is ordered by `missionId` descending, which for ULIDs is newest first.

### D-4: the service mints every id; a retry names an Idempotency-Key

*Its ordering consequence and its retry rule are amended by [the amendment of 2026-12-26 for #436](#amendment-of-2026-12-26-record-order-retries-and-host-values-436).*

A request row carries no `event_id`. Under the ledger lock, the service mints each row's id as a ULID greater,
as text, than every id the ledger holds and than the ids minted before it in the same write: the clock's
millisecond and random bits, or the last id plus one when that would not be greater. A ledger's ids therefore
increase in append order, and a reader that orders rows by `(at, event_id)` orders rows of equal `at` in the
order they were appended; the id's time part is the service's clock, not the row's `at`. Ids follow append
order, not `at` (confirmed by the Operator, ruling 10): a row appended later with an earlier `at` gets a greater
id. The acknowledgement returns the ids, per unit in a batch.

A client may send `Idempotency-Key` (1 to 128 of `A-Z a-z 0-9 . _ : -`) on any of the four write routes. The
service stores it as the `idempotency_key` of every row the write appends, an optional member of the package's
row models and of the producer contract's lane, annotation and fact data. The key is kept in the row
([wayfinder#159](https://github.com/open-kitty/wayfinder/issues/159)) and travels in a CloudEvent as a member
of `data`, not as an extension attribute (ruling 10). A request whose key the ledger holds,
with that write's rows, is answered with the first acknowledgement and appends nothing; other rows under the key
are `IDEMPOTENCY_KEY_REUSED` (422, as draft-ietf-httpapi-idempotency-key-header answers a reused key). The key
names a whole batch. The ledger alone recognises a retry, so a restart or a clone of the storage changes nothing.
A replay must repeat the rows byte for byte, `at` included: a client that re-stamps `at` on a retry gets 422. A
keyed request of which only the first rows are in the ledger under its key (a write cut short, or a key reused
for a longer request) is also refused with 422, with a detail that says so; the client sends the rest under a new
key. A replay is acknowledged `fsynced: true` only after the service forces the ledger file and syncs its folder
and the storage directory: the write that first appended the rows may have ended before its own sync (ruling 11).
Minting and key handling live in one place, which #402 reuses (currently `LedgerAppend`).

### D-5: the root and the state directory

Core starts the service on the repository's main working tree (the first `worktree` of
`git worktree list --porcelain`), with its state directory at `<git common dir>/spec-kitty-write-service`, so
every worktree of a repository reaches the same service and the same storage. The state directory records the
real paths it was first started with (`binding.json`); a start with another root or storage is refused with exit
code 3 (`STATE_DIR_ROOT_MISMATCH`). A state directory inside the storage directory, or an existing one other
users can reach, is refused; the service never changes the access of a directory it did not create.

### D-6: no migration; Core seeds the Missions in progress

*Amended 2026-12-26: Core does not seed; seeding is consumer guidance only. See
[the amendment below](#amendment-of-2026-12-26-core-does-not-seed-d-6). The text of D-6 stands as decided on
25 December 2026.*

By Operator decision of 25 December 2026 ("No migration, Core seeds"), there is no migration. Events does not
read or move the old ledgers under `kitty-specs/<mission>/`; a ledger written before this change stays where it
was and is not served by either service. Ruling 8 forbids a `missionDirectory` compatibility layer; it is not
what rules out a migration.

After the upgrade, a Mission already in progress has no rows in the storage, so the first transition of a work
package that is already moving would be refused as stale (`409`, `stale_from_lane`). Core continues such a
Mission by writing, through the service, one seed row per work package in progress: a lane transition from
`null` to the state the work package is in. The write service accepts it, since a work package with no rows holds
no state and record continuity asks only that `from_lane` names the state held. The seed records a transition
that did not happen as such: it marks where the work package's record starts in the new storage. A fact's
`lane_event_id` names the seed's id or a later one; an id from the old ledger names no row in the storage, which
the reader reports (`lane_event_id_unknown`).

How Core seeds (the service checks none of it; this is what keeps the record faithful):

- **Seed every work package that should stay visible**, settled ones (`done`) included. A work package with no
  seed has no rows in the storage: it is absent from the read model, and a later transition from the state it
  had (a reopen of a `done` work package, say) is refused with `409` (`stale_from_lane`).
- **`at`**: the time of seeding (now), not the time of the work package's last transition: the seed marks when
  the record started in the new storage.
- **`actor`**: the actor performing the migration.
- **`reason`**: a fixed text, such as `seeded at the 13.0.0 upgrade`. A seed is otherwise indistinguishable from
  a real transition; the `reason` is the only mark of it.
- A fact's `lane_event_id` names the seed's id or a later one, each taken from the acknowledgement of the write
  that appended the row; an id from the old ledger is reported as `lane_event_id_unknown`.

### D-7: the storage folder in git, base case

The user's ordinary commits carry the storage folder; neither Core nor the services commit it (ruling 2). The
write service writes a `.gitignore` into the storage directory at each start when it has none (so a deleted one is
written again), whole, through a temporary file renamed into place; it keeps the lock files (`*.lock`) and the
torn-tail quarantine files (`*.torn`) out of those commits. It refuses to start on a storage directory that is a
symbolic link (exit 1) and on a `--storage-dir` with a `.` or `..` segment (exit 2), which could name a link's
target through a last segment that is none; and it checks a Mission folder, without following a link, before it
opens the folder's lock file. At each start it syncs the storage directory and its parent (the root, by default); the append that creates a Mission's ledger
syncs the storage directory first, so the Mission folder's entry is durable before the ledger's first rows are
acknowledged.

Git itself is an unlocked writer of the folder; the hazards are in the negative consequences. Their mitigation is
a repository standing rule, not service machinery: keep the ledgers in a dedicated ledger worktree, and commit
them frequently (ruling 9). *(Superseded by the [amendment of 2026-12-29](#amendment-of-2026-12-29-the-launcher-always-names-the-storage-directory-465):
the dedicated worktree is the recommended arrangement and there is no default.)* **The default did not follow that rule**: `<main working tree>/kitty-events` was in
the very working tree whose checkout, reset, stash, pull or merge the rule warns about. The dedicated worktree is
opt-in and documented (ruling 11), in `LAUNCHER.md`:

1. create a dedicated ledger worktree (`git worktree add <ledger worktree> -b <ledger branch>`);
2. start the write service with `--storage-dir <ledger worktree>/kitty-events`, and the read service with
   `--mission-status.storage-dir=<ledger worktree>/kitty-events` (since #434, the same `--storage-dir`: see
   [the amendment on the read service's launcher](#amendment-of-2026-12-26-the-read-services-launcher-434));
3. do it before the write service's first start on the state directory: `binding.json` pins the storage it was
   first started with, and a start with another exits 3 (`STATE_DIR_ROOT_MISMATCH`). To move later, stop the
   service, move the storage folder's contents yourself, remove `<state-dir>/binding.json`, and start it with the
   new `--storage-dir`; the next start records the new binding.

A conflicted merge leaves conflict markers in a ledger: the Mission is then unreducible, and every write to it is
refused until the file is fixed by hand.

### D-8: the #411 members and their redaction

*The redaction below is retired by [the amendment of 2026-12-26 for #436](#amendment-of-2026-12-26-record-order-retries-and-host-values-436): host values are served as written.*

The history and the stream serve a lane row's `evidence`, `review_ref`, whole `review_result` and
`execution_mode` as written (ruling 5). A secret-shaped value is served as null and the rest of the row is
served (ruling 6). In `evidence` and `review_result`, which Core populates, a member is left out, at any depth,
when its name holds secret-shaped text (ruling 9) or denotes a credential (ruling 11, "Also drop secret-ish
names"). The name is cut into segments at every character that is neither a letter nor a digit (`_`, `-`, `.`, a
space, ...) and at camelCase boundaries (`APIKey` is `API Key`), compared in lower case; it denotes a credential
when its last segment is `password`, `passwd`, `secret`, `token`, `apikey`, `credential` or `credentials`, or its
last two segments are `api key`, `private key`, `access key`, `client secret` or `auth token`. Only the last
segment or pair counts, so a name in which such a word qualifies another (`token_count`, `api_key_present`,
`secret_santa`, `tokens_used`) is served. A plain value under a dropped name (`{"password": "hunter2"}`) is
therefore not served, though it is no secret by shape. The member names of other recorded objects (a fact's
payload, `policy_metadata`, a Mission-level row, whose members are not Core's `evidence`) are served as written,
the writer's vocabulary.

## Amendment of 2026-12-26: a second ledger file for Mission-level rows

Written for [#402](https://github.com/open-kitty/spec-kitty-events/issues/402) (Mission-level rows through the
ledger services, Operator rulings of 25 December 2026). D-1 foresaw other subjects as rows of the one Mission
ledger; #402 instead gives the Mission's own rows (the package's 29 Mission-level `.v2` types: `MissionCreated`
and the step-progression rows, and the further rows of a Mission's history of #427 and #428) a ledger file of
their own, beside the status ledger in the same folder:

- **The file.** `<storage>/<mission_id>/mission.events.jsonl` (`LedgerLayout.MISSION_LEDGER`), appended by the
  write service's `POST /missions/{missionId}/mission-rows` only; the work-package routes never write it, and
  that route never reads or writes `status.events.jsonl`. A Mission may hold either file, or both; a folder with
  either is a Mission of the storage.
- **Its lock.** `mission.events.jsonl.lock`, the same per-file rule of D-1 (`LedgerLockPath`): a Mission-level
  write never waits for a work-package write of the same Mission, and the reverse. Its repair is the same
  operation with `ledger: mission`, quarantining to `mission.events.jsonl.torn`.
- **The same storage safety as the status ledger** (D-7): it lives in the Mission folder checked without following
  a link, it is opened without following a final link, the append that creates it syncs the storage directory
  first, and a replayed write syncs it as it stands before it is acknowledged.
- **The read allowlist** gains `MISSION_LEDGER`, `<storage>/<mission_id>/mission.events.jsonl` (read and stat
  only): the read service serves its rows on `GET /missions/{missionId}/history` and its last move as
  `missionPosition`. `GET /events` does not carry it yet
  ([#425](https://github.com/open-kitty/spec-kitty-events/issues/425)).
- **Ids and keys are per ledger.** D-4's minting and `Idempotency-Key` apply to each file on its own: ids
  increase within one ledger, and a key names one write in one ledger, so a key sent to the Mission-level
  route never replays a work-package write and the reverse.
- **One rule for a line of it.** Both services read a line of the file by `MissionLedgerLine` (`domain-model`):
  a Mission-level row of the Mission, or a refusal (`LEDGER_UNPARSEABLE` on a write, `ledger_unparseable` on a
  read).

## Amendment of 2026-12-26: Core does not seed (D-6)

By Operator ruling of 26 December 2026, given in Core's S1b-α session ("Ask Events to reword") and relayed to
Events. It supersedes D-6's "Core seeds" where that describes Core's behaviour; "no migration" stands, and so do
the record mechanics D-6 states.

- **Core does not seed.** Only `agent mission create` writes a Mission's first row. For a `mission_id` that has
  no ledger in the storage, Core refuses with its own code (`MISSION_LEDGER_NOT_FOUND`) and writes nothing, so it
  never starts a ledger by accident. Core's behaviour is as Core's plan states it ([open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)); it is not verified from this repository. The write service is unchanged: it still creates a ledger on a Mission's
  first write (D-4, #418), and still accepts a first row from `null`.
- **The default is to finish open Missions before upgrading** (Operator, 26 December 2026, on #428). Core 4.0
  closes and keeps a Mission made by an earlier Core (FR-010,
  [open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)).
- **Seeding and re-logging are consumer guidance only, never automated.** A consumer that must carry a Mission in
  progress across the upgrade writes it anew through the service, by D-6's mechanics: one seed row from
  `from_lane: null` per work package that should stay visible, and, in the Mission's own ledger (the amendment
  above), a first move with `from_step: null` carrying the Mission's frozen definition reference or a
  `user-defined` marker. `contracts/service-launch/LAUNCHER.md` ("Missions in progress at the upgrade") holds the
  guidance.

## Amendment of 2026-12-26: the read service's launcher (#434)

By Operator ruling of 26 December 2026, "Mirror write launcher". The read service no longer takes
`mission-status.project-root`, `mission-status.storage-dir` and `mission-status.port`: it is started as the write service is,
`serve --root <abs> --state-dir <abs> [--storage-dir <abs>] [--idle-timeout <s>]` (`--storage-dir` required since the amendment of 2026-12-29), from the shared launcher both services
run (`service/launcher`), with its own state directory, `<git common dir>/spec-kitty-read-service`, and its own
`binding.json`. Core passes both services the same `--storage-dir`; a read service whose binding disagrees exits 3
(`STATE_DIR_ROOT_MISMATCH`). Where this record names `mission-status.storage-dir`, read the read service's
`--storage-dir`. The storage layout, the addressing and the rest of this decision are unchanged
([`contracts/service-launch/LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md)).

## Amendment of 2026-12-26: record order, retries and host values (#436)

Written for [#436](https://github.com/open-kitty/spec-kitty-events/issues/436) (WP03), on the Architect's
direction "Events 13.0.0 as a full architectural cut" (wayfinder `612f2bf`) and its appendix rulings
"By event_id" and "host values", and the Operator's rulings of 26 December 2026 ("Keep it optional"). The
wire rules are [ADR-0012](./0012-events-13-wire-semantics-record-order-and-factual-projections.md)'s.

- **D-4, the ordering consequence.** The record order is ascending `event_id`, not `(at, event_id)`. The ids
  still follow append order, so the record order is the order the service recorded the rows in; `at` is the
  occurrence time the writer asserts and orders nothing. A row with an earlier `at` than the work package's last
  row is recorded (there is no `at_regressed`, and no check of `at` against the service clock).
- **D-4, retries.** This text replaces D-4's second paragraph from "A request whose key the ledger holds" to
  "after the service forces the ledger file and syncs its folder and the storage directory": an
  `Idempotency-Key` stays optional. A keyed write is recognised from the ledger. Request equivalence compares
  the stored `row`s under the key with the request's rows as JCS; service-minted members never take part.
  Equal: no append, the first ids. Prefix: the remainder is appended once. Otherwise: 422. A write without a
  key is never recognised as a retry: retried after a lost response, it appends its rows again, which is the
  caller's choice. The acknowledgement is `{eventIds}` only, with no `replayed` or `fsynced` member, so the
  first answer, the answer that completes a write cut short and the answer to a retry are byte-identical; each is
  given only after the ledger file, its folder and the storage directory are synced. The Mission-level route
  follows the same rule (FR-037).
- **D-8, no redaction; do not publish ledgers.** Host and developer values are served as written: no member is
  dropped for its name and no value is nulled for its shape, in `evidence`, `review_result`, a Mission-level row's
  payload or anywhere else, on every read route and on the stream (the appendix rulings Q2 and "host values" of
  wayfinder `612f2bf`). The redaction D-8 describes is retired: #436's WP04 removed the read service's redaction
  and its leak-pattern file. A ledger holds what its writers sent, so it is not for publishing; whoever publishes
  one, or a read service's answers, decides what to remove first.

## Amendment of 2026-12-29: the launcher always names the storage directory (#465)

By Operator ruling of 29 December 2026, superseding ruling 2 ("Repository folder for now") and ruling 11 (the
dedicated worktree "Opt-in, documented"), under the standing direction "refuse early in Core, fix the underlying
problem in Events".

**Problem.** Core's WP15 work showed the default's hazard with the real CLI and the pinned services: a ledger
committed on a Mission branch in `<main working tree>/kitty-events` was taken away when Core moved the root checkout
back to the original branch, and the next write failed `MISSION_LEDGER_NOT_FOUND`. No rows were lost; they were still
on the Mission branch. Core's `LEDGER_COMMITTED_ON_MISSION_BRANCH` refusal is the interim guard.

**Decision.**

1. **`--storage-dir` is required** on both services' command line, and the services have no default: a start
   without it exits 2 and creates nothing. Storage stays file-based, in the directory named, with the layout of D-1.
   No storage-type option is added; selectable arrangements stay #417's design.
2. **The recommended arrangement is a dedicated ledger worktree**, opened by the client that launches the services
   (Core), which commits the ledger updates there and pushes them independently of the rest of the checkout. The
   services run no git. The user may select any other directory; outside every working tree, the ledgers travel
   with no commit.
3. D-1 and D-7 are read with this amendment: where they name the default `<root>/kitty-events`, there is none.

**Consequences.** A branch switch, reset or stash in the checkout the user works in no longer touches the ledgers
once the launcher names a directory outside it. The hazards of D-7 remain for whichever working tree holds the
ledgers, which is why that tree should be one no one switches. A launcher that relied on the default exits 2 and
must name the directory; Core already passes `--storage-dir`, and moves it to the ledger worktree on its side.
Ledgers already in `<main working tree>/kitty-events` are not moved (D-6, no migration): stop the services, move the
folder's contents and remove both `binding.json` (D-7) before starting with the new directory.

## Consequences

### Positive

- Core holds no Events path, layout, lock or topology; the location is never a request input, so the location
  checks and their refusal code are gone.
- The listing and the per-Mission routes read one storage with one rule, and the per-Mission overview and
  work-package routes are served.
- A retry is safe without a client-minted id, and the ledger is its own memory of retries.

### Negative

- **Writes made before this change are not read.** Status written through the #404 protocol, or by Core
  directly, under `kitty-specs/` is not listed or served. A Mission already in progress has no rows in the
  storage until a consumer seeds it (D-6 as amended 2026-12-26; Core does not seed); its record there starts at the seed rows, which record transitions that did
  not happen as such. A repository that needs the earlier history reads the old files itself.
- **Git operations take no lock.** A checkout, reset, stash, pull or merge that rewrites the storage folder while
  the service writes can lose rows the service already acknowledged. A merge of two branches' ledgers can
  conflict, or leave ids out of order in the merged file; a conflicted merge leaves conflict markers, the
  Mission is then unreducible, and writes to it are refused until the file is fixed by hand. The mitigation is a
  repository standing rule (D-7): a dedicated ledger worktree, and frequent commits. Since the amendment
  of 2026-12-29 (#465) the launcher always names the storage directory, and a dedicated ledger worktree is the
  recommended arrangement; until then the default, `<main working tree>/kitty-events`, was in the working tree the
  rule warns about. Possible later hardening, not
  built: a random id step, so that ledgers appended on two branches do not mint the same ids, and a re-check of
  the ledger's inode under the lock.
- **A bare repository:** the default storage is then under the git directory, so no commit carries it.
- A client that needs a row's id (a fact's `lane_event_id`) takes it from the acknowledgement of the write that
  appended the row: one more round trip than when the client minted it.
- A write sent without a key and retried after a lost answer is appended twice (with different ids); a lane
  row's second copy is refused by record continuity, an annotation or a fact is recorded twice. Clients must
  send an `Idempotency-Key` to make retries safe.
- The Mission display members are gone from the read API until the storage-domain decision.

### Neutral

- Committing the storage folder is the user's, with their ordinary commits; neither Core nor the services
  commit it. Service-side git interaction is a later option (ruling 2).
- Several services may run on one root (different state directories, as tests do); the ledger lock, which lives
  in the storage, still serializes their writes to one ledger.

## Confirmation

The write service's `LedgerAppendTest`, `WriteServiceTest`, `WriteIntegrationTest` and the launcher's process
tests; the read service's `MissionAndWorkPackageQueryTest`, `MissionRoutesTest` and conformance goldens (fixtures
in the storage layout); the package's `tests/test_diary_idempotency_key.py`; `scripts/ci/python-client/check.sh`;
and the Events 13 demonstration (`kitty-specs/open-state-names-definition-reference-01MAMDV4/demonstration/`).
