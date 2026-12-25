package org.speckitty.commandcli.adapter.out.statuslog;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.missionstatus.adapter.out.ledger.LedgerLocks;
import org.speckitty.missionstatus.adapter.out.statuslog.StatusLogAppender;

/** Exception translation and real locked writes at the outbound port boundary. */
class EventLogStatusLogTest {
  private static final String ID = "01J6XW9KQT7M0YB3N4R5CQZ2EX";

  @Test
  void lockedAppendAndTornTailAreTranslated() throws Exception {
    Path root = Files.createTempDirectory("event-log-status-port").toRealPath();
    Path mission = root.resolve(ID);
    Files.createDirectories(mission);
    EventLogStatusLog log = new EventLogStatusLog(new StatusLogAppender(), root);
    MissionRef ref = new MissionRef(ID);
    var appended = log.withLock(ref, System.nanoTime() + Duration.ofSeconds(2).toNanos(), session -> {
      session.appendAndSync("row\n".getBytes(StandardCharsets.UTF_8));
      return "done";
    });
    assertThat(((StatusLog.LockResult.Completed<String>) appended).value()).isEqualTo("done");
    assertThat(Files.readString(mission.resolve("status.events.jsonl"))).isEqualTo("row\n");
    Files.writeString(mission.resolve("status.events.jsonl"), "torn");
    assertThat(log.withLock(ref, System.nanoTime() + Duration.ofSeconds(2).toNanos(), session -> session.currentBytes()))
        .isInstanceOf(StatusLog.LockResult.PersistenceFailed.class);
    assertThat(Files.readString(mission.resolve("status.events.jsonl"))).isEqualTo("torn");
  }

  @Test
  void contendedLedgerLockUsesTheRemainingDeadline() throws Exception {
    Path root = Files.createTempDirectory("event-log-lock-port").toRealPath();
    Path mission = root.resolve(ID);
    Files.createDirectories(mission);
    Path lock = mission.resolve("status.events.jsonl.lock");
    try (var ignored = LedgerLocks.forThisOs().acquire(lock, Duration.ofSeconds(2))) {
      EventLogStatusLog log = new EventLogStatusLog(new StatusLogAppender(), root);
      var result = log.withLock(new MissionRef(ID),
          System.nanoTime() + Duration.ofMillis(150).toNanos(), session -> "not reached");
      assertThat(result).isInstanceOf(StatusLog.LockResult.LockHeld.class);
    }
  }

  /** #418: the ledger is the store's to place: {@code <storage>/<missionId>/status.events.jsonl}, its folder created by the first write. */
  @Test
  void theFirstWriteCreatesTheMissionFolderAndTheLedgerUnderTheStorage() throws Exception {
    Path storage = Files.createTempDirectory("event-log-first-write").toRealPath();
    EventLogStatusLog log = new EventLogStatusLog(new StatusLogAppender(), storage);
    MissionRef ref = new MissionRef(ID);
    assertThat(log.holdsLedger(ref)).isFalse();

    log.withLock(ref, System.nanoTime() + Duration.ofSeconds(2).toNanos(), session -> {
      session.appendAndSync("row\n".getBytes(StandardCharsets.UTF_8));
      return null;
    });

    assertThat(Files.readString(storage.resolve(ID).resolve("status.events.jsonl"))).isEqualTo("row\n");
    assertThat(log.holdsLedger(ref)).isTrue();
  }

  /** #418: a Mission folder replaced by a link is not followed: the write fails before a byte is read or written there. */
  @Test
  void aMissionFolderThatIsALinkFailsTheWriteAndWritesNothingThroughIt() throws Exception {
    Path storage = Files.createTempDirectory("event-log-linked-folder").toRealPath();
    Path elsewhere = Files.createTempDirectory("event-log-elsewhere").toRealPath();
    try {
      Files.createSymbolicLink(storage.resolve(ID), elsewhere);
    } catch (UnsupportedOperationException | java.io.IOException noLinks) {
      org.junit.jupiter.api.Assumptions.abort("symbolic links are not available here");
    }
    EventLogStatusLog log = new EventLogStatusLog(new StatusLogAppender(), storage);

    var result = log.withLock(new MissionRef(ID), System.nanoTime() + Duration.ofSeconds(2).toNanos(), session -> {
      session.appendAndSync("row\n".getBytes(StandardCharsets.UTF_8));
      return "written";
    });

    assertThat(result).isInstanceOf(StatusLog.LockResult.PersistenceFailed.class);
    try (var created = Files.list(elsewhere)) {
      assertThat(created).as("neither the ledger nor its lock file is created at the link's target").isEmpty();
    }
  }

  /**
   * The first write of a Mission makes the new folder's entry durable: the storage directory is synced once the folder is created, and
   * not again for a folder that is already there.
   */
  @Test
  void aNewMissionFolderIsMadeDurableBySyncingTheStorageDirectory() throws Exception {
    Path storage = Files.createTempDirectory("event-log-folder-sync").toRealPath();
    java.util.List<Path> synced = new java.util.ArrayList<>();
    EventLogStatusLog log = new EventLogStatusLog(new StatusLogAppender(), storage, synced::add);
    MissionRef ref = new MissionRef(ID);
    StatusLog.SessionWork<Object> append = session -> {
      session.appendAndSync("row\n".getBytes(StandardCharsets.UTF_8));
      return null;
    };

    log.withLock(ref, System.nanoTime() + Duration.ofSeconds(2).toNanos(), append);
    assertThat(synced).containsExactly(storage);

    log.withLock(ref, System.nanoTime() + Duration.ofSeconds(2).toNanos(), append);
    assertThat(synced).as("an existing folder needs no sync").containsExactly(storage);
  }

  /** A failed sync of the storage directory fails the write before the ledger is written. */
  @Test
  void aFailedSyncOfTheStorageDirectoryFailsTheWrite() throws Exception {
    Path storage = Files.createTempDirectory("event-log-folder-sync-fails").toRealPath();
    EventLogStatusLog log = new EventLogStatusLog(new StatusLogAppender(), storage, directory -> {
      throw new java.io.IOException("sync failed");
    });

    var result = log.withLock(new MissionRef(ID), System.nanoTime() + Duration.ofSeconds(2).toNanos(), session -> {
      session.appendAndSync("row\n".getBytes(StandardCharsets.UTF_8));
      return "written";
    });

    assertThat(result).isInstanceOf(StatusLog.LockResult.PersistenceFailed.class);
    assertThat(storage.resolve(ID).resolve("status.events.jsonl")).doesNotExist();
  }

  /** The repair's view of the stored log does not follow a ledger that is a link (#418 review of #416). */
  @Test
  void theStoredBytesOfALedgerThatIsALinkAreRefused() throws Exception {
    Path storage = Files.createTempDirectory("event-log-linked-ledger").toRealPath();
    Path target = Files.createTempFile("event-log-target", ".jsonl");
    Files.writeString(target, "{\"secret\": true}\n");
    Path folder = Files.createDirectories(storage.resolve(ID));
    try {
      Files.createSymbolicLink(folder.resolve("status.events.jsonl"), target);
    } catch (UnsupportedOperationException | java.io.IOException noLinks) {
      org.junit.jupiter.api.Assumptions.abort("symbolic links are not available here");
    }
    EventLogStatusLog log = new EventLogStatusLog(new StatusLogAppender(), storage);

    var result = log.withLock(new MissionRef(ID), System.nanoTime() + Duration.ofSeconds(2).toNanos(), StatusLog.Session::storedBytes);

    assertThat(result).isInstanceOf(StatusLog.LockResult.PersistenceFailed.class);
  }
}
