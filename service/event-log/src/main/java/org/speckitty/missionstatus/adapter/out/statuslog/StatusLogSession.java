package org.speckitty.missionstatus.adapter.out.statuslog;

import java.io.IOException;

/**
 * A single locked status-log transaction. It accepts encoded bytes, never rows, and mutates at most once: one append, or one tail
 * repair, never both.
 */
public interface StatusLogSession {

  /** Returns the whole current log, or an empty array when the file is missing or empty. A torn tail is refused unchanged. */
  byte[] currentBytes() throws IOException;

  /**
   * Returns the whole log as stored, a torn tail included, without the tail check of {@link #currentBytes()}: what a repair inspects. It
   * reads the ledger file itself and never follows a link to it (a linked ledger is refused, as every read of the session refuses it).
   */
  byte[] storedBytes() throws IOException;

  /** Appends complete LF-terminated lines in one write and syncs them before returning. */
  void appendAndSync(byte[] bytes) throws IOException;

  /**
   * Makes the log as it stands durable without changing it: forces the ledger file and syncs its folder. A replay under an
   * Idempotency-Key calls it before it answers {@code fsynced: true}, since the write that first appended the rows may have ended before
   * its own sync (spec-kitty-events#419). It is no mutation, so a session may still append or repair after it. A missing ledger, or one
   * that is a link, fails it and creates nothing.
   */
  void syncStored() throws IOException;

  /**
   * The only operation that may change a torn log, and never part of a write. A missing, empty or LF-terminated log is left untouched
   * ({@code NONE}, no file created). Otherwise {@code classifier} decides: a complete row gets exactly one LF ({@code COMPLETED}); any
   * other fragment is moved to {@code status.events.jsonl.torn} and the log truncated to its last LF ({@code QUARANTINED}). Under any
   * single fault no byte is lost (see {@link TailRepair}). Failures raise {@link PersistenceFailedException}, whose message names no
   * host path.
   *
   * @throws IllegalStateException the session already appended or repaired, or is closed
   */
  TailRepair repairTail(TailClassifier classifier) throws IOException;
}
