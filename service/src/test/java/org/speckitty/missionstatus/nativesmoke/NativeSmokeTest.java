package org.speckitty.missionstatus.nativesmoke;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The native smoke replay (AC-15b, AC-15e producer side): starts the BUILT binary once per group of {@code requests.json} over a copy of
 * the group's fixture tree, replays the literal requests through raw sockets, compares every 2xx body byte for byte with its golden,
 * and writes {@code build/nativesmoke/digest-<os>-<arch>.json}. Tagged native-binary, so only the {@code nativeSmoke} task runs it
 * (with {@code -PnativeBinary=path}), never {@code test} or {@code check}.
 */
@Tag("native-binary")
class NativeSmokeTest {

  static final Path OUTPUT = Path.of("build", "nativesmoke");

  @Test
  void theBuiltBinaryServesTheGoldenRequestSetByteForByte() throws Exception {
    String binary = System.getProperty("nativeBinary");
    assertThat(binary).as("the nativeBinary system property (-PnativeBinary)").isNotBlank();
    SmokeRequests requests = SmokeRequests.load();

    Replay.Outcome outcome = Replay.replayAll(requests, root -> new BinaryProcess(Path.of(binary), root));

    Replay.requireCounts(outcome.exchanges().size(), outcome.bodies().size());
    Replay.requireFloors(requests, outcome.requestsPerStage());
    String sha256 = Digest.sha256(outcome.bodies());
    String os = Digest.osToken(System.getProperty("os.name"));
    String arch = Digest.archToken(System.getProperty("os.arch"));
    Path file = Digest.write(OUTPUT, os, arch, outcome.exchanges().size(), outcome.bodies().size(), sha256);

    String summary =
        "native smoke " + os + "-" + arch + ": " + outcome.exchanges().size() + " requests replayed in " + outcome.groupsStarted() + " binary starts, " + outcome.bodies().size()
            + " bodies compared and hashed, sha256 " + sha256 + "; child processes " + (outcome.childrenSamples() > 0 ? "sampled equal before and after on " + outcome.childrenSamples() + " start(s)" : "not measurable on this leg");
    System.out.println(summary);
    Files.writeString(OUTPUT.resolve("summary-" + os + "-" + arch + ".txt"), summary + "\n", StandardCharsets.UTF_8);
    assertThat(file).exists();
  }

  /**
   * The binary as a child process, started as core's launcher starts it (contracts/mission-status/LAUNCHER.md, spec-kitty-events#434):
   * {@code serve --root <project root> --state-dir <a temporary state directory>}. Its port and token are read from the endpoint file it
   * publishes once bound. Output goes to a log file that is only ever shown path-free, after a failure.
   */
  static final class BinaryProcess implements Replay.Running {
    private final Process process;
    private final Path log;
    private final Path root;
    private final Path state;
    private volatile int port = -1;

    BinaryProcess(Path binary, Path projectRoot) {
      this.root = projectRoot;
      try {
        this.log = Files.createTempFile("mission-status-smoke-", ".log");
        this.state = Files.createTempDirectory("mission-status-smoke-state-").resolve("spec-kitty-read-service");
        this.process =
            new ProcessBuilder(binary.toString(), "serve", "--root", projectRoot.toString(), "--state-dir", state.toString())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
      } catch (IOException failure) {
        throw new UncheckedIOException(failure);
      }
    }

    /** The port of the endpoint file, once published (the token is registered for the test clients then); -1 before. */
    @Override
    public int port() {
      if (port < 0) {
        Path endpoint = state.resolve("endpoint.json");
        if (Files.isRegularFile(endpoint)) {
          try {
            tools.jackson.databind.JsonNode document = tools.jackson.databind.json.JsonMapper.builder().build().readTree(Files.readAllBytes(endpoint));
            int published = document.get("port").asInt();
            org.speckitty.missionstatus.testsupport.http.Bearer.register(published, document.get("token").asString());
            port = published;
          } catch (IOException | RuntimeException partial) {
            // renamed into place atomically, so this is a race with a removal: ask again
          }
        }
      }
      return port;
    }

    /** The operating-system process id, for the thread and resident-set reads of the performance probe. */
    long pid() {
      return process.pid();
    }

    @Override
    public void requireAlive() {
      if (!process.isAlive()) {
        throw new AssertionError("the binary exited early with status " + process.exitValue() + "; log tail:\n" + tail());
      }
    }

    @Override
    public OptionalLong childProcesses() {
      try {
        return OptionalLong.of(process.toHandle().children().count());
      } catch (UnsupportedOperationException | SecurityException notMeasurable) {
        return OptionalLong.empty();
      }
    }

    @Override
    public void close() {
      process.destroy();
      try {
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
          process.destroyForcibly();
          process.waitFor(10, TimeUnit.SECONDS);
        }
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        process.destroyForcibly();
      }
      if (port >= 0) {
        org.speckitty.missionstatus.testsupport.http.Bearer.forget(port);
      }
      try {
        Files.deleteIfExists(log);
        try (java.util.stream.Stream<Path> files = Files.walk(state.getParent())) {
          files.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
      } catch (IOException | UncheckedIOException ignored) {
        // the operating system cleans its temporary directory
      }
    }

    /** The last lines of the log with the project root and the temporary directory replaced, so a report names no directory of the machine. */
    private String tail() {
      try {
        List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
        String tmp = System.getProperty("java.io.tmpdir");
        return String.join("\n", lines.subList(Math.max(0, lines.size() - 20), lines.size())).replace(root.toString(), "<project-root>").replace(state.toString(), "<state-dir>").replace(tmp, "<tmp>");
      } catch (IOException | RuntimeException unreadable) {
        return "(no readable log)";
      }
    }
  }
}
