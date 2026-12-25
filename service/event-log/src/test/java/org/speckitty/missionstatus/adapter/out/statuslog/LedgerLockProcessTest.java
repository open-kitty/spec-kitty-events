package org.speckitty.missionstatus.adapter.out.statuslog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * The guarantee of the Events-owned ledger lock across processes (spec-kitty-events#404): two Events writers of one ledger, in two
 * processes, exclude each other, and their appends land whole, each once. It replaces the interop test against Core's status writer,
 * whose lock this appender no longer takes (Operator ruling of 25 December 2026, "Events lock by the ledger"). The torn-tail refusal
 * and the rollback are the same under either lock and stay covered by {@link StatusLogAppenderTest} and
 * {@link StatusLogFaultInjectionTest}.
 */
class LedgerLockProcessTest {

  private static final int PEERS = 2;
  private static final int ROWS = 50;
  private static final int OWN_WRITER = 0;

  @TempDir Path mission;
  @TempDir Path sync;

  static String row(int writer, int index) {
    return "{\"writer\": " + writer + ", \"index\": " + index + "}\n";
  }

  @Test
  @Timeout(value = 2, unit = TimeUnit.MINUTES)
  void aWriterInAnotherProcessHoldingTheLedgerLockExcludesThisOne() throws Exception {
    Path ready = sync.resolve("ready");
    Process holder = peer("hold", mission.toString(), ready.toString());
    try {
      awaitFile(ready, holder);
      assertThatThrownBy(() -> new StatusLogAppender().withLedgerLock(mission, System.nanoTime() + 200_000_000L, session -> {
            session.appendAndSync(row(OWN_WRITER, 0).getBytes(StandardCharsets.UTF_8));
            return null;
          }))
          .isInstanceOf(StatusLockHeldException.class);
      assertThat(mission.resolve("status.events.jsonl")).doesNotExist();
    } finally {
      holder.getOutputStream().close();
      assertThat(holder.waitFor(30, TimeUnit.SECONDS)).isTrue();
    }
    // released with the process's lock: this writer now gets it
    new StatusLogAppender().withLedgerLock(mission, System.nanoTime() + 5_000_000_000L, session -> {
      session.appendAndSync(row(OWN_WRITER, 0).getBytes(StandardCharsets.UTF_8));
      return null;
    });
    assertThat(Files.readString(mission.resolve("status.events.jsonl"))).isEqualTo(row(OWN_WRITER, 0));
  }

  @Test
  @Timeout(value = 5, unit = TimeUnit.MINUTES)
  void writersInSeveralProcessesAppendWholeRowsEachOnce() throws Exception {
    Path start = sync.resolve("start");
    List<Process> peers = new ArrayList<>();
    for (int writer = 1; writer <= PEERS; writer++) {
      peers.add(peer("append", mission.toString(), String.valueOf(writer), String.valueOf(ROWS), start.toString()));
    }
    Files.createFile(start);
    StatusLogAppender appender = new StatusLogAppender();
    for (int i = 0; i < ROWS; i++) {
      byte[] row = row(OWN_WRITER, i).getBytes(StandardCharsets.UTF_8);
      appender.withLedgerLock(mission, System.nanoTime() + 60_000_000_000L, session -> {
        session.currentBytes();
        session.appendAndSync(row);
        return null;
      });
    }
    for (Process peer : peers) {
      assertThat(peer.waitFor(3, TimeUnit.MINUTES)).isTrue();
      assertThat(peer.exitValue()).isZero();
    }
    List<String> lines = Files.readString(mission.resolve("status.events.jsonl"), StandardCharsets.UTF_8).lines().toList();
    Set<String> expected = new HashSet<>();
    for (int writer = 0; writer <= PEERS; writer++) {
      for (int i = 0; i < ROWS; i++) {
        expected.add(row(writer, i).strip());
      }
    }
    assertThat(lines).hasSize(expected.size());
    assertThat(new HashSet<>(lines)).isEqualTo(expected);
  }

  private static Process peer(String... args) throws IOException {
    String java = ProcessHandle.current().info().command().orElse(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    List<String> command = new ArrayList<>(List.of(java, "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
        LedgerLockPeer.class.getName()));
    command.addAll(List.of(args));
    ProcessBuilder builder = new ProcessBuilder(command);
    builder.environment().remove("JAVA_TOOL_OPTIONS");
    builder.redirectError(ProcessBuilder.Redirect.INHERIT);
    builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
    return builder.start();
  }

  private static void awaitFile(Path file, Process process) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
    while (!Files.exists(file)) {
      if (!process.isAlive() || System.nanoTime() > deadline) {
        throw new AssertionError("the peer never took the ledger lock");
      }
      Thread.sleep(10);
    }
  }
}
