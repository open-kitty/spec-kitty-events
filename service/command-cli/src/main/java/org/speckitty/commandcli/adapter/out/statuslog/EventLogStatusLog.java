package org.speckitty.commandcli.adapter.out.statuslog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.missionstatus.adapter.out.ledger.LockAbandonedException;
import org.speckitty.missionstatus.adapter.out.statuslog.StatusLogAppender;
import org.speckitty.missionstatus.adapter.out.statuslog.StatusLockHeldException;
import org.speckitty.missionstatus.adapter.out.statuslog.TailRepair;

/** Translates event-log lock and persistence failures into application-port outcomes; the lock is the ledger's own (#404). */
public final class EventLogStatusLog implements StatusLog {
  /** The Mission's status log, in its directory. */
  private static final String STATUS_LOG = "status.events.jsonl";

  private final StatusLogAppender appender;
  private final Path root;

  /** @param root the real path of the service's root; a Mission's directory is resolved against it */
  public EventLogStatusLog(StatusLogAppender appender, Path root) {
    this.appender = appender;
    this.root = root;
  }

  @Override
  public <T> LockResult<T> withLock(MissionRef mission, long deadlineNanos, SessionWork<T> work) {
    return withLock(mission, deadlineNanos, () -> false, work);
  }

  @Override
  public <T> LockResult<T> withLock(MissionRef mission, long deadlineNanos, BooleanSupplier abandon, SessionWork<T> work) {
    try {
      return appender.withLedgerLock(root.resolve(mission.directory()), deadlineNanos, abandon, locked -> {
        try {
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
                Path log = root.resolve(mission.directory()).resolve(STATUS_LOG);
                return Files.exists(log) ? Files.readAllBytes(log) : new byte[0];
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
        } catch (LogIOException exception) {
          throw exception;
        }
      });
    } catch (StatusLockHeldException held) {
      return new LockResult.LockHeld<>();
    } catch (LockAbandonedException abandoned) {
      return new LockResult.Abandoned<>();
    } catch (IOException | LogIOException failure) {
      return new LockResult.PersistenceFailed<>();
    }
  }

  private static final class LogIOException extends RuntimeException {
    private LogIOException(IOException cause) {
      super(cause);
    }
  }
}
