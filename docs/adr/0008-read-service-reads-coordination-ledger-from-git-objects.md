---
title: 'ADR-0008 (D-1 withdrawn): the read service reads a coordination ledger from git objects'
description: 'D-1 withdrawn: there is no git-object adapter. Where the read service reads is ADR-0010 (#418): the write service''s storage, by mission_id.'
doc_status: active
updated: 2026-12-25T00:00:00Z
type: ADR
kind: ADR
authors:
  - human:stijn
related:
  - adr/0002-events-domain-owns-its-services
  - adr/0007-write-service-commits-coordination-status-by-ref
  - adr/0010-events-services-keep-ledgers-in-their-own-storage
---

# ADR-0008 (D-1 withdrawn): the read service reads a coordination ledger from git objects

**Title amended 2026-12-25 (#418):** the read service reads no git objects. The title is kept for the
record's history with D-1 marked withdrawn; where the service reads is
[ADR-0010](./0010-events-services-keep-ledgers-in-their-own-storage.md), which supersedes both amendments of
2026-12-25 below. D-2 to D-4 stand.

**Status:** Accepted (2026-11-08; accepted by the maintainer on 2026-11-07). Written for slice S9
([spec-kitty/spec-kitty#7284](https://github.com/spec-kitty/spec-kitty/issues/7284)) of epic
[spec-kitty/spec-kitty#7276](https://github.com/spec-kitty/spec-kitty/issues/7276), with
[ADR-0007](./0007-write-service-commits-coordination-status-by-ref.md).

**Amended again 2026-12-25 (#404):** D-1 (the git-object adapter) is withdrawn and the per-Mission
routes read no `meta.json`; see [Amendment of 2026-12-25 (#404): identity from the rows, no git
objects](#amendment-of-2026-12-25-404-identity-from-the-rows-no-git-objects).

**Amended 2026-12-25:** the read service resolves no coordination topology; the caller names the
ledger. `ReadDirResolver` is removed, and D-1's resolution of `refs/heads/<coord>` from
`meta.json`'s `coordination_branch` is withdrawn: see
[Amendment of 2026-12-25: the caller names the ledger](#amendment-of-2026-12-25-the-caller-names-the-ledger).
D-2 to D-4 are unchanged.

**Date:** 2026-11-06

**Deciders:** operator stijn-dejongh.

**Reader:** anyone changing where the Mission Status Read API (`service/`, the
`mission-status-api` deployable) reads a Mission's ledger, or its conformance against the
Python oracle.

**Technical Story:** [spec-kitty/spec-kitty#7284](https://github.com/spec-kitty/spec-kitty/issues/7284).
This is a new record, not an amendment of [ADR-0002](./0002-events-domain-owns-its-services.md):
ADR-0002 places the services here and decides nothing about where the read service reads.

Related records:

- [ADR-0007](./0007-write-service-commits-coordination-status-by-ref.md): the write side. Once the
  write service commits straight onto `refs/heads/<coord>`, there is no coordination worktree
  for the read service to read.
- Core **C-3** [2026-11-06-6](https://github.com/spec-kitty/spec-kitty/blob/main/docs/adr/4.x/2026-11-06-6-committed-ledger-is-the-coordination-blob.md) (Mission `lane-worktree-model-hardening-01M6QY1M`; the link
  resolves once the core pull request merges): for coordination topologies
  the committed ledger, and the publication seam of core ADR 2026-10-13-2 D-2, is the
  `status.events.jsonl` blob at `refs/heads/<coord>`; it amends core ADR 2026-10-01-2 D-3/D-6
  so the read API's pull reads git objects. C-3 also decides the `events tail` cursor. This
  record decides only how the Java read service does it.
- Core
  [ADR 2026-10-22-1](https://github.com/open-kitty/spec-kitty/blob/e1ff192fa07e67ff972a08590b149716cbac3e97/docs/adr/4.x/2026-10-22-1-the-java-write-service-is-the-canonical-event-writer.md)
  D-8 (the read service stays read-only and separate) and
  [ADR 2026-10-29-1](https://github.com/spec-kitty/spec-kitty/blob/main/docs/adr/4.x/2026-10-29-1-the-events-domain-and-its-java-services-live-in-spec-kitty-events.md)
  D-6/D-7 (the Python-oracle conformance and corpus comparisons).

## Context and Problem Statement

`ReadDirResolver`
([`service/src/main/java/org/speckitty/missionstatus/adapter/out/filesystem/ReadDirResolver.java`](https://github.com/spec-kitty/spec-kitty-events/blob/main/service/src/main/java/org/speckitty/missionstatus/adapter/out/filesystem/ReadDirResolver.java))
picks the directory a Mission's ledger is read from. For a stored `coord` or `lanes_with_coord`
topology it reads the coordination Mission directory
`.worktrees/<slug>-<mid8>-coord/kitty-specs/<slug>-<mid8>/` when it exists (DD-105), and
otherwise falls back to the primary directory. It reads no git: a husk is told from a
coordination worktree by the stored topology alone.

After ADR-0007 there is no coordination worktree. The committed tree of the coordination branch
is the only state. A resolver that reads a directory would read either nothing (and fall back to
the primary directory, which holds no coordination status) or a stale husk. The read service has
guarantees it must keep (core 2026-10-01-2 D-6, 2026-10-22-1 D-8, and architecture rule 10 in
`ArchitectureRules`): it never writes, takes no lock and **starts no process**.

## Decision Drivers

- Read what the writer committed, and nothing else (the resolved status surface is the only
  source of truth; operator ruling of 2026-11-06).
- Keep the read service's guarantees: read-only, no lock, no process.
- Keep the Python oracle parity: the same Mission yields the same answer from the Java service
  and the Python reducer.

## Considered Options

1. **An in-process reader of git objects** behind the existing source port (chosen).
2. **A `git cat-file --batch` subprocess.**
3. **Keep reading a directory**, and require a coordination worktree for reads.

## Decision Outcome

Chosen option 1. *(derived)* throughout.

### D-1: a git-object adapter of the event source port

- A new adapter of `MissionEventSource` (beside `FilesystemMissionEventSource`) reads a
  coordination Mission's ledger from git objects: resolve `refs/heads/<coord>` (the
  `coordination_branch` of the Mission's `meta.json`, read from the primary directory as today),
  take its commit's tree, and read the blob at `kitty-specs/<slug>-<mid8>/status.events.jsonl`.
- `ReadDirResolver`'s coordination case (rule 2, DD-105) answers "read the ref", not a directory.
  The other rules (own primary directory for `single_branch` and `lanes`, classification from
  `meta.json` and `lanes.json`) are unchanged.
- A ref that does not exist, or a tree without the path, is the same answer the oracle gives for
  a missing coordination ledger; the adapter does not fall back to a working tree.
- One read pins one tip: every file of one answer that lives on the coordination branch (the
  event log and any sibling the answer needs) comes from the same commit, so a concurrent write
  by ADR-0007 is seen whole or not at all. `meta.json` and `lanes.json` still come from the
  primary directory's working tree, as today, and are not part of that snapshot.
- **Which source, when.** Until migration step 4, `ReadDirResolver` is unchanged. From the
  release that ships ADR-0007's `coordination_ref_commit` (together with core
  [C-1](https://github.com/spec-kitty/spec-kitty/blob/main/docs/adr/4.x/2026-11-06-4-coordination-branch-written-by-commit.md)'s drain of the coordination worktrees, ADR-0007's precondition), every
  coordination Mission is read from the ref, whether or not a husk directory is left on disk;
  there is no period in which a worktree holds status the ref lacks.
- Parity with the oracle on a missing ref or path depends on core C-1/C-3 changing the oracle
  too: today's oracle falls back to the primary directory (`probe_coord_state`, UNMATERIALIZED).
  The Java side follows whatever answer that change gives; it does not keep the fallback alone.

### D-2: in process, read-only, no process

- The adapter reads the object database in process: loose objects, pack files and their
  indexes, packed refs and loose refs. It never takes a ref lock, writes nothing and starts no
  process.
- JGit is acceptable only pinned down, because its defaults break those guarantees: its
  `FS`/`SystemReader` starts processes to find the system config and the `git` executable, and
  `FS.FileStoreAttributes` writes probe files into the repository and saves them to
  `$XDG_CONFIG_HOME/jgit/config`. The adapter installs a `SystemReader` that reads no system or
  user config and starts nothing, and presets the file-store attributes so nothing is probed.
  If that cannot be guaranteed, the adapter is a minimal reader of loose objects, pack index v2
  and packs, and loose and packed refs, written here. Architecture rule 10 scans only this
  project's classes, so it cannot detect a library that breaks the guarantee; the runtime check
  in Confirmation does.
- A ref backend the reader does not support (for example `reftable`, if the library lacks it)
  is a named source fault, never a silent fallback to a directory.
- The library must build into the native image of the read service; that is checked by the
  native smoke tests before the adapter ships. If it cannot, this record is revisited, not
  bypassed with a subprocess.

### D-3: conformance

- The Python oracle and the corpus comparison (2026-10-29-1 D-6/D-7) gain a fixture with a
  coordination branch and **no** coordination worktree: both sides must read the ledger from the
  ref and agree.
- The existing coordination-worktree fixtures stay until core **C-1**'s migration retires the
  worktrees, so both shapes are compared during the transition.

### D-4: cursor and contract

- The `mission-status` contract's stream cursor is a byte offset with a content invariant.
  Whether it gains the commit it was taken at, and how a cursor taken on a coordination branch
  behaves after consolidation rewrites the bytes onto the target, is core **C-3**'s decision.
  If C-3 changes the cursor, the change lands in `mission-status` before its `1.0.0`; this record
  changes no contract.

### Scope

Nothing here builds the adapter: it follows ADR-0007's implementation at migration step 4.

## Consequences

### Positive

- The read service and the write service see one source of truth, the committed tree.
- The husk ambiguity of DD-105 disappears for new Missions.

### Negative

- The read service grows a dependency that parses git's on-disk formats, and its native-image
  build must accept it.
- "Reads no git state beyond the one `HEAD` file"
  ([read-write split](../architecture/services/read-write-split.md)) no longer holds once the
  adapter ships; the guarantee becomes "reads git objects and refs, never writes or locks them",
  and that page changes when this record is Accepted.

### Neutral

- Reads of `single_branch` and `lanes` Missions are unchanged.

## Confirmation

When the adapter lands: the oracle parity and corpus comparison pass on the no-worktree fixture;
architecture rule 10 still passes; the native image, run against a read-only copy of a
repository with no `git` on `PATH` and an empty `HOME`/`XDG_CONFIG_HOME`, answers a coordination
Mission, starts no process and writes no file anywhere; a read during a concurrent ref move
returns the answer of exactly one of the two tips; a missing ref and an unsupported ref backend
each give their named answer.

## Pros and Cons of the Options

### An in-process reader of git objects (chosen)

- Good: keeps no-process and no-lock; one consistent snapshot per read.
- Bad: a second reader of git's formats, beside C git.

### A `git cat-file --batch` subprocess

- Good: C git reads its own formats, every ref backend included.
- Bad: breaks "starts no process" and rule 10, which the read service has held since
  2026-10-01-2.

### Keep reading a directory

- Bad: contradicts ADR-0007 and the rulings; brings back the worktree that was retired.

## More Information

- Open question, with a default: if the library cannot read `reftable` repositories, option 2
  for those repositories only (default: a named source fault, pending an operator ruling).

## Amendment of 2026-12-25: the caller names the ledger

> **Superseded by [ADR-0010](./0010-events-services-keep-ledgers-in-their-own-storage.md)** (#418): the
> services keep the ledgers in their own storage, addressed by `mission_id`. This amendment is kept as the
> record of what #404 decided.

**Technical Story:** [#380](https://github.com/open-kitty/spec-kitty-events/issues/380), landed by
[#387](https://github.com/open-kitty/spec-kitty-events/pull/387); the Operator's ruling of
25 December 2026, "The caller passes the ledger path".

**What changes.**

- The read service no longer decides which directory a Mission's status log is read from.
  `ReadDirResolver` and its rules (the stored `topology`, `coordination_branch`, the `lanes.json`
  signal and the `lane-planning` lane, the `.worktrees/<slug>-<mid8>-coord` directory, DD-99 to
  DD-106) are removed in #387, with the coordination resolver cases and fixtures.
- Each per-Mission route (`GET /missions/{missionId}/history`, the work package history route,
  and the Mission-scoped stream) takes `missionDirectory`: the Mission directory whose
  `status.events.jsonl` is read, relative to the project root, named by the caller as a write
  names its `missionDirectory`. The directory must hold a `meta.json` whose `mission_id` is the
  Mission asked for. The listing reads the status log beside each `meta.json` under
  `kitty-specs/`.
- D-1's resolution of `refs/heads/<coord>` from the `coordination_branch` of the Mission's
  `meta.json` is withdrawn. When the git-object adapter is built (it is still not, as D-1's
  "Which source, when" says), the caller names the ref and the path in its tree, as a write's
  `destinationRef` and `missionDirectory` do (ADR-0007 as amended the same day); the read
  contract gains the parameter for the ref then. The service reads what it is pointed at and
  does not fall back to any other location.

**Unchanged.** D-2 (in process, read-only, no process), D-3 (conformance, now without the
coordination-worktree fixtures, which went with the resolver) and D-4 (the cursor).

## Amendment of 2026-12-25 (#404): identity from the rows, no git objects

> **Superseded by [ADR-0010](./0010-events-services-keep-ledgers-in-their-own-storage.md)** (#418): the
> services keep the ledgers in their own storage, addressed by `mission_id`. This amendment is kept as the
> record of what #404 decided.

**Technical Story:** [#404](https://github.com/open-kitty/spec-kitty-events/issues/404). Rulings as in
ADR-0007's amendment of the same name: a configured root is the storage boundary, Mission identity
comes from the ledger's rows and never `meta.json`, and Events does not discover records through Git
topology. The Operator also ruled that "services only" covers reads: Core reads status through the
read service and its client, not by parsing the file.

**What changes.**

- **D-1 is withdrawn.** No git-object adapter is to be built: a ledger on a coordination branch is
  read from the checkout that holds it (a coordination worktree under the project root), which the
  caller names like any other Mission directory. The read service, like the write service, runs no
  git.
- **The previous amendment's "the directory must hold a `meta.json` whose `mission_id` is the
  Mission asked for" is withdrawn.** A per-Mission route (both history routes and the scoped stream)
  reads no `meta.json`: the directory must exist under the project root, no link, and a log holding
  a row whose `mission_id` is another Mission's is an unknown Mission (404). The write service
  applies the same rule, so the two sides trust `missionDirectory` alike (issue #404, comment 1,
  item 2).
- **The listing and the unscoped stream are left as they are**: they enumerate `kitty-specs/` and
  read each `meta.json`, pending an architectural decision that will likely move them to a
  Mission/undertaking storage domain. `MissionHead` drops the `meta.json` members, which the listing
  serves through the new `MissionIdentity`; `MissionDetail` carries none.
- **An unterminated last line is not yet written.** The write service appends in another process; a
  read that meets a row whose newline has not landed serves the rows before it and refuses nothing
  (rows L4 and L4b no longer answer `500 ledger_torn_tail`). A torn tail that persists stays
  fail-loud as a diagnostic (Operator ruling of 25 December 2026, "Add a diagnostic"): a read that
  finds the ledger stamp (size, modification time, file, terminated length, last terminated line)
  unchanged since an earlier read that met the unterminated line still serves the terminated rows
  with 200 and writes `ledger_torn_tail`; the first read that meets it writes nothing, since an
  append may be in flight. The read service takes no lock: a rows
  rollback after a failed sync can still be seen for an instant (a stream reports the shrink as
  `log-truncated`), which a shared ledger lock would close at the cost of a lock file the read-only
  service would have to create and a lock on every read.

**Unchanged.** D-2 (in process, read-only, no process), D-3 (conformance) and D-4 (the cursor).

