---
title: Glossary
description: The vocabulary of the Events contracts and services — rows, stored lines, event_id, record order, projections, anomalies, the services and their launcher.
doc_status: active
updated: 2026-12-28T00:00:00Z
kind: Glossary
okf_version: "0.2"
---

# Glossary

The terms the contracts and the services use, with a pointer to where each is defined in depth. Terms of the
retired Python package (the `Event` envelope, the Lamport clock, the total order, reducers, the conformance corpus,
forbidden keys) are not used from 13.0.0; `COMPATIBILITY.md` says why each went.

### Contract module
One OpenAPI module under `contracts/`: `mission-write`, `mission-status` or `service-launch`. Every module carries
the release version (full lockstep). See [versioning & compatibility](/api/versioning-and-compatibility/).

### Row
What a writer sends for the record. A **work-package row** (`WorkPackageRow`) is a transition, an annotation or an
operational fact, told apart by `kind`; a **Mission row** (`MissionRow`) is one of 33 variants, told apart by
`event_type`. Every form is closed except the named open objects.

### Stored line
One line of a ledger: the JCS form (RFC 8785) of `{event_id, idempotency_key?, sent_at, activation_id?, row}`, `row` the request's
row unchanged (`StoredWorkPackageRow`, `StoredMissionRow`). History serves it as written.

### `event_id`
The ULID the write service mints for each row. A request carries none. Ascending `event_id` is the **record order**,
the order the service received the rows in; every projection folds in it.

### `at`
The time the writer says the fact occurred. Checked for its form only; never used to order rows or compared with a
clock.

### `sent_at`
The time the client says it sent the write (`Sent-At` header), stored on every line the write appends and served as
sent.

### `activation_id`
The id of the Charter activation the writer's project works under (optional `Activation-Id` header), stored on every
line the write appends and served as sent. It identifies the project, so that ledgers can be aggregated per project;
Events never resolves it.

### Idempotency key
The optional `Idempotency-Key` header of a write, stored as the lines' `idempotency_key`. A retry with the same key
and rows appends nothing (or completes a write cut short); without a key, a retry appends again.

### State name
A work package's recorded state (`from_lane`, `to_lane`): an open name of the lifecycle definition the row carries,
1 to 64 code points, compared by code point. See [state names](/api/lane-vocabulary/).

### Definition
The `definition` a row carries: the reference to the lifecycle or Mission definition the row was made under. Events
records it; it does not interpret it.

### Projection
What the read service folds from a ledger and serves: a work package's state, its last transition, claim slots,
subtasks and review, a Mission's position and counts. Projections state facts and judge nothing. See
[record order and projections](/architecture/ordering-and-reduction/).

### Anomaly
A typed report (`FoldAnomaly`) of something the record holds that a projection could not apply: a transition that
does not continue the state held, a conflicting duplicate `event_id`, a fact of an unknown type. Reported, never
refused.

### Conflicting identity
Two or more lines that share an `event_id` and differ as JCS. None of them folds, history serves none of them, and
the projection they touch is marked (`conflicts`, `missionPositionConflicts`).

### Open enum, open object
An enum marked `x-enum-open` (the write and read refusal codes and reasons, `FoldAnomalyReason`) or an object marked
`x-open: writer-vocabulary` (for example `policy_metadata`). A client keeps a value or member there that it does not
know; everywhere else it refuses one.

### Write service
`command-cli`: the loopback service that validates rows against `mission-write` and appends them. See
[`service/command-cli/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/command-cli/README.md).

### Read service
`mission-status-api`: the loopback, read-only service that serves the ledgers' records and projections. See
[running the service](/guides/running-the-service/).

### Storage directory
Where the write service keeps the ledgers, `<storage>/<mission_id>/`: the required `--storage-dir`, with no default (#465);
a dedicated ledger worktree is the recommended place. Both services are given the same one.

### Launcher
The Core-side piece that finds or starts a service instance for a repository: it resolves a pinned asset, spawns
`serve --root <main working tree> --state-dir <state directory> --storage-dir <dir>`, waits for readiness
(`endpoint.json`, handshake, health) and stops the instance. See
[`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md).

### `endpoint.json`
The file a service publishes in its state directory once bound: `schema_version`, the loopback host, the port, the
bearer token, the `instance_id`, `pid`, the protocol versions it speaks, `started_at`, `contract` and `storage_dir`.

### CloudEvents convention
The CloudEvents 1.0 envelope a stored line can be written in, with one registry type per stored row form. A
convention only: no route speaks CloudEvents. See [the envelope](/api/envelope/).
