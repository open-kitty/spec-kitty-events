# Launcher contract

The process contract between the launcher (core's CLI launcher, open-kitty/spec-kitty#6676)
and the write service this module describes: how the service is started, how the launcher
knows it is ready, and how it is stopped. It is prose, not OpenAPI: it binds the process
around the HTTP contract in [`openapi.yaml`](./openapi.yaml), and it moves with this
module's `info.version` and its [`CHANGELOG.md`](./CHANGELOG.md).

**Status.** The operator accepted this contract on 2026-10-29. It is recorded here at the
cutover (open-kitty/spec-kitty-events#147). Parts of it already stood in core
ADR 2026-10-27-1 (D-2, open question 6) and in this module. `/shutdown` and the `draining`
health status were provisional until `command-cli` was built; they were settled with it
(open-kitty/spec-kitty-events#156, operator rulings of 2026-10-31), and the
[`CHANGELOG.md`](./CHANGELOG.md) records the change. The service in this repository,
`service/command-cli`, implements this contract; the canonical writer (#160) and the lane
authority (#161) are built, so its writes are served. Since
[#404](https://github.com/open-kitty/spec-kitty-events/issues/404) the service is started on a root and
a state directory instead of a git common dir, runs no git, and models no Git commit or publication.
Since [#418](https://github.com/open-kitty/spec-kitty-events/issues/418) it keeps every ledger in a
storage directory of its own and addresses it by `mission_id`: no request names a path (Operator
rulings of 25 December 2026, "Land #416, follow up" and "Repository folder for now").

Every path below is under the contract's server prefix `/api/v1` (`GET /api/v1/handshake`,
`GET /api/v1/health`, `POST /api/v1/shutdown`). Core's launcher client calls the prefixed paths
since open-kitty/spec-kitty#6910.

## Start

The launcher runs
`<binary> serve --root <absolute directory> --state-dir <absolute path> [--storage-dir <absolute path>] [--idle-timeout <seconds>]`.
Without `--storage-dir` the storage directory is `<root>/kitty-events`; without `--idle-timeout`, the
service's default applies: 1800 seconds. Any other command line exits 2 and publishes nothing (a
`--git-common-dir` of a launcher older than #404 included). The service logs to stdout and stderr,
which the launcher appends to `service.log`.

- `--root` is the repository the service serves: an existing directory, whose real path the service
  takes at startup. Its digest is the handshake's `repositoryId`, and the default storage directory is
  under it. The service runs no git and reads no `meta.json` or other Core file under it. **The root is
  the same from every checkout of the repository:** Core's launcher passes the repository's main
  working tree, the path of the first `worktree` entry of `git worktree list --porcelain`, never the top
  level of the linked worktree it runs in. A Core in `.worktrees/<name>` therefore names the same root,
  state directory and storage directory as a Core in the main checkout, and reaches the same service.
- `--state-dir` is the service's own directory: its single-instance lock, its endpoint file, its
  binding (below) and the launcher's log. Core's launcher names
  `<git common dir>/spec-kitty-write-service`, the common dir being
  `git rev-parse --path-format=absolute --git-common-dir`, which is also the same from every checkout.
  The service creates it owner-only when it is absent (its parent must exist). It refuses (exit 1, nothing
  published) a symbolic link, a path that exists and is no directory, an existing directory that others
  can reach (it never changes the access of a directory it did not create), and a state directory inside
  the storage directory, whose files the user's commits carry: the endpoint file holds the bearer token.
  The launcher's own `<git common dir>/spec-kitty-write-service` is under the root's `.git`, which no
  commit carries, so a state directory elsewhere under the root is not refused. There is one write
  service per state directory.
- `--storage-dir` is where the service keeps the ledgers, and Events owns it and its layout. By default
  it is `<root>/kitty-events`: a visible folder of the repository, beside `kitty-specs/`, outside
  `.kittify/` (Core's and the Charter's tree), so the user's ordinary commits carry it ("Repository folder
  for now"; options, and any Git interaction on the service's side, may come later). The default does not
  follow the standing rule for the ledgers in git; see [the storage folder in git](#the-storage-folder-in-git)
  for the opt-in. A `--storage-dir` must be a normal absolute path, without `.` or `..` segments (exit 2
  otherwise). The service creates the storage directory at startup when it is absent (its parent must
  exist), syncs it and its parent at every start, and takes its real path then. A storage directory that is
  itself a symbolic link is refused (exit 1, nothing created); links among its ancestors are followed. When
  the storage directory holds no `.gitignore`, at any start, the service writes one that ignores `*.lock`
  and `*.torn`, whole, through a temporary file renamed into place, so the user's commits carry the ledgers
  and leave out their lock files and torn-tail quarantine files; a deleted one is written again at the next
  start, and an existing one is left as it is. A Mission's ledger is
  `<storage>/<mission_id>/status.events.jsonl`, created by the Mission's first write; the folder leaves room
  for another ledger of the same Mission beside it. Core never names a ledger path and runs no git for the
  ledgers: it addresses a Mission by its `mission_id` only. **The user commits the storage folder**, with
  their ordinary commits; neither Core nor the service commits it.

### The binding of a state directory

The first service started on a state directory records itself (its program name, `command-cli`), the root
and the storage directory it serves in `<state-dir>/binding.json` (both real paths). A later start on the
same state directory with another root or another storage directory, or of the read service
(`mission-status-api`, #434), exits **3** and publishes nothing; its first line on stderr names the
error `STATE_DIR_ROOT_MISMATCH`. This holds while the bound service runs and after it stopped, so a Core
that computed another root (a linked worktree's top level, say) learns why instead of waiting for a
readiness that never comes. The service never rewrites the binding. To serve another root or storage
directory from the same state directory, stop the service (`POST /shutdown`), move the storage folder's
contents yourself if the storage moves, remove `<state-dir>/binding.json`, and start the service with the
new flags: the start records the new binding.

### Exit codes before the server starts

`0`: another instance holds the state directory's lock (nothing published). `1`: the storage directory or
the state directory cannot be prepared or is refused (above), a storage directory that is a symbolic link
included. `2`: the command line is not one of the
forms above (a `--storage-dir` with a `.` or `..` segment included). `3`: `STATE_DIR_ROOT_MISMATCH` (the
state directory is bound to the other service, or to another root or storage directory).

### Every status write goes through the service

The ledgers are Events' records, and the write service is their only writer (Operator ruling of
25 December 2026, "Services only"). It excludes other writers of a ledger only through the ledger's own
lock (`<ledger>.lock`), which only Events writers take. A process that appends to a ledger without that
lock, or replaces the file (a temporary file and `os.replace`), is not excluded: it can interleave with an
acknowledged append, or wipe a row the service already acknowledged with `201`. Every Core status write
must therefore go through the service before a Core that writes these ledgers ships, and **nothing in the
service enforces that order**. The ledgers live in the storage directory, not in `kitty-specs/`, so Core's
former direct writer of `kitty-specs/<mission>/status.events.jsonl` does not touch them.

### Missions in progress at the upgrade: finish them first; Core does not seed

There is no migration, and Core does not seed. Events does not read or move the ledgers under `kitty-specs/`
(Core's own, or ones #404's protocol wrote); they are not listed or served by either service. **The default is
to finish open Missions before upgrading** (Operator, 26 December 2026, on #428). A Mission made by an earlier
Core is closed and kept by Core 4.0 (FR-010,
[open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)), not carried into the
storage. (The Operator decision of 25 December 2026, "No migration, Core seeds", is superseded where it
describes Core's behaviour: Operator ruling of 26 December 2026 in Core's S1b-α session, "Ask Events to reword".
Its "no migration" stands.)

- **Only `agent mission create` writes a Mission's first row.** For a `mission_id` that has no ledger in the
  storage, Core refuses with its own code (`MISSION_LEDGER_NOT_FOUND`) and writes nothing, so it never starts
  a ledger by accident. Core's behaviour is as Core's plan states it ([open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)); it is not verified from this repository. The service itself still creates a ledger on a Mission's first write (#418); Core's
  refusal is what keeps any other Core command from doing so.
- **After the upgrade, a Mission already in progress has no rows in the storage.** Core does not continue
  it, and a write that did would meet an empty record: the first transition of a work package that is
  already moving is refused with `409 TRANSITION_REJECTED` (`stale_from_lane`).

**Seeding is consumer guidance only, never automated.** Neither Core nor the service seeds or re-logs a
Mission. A consumer that must carry a Mission in progress across the upgrade, outside Core, writes it anew
through the service: its Mission-level rows as the next section says (a first move with `from_step: null`,
carrying the Mission's frozen definition reference or a `user-defined` marker), and one **seed row** per work
package: a lane transition from `from_lane: null` to the state the work package is in. The service accepts
it, because a work package with no rows holds no state. The seed records a transition that did not happen as
such; it marks where the work package's record starts in the new storage, and the next transition continues
from it.

- **Seed every work package that should stay visible**, settled ones (`done`) included. A work package with
  no seed has no rows in the storage: it is absent from the read service's model, and a later transition
  from the state it had (a reopen of a `done` work package, say) is refused with `409`
  (`stale_from_lane`).
- **`at`**: the time of seeding (now), within the service's five-minute clock gate. **`actor`**: the actor
  performing the seeding. **`reason`**: a fixed text, such as `seeded at the 13.0.0 upgrade`
  (`reason` is an optional member of a transition row, recorded as written).
- A seed is indistinguishable from a real transition except by that `reason`.
- An operational fact's `lane_event_id` names the seed's id or a later one, taken from the
  acknowledgement of the write that appended the row. An id from the old ledger names no row in the
  storage, and the read service reports it as `lane_event_id_unknown`.

### Missions in flight at the upgrade: their Mission-level rows

The Mission route (`POST /missions/{missionId}/mission-rows`, #402) takes only the 13.0.0 `.v2` row forms,
which name their Mission and carry `definition`; a Mission's history written for Events 12 is not read by
13.0.0 (`EVENTS_12_LOG`) and is never moved into the storage. The Operator ruled on 26 December 2026: "both,
the default being: 'finish your open work before upgrading'. The 'log them again' path being documented, as
consumer guidance, but not automated."

- **The default: finish open Missions before upgrading.** A Mission completed under 12.x stays readable with
  a 12.x release.
- **The alternative, consumer guidance only: log the Mission again.** A consumer that must carry a pre-13
  Mission across the upgrade writes it anew through the Mission route. Its first move is a `NextStepIssued`
  with `from_step: null` and `step_id` the step the Mission is at (the service accepts it: a Mission with no
  rows holds no position). Its `definition` is the Mission's frozen definition reference
  (`definition_ref`, `revision`) when it has one, otherwise a marker `{"marker": "user-defined", "label":
  ...}` whose label says the Mission was re-logged (the label is recorded as written and never
  interpreted). The pre-13 rows are not copied: the new ledger starts at that move, and its later moves
  continue from it.
- **Nothing automates either.** Neither the service nor Core converts, seeds or re-logs Mission-level rows,
  and the package ships no migration of them.
- **The three stories together.** A Mission a consumer carries across the upgrade has its work packages
  seeded in its status ledger (above) and its Mission-level rows logged again in its own ledger, both by
  the consumer, and a Mission that is not carried across is closed and kept by Core
  ([open-kitty/spec-kitty#8581](https://github.com/open-kitty/spec-kitty/issues/8581)). The limit: logging
  the Mission-level rows again does not help while the Mission's `status.events.jsonl` in the storage still
  holds Events 12 rows, because its history then answers `EVENTS_12_LOG` whatever its own ledger holds.

### Retries

A write retried without an `Idempotency-Key` is appended again (with new ids): an annotation or a fact is
then recorded twice. **Clients must send an `Idempotency-Key` to make retries safe.** A replay is
recognised only when the rows are byte-identical to the first request's, `at` included: a client that
re-stamps `at` on a retry gets `422 IDEMPOTENCY_KEY_REUSED`. A keyed request of which only the first rows
are recorded under its key (a write cut short, or a key reused for a longer request) is refused with the
same code and a detail that says so; send the rest under a new key. A replay answers `fsynced: true` only
after the service has forced the ledger as it stands, since the write that first appended the rows may
have ended before its sync.

### The storage folder in git

Git is a writer of the storage folder that takes no lock. A checkout, reset, stash, pull or merge that
rewrites the folder while the service writes can lose rows the service has already acknowledged, and a
merge of two branches' ledgers can conflict or leave ids out of order in the merged file. The service
builds nothing against this. A conflicted merge leaves conflict markers in a ledger: the Mission is then
unreducible, and every write to it is refused until the file is fixed by hand. The mitigation is a
repository standing rule: keep the ledgers in a dedicated ledger worktree, and commit them frequently. (A
random id step and a re-check of the ledger under the lock are possible later hardening; neither is
built.) In a bare repository the default storage lands in the git directory, so no commit carries it: a
known limitation.

**The default does not follow the standing rule.** `<main working tree>/kitty-events` is in the very
working tree whose checkout, reset, stash, pull or merge the rule warns about. Keeping the ledgers in a
dedicated worktree is opt-in (Operator decision of 26 December 2026, "Opt-in, documented"):

1. Create a dedicated ledger worktree of the repository, for instance
   `git worktree add <ledger worktree> -b <ledger branch>`, and commit the ledgers there.
2. Start the write service with `--storage-dir <ledger worktree>/kitty-events`, and the read service with the
   same `--storage-dir` ([its launcher contract](../mission-status/LAUNCHER.md)). `--root` stays the main working tree.
3. Do it **before the write service's first start** on the state directory: `binding.json` pins the storage
   directory it was first started with, and a start with another exits 3 (`STATE_DIR_ROOT_MISMATCH`). To
   move later, follow [the binding of a state directory](#the-binding-of-a-state-directory).

### Several services of one root

Two state directories started on one root serve the same storage directory. Ledger safety holds (both
take each ledger's own lock), but discovery is then ambiguous; Core's launcher avoids it by naming the
one state directory above from every checkout. The read service (`mission-status`) reads the same storage
directory: it has this launcher contract too, with its own state directory, `<git common dir>/spec-kitty-read-service`
([`../mission-status/LAUNCHER.md`](../mission-status/LAUNCHER.md), #434).

## Single instance

The service checks the binding, then takes `<state-dir>/service.lock`, records the binding when there is
none, and publishes `<state-dir>/endpoint.json` by writing a temporary file and renaming it into place
(D-2). If the lock is held, it exits 0 without publishing. Its log file is `<state-dir>/service.log`.

The endpoint file's keys are `schema_version`, `host`, `port`, `token`, `instance_id`, `pid`,
`protocol_versions` and `started_at`, and since #434 `contract` (`{"name": "mission-write", "version": <this
module's info.version>}`) and `storage_dir` (the real path of the storage directory the service bound, with
forward slashes). The read service's endpoint file has the same keys, so one reader parses both; its
[launcher contract](../mission-status/LAUNCHER.md#the-endpoint-file) shows the file and holds the exit-code
table both services share.

## Ready

Ready means all three:

1. `endpoint.json` is present;
2. `GET /handshake` (bearer) returns a `repositoryId` equal to the SHA-256 of the real path
   of the root, written with forward slashes (#404; it was the git common dir's), and
   `protocolVersions` that intersect the CLI's. A service the state directory names that serves
   another root is not the one asked for (the binding refuses to start one, above);
3. `GET /health` returns `status: ready`
   ([`schemas/HealthStatus.yaml`](./schemas/HealthStatus.yaml): `ready` or `draining`).

## Stop

`POST /shutdown` (bearer and the `Spec-Kitty-Write-Protocol` header) drains and exits: it
answers `202` at once, health reads `draining`, and a new write or repair is refused with
`SERVICE_DRAINING`. A write or repair still waiting for the turn or the ledger lock when draining
begins answers `503 SERVICE_DRAINING` and writes nothing; one already holding the lock finishes. The
service finishes the writes it holds (at most 5 s), removes its endpoint file while it still names
its own instance and exits 0 ([`paths/shutdown.yaml`](./paths/shutdown.yaml)). After its idle
timeout without a request, the service drains and exits the same way. If the process is still
running after 10 s and its pid still matches the endpoint's instance, the launcher falls back to
`SIGTERM` (`TerminateProcess` on Windows); on `SIGTERM` the service still removes its own
endpoint file.

## Protocol version

The protocol major stays `1` through #404 and #418: the contract is pre-final (`1.0.2-SNAPSHOT`), and
an older client fails closed rather than writing to the wrong place. A launcher older than #404 passes
`--git-common-dir` and the service exits 2; a client of #404 sends `context.missionDirectory`, which the
closed `RequestContext` refuses with `400 REQUEST_MALFORMED`, and rows without `mission_id` or with an
`event_id` (the service mints the ids since #418), refused the same way; a client that compares `repositoryId` with the git common dir's digest never sees the service
ready.
