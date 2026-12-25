package org.speckitty.missionstatus.adapter.out.statuslog;

import java.nio.file.Path;

/**
 * The lock of one ledger file: {@code <ledger>.lock}, beside the ledger it guards (spec-kitty-events#404, Operator ruling of
 * 25 December 2026, "Events lock by the ledger"). It is keyed by the ledger resource itself, so every Events writer that names the same
 * ledger takes the same lock, whatever root it was started on, and none takes it for another ledger. It is not derived from Core's
 * workspace arrangement (no git common dir, no Mission directory basename), and it is not Core's {@code feature_status_lock}: a writer
 * that appends to the ledger without this lock is not excluded.
 *
 * <p>The lock is a separate file, not the ledger: the ledger may not exist yet when a first write takes the lock, a lock on the ledger
 * itself would create it for a refused write, and on Windows a byte-range lock is mandatory, so a lock on the ledger would block its
 * readers. The file is created on first use and never removed (removing a lock file races with a writer that has opened it).
 */
public final class LedgerLockPath {

  /** The suffix appended to the ledger's file name. */
  public static final String SUFFIX = ".lock";

  private LedgerLockPath() {}

  /**
   * Returns {@code <ledger>.lock}.
   *
   * @param ledger the absolute path of the ledger file
   */
  public static Path of(Path ledger) {
    if (ledger == null || !ledger.isAbsolute() || ledger.getFileName() == null) {
      throw new IllegalArgumentException("the ledger must be an absolute file path");
    }
    return ledger.resolveSibling(ledger.getFileName().toString() + SUFFIX);
  }
}
