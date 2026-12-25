package org.speckitty.missionstatus.adapter.out.statuslog;

import java.nio.file.Path;

/**
 * The lock of one ledger file: {@code <ledger>.lock}, beside the ledger it guards, so in the storage layout
 * {@code <storage>/<mission_id>/status.events.jsonl.lock} ({@link LedgerLayout}; spec-kitty-events#404 and #418). It is keyed by the
 * ledger file itself, so every Events writer of the same ledger takes the same lock, whichever state directory it was started with, and
 * a second ledger in the same Mission folder has a lock of its own. It is not derived from Core's workspace arrangement, and no Core
 * writer takes it: Core writes status through the write service only (Operator ruling of 25 December 2026, "Services only").
 *
 * <p>The lock is a separate file, not the ledger: on Windows a byte-range lock is mandatory, so a lock on the ledger would block its
 * readers. It is an empty file, created with the ledger's first write (the write service creates nothing for a write it refuses on a
 * Mission with no ledger yet) and never removed (removing a lock file races with a writer that has opened it). The write service writes a
 * {@code .gitignore} into the storage directory that keeps lock files out of the user's commits.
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
