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
a state directory instead of a git common dir, runs no git, and models no Git commit or publication
(the write surface and the destination branch are removed).

Every path below is under the contract's server prefix `/api/v1` (`GET /api/v1/handshake`,
`GET /api/v1/health`, `POST /api/v1/shutdown`). Core's launcher client calls the prefixed paths
since spec-kitty/spec-kitty#6910.

## Start

The launcher runs
`<binary> serve --root <absolute directory> --state-dir <absolute path> [--idle-timeout <seconds>]`
(#404; until then `serve --git-common-dir <absolute path>`). Without `--idle-timeout`, the service's
default applies: 1800 seconds. Any other command line exits 2 and publishes nothing. The service
logs to stdout and stderr, which the launcher appends to `service.log`.

- `--root` is the storage boundary: an existing directory, whose real path the service takes at
  startup. Every request's `missionDirectory` is relative to it, and the service writes only the
  status logs whose Mission directory resolves, after every link is followed, to a directory under
  it (`422 WRITE_LOCATION_UNVERIFIED` otherwise). It runs no git and reads no `meta.json`. Core's
  launcher passes its repository root, so the checkouts under it (`.worktrees/<name>/...`, the
  coordination worktree included) are inside the boundary; a checkout outside the root is refused.
- `--state-dir` is the service's own directory: its single-instance lock, its endpoint file and the
  launcher's log. The service creates it owner-only (its parent must exist) and gives it no other
  meaning. There is one write service per state directory. Core's launcher names
  `<gcd>/spec-kitty-write-service`, the directory it already reads the endpoint from, so a second
  Core process of the same repository finds the running instance there.

## Single instance

The service takes `<state-dir>/service.lock` and publishes `<state-dir>/endpoint.json` by writing a
temporary file and renaming it into place (D-2). If the lock is held, it exits 0 without
publishing. Its log file is `<state-dir>/service.log`.

## Ready

Ready means all three:

1. `endpoint.json` is present;
2. `GET /handshake` (bearer) returns a `repositoryId` equal to the SHA-256 of the real path
   of the root, written with forward slashes (#404; it was the git common dir's), and
   `protocolVersions` that intersect the CLI's. A service the state directory names that serves
   another root is not the one asked for;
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
