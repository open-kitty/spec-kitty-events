# Launcher contract

The process contract between the launcher (core's CLI launcher) and the read service this module
describes, `mission-status-api`: how the service is started, how the launcher knows it is ready,
and how it is stopped. It is prose, not OpenAPI: it binds the process around the HTTP contract in
[`openapi.yaml`](./openapi.yaml), and it moves with this module's `info.version` and its
[`CHANGELOG.md`](./CHANGELOG.md).

**Status.** The Operator ruled on 26 December 2026 that the read service gets the write service's
launcher contract ("Mirror write launcher",
[#434](https://github.com/open-kitty/spec-kitty-events/issues/434)); the shapes below were agreed
with Core's consumer (open-kitty/spec-kitty#8538, S1b-α). It is the write service's contract,
[`../mission-write/LAUNCHER.md`](../mission-write/LAUNCHER.md), applied to the read service: where
this document says "as the write service", the rule is the one written there. The read/write split
stays: Core launches two services, each with its own state directory, binding, endpoint file, lock
and token, on the same root and the same storage directory.

Every path below is under the contract's server prefix `/api/v1` (`GET /api/v1/handshake`,
`GET /api/v1/health`, `POST /api/v1/shutdown`).

## Start

The launcher runs
`<binary> serve --root <absolute directory> --state-dir <absolute path> [--storage-dir <absolute path>] [--idle-timeout <seconds>]`,
the write service's command line. Without `--storage-dir` the storage directory is `<root>/kitty-events`;
without `--idle-timeout`, 1800 seconds. Any other command line exits 2 and publishes nothing: the keys of
the service before #434 (`--mission-status.project-root`, `--mission-status.storage-dir`,
`--mission-status.port`) included, and any `--server.*` or `--spring.*` key, since the application takes
no command-line properties. The service logs to stdout and stderr, which the launcher appends to
`service.log`.

- `--root` is the repository the service serves, as the write service: an existing directory whose real
  path the service takes at startup. Its digest is the handshake's `repositoryId`, and the default storage
  directory is under it. **The root is the same from every checkout of the repository:** Core's launcher
  passes the repository's main working tree (the first `worktree` entry of
  `git worktree list --porcelain`), never the top level of the linked worktree it runs in.
- `--state-dir` is the read service's own directory: its single-instance lock, its endpoint file, its
  binding and the launcher's log. Core's launcher names `<git common dir>/spec-kitty-read-service`, the
  sibling of the write service's `<git common dir>/spec-kitty-write-service`; the common dir is
  `git rev-parse --path-format=absolute --git-common-dir`, the same from every checkout. The two state
  directories are separate: each service has its own binding, endpoint file, lock and token. The service
  creates the directory owner-only when it is absent (its parent must exist), and refuses (exit 1, nothing
  published) a symbolic link, a path that exists and is no directory, an existing directory that others can
  reach, and a state directory inside the storage directory, as the write service does.
- `--storage-dir` is where the ledgers are read from. **Core passes the same `--storage-dir` to both
  services**, so the read service serves what the write service wrote. It must be a normal absolute path,
  without `.` or `..` segments (exit 2 otherwise). A storage directory that is a symbolic link, or that
  exists and is no directory, exits 1. The read service never creates the storage directory or anything in
  it: the write service does at its start, and until it has, the read service lists no Mission.

### The binding of a state directory

As the write service: the first service started on a state directory records itself (its program name,
`mission-status-api`), the root and the storage directory it serves in `<state-dir>/binding.json` (both
real paths; a storage directory that does not exist yet is recorded where it will be once links are
followed). A later start on the same state directory with another root or another storage directory, or
of the other service (the write service, `command-cli`), exits **3** and publishes nothing; its first line on
stderr names the error `STATE_DIR_ROOT_MISMATCH`. So the two services never share a state directory, its
lock or its endpoint file, even when a launcher names the same one for both. This holds while the bound
service runs and after it stopped. The read service fails closed this way when Core passes it a storage
directory its binding disagrees with. To move, stop the service, remove `<state-dir>/binding.json`, and
start it with the new flags.

## Exit codes

