package org.speckitty.commandcli.application.write.port;

import java.util.function.BooleanSupplier;

/**
 * Byte-oriented, locked status log storage, addressed by the Mission's id: the store computes where the Mission's ledger is in the storage
 * it was configured with (spec-kitty-events#418), creates it on the first write, and never takes a location from a caller.
 */
public interface StatusLog {
  sealed interface LockResult<T> permits LockResult.Completed, LockResult.LockHeld, LockResult.Abandoned, LockResult.PersistenceFailed {
    record Completed<T>(T value) implements LockResult<T> {}
    record LockHeld<T>() implements LockResult<T> {}

    /** The wait for the Mission lock was given up because the service began to drain (D10); nothing was written. */
    record Abandoned<T>() implements LockResult<T> {}
    record PersistenceFailed<T>() implements LockResult<T> {}
  }

  @FunctionalInterface
  interface SessionWork<T> {
    T run(Session session);
  }

  /** What a tail repair did: its action, the fragment length it moved (0 unless quarantined) and the whole log it left. */
  record RepairResult(Action action, long movedBytes, byte[] bytesAfter) {
    public enum Action { NONE, COMPLETED, QUARANTINED }
  }

  /** Decides whether the fragment of a torn log is exactly one status row that folds after the prefix; false on any doubt. */
  @FunctionalInterface
  interface TailCheck {
    boolean isCompleteRow(byte[] prefix, byte[] fragment);
  }

  interface Session {
    byte[] currentBytes();

    /**
     * The log's bytes as stored, a torn tail included, without the tail check of {@link #currentBytes()}; read under the lock, never
     * through a link.
     */
    default byte[] storedBytes() {
      return currentBytes();
    }

    void appendAndSync(byte[] bytes);

    /**
     * Makes the ledger as it stands durable, changing nothing: what a replay under an Idempotency-Key does before it answers
     * {@code fsynced: true}, since the write that first appended the rows may have ended before its sync (spec-kitty-events#419).
     */
    void syncStored();

    /** The explicit, locked tail repair; never part of a write. A store without one keeps this refusal. */
    default RepairResult repairTail(TailCheck check) {
      throw new UnsupportedOperationException("repair");
    }
  }

  /**
   * Whether the Mission has a ledger in the store: its status log exists. A Mission without one gets it from its first write, and a write
   * refused for such a Mission leaves nothing behind.
   */
  boolean holdsLedger(MissionRef mission);

  /**
   * The ledger's bytes as stored, a torn tail included, read without its lock and never through a link (spec-kitty-events#402): what the
   * identity check of a Mission's other ledger reads before a write or a repair of one ledger ({@code OtherLedger}). Empty when the ledger
   * is absent or cannot be read; nothing is created. A store with a single ledger keeps this default.
   */
  default byte[] storedBytesOf(MissionRef mission) {
    return new byte[0];
  }

  <T> LockResult<T> withLock(MissionRef mission, long deadlineNanos, SessionWork<T> work);

  /**
   * As {@link #withLock(MissionRef, long, SessionWork)}, but a wait for the Mission lock ends in {@link LockResult.Abandoned} once
   * {@code abandon} is true (D10: a draining service stops waiting). {@code abandon} is consulted only while waiting, never once the
   * lock is held. A store that cannot abandon keeps this default, which ignores the signal.
   */
  default <T> LockResult<T> withLock(MissionRef mission, long deadlineNanos, BooleanSupplier abandon, SessionWork<T> work) {
    return withLock(mission, deadlineNanos, work);
  }
}
