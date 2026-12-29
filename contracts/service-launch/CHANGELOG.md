# Changelog

All notable changes to the `service-launch` contract are recorded here, newest first. The module
version is the `info.version` of `openapi.yaml`, the release version (full lockstep,
[`../versioning-and-compatibility.md`](../versioning-and-compatibility.md)).

## 13.0.1-SNAPSHOT

## 13.0.0

### The launcher always names the storage directory (#465)

**Breaking.** `LAUNCHER.md`'s command line requires `--storage-dir`; the services have no default storage
directory, and a start without one exits 2 (usage) and creates nothing. The former default,
`<main working tree>/kitty-events`, was in the working tree a branch switch could take the ledgers away from. A
dedicated ledger worktree, committed and pushed by the launching client, is the recommended arrangement (Operator
ruling of 29 December 2026; ADR-0010, amendment of 2026-12-29).

## 13.0.0-rc.1

### The contract states its licence

`info.license` is `EUPL-1.2-or-later` (SPDX `EUPL-1.2+`), so the bundle in the release names the licence it is
distributed under (EUPL-1.2 Art. 5; the Operator's ruling "Before rc.1").

### Source citations removed (#436, Q-24)

No schema, property or parameter carries `x-source` any more, and the lint rule that required a citation on every
property of a resource schema is gone: the citations pointed at Python sources that retired with the package, or at
a Mission's scratch file, and the contract is itself the authority over the wire (ADR-0011). `x-derived` stays only
where it states a rule the description does not, its inputs naming a contract property or the Java class that
carries the rule. No validation changes; only `x-` annotations are removed.

### `LAUNCHER.md` follows the Events 13 wire (#436 WP06)

Documentation only; no schema changes. The sections on Missions in progress, Missions in flight and retries no
longer describe the retired behaviour: no five-minute clock gate on `at`, no `EVENTS_12_LOG`, no `replayed` or
`fsynced` in the acknowledgement. A keyed retry is decided from the ledger (equal, a prefix completed once,
otherwise `422`); a retry without a key appends again. Logging a Mission again stays consumer guidance only.

### Every pattern ends with the anchor guard `(?![\s\S])` (#386 item (b), #436 WP09, Q-15)

**Breaking.** The patterns of `EndpointFile` (the token, the instance id), `Handshake` (the service version, the
instance id, the repository id) and `Health` (the instance id) end with `(?![\s\S])` in place of a bare `$`, so
no engine, Python's `re` included, reads a value with a trailing line break as of the form. The launcher's own
checks match the whole text and already refused one.

### Added

The module (spec-kitty-events#436, FR-035): the launch routes both events services serve, kept apart from
the ledger contracts.

- `GET /handshake`, `GET /health` and `POST /shutdown`, in one shape for the write service (`command-cli`)
  and the read service (`mission-status-api`). The shapes are the ones `mission-write` and `mission-status`
  carried (#434), unchanged on the wire: `Handshake`, `Health` and `HealthStatus` as `mission-write` had
  them. The refusals are the shared `Problem`; each service keeps its own codes (the write service's
  `WRITE_TOKEN_INVALID` and `REQUEST_REFUSED`, the read service's `token_invalid` and `request_refused`).
  `POST /shutdown` declares the `Spec-Kitty-Write-Protocol` header optional: the write service requires
  it (400 without it), the read service takes none.
- `schemas/EndpointFile.yaml`: the schema of `endpoint.json`, with `contract` and `storage_dir` (#434). It
  is not a route's response, so the bundle does not carry it; the services' tests hold the file they write
  to it.
- `LAUNCHER.md`: one process contract for both services, merged from `mission-write`'s and
  `mission-status`'s. It now states the bearer rule for both: the scheme name is case-insensitive (RFC
  9110), the token is compared exactly.
- The published Python client `openkitty-events-service-launch-client`
  (`openkitty_events_service_launch_client`), generated from this module's bundle.

### Changed

- **A state directory an older build bound** (`binding.json` with a root and a storage directory but no
  service, written by development builds between #418 and #434) still exits 3 with
  `STATE_DIR_ROOT_MISMATCH`, but its stderr line now says so and advises removing the stale state
  directory or naming a new one. Before, it gave the root-mismatch advice ("start with the same flags"),
  which cannot succeed. No migration reads such a binding.

### Removed

Nothing yet: the module is new.

### Provisional

Nothing is provisional.
