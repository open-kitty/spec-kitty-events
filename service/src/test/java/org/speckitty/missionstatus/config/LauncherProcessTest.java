package org.speckitty.missionstatus.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.speckitty.launcher.filesystem.RepositoryIdentity;
import tools.jackson.databind.JsonNode;

/**
 * The read service's launcher contract end to end, in a child JVM started as core's launcher starts it (contracts/service-launch/LAUNCHER.md,
 * spec-kitty-events#434; the write service's {@code LauncherContractProcessTest}): ready, stop, the single instance, the binding of a state
 * directory from a linked worktree and with another storage directory, the idle exit, the signal path, and the exit codes of a refused
 * start. The token never reaches the log.
 */
class LauncherProcessTest {

  private static final HttpClient CLIENT = HttpClient.newHttpClient();
  private static final Duration START_BUDGET = Duration.ofSeconds(30);
  private static final Duration STOP_BUDGET = Duration.ofSeconds(10);

  @TempDir Path dir;

  private Path root() throws IOException {
    return Files.createDirectories(dir.resolve("repo"));
  }

  /** The launcher's state directory, {@code <common dir>/spec-kitty-read-service}, outside the root as Core's is. */
  private Path state() {
    return AppProcess.stateDirectory(dir);
  }

  private Process start(String log, List<String> arguments) {
    return AppProcess.launch(dir.resolve(log), List.of(), arguments);
  }

  private String log(String log) throws IOException {
    return Files.readString(dir.resolve(log));
  }

