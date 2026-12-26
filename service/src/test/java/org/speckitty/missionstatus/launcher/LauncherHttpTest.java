package org.speckitty.missionstatus.launcher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.speckitty.launcher.filesystem.RepositoryIdentity;
import org.speckitty.missionstatus.adapter.in.http.ActivityFilter;
import org.speckitty.missionstatus.adapter.in.http.BearerTokenFilter;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.adapter.in.http.contract.LaunchContract;
import org.speckitty.missionstatus.config.MissionStatusApplication;
import org.speckitty.missionstatus.testsupport.http.Bearer;
import org.speckitty.missionstatus.testsupport.http.RawClient;
import org.speckitty.missionstatus.testsupport.http.SseClient;
import org.speckitty.missionstatus.testsupport.http.TestRuntime;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The read service's launcher contract over HTTP, in this JVM (contracts/service-launch/LAUNCHER.md, spec-kitty-events#434): the
 * production application started on the runtime {@code main} installs, except that the exit is recorded. The endpoint file, the bearer
 * token on every route, the handshake and the health, the stop, and the idle exit with an open event stream. The process-level rules (exit
 * codes, the second instance, the binding from a worktree, SIGTERM) are {@code LauncherProcessTest}'s.
 */
class LauncherHttpTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Duration EXIT_BUDGET = Duration.ofSeconds(10);

  @TempDir Path root;

  /** The application on the installed runtime, with the port and the token its endpoint file publishes. */
  private static final class Rig implements AutoCloseable {
    final TestRuntime runtime;
    final ConfigurableApplicationContext context;
    final JsonNode endpoint;
    final int port;

    Rig(Path root, Duration idleTimeout) throws Exception {
      runtime = TestRuntime.install(root, idleTimeout);
      // a short heartbeat: the service notices a stream's client is gone when it next writes to it
      context = new SpringApplicationBuilder(MissionStatusApplication.class).run("--mission-status.stream.heartbeat-interval=PT0.5S");
      endpoint = JSON.readTree(Files.readAllBytes(runtime.endpointFile()));
      port = endpoint.get("port").asInt();
    }

    RawClient.Reply get(String path, String... headers) {
      StringBuilder request = new StringBuilder("GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n");
      for (String header : headers) {
        request.append(header).append("\r\n");
      }
      return RawClient.send(port, request.append("Connection: close\r\n\r\n").toString());
    }

    String bearer() {
      return "Authorization: Bearer " + endpoint.get("token").asString();
    }

    boolean awaitExit(Duration budget) throws InterruptedException {
      long deadline = System.nanoTime() + budget.toNanos();
      while (runtime.exits.isEmpty() && System.nanoTime() < deadline) {
        Thread.sleep(50);
      }
      return !runtime.exits.isEmpty();
    }

    @Override
    public void close() {
      if (context.isActive()) {
        context.close();
      }
      runtime.close();
    }
  }

  @Test
  void theEndpointFileHasTheWriteServicesKeysTheContractAndTheStorageAndIsOwnerOnly() throws Exception {
    try (Rig rig = new Rig(root, Duration.ofSeconds(1800))) {
      JsonNode endpoint = rig.endpoint;
      assertThat(endpoint.propertyNames())
          .as("the write service's keys, in its order, then the two both add")
          .containsExactly("schema_version", "host", "port", "token", "instance_id", "pid", "protocol_versions", "started_at", "contract", "storage_dir");
      ContractValidator launch = LaunchContract.validator();
      assertThat(launch.validate(LaunchContract.schema("EndpointFile"), endpoint.toString())).as("service-launch EndpointFile").isEmpty();
      assertThat(endpoint.get("schema_version").asInt()).isEqualTo(1);
      assertThat(endpoint.get("host").asString()).isEqualTo("127.0.0.1");
      assertThat(rig.port).isEqualTo(Integer.parseInt(rig.context.getEnvironment().getProperty("local.server.port")));
      assertThat(endpoint.get("token").asString()).isEqualTo(rig.runtime.token()).matches("[A-Za-z0-9_-]{43}");
      assertThat(endpoint.get("instance_id").asString()).isEqualTo(rig.runtime.runtime.instance().value());
      assertThat(endpoint.get("pid").asLong()).isEqualTo(ProcessHandle.current().pid());
      assertThat(endpoint.get("protocol_versions").get(0).asInt()).isEqualTo(1);
      assertThat(endpoint.get("contract").get("name").asString()).isEqualTo("mission-status");
      String served = rig.get("/api/v1/openapi.yaml", rig.bearer()).text();
      assertThat(served).as("the version is the served contract's").contains("version: " + endpoint.get("contract").get("version").asString());
      assertThat(endpoint.get("storage_dir").asString()).isEqualTo(root.toRealPath().resolve("kitty-events").toString().replace('\\', '/'));

      Path file = rig.runtime.endpointFile();
      assertThat(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)).isTrue();
      assumeTrue(file.getFileSystem().supportedFileAttributeViews().contains("posix"), "POSIX modes only");
      assertThat(Files.getPosixFilePermissions(file, LinkOption.NOFOLLOW_LINKS)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
      assertThat(Files.getPosixFilePermissions(file.getParent(), LinkOption.NOFOLLOW_LINKS)).isEqualTo(PosixFilePermissions.fromString("rwx------"));
    }
  }

  @Test
  void everyRouteWantsTheTokenAndAMissingOrWrongOneIs401() throws Exception {
    try (Rig rig = new Rig(root, Duration.ofSeconds(1800))) {
      for (String path : new String[] {"/api/v1/missions", "/api/v1/missions/01J01000000000000000000001", "/api/v1/events", "/api/v1/openapi.yaml",
          "/api/v1/handshake", "/api/v1/health", "/api/v1/nowhere-at-all"}) {
        for (String[] headers : new String[][] {
          {"Authorization: Basic eDp5"}, {"Authorization: Bearer wrong-token"}, {"Authorization: Bearer"}, {rig.bearer(), rig.bearer()}, {"Authorization: Bearer " + rig.runtime.token().toUpperCase(java.util.Locale.ROOT)}
        }) {
          RawClient.Reply reply = rig.get(path, headers);
          assertThat(reply.status()).as(path + " with " + String.join(" | ", headers).replace(rig.runtime.token(), "<token>")).isEqualTo(401);
          assertThat(reply.text()).contains("WWW-Authenticate: Bearer").contains("\"code\":\"token_invalid\"").doesNotContain(rig.runtime.token());
        }
      }
      // no Authorization header at all: the test clients add the token unless the request names one, so the socket is written directly
      String bare = "GET /api/v1/missions HTTP/1.1\r\nHost: 127.0.0.1:" + rig.port + "\r\nConnection: close\r\n\r\n";
      Bearer.forget(rig.port);
      assertThat(RawClient.send(rig.port, bare).status()).isEqualTo(401);

      assertThat(rig.get("/api/v1/missions", rig.bearer()).status()).isEqualTo(200);
      for (String scheme : new String[] {"bearer", "BEARER"}) {
        assertThat(rig.get("/api/v1/missions", "Authorization: " + scheme + " " + rig.runtime.token()).status()).as("the scheme name is case-insensitive").isEqualTo(200);
      }
      assertThat(rig.get("/api/v1/nowhere-at-all", rig.bearer()).status()).as("with the token, an unknown path is the usual 404").isEqualTo(404);
      RawClient.Reply stranger = RawClient.send(rig.port, "GET /api/v1/missions HTTP/1.1\r\nHost: evil.example:" + rig.port + "\r\nConnection: close\r\n\r\n");
      assertThat(stranger.status()).as("the Host/Origin guard still answers first").isEqualTo(403);
    }
  }

  /**
   * The order of the edge (LAUNCHER.md "Authentication"): the Host/Origin guard first, then the token, then the activity count, so a
   * stranger is refused 403 before the token is looked at, and a refused request never counts as activity.
   */
  @Test
  @SuppressWarnings("rawtypes")
  void theHostOriginGuardRunsBeforeTheTokenCheckAndBothBeforeTheActivityCount() throws Exception {
    try (Rig rig = new Rig(root, Duration.ofSeconds(1800))) {
      // by bean name: a test context may wrap a registration's filter (EntryCounting does the guard's)
      java.util.Map<String, FilterRegistrationBean> registrations = rig.context.getBeansOfType(FilterRegistrationBean.class);
      assertThat(registrations).containsKeys("hostOriginFilter", "bearerTokenFilter", "activityFilter");
      assertThat(registrations.get("bearerTokenFilter").getFilter()).isInstanceOf(BearerTokenFilter.class);
      assertThat(registrations.get("activityFilter").getFilter()).isInstanceOf(ActivityFilter.class);
      int guard = registrations.get("hostOriginFilter").getOrder();
      int token = registrations.get("bearerTokenFilter").getOrder();
      int activity = registrations.get("activityFilter").getOrder();
      assertThat(guard).as("the Host/Origin guard before the token").isLessThan(token);
      assertThat(token).as("the token before the activity count").isLessThan(activity);

      Bearer.forget(rig.port);
      RawClient.Reply stranger =
          RawClient.send(rig.port, "GET /api/v1/missions HTTP/1.1\r\nHost: evil.example:" + rig.port + "\r\nConnection: close\r\n\r\n");
      assertThat(stranger.status()).as("a stranger without the token is the guard's 403, not the token's 401").isEqualTo(403);
    }
  }

  @Test
  void theHandshakeAndTheHealthNameThisInstanceAndTheRoot() throws Exception {
    try (Rig rig = new Rig(root, Duration.ofSeconds(1800))) {
      JsonNode handshake = json(rig, "/api/v1/handshake");
      assertThat(handshake.get("instanceId").asString()).isEqualTo(rig.endpoint.get("instance_id").asString());
      assertThat(handshake.get("repositoryId").asString()).isEqualTo(RepositoryIdentity.of(root).value());
      assertThat(handshake.get("protocolVersions").get(0).asInt()).isEqualTo(1);
      assertThat(handshake.get("serviceVersion").asString()).isNotBlank();

      JsonNode health = json(rig, "/api/v1/health");
      assertThat(health.get("status").asString()).isEqualTo("ready");
      assertThat(health.get("instanceId").asString()).isEqualTo(rig.endpoint.get("instance_id").asString());
    }
  }

  @Test
  void aShutdownAnswers202ThenRemovesTheEndpointFileAndExitsZero() throws Exception {
    try (Rig rig = new Rig(root, Duration.ofSeconds(1800))) {
      String request = "POST /api/v1/shutdown HTTP/1.1\r\nHost: 127.0.0.1:" + rig.port + "\r\n" + rig.bearer() + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
      long stopping = System.nanoTime();

      assertThat(RawClient.send(rig.port, request).status()).isEqualTo(202);

      assertThat(rig.awaitExit(EXIT_BUDGET)).as("the stop ends within the launcher's 10 s").isTrue();
      assertThat(Duration.ofNanos(System.nanoTime() - stopping)).isLessThan(EXIT_BUDGET);
      assertThat(rig.runtime.exits).containsExactly(0);
      assertThat(rig.runtime.endpointFile()).doesNotExist();
    }
  }

  @Test
  void anIdleServiceExitsByItselfButAnOpenEventStreamKeepsItUp() throws Exception {
    try (Rig rig = new Rig(root, Duration.ofSeconds(2))) {
      try (SseClient stream = SseClient.open(rig.port, "/api/v1/events", "Authorization", "Bearer " + rig.runtime.token())) {
        assertThat(stream.status()).isEqualTo(200);
        Thread.sleep(4_000);
        assertThat(rig.runtime.exits).as("a subscribed client keeps the service up past its idle timeout").isEmpty();
      }
      assertThat(rig.awaitExit(Duration.ofSeconds(10))).as("idle once the stream ended").isTrue();
      assertThat(rig.runtime.exits).containsExactly(0);
      assertThat(rig.runtime.endpointFile()).doesNotExist();
    }
  }

  private static JsonNode json(Rig rig, String path) throws Exception {
    java.net.http.HttpResponse<String> response =
        java.net.http.HttpClient.newHttpClient()
            .send(
                java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + rig.port + path)).header("Authorization", "Bearer " + rig.runtime.token()).build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return JSON.readTree(response.body());
  }
}
