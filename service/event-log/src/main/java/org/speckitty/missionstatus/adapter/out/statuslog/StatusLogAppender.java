package org.speckitty.missionstatus.adapter.out.statuslog;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import org.speckitty.missionstatus.adapter.out.ledger.LedgerLock;
import org.speckitty.missionstatus.adapter.out.ledger.LedgerLockTimeoutException;
import org.speckitty.missionstatus.adapter.out.ledger.LedgerLocks;

/**
 * Runs byte-oriented status-log work under the ledger's own lock, {@code <missionFolder>/status.events.jsonl.lock}
 * ({@link LedgerLockPath}, spec-kitty-events#404 and #418). It excludes every writer that takes the same lock, and only those: a writer
 * that appends to the ledger without it is not excluded, which is why every status write goes through the write service.
 *
 * <p>The caller shares one deadline between its in-process turn and this lock. Calls are not reentrant: a callback must
 * not call {@code withLedgerLock} for the same ledger. A session closes when its callback returns or throws.
 *
 * <p>Every deadline passed in is absolute in the time base of this appender's nano clock ({@code System::nanoTime} unless one is
 * injected), so the lock wait and the caller's budget are computed from one clock.
 */
public final class StatusLogAppender {

  private final LedgerLock lock;
  private final FileOps files;
  private final LongSupplier nanoClock;

  public StatusLogAppender() {
    this(System::nanoTime);
  }

  /** As the default appender, but reads {@code nanoClock} for the time remaining to each deadline. */
  public StatusLogAppender(LongSupplier nanoClock) {
    this(LedgerLocks.forThisOs(), new JdkFileOps(), nanoClock);
  }

  StatusLogAppender(LedgerLock lock, FileOps files) {
    this(lock, files, System::nanoTime);
  }

  StatusLogAppender(LedgerLock lock, FileOps files, LongSupplier nanoClock) {
    this.lock = lock;
    this.files = files;
    this.nanoClock = nanoClock;
  }

  /** Work performed while the ledger lock is held. */
  @FunctionalInterface
  public interface SessionWork<T> {
    T run(StatusLogSession session) throws IOException;
  }

  /**
   * Takes {@code <missionFolder>/status.events.jsonl.lock} with the time remaining to {@code deadlineNanos}, then yields one session
   * for {@code <missionFolder>/status.events.jsonl}.
   */
  public <T> T withLedgerLock(Path missionFolder, long deadlineNanos, SessionWork<T> work) throws IOException {
    return withLedgerLock(missionFolder, deadlineNanos, () -> false, work);
  }

  /**
   * As above, but the wait for the lock ends in {@link org.speckitty.missionstatus.adapter.out.ledger.LockAbandonedException} once
   * {@code abandon} is true. The signal is consulted only while waiting; a held lock is never given up, and {@code work} always runs to
   * its end.
   */
  public <T> T withLedgerLock(Path missionFolder, long deadlineNanos, BooleanSupplier abandon, SessionWork<T> work)
      throws IOException {
    return withLedgerLock(missionFolder, LedgerLayout.STATUS_LEDGER, deadlineNanos, abandon, work);
  }

  /**
   * As above, for the ledger {@code ledgerName} of the Mission's folder ({@link LedgerLayout#STATUS_LEDGER} or
   * {@link LedgerLayout#MISSION_LEDGER}, spec-kitty-events#402): its own lock, {@code <missionFolder>/<ledgerName>.lock}, and one session for
   * {@code <missionFolder>/<ledgerName>}. Two ledgers of one Mission never share a lock.
   */
  public <T> T withLedgerLock(Path missionFolder, String ledgerName, long deadlineNanos, BooleanSupplier abandon, SessionWork<T> work)
      throws IOException {
    if (!LedgerLayout.STATUS_LEDGER.equals(ledgerName) && !LedgerLayout.MISSION_LEDGER.equals(ledgerName)) {
      throw new IllegalArgumentException("not a ledger of the layout");
    }
    Path ledger = missionFolder.toAbsolutePath().resolve(ledgerName);
    Path lockPath = LedgerLockPath.of(ledger);
    long remaining = Math.max(0L, deadlineNanos - nanoClock.getAsLong());
    try (LedgerLock.Held held = acquire(lockPath, remaining, abandon)) {
      LockedStatusLogSession session = new LockedStatusLogSession(ledger, files);
      try {
        return work.run(session);
      } finally {
        session.close();
      }
    }
  }

  /**
   * The ledger {@code ledgerName} of the Mission's folder as stored, a torn tail included, read without its lock and never through a link
   * (spec-kitty-events#402): what the write service reads of a Mission's other ledger to find a row of another Mission before it writes or
   * repairs one ledger. Empty when the ledger is absent from an existing folder; any other fault is thrown.
   */
  public byte[] storedBytes(Path missionFolder, String ledgerName) throws IOException {
    if (!LedgerLayout.STATUS_LEDGER.equals(ledgerName) && !LedgerLayout.MISSION_LEDGER.equals(ledgerName)) {
      throw new IllegalArgumentException("not a ledger of the layout");
    }
    return files.read(missionFolder.toAbsolutePath().resolve(ledgerName));
  }

  /**
   * Makes the new entries of {@code directory} durable (a no-op on Windows, where NTFS journals them): the write service syncs the storage
   * directory after it creates a Mission folder in it, so the folder survives a crash with the ledger it is about to hold.
   */
  public void syncDirectory(Path directory) throws IOException {
    files.syncDirectory(directory);
  }

  private LedgerLock.Held acquire(Path lockPath, long remainingNanos, BooleanSupplier abandon) throws IOException {
    try {
      return lock.acquire(lockPath, Duration.ofNanos(remainingNanos), abandon);
    } catch (LedgerLockTimeoutException e) {
      throw new StatusLockHeldException(lockPath, e);
    }
  }
}
