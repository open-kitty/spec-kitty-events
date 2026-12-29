package org.speckitty.missionstatus.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Launches the application in a child JVM from the test classpath (the guards end the process with System.exit, which a test cannot take
 * in-process), as core's launcher starts it: {@code serve --root <root> --state-dir <state>} (contracts/service-launch/LAUNCHER.md,
 * spec-kitty-events#434). Spring properties reach it only as JVM system properties or environment variables: the command line is the
 * launcher's.
 */
final class AppProcess {

  static final JsonMapper JSON = JsonMapper.builder().build();

  record Result(boolean exited, int exitCode, String output, long millis) {}

  private AppProcess() {}

  static int freePort() {
    try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
      return socket.getLocalPort();
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  /** The state directory the tests name: {@code <dir>/state/spec-kitty-read-service} (its parent created here, owner-only by default). */
  static Path stateDirectory(Path dir) {
    try {
      return Files.createDirectories(dir.resolve("state")).resolve("spec-kitty-read-service");
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  /**
   * {@code serve --root <root> --state-dir <state> --storage-dir <root>/kitty-events} and {@code extra}; without that
   * {@code --storage-dir} when {@code extra} names one, so a test can name its own.
   */
  static List<String> serve(Path root, Path state, String... extra) {
    List<String> arguments = new ArrayList<>(List.of("serve", "--root", root.toString(), "--state-dir", state.toString()));
    if (java.util.Arrays.stream(extra).noneMatch(a -> a.equals("--storage-dir") || a.startsWith("--storage-dir="))) {
      arguments.addAll(List.of("--storage-dir", root.resolve("kitty-events").toString()));
    }
    arguments.addAll(List.of(extra));
    return arguments;
  }

  static Process launch(Path log, List<String> jvmArgs, List<String> appArgs) {
    return launch(log, null, Map.of(), jvmArgs, appArgs);
  }

  /** As {@link #launch(Path, List, List)}, in the working directory {@code cwd} (null: this process's) and with extra environment variables. */
  static Process launch(Path log, Path cwd, Map<String, String> environment, List<String> jvmArgs, List<String> appArgs) {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.addAll(jvmArgs);
    command.add("-cp");
    command.add(System.getProperty("java.class.path"));
    command.add("org.speckitty.missionstatus.config.MissionStatusApplication");
    command.addAll(appArgs);
    try {
      ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
      if (cwd != null) {
        builder.directory(cwd.toFile());
      }
      builder.environment().putAll(environment);
      return builder.start();
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  /** Runs to completion or until the deadline, then reports (and kills a process that is still running). */
  static Result run(Path log, List<String> jvmArgs, List<String> appArgs, long deadlineSeconds) throws InterruptedException {
    long start = System.nanoTime();
    Process process = launch(log, jvmArgs, appArgs);
    boolean exited = process.waitFor(deadlineSeconds, TimeUnit.SECONDS);
    long millis = (System.nanoTime() - start) / 1_000_000;
    if (!exited) {
      process.destroyForcibly();
      process.waitFor(30, TimeUnit.SECONDS);
    }
    try {
      return new Result(exited, exited ? process.exitValue() : -1, Files.readString(log), millis);
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  /** Polls for {@code <state>/endpoint.json} while the process lives, within {@code budget}; empty when it never appears. */
  static Optional<JsonNode> awaitEndpoint(Process process, Path state, Duration budget) throws InterruptedException {
    Path endpoint = state.resolve("endpoint.json");
    long deadline = System.nanoTime() + budget.toNanos();
    while (System.nanoTime() < deadline) {
      if (Files.isRegularFile(endpoint)) {
        try {
          return Optional.of(JSON.readTree(Files.readAllBytes(endpoint)));
        } catch (IOException | RuntimeException partial) {
          // renamed into place atomically, so this is a race with a removal; try again
        }
      }
      if (!process.isAlive()) {
        return Optional.empty();
      }
      Thread.sleep(50);
    }
    return Optional.empty();
  }
}
