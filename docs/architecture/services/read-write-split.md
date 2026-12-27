---
title: The read-write split
description: 'The CQRS split of Events: the write service as the one writer of the ledgers, the read-only Mission Status Read API, and what each decides and does not.'
doc_status: active
updated: 2026-12-27T00:00:00Z
type: Architecture
kind: Explanation
---

# The read-write split

> **Where this code lives.** The code described here lives in this repository, under
> [`service/`](https://github.com/open-kitty/spec-kitty-events/tree/main/service) and
> [`contracts/`](https://github.com/open-kitty/spec-kitty-events/tree/main/contracts), imported from core at
> `512567eee71e31bb39f580c4f7acf8b865e9d1b2` with its history
> ([ADR-0002](../../adr/0002-events-domain-owns-its-services.md)).

Events splits commands from queries. One service writes the ledgers and is their only writer; one service reads
them and never writes. Both share the `domain-model` library ([overview](./overview.md)), so they read a ledger line
by one rule (F0) and fold a ledger by one fold (`LedgerFold`): the write service's continuity check and every read
projection cannot disagree about what a ledger records
([ADR-0012](../../adr/0012-events-13-wire-semantics-record-order-and-factual-projections.md)).

## The write side: one writer

- **One writer per ledger.** The write service is the only writer of the ledgers in its storage, under each ledger's
  own lock ([ADR-0010](../../adr/0010-events-services-keep-ledgers-in-their-own-storage.md)). Core writes through it
  only, with the generated `mission-write` client (Operator ruling of 25 December 2026, "Services only").
- **It records; Core decides.** It checks that a row is of the contract's form and that a transition or a Mission
  move continues the record, and nothing else: which move is legal, who may make it, and whether evidence or review
  suffices are Core's, under the definitions Charter provides (#380, Operator rulings "Recorder only" and "Ledger
  checks only").
- **One resident service per repository**, on its main working tree, so every worktree reaches the same service and
  the same storage. See the [write-service protocol](./write-service-protocol.md).

**History.** Core
[ADR 2026-10-22-1](https://github.com/open-kitty/spec-kitty/blob/4eecb12414dac53432f4af21ba958d199d5ce808/docs/adr/4.x/2026-10-22-1-the-java-write-service-is-the-canonical-event-writer.md)
first made the one writer a Java service, "the command side of a CQRS split". Core
retired that ADR in Operation Alexandria (#424); the link above is pinned to a Core commit that still
holds it. Its D-3, D-4 and D-6, and the "native first" part of D-5, no longer describe this service
(the JVM jar, the named refusal and "no Python writer" still hold): the service decides no legality (#380; spec C-008), the service runs no git (#404), it keeps each ledger in its own
storage addressed by `mission_id`
([ADR-0010](../../adr/0010-events-services-keep-ledgers-in-their-own-storage.md)), and native builds
are optional (proposed in Wayfinder ADR-0010, which [ADR-0009](../../adr/0009-macos-runs-the-service-jars.md)
applies to macOS). What that record still explains is why the writer is a resident Java service per
repository. The Operator ruled for a Java service because it reuses the read side's domain models and
leaves room for other deployments, such as a database-backed ledger. Three options were rejected: a
Python in-process writer (the models kept twice, and storage tied to the CLI), a native binary run per
command (a process start and a re-fold of state on every transition), and a daemon per worktree (one
repository's writes split across processes, bringing cross-process locking back).

## The read side: the Mission Status Read API

Core
[ADR 2026-10-01-2](https://github.com/open-kitty/spec-kitty/blob/4eecb12414dac53432f4af21ba958d199d5ce808/docs/adr/4.x/2026-10-01-2-mission-status-read-api-and-dashboard-extraction.md)
replaced the CLI-bundled dashboard with this API. What it decides, and what ships
([`service/README.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/service/README.md)):

- **Records and factual views** (Operator ruling of 25 December 2026): the stored lines in `event_id` order, as
  written and unredacted, and the projections one fold computes (a work package's state, last transition, claim
  slots, subtasks and review; a Mission's counts and position). It derives no progress, lifecycle status, next
  action, readiness, lane legality or phases.
- **Events 13 only:** a line written for Events 12 is no stored row, so its ledger is unparseable; read such a ledger
  with a 12.x release.
- **Read-only:** it never writes to the project, takes no lock, starts no process and reads no git state.
- **Loopback only:** it binds `127.0.0.1` (BindGuard), takes a bearer token on every route, and refuses a foreign
  `Host`, a foreign `Origin` and `Sec-Fetch-Site: cross-site` with `403 request_refused`.
- **Fail-loud reads:** a fault is never answered as a healthy success; the README's table gives each condition an
  observable and a diagnostic code.
- **Allowlist:** the reads open exactly the paths of the "Read allowlist". A test compares the list with its
  constant in the code (`Allowlist`), entry for entry.
- **Verification:** the fold's own tests and the golden ledgers served over HTTP (`LedgerGoldenTest`). Nothing
  compares it with Core's Python any more (#389, #436).

## What retired with the split's first design

The writers-and-readers map core drew in October 2026 ([event ledger writers and
readers](./event-ledger-writers-and-readers.md), a historical record) had Core writing about fifteen logs itself, a
Python package as the contract writer and reducer, and the Java read API conformance-gated against the Python
reducer. In 13.0.0 the package retired (ADR-0011): there is one implementation, the services, and Core reads and
writes through them.