One table for both services; the write service's
[exit codes before the server starts](../mission-write/LAUNCHER.md#exit-codes-before-the-server-starts)
are the same.

| Code | When | Published |
|---|---|---|
| `0` | Another instance holds the state directory's lock; or the service stopped after a shutdown request or its idle timeout | Nothing at a refused start; at a stop the endpoint file is removed |
| `1` | The storage directory or the state directory cannot be prepared or is refused (a link, no directory, a state directory others can reach or inside the storage directory); the bind address is not `127.0.0.1`; the endpoint file cannot be published | Nothing |
| `2` | The command line is not the form above (a relative path, a `.` or `..` segment in `--storage-dir`, an unknown or repeated flag, an idle timeout that is not a positive whole number of seconds) | Nothing |
| `3` | `STATE_DIR_ROOT_MISMATCH`: the state directory is bound to the other service, or to another root or storage directory | Nothing |

## Single instance

The service checks the binding, then takes `<state-dir>/service.lock`, records the binding when there is
none, and publishes `<state-dir>/endpoint.json` by writing a temporary file and renaming it into place, as
the write service does. If the lock is held, it exits 0 without publishing. Its log file is
`<state-dir>/service.log`.

### The endpoint file

The read service's `endpoint.json` has the write service's keys, so Core parses both with one reader, and
both services add the last two:

```json
{"schema_version":1,"host":"127.0.0.1","port":49731,"token":"<43 characters>","instance_id":"01M5Z6N54A59R5FVKJRAGZNTVK","pid":4242,"protocol_versions":[1],"started_at":"2026-12-26T10:00:00.123Z","contract":{"name":"mission-status","version":"1.0.1-SNAPSHOT"},"storage_dir":"/work/repo/kitty-events"}
```

- `port` is the port the operating system picked: the service binds port 0, on `127.0.0.1` only.
- `token` is the bearer token of this instance: 32 random bytes, URL-safe base64 without padding, new at
  every start. Every route takes it (below).
- `instance_id` is the ULID the service minted at start; the handshake and the health answer it.
- `protocol_versions` lists the protocol majors the service speaks (`[1]`).
- `started_at` is the publish time, ISO-8601 with an offset.
- `contract` names the contract the service serves: `mission-status` and the `info.version` of the contract
  document it serves at `GET /api/v1/openapi.yaml`. The write service's is `mission-write` and its version.
- `storage_dir` is the storage directory the service bound: the real path its binding records, with forward
  slashes.

The file follows the write service's file-safety rules: a regular file, never a symbolic link, mode 0600 (an
owner-only ACL on Windows) in the 0700 state directory, published whole by a rename, at most 64 KiB, and its
`host` is the loopback address. The service removes it at its stop while it still names this instance.

## Authentication

Every request, on every path (an unknown path and the contract document included), must carry exactly one
`Authorization: Bearer <token>` with the endpoint file's token (the scheme name is case-insensitive, as RFC 9110
has it; the token is not). Otherwise the service answers 401, the shared
Problem with the code `token_invalid` and `WWW-Authenticate: Bearer`
([`responses/TokenInvalid.yaml`](./responses/TokenInvalid.yaml)). The Host/Origin guard runs first (403
`request_refused`). The token is compared in constant time and never logged or echoed. The event stream takes
it too, so a client opens it with the header (a browser's `EventSource` cannot send one; the service has no
browser client).

## Ready

Ready means all three, as for the write service:

1. `endpoint.json` is present;
2. `GET /handshake` (bearer) returns an `instanceId` equal to the endpoint file's `instance_id`, a
   `repositoryId` equal to the SHA-256 of the real path of the root, written with forward slashes, and
   `protocolVersions` that intersect the launcher's;
3. `GET /health` returns `status: ready` ([`schemas/HealthStatus.yaml`](./schemas/HealthStatus.yaml):
   `ready` or `draining`).

## Stop

`POST /shutdown` (bearer) drains and exits: it answers `202` at once and health reads `draining`. The service
finishes the reads it holds (at most 5 s), ends its open event streams, removes its endpoint file while it
still names its own instance and exits 0. After its idle timeout without a request, the service drains and
exits the same way; an open event stream is a request, so a subscribed client keeps the service up (a client
that went away is noticed at the stream's next heartbeat, at most 30 s later). If the
process is still running after 10 s and its pid still matches the endpoint's instance, the launcher falls back
to `SIGTERM` (`TerminateProcess` on Windows); on `SIGTERM` the service still removes its own endpoint file.

## Protocol version

The read service speaks major `1` and lists it in its endpoint file and its handshake. Its routes take no
protocol header: there is one major. A later major would be negotiated as the write service's is (the
`Spec-Kitty-Write-Protocol` mechanism), not by a header of its own.
