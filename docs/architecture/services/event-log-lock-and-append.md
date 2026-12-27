---
title: Event-log lock and append
description: 'How command-cli appends to a ledger under the ledger''s own lock: one write and one sync, rollback, the Windows and macOS caveats, and torn-tail quarantine.'
doc_status: active
updated: 2026-12-27T00:00:00Z
type: Architecture
kind: Explanation
---

# Event-log lock and append

> **Current layout.** Each Mission has two ledgers in the write service's own storage (`--storage-dir`, by default
> `<root>/kitty-events`): `<storage>/<mission_id>/status.events.jsonl` (the work packages') and
> `mission.events.jsonl` (the Mission's own rows). Each has its own sibling lock file, `<ledger>.lock`
> ([ADR-0010](../../adr/0010-events-services-keep-ledgers-in-their-own-storage.md), #418). The service runs no git
> (#404), and Core writes through the service only (Operator ruling of 25 December 2026, "Services only"), so the lock
> excludes Events writers; a process that appends to a ledger without it is not excluded
> ([`LAUNCHER.md`](https://github.com/open-kitty/spec-kitty-events/blob/main/contracts/service-launch/LAUNCHER.md),
> "Every status write goes through the service").

## The lock

The `event-log` library's `adapter.out.ledger` package holds it
([README, "Package layout"](https://github.com/open-kitty/spec-kitty-events/blob/main/service/README.md)):
**`LedgerLocks.forThisOs()`** takes `flock(2)` through the Foreign Function and Memory API on Linux and macOS, and
`FileChannel.lock` on Windows. The lock file is a sibling of the ledger, never the ledger itself: a first write
takes it before the ledger exists, and on Windows a byte-range lock is mandatory, so a lock on the ledger would block
its readers. It is created on first use and never removed. `LedgerLockProcessTest` proves its exclusion across
processes, in `verifyAll` on Linux and in the `ledger-lock (windows)` job on Windows.

The primitive was chosen while Core's Python CLI still wrote the same logs and had to be excluded
([the lock-interop spike](./lock-interop-spike.md), #6193): `flock(2)` through FFM, because Java's `FileChannel.lock`
is an `fcntl` record lock that Linux keeps independent of the `fcntl.flock` Python took. Since #404 the lock is the
ledger's own, and since 13.0.0 no Core process writes a ledger, so the `lock-interop` job that drove Core's Python
peer at a pinned Core commit, and that pin, retired (#436, FR-042). No CI job checks out Core.

## The append

`adapter.out.statuslog` writes the bytes:

- **`StatusLogAppender`** takes the ledger's own lock (`LedgerLockPath`) with the time left to the caller's deadline
  and yields one `LockedStatusLogSession` for the ledger (`LedgerLayout`).
- **`LockedStatusLogSession`** reads the whole ledger under the lock, refuses a torn tail, then writes every new
  line in one `O_APPEND` write and `force()`s it. When the ledger is created it syncs the parent directory too. A
  failed or short write is rolled back by truncating to the size before the write and forcing again. One session
  permits one append. It takes encoded bytes, never rows: each line is the JCS form of a stored row, encoded by the
  write service (ADR-0012 D-1).
- **`EventLogBoundaryTest`** holds the package to itself, `adapter.out.ledger` and `java..`; the FR-010 architecture
  rule makes it the only package that opens a ledger for writing.
- **Native metadata.** The FFM downcalls (`open`, `flock`, `close`) are registered in
  `service/command-cli/src/main/resources/META-INF/native-image/org.speckitty/command-cli/reachability-metadata.json`,
  and `NativeDowncallMetadataTest` guards the three descriptors. The jar manifest carries
  `Enable-Native-Access: ALL-UNNAMED`, and the native build passes `--enable-native-access=ALL-UNNAMED`.

What a write guarantees:

- A write (one unit, a batch, an annotation, a fact or Mission rows) is **one `O_APPEND` write of whole lines**,
  synced with `fsync` before the answer. A refusal writes nothing, and a failed write is rolled back.
- A crash during the write is not all or nothing: it can leave the write's leading complete lines, and a torn tail.
  A retry under the same `Idempotency-Key` completes such a write, appending only the missing rows, once (FR-037);
  the torn tail is quarantined by the repair below. A write without a key has no such protection.
- On Windows there is no `O_APPEND` atomicity between processes, so the service holds the ledger's lock around the
  write.
- **Known limitation on macOS: durability against power loss** (#359). The sync is `FileChannel.force`, which calls
  `fsync`. On macOS, `fsync` hands the data to the drive but does not flush the drive's cache; only
  `fcntl(F_FULLFSYNC)` does. On a Mac, an acknowledged row survives a crash of the service or of the system's
  software, but may be lost if power fails before the drive writes its cache. The atomicity, the lock and the
  torn-tail handling are not affected. CI cannot check this. The Operator accepted it as a documented limitation on
  2026-12-19.

## Torn tails

A torn tail is what a write cut short by a crash leaves after the last newline.

- **Detection.** Every write refuses a ledger with a torn tail
  (`500 STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED`, nothing written); the write path never repairs. The read
  service treats an unterminated last line as not yet written: it serves the terminated lines, never the partial
  one, and writes the diagnostic `ledger_torn_tail` when it meets the same unterminated line unchanged on a later
  read (#404).
- **Repair.** `POST /api/v1/missions/{missionId}/status-log-repairs` is the only operation that changes a torn
  ledger ([#222](https://github.com/open-kitty/spec-kitty-events/issues/222)). It takes the same in-process turn and
  the same ledger lock as a write, under the same 10 s budget, and never runs inside a write. A Mission with no
  ledger is `404 MISSION_NOT_FOUND`, and nothing is created. It answers `none` (the ledger is empty or ends in LF)
  or `quarantined`: the fragment is appended to `<ledger>.torn` beside the ledger and forced, the directory is
  synced, the ledger's size is checked again, and only then is the ledger truncated to its last LF, forced and its
  directory synced. The truncate is the only step that removes bytes from the ledger. The work-package ledger's
  tail is never completed: a row is appended only by a write, which a keyed retry repeats exactly once (#436). The
  Mission's own ledger (`"ledger": "mission"`) still completes a tail that is exactly one Mission row of the
  Mission. The answer reports `readableAfterRepair`, whether the ledger now reads by the one fold.
- **Goldens.** `event-log/src/test/resources/torn-tail/repair-cases.json` holds the repair cases
  `StatusLogRepairGoldenTest` checks byte for byte.
