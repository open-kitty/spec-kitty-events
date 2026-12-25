# Launcher contract

The process contract between the launcher (core's CLI launcher, spec-kitty/spec-kitty#6676)
and the write service this module describes: how the service is started, how the launcher
knows it is ready, and how it is stopped. It is prose, not OpenAPI: it binds the process
around the HTTP contract in [`openapi.yaml`](./openapi.yaml), and it moves with this
module's `info.version` and its [`CHANGELOG.md`](./CHANGELOG.md).

**Status.** The operator accepted this contract on 2026-10-29. It is recorded here at the
cutover (spec-kitty/spec-kitty-events#147). Parts of it already stood in core
ADR 2026-10-27-1 (D-2, open question 6) and in this module. `/shutdown` and the `draining`
health status were provisional until `command-cli` was built; they were settled with it
(spec-kitty/spec-kitty-events#156, operator rulings of 2026-10-31), and the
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
since spec-kitty/spec-kitty#6910.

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
  for now"; options, and any Git interaction on the service's side, may come later). The service creates it
  at startup when it is absent (its parent must exist) and takes its real path then. A Mission's ledger is
  `<storage>/<mission_id>/status.events.jsonl`, created by the Mission's first write; the folder leaves room
  for another ledger of the same Mission beside it. Core never names a ledger path and runs no git for the
  ledgers: it addresses a Mission by its `mission_id` only.

### The binding of a state directory

The first service started on a state directory records the root and storage directory it serves in
`<state-dir>/binding.json` (both real paths). A later start on the same state directory with another
root or another storage directory exits **3** and publishes nothing; its first line on stderr names the
error `STATE_DIR_ROOT_MISMATCH`. This holds while the bound service runs and after it stopped, so a Core
that computed another root (a linked worktree's top level, say) learns why instead of waiting for a
readiness that never comes. The binding is never rewritten; a state directory moved to another root is
started afresh by removing it.

### Exit codes before the server starts

`0`: another instance holds the state directory's lock (nothing published). `1`: the storage directory or
the state directory cannot be prepared or is refused (above). `2`: the command line is not one of the
forms above. `3`: `STATE_DIR_ROOT_MISMATCH`.

### Every status write goes through the service

The ledgers are Events' records, and the write service is their only writer (Operator ruling of
25 December 2026, "Services only"). It excludes other writers of a ledger only through the ledger's own
lock (`<ledger>.lock`), which only Events writers take. A process that appends to a ledger without that
lock, or replaces the file (a temporary file and `os.replace`), is not excluded: it can interleave with an
acknowledged append, or wipe a row the service already acknowledged with `201`. Every Core status write
must therefore go through the service before a Core that writes these ledgers ships, and **nothing in the
service enforces that order**. The ledgers live in the storage directory, not in `kitty-specs/`, so Core's
former direct writer of `kitty-specs/<mission>/status.events.jsonl` does not touch them; a Mission that Core
recorded before 13.0.0 is not migrated or read (Core refuses such a Mission by name).

### Several services of one root

Two state directories started on one root serve the same storage directory. Ledger safety holds (both
take each ledger's own lock), but discovery is then ambiguous; Core's launcher avoids it by naming the
one state directory above from every checkout. The read service (`mission-status`) reads the same storage
directory (`mission-status.storage-dir`, by default `<project root>/kitty-events`).

## Single instance

The service checks the binding, then takes `<state-dir>/service.lock`, records the binding when there is
none, and publishes `<state-dir>/endpoint.json` by writing a temporary file and renaming it into place
(D-2). If the lock is held, it exits 0 without publishing. Its log file is `<state-dir>/service.log`.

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
closed `RequestContext` refuses with `400 REQUEST_MALFORMED`, and rows without `mission_id`, refused the
same way; a client that compares `repositoryId` with the git common dir's digest never sees the service
ready.
