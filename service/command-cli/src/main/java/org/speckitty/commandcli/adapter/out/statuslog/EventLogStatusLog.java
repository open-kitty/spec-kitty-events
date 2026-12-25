package org.speckitty.commandcli.adapter.out.statuslog;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.function.BooleanSupplier;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.missionstatus.adapter.out.ledger.LockAbandonedException;
import org.speckitty.missionstatus.adapter.out.statuslog.LedgerLayout;
import org.speckitty.missionstatus.adapter.out.statuslog.StatusLockHeldException;
import org.speckitty.missionstatus.adapter.out.statuslog.StatusLogAppender;
import org.speckitty.missionstatus.adapter.out.statuslog.TailRepair;

/**
 * The status log store of the configured storage directory (spec-kitty-events#418): a Mission's ledger is
 * {@code <storage>/<missionId>/status.events.jsonl} ({@link LedgerLayout}), and its lock the ledger's own ({@code <ledger>.lock}). The
 * path is computed here from the Mission's id; the id has passed the strict grammar of {@link LedgerLayout#isMissionId}, so it is one
 * safe segment. It translates the event-log lock and persistence failures into the port's outcomes.
 *
 * <p>Safe resolution. The storage directory's real path is taken once, at startup. The Mission folder is created by the first write (no
 * folder is created for a write refused before it); a folder this store creates has its entry made durable by syncing the storage
 * directory. The folder is then checked, without following a link, before its lock file is opened, and checked again once the ledger
 * lock is held: it must be a directory whose real path is {@code <storage real path>/<missionId>}. A folder that is a link, or a storage
 * directory moved or replaced by a link since startup, fails the write ({@code PersistenceFailed}) before anything is created, read or
 * written through it. The ledger, its lock and its quarantine file are each opened without following a final link. What is left is the
 * window between the checks and the opens, in which a local user who can already write the storage directory swaps an ancestor; nothing
 * narrower than a handle-based open (which the JDK does not offer portably) closes it.
 */
public final class EventLogStatusLog implements StatusLog {

  /** Makes a directory's new entries durable; the seam lets a test see that the storage directory is synced. */
  @FunctionalInterface
  interface DirectorySync {
    void sync(Path directory) throws IOException;
  }

  private final StatusLogAppender appender;
  private final Path storage;
  private final DirectorySync directorySync;

  /** @param storage the real path of the configured storage directory, taken at startup */
  public EventLogStatusLog(StatusLogAppender appender, Path storage) {
    this(appender, storage, appender::syncDirectory);
  }

  EventLogStatusLog(StatusLogAppender appender, Path storage, DirectorySync directorySync) {
    this.appender = appender;
    this.storage = storage;
    this.directorySync = directorySync;
  }

  @Override
  public boolean holdsLedger(MissionRef mission) {
    try {
      BasicFileAttributes ledger =
          Files.readAttributes(LedgerLayout.statusLedger(storage, mission.missionId()), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      // a ledger that is a link or no regular file is still there: the locked session refuses to read it, rather than a write creating it
      return ledger != null;
    } catch (IOException absent) {
      return false;
    }
  }

  @Override
  public <T> LockResult<T> withLock(MissionRef mission, long deadlineNanos, SessionWork<T> work) {
    return withLock(mission, deadlineNanos, () -> false, work);
  }

  @Override
  public <T> LockResult<T> withLock(MissionRef mission, long deadlineNanos, BooleanSupplier abandon, SessionWork<T> work) {
    Path folder = LedgerLayout.missionFolder(storage, mission.missionId());
    try {
      createFolder(folder);
      requireOwnFolder(folder);
      return appender.withLedgerLock(folder, deadlineNanos, abandon, locked -> {
        requireOwnFolder(folder);
        return new LockResult.Completed<>(work.run(new Session() {
          @Override
          public byte[] currentBytes() {
            try {
              return locked.currentBytes();
            } catch (IOException exception) {
              throw new LogIOException(exception);
            }
          }

          @Override
          public byte[] storedBytes() {
            try {
              return locked.storedBytes();
            } catch (IOException exception) {
              throw new LogIOException(exception);
            }
          }

          @Override
          public void appendAndSync(byte[] bytes) {
            try {
              locked.appendAndSync(bytes);
            } catch (IOException exception) {
              throw new LogIOException(exception);
            }
          }

          @Override
          public RepairResult repairTail(TailCheck check) {
            try {
              TailRepair repair = locked.repairTail(check::isCompleteRow);
              return new RepairResult(RepairResult.Action.valueOf(repair.action().name()), repair.movedBytes(), repair.bytesAfter());
            } catch (IOException exception) {
              throw new LogIOException(exception);
            }
          }
        }));
      });
    } catch (StatusLockHeldException held) {
      return new LockResult.LockHeld<>();
    } catch (LockAbandonedException abandoned) {
      return new LockResult.Abandoned<>();
    } catch (IOException | LogIOException failure) {
      return new LockResult.PersistenceFailed<>();
    }
  }

  /**
   * The Mission's folder, created when absent, and the storage directory synced when it was, so the new folder's entry survives a crash
   * with the ledger it is about to hold; the storage directory itself must still be there (it is not created again).
   */
  private void createFolder(Path folder) throws IOException {
    try {
      Files.createDirectory(folder);
    } catch (FileAlreadyExistsException exists) {
      return; // checked next, without following a link
    } catch (NoSuchFileException storageGone) {
      throw new IOException("the storage directory is gone", storageGone);
    }
    directorySync.sync(storage);
  }

  /** Before the lock file is opened, and again under the lock: the folder is a directory, no link, and its real path is still the one the storage directory gives it. */
  private void requireOwnFolder(Path folder) throws IOException {
    BasicFileAttributes attributes = Files.readAttributes(folder, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    if (attributes.isSymbolicLink() || !attributes.isDirectory() || !folder.toRealPath().equals(folder)) {
      throw new IOException("the Mission folder is not where the storage directory puts it");
    }
  }

  private static final class LogIOException extends RuntimeException {
    private LogIOException(IOException cause) {
      super(cause);
    }
  }
}
