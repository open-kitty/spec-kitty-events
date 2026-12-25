package org.speckitty.missionstatus.adapter.out.statuslog;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A second process for {@link LedgerLockProcessTest}: another Events writer of the same ledger, through the same appender.
 *
 * <ul>
 *   <li>{@code hold <missionDir> <ready>}: takes the ledger lock, creates {@code ready}, and keeps the lock until stdin closes.
 *   <li>{@code append <missionDir> <writer> <count> <start>}: waits for {@code start}, then appends {@code count} rows, one per lock.
 * </ul>
 */
public final class LedgerLockPeer {

  private LedgerLockPeer() {}

  public static void main(String[] args) throws Exception {
    Path mission = Path.of(args[1]);
    StatusLogAppender appender = new StatusLogAppender();
    switch (args[0]) {
      case "hold" -> appender.withLedgerLock(mission, System.nanoTime() + 30_000_000_000L, session -> {
        Files.createFile(Path.of(args[2]));
        while (System.in.read() >= 0) {
          // hold until the parent closes stdin
        }
        return null;
      });
      case "append" -> {
        int writer = Integer.parseInt(args[2]);
        int count = Integer.parseInt(args[3]);
        Path start = Path.of(args[4]);
        while (!Files.exists(start)) {
          Thread.sleep(5);
        }
        for (int i = 0; i < count; i++) {
          byte[] row = LedgerLockProcessTest.row(writer, i).getBytes(StandardCharsets.UTF_8);
          appender.withLedgerLock(mission, System.nanoTime() + 60_000_000_000L, session -> {
            session.currentBytes();
            session.appendAndSync(row);
            return null;
          });
        }
      }
      default -> throw new IllegalArgumentException("unknown mode");
    }
  }
}