  private static HttpResponse<String> call(JsonNode endpoint, String method, String path) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + endpoint.get("port").asInt() + path))
            .header("Authorization", "Bearer " + endpoint.get("token").asString())
            .method(method, HttpRequest.BodyPublishers.noBody())
            .build();
    return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
  }

  /** LAUNCHER.md "Ready": the endpoint file, a handshake naming the instance and the root, a ready health. */
  private static JsonNode assertReady(Process process, Path state, Path root, String log) throws Exception {
    Optional<JsonNode> published = AppProcess.awaitEndpoint(process, state, START_BUDGET);
    assertThat(published).as("endpoint.json within the start budget; log:\n" + log).isPresent();
    JsonNode endpoint = published.get();
    assertThat(endpoint.get("pid").asLong()).isEqualTo(process.pid());
    assertThat(endpoint.get("contract").get("name").asString()).isEqualTo("mission-status");

    JsonNode handshake = AppProcess.JSON.readTree(call(endpoint, "GET", "/api/v1/handshake").body());
    assertThat(handshake.get("instanceId").asString()).isEqualTo(endpoint.get("instance_id").asString());
    assertThat(handshake.get("repositoryId").asString()).isEqualTo(RepositoryIdentity.of(root).value());
    JsonNode health = AppProcess.JSON.readTree(call(endpoint, "GET", "/api/v1/health").body());
    assertThat(health.get("status").asString()).isEqualTo("ready");
    return endpoint;
  }

  private static boolean awaitExit(Process process, Duration budget) throws InterruptedException {
    return process.waitFor(budget.toMillis(), TimeUnit.MILLISECONDS);
  }

  private static void stop(Process process) throws InterruptedException {
    if (process.isAlive()) {
      process.destroyForcibly();
      process.waitFor(30, TimeUnit.SECONDS);
    }
  }

  @Test
  @Timeout(120)
  void theLauncherSequenceStartsAReadyServiceAndStopsItWithShutdown() throws Exception {
    Path root = root();
    Process service = start("service.log", AppProcess.serve(root, state()));
    try {
      JsonNode endpoint = assertReady(service, state(), root, "service.log");

      long stopping = System.nanoTime();
      assertThat(call(endpoint, "POST", "/api/v1/shutdown").statusCode()).isEqualTo(202);

      assertThat(awaitExit(service, STOP_BUDGET)).as("exit within 10 s").isTrue();
      assertThat(Duration.ofNanos(System.nanoTime() - stopping)).isLessThan(STOP_BUDGET);
      assertThat(service.exitValue()).isZero();
      assertThat(state().resolve("endpoint.json")).doesNotExist();
      assertThat(log("service.log")).doesNotContain(endpoint.get("token").asString());
    } finally {
      stop(service);
    }
  }

  @Test
  @Timeout(120)
  void aSecondInstanceOnTheSameStateDirectoryExitsZeroWithoutPublishing() throws Exception {
    Path root = root();
    Process first = start("first.log", AppProcess.serve(root, state()));
    try {
      JsonNode endpoint = assertReady(first, state(), root, "first.log");
      String content = Files.readString(state().resolve("endpoint.json"));

      Process second = start("second.log", AppProcess.serve(root, state()));
      try {
        assertThat(awaitExit(second, START_BUDGET)).isTrue();
        assertThat(second.exitValue()).isZero();
      } finally {
        stop(second);
      }

      assertThat(Files.readString(state().resolve("endpoint.json"))).as("the running service's endpoint is untouched").isEqualTo(content);
      assertThat(call(endpoint, "POST", "/api/v1/shutdown").statusCode()).isEqualTo(202);
      assertThat(awaitExit(first, STOP_BUDGET)).isTrue();
    } finally {
      stop(first);
    }
  }

  /**
   * The main-working-tree rule: a Core in a linked worktree that took the worktree's top level for the root names the same state directory
   * with another root, and is refused by name (exit 3, STATE_DIR_ROOT_MISMATCH), while the bound service runs and after it stopped. Another
   * storage directory is refused the same way: the read service fails closed when its binding disagrees with what Core passes.
   */
  @Test
  @Timeout(180)
  void anotherRootOrStorageOnABoundStateDirectoryExitsThreeByName() throws Exception {
    Path root = root();
    Path worktree = Files.createDirectories(root.resolve(".worktrees/feature"));
    Process bound = start("bound.log", AppProcess.serve(root, state()));
    try {
      JsonNode endpoint = assertReady(bound, state(), root, "bound.log");
      Process other = start("worktree.log", AppProcess.serve(worktree, state()));
      try {
        assertThat(awaitExit(other, START_BUDGET)).isTrue();
        assertThat(other.exitValue()).isEqualTo(3);
      } finally {
        stop(other);
      }
      assertThat(log("worktree.log")).contains("STATE_DIR_ROOT_MISMATCH");
      assertThat(AppProcess.JSON.readTree(Files.readAllBytes(state().resolve("endpoint.json"))).get("instance_id").asString())
          .isEqualTo(endpoint.get("instance_id").asString());
      assertThat(call(endpoint, "POST", "/api/v1/shutdown").statusCode()).isEqualTo(202);
      assertThat(awaitExit(bound, STOP_BUDGET)).isTrue();
    } finally {
      stop(bound);
    }
    AppProcess.Result after = AppProcess.run(dir.resolve("after.log"), List.of(), AppProcess.serve(worktree, state()), 60);
    assertThat(after.exitCode()).as("the binding outlives the service").isEqualTo(3);
    AppProcess.Result storage =
        AppProcess.run(dir.resolve("storage.log"), List.of(), AppProcess.serve(root, state(), "--storage-dir", root.resolve("elsewhere").toString()), 60);
    assertThat(storage.exitCode()).as("another storage directory is another binding").isEqualTo(3);
    assertThat(storage.output()).contains("STATE_DIR_ROOT_MISMATCH");
    assertThat(state().resolve("endpoint.json")).doesNotExist();
  }

  @Test
  @Timeout(120)
  void anIdleServiceExitsByItselfAndRemovesItsEndpointFile() throws Exception {
    Path root = root();
    Process service = start("service.log", AppProcess.serve(root, state(), "--idle-timeout", "2"));
    try {
      assertReady(service, state(), root, "service.log");

      assertThat(awaitExit(service, Duration.ofSeconds(20))).isTrue();
      assertThat(service.exitValue()).isZero();
      assertThat(state().resolve("endpoint.json")).doesNotExist();
    } finally {
      stop(service);
    }
  }

  @Test
  @Timeout(120)
  void aTerminatedServiceRemovesItsEndpointFile() throws Exception {
    assumeTrue(!System.getProperty("os.name").startsWith("Windows"), "SIGTERM is POSIX; Windows uses TerminateProcess, which runs no hook");
    Path root = root();
    Process service = start("service.log", AppProcess.serve(root, state()));
    try {
      assertReady(service, state(), root, "service.log");

      service.destroy(); // SIGTERM

      assertThat(awaitExit(service, STOP_BUDGET)).isTrue();
      assertThat(state().resolve("endpoint.json")).doesNotExist();
    } finally {
      stop(service);
    }
  }

  @Test
  @Timeout(120)
  void aCommandLineOtherThanTheLaunchersExitsTwoAndPublishesNothing() throws Exception {
    Path root = root();
    for (List<String> arguments :
        List.of(
            List.of("--mission-status.project-root=" + root, "--mission-status.port=0"),
            List.of("serve", "--root", "relative/path", "--state-dir", state().toString()),
            List.of("serve", "--root", root.toString(), "--state-dir", state().toString(), "--server.port=1"))) {
      AppProcess.Result result = AppProcess.run(dir.resolve("usage.log"), List.of(), arguments, 60);
      assertThat(result.exitCode()).as(String.join(" ", arguments)).isEqualTo(2);
      assertThat(result.output()).contains("usage: mission-status-api serve");
    }
    assertThat(state()).doesNotExist();
  }

  /**
   * LAUNCHER.md's exit 1 for an endpoint file that cannot be published: a non-empty directory planted in the place of
   * {@code endpoint.json} defeats the rename that publishes it. The service exits 1 once its server is bound, publishes nothing, leaves no
   * temporary file behind and names the case without a path.
   */
  @Test
  @Timeout(120)
  void anEndpointFileThatCannotBePublishedExitsOneAndPublishesNothing() throws Exception {
    assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"), "the planted state directory is made 0700 by POSIX mode");
    Path root = root();
    Path state = Files.createDirectory(state(), java.nio.file.attribute.PosixFilePermissions.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")));
    Path planted = Files.createDirectory(state.resolve("endpoint.json"));
    Files.writeString(planted.resolve("keep"), "a directory the rename cannot replace\n");

    AppProcess.Result result = AppProcess.run(dir.resolve("publish.log"), List.of(), AppProcess.serve(root, state), 60);

    assertThat(result.exited()).isTrue();
    assertThat(result.exitCode()).as(result.output()).isEqualTo(1);
    assertThat(result.output()).contains("mission-status-api: the endpoint file cannot be published (").doesNotContain(state.toString());
    assertThat(Files.isDirectory(planted)).as("nothing replaced the planted directory").isTrue();
    try (java.util.stream.Stream<Path> files = Files.list(state)) {
      assertThat(files.map(path -> path.getFileName().toString())).as("no temporary endpoint file is left").noneMatch(name -> name.endsWith(".tmp"));
    }
  }

  @Test
  @Timeout(120)
  void aStateDirectoryInsideTheStorageDirectoryExitsOneAndPublishesNothing() throws Exception {
    Path root = root();
    Path inside = Files.createDirectories(root.resolve("kitty-events")).resolve("state");

    AppProcess.Result result = AppProcess.run(dir.resolve("inside.log"), List.of(), AppProcess.serve(root, inside), 60);

    assertThat(result.exitCode()).isEqualTo(1);
    assertThat(inside).doesNotExist();
  }
}
