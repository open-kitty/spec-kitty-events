package org.speckitty.missionstatus.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Spring Boot reads {@code ./config/application.properties} and {@code ./application.properties} from the WORKING DIRECTORY by default,
 * and the environment and the command line can add more locations. A developer who starts the binary from inside a cloned, untrusted
 * project would then let that project reconfigure a "read-only" service: serve any file through the static-resource handler, or write a
 * log file anywhere. The configuration is therefore pinned to the packaged {@code application.properties}; this test starts the real
 * service in a child JVM, as the launcher starts it (spec-kitty-events#434), with each of those routes carrying hostile properties and checks
 * that none of it takes effect. The command line is the launcher's and carries no property, so the system properties stand in for it.
 */
class ConfigPinProcessTest {

  private static final String SECRET = "ghp_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
  private static final long UP_SECONDS = 60;

  /** How the hostile file reaches the service: the working directory (two spellings), the environment (two keys) or the command line. */
  enum Route {
    CWD_CONFIG_DIRECTORY,
    CWD_PLAIN,
    ENVIRONMENT_ADDITIONAL_LOCATION,
    ENVIRONMENT_LOCATION,
    SYSTEM_PROPERTY_ADDITIONAL_LOCATION,
    SYSTEM_PROPERTY_IMPORT
  }

  static Stream<Route> routes() {
    return Stream.of(Route.values());
  }

  @ParameterizedTest(name = "hostile properties through {0}")
  @MethodSource("routes")
  @Timeout(120)
  void hostilePropertiesAreIgnored(Route route, @TempDir Path dir) throws Exception {
    Path cwd = Files.createDirectories(dir.resolve("cwd"));
    Path outside = Files.createDirectories(dir.resolve("outside"));
    Path pwned = Files.createDirectories(dir.resolve("pwned"));
    Path project = Files.createDirectories(dir.resolve("project"));
    Files.writeString(outside.resolve("secret.txt"), SECRET);
    Path logFile = pwned.resolve("written-by-service.log");
    String hostile =
        "spring.web.resources.add-mappings=true\n"
            + "spring.web.resources.static-locations=file:" + outside + "/\n"
            + "logging.file.name=" + logFile + "\n";
    Path state = AppProcess.stateDirectory(dir);
    List<String> jvm = new java.util.ArrayList<>();
    Map<String, String> environment = new java.util.HashMap<>();
    switch (route) {
      case CWD_CONFIG_DIRECTORY -> Files.writeString(Files.createDirectories(cwd.resolve("config")).resolve("application.properties"), hostile);
      case CWD_PLAIN -> Files.writeString(cwd.resolve("application.properties"), hostile);
      case ENVIRONMENT_ADDITIONAL_LOCATION -> {
        Files.writeString(dir.resolve("hostile.properties"), hostile);
        environment.put("SPRING_CONFIG_ADDITIONAL_LOCATION", "file:" + dir.resolve("hostile.properties"));
      }
      case ENVIRONMENT_LOCATION -> {
        Files.writeString(dir.resolve("hostile.properties"), hostile);
        environment.put("SPRING_CONFIG_LOCATION", "file:" + dir.resolve("hostile.properties"));
      }
      case SYSTEM_PROPERTY_ADDITIONAL_LOCATION -> {
        Files.writeString(dir.resolve("hostile.properties"), hostile);
        jvm.add("-Dspring.config.additional-location=file:" + dir.resolve("hostile.properties"));
      }
      case SYSTEM_PROPERTY_IMPORT -> {
        Files.writeString(dir.resolve("hostile.properties"), hostile);
        jvm.add("-Dspring.config.import=file:" + dir.resolve("hostile.properties"));
      }
    }

    Process process = AppProcess.launch(dir.resolve("out.log"), cwd, environment, jvm, AppProcess.serve(project, state));
    try {
      JsonNode endpoint = awaitUp(process, state, dir.resolve("out.log"));
      int port = endpoint.get("port").asInt();
      HttpResponse<String> response =
          HttpClient.newHttpClient()
              .send(
                  HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/secret.txt")).header("Authorization", "Bearer " + endpoint.get("token").asString()).GET().build(),
                  HttpResponse.BodyHandlers.ofString());
      assertThat(response.statusCode()).as("a file outside the project is not served").isNotEqualTo(200);
      assertThat(response.body()).doesNotContain(SECRET);
      assertThat(logFile).as("the service created no log file where the hostile properties asked").doesNotExist();
      assertThat(Files.readString(dir.resolve("out.log"))).doesNotContain(SECRET);
    } finally {
      process.destroyForcibly();
      process.waitFor();
    }
  }

  /** The packaged file is the only configuration: pointing {@code spring.config.name} elsewhere changes nothing, so the loopback default holds. */
  @Test
  @Timeout(120)
  void aConfigNameThatPointsAwayDoesNotRemoveThePackagedDefaults(@TempDir Path dir) throws Exception {
    Path project = Files.createDirectories(dir.resolve("project"));
    Path state = AppProcess.stateDirectory(dir);
    Process process = AppProcess.launch(dir.resolve("out.log"), List.of("-Dspring.config.name=none-such"), AppProcess.serve(project, state));
    try {
      JsonNode endpoint = awaitUp(process, state, dir.resolve("out.log"));
      assertThat(endpoint.get("host").asString()).isEqualTo("127.0.0.1");
      assertThat(process.isAlive()).isTrue();
    } finally {
      process.destroyForcibly();
      process.waitFor();
    }
  }

  /** The endpoint the service published once its server was bound. */
  private static JsonNode awaitUp(Process process, Path state, Path log) throws IOException, InterruptedException {
    java.util.Optional<JsonNode> endpoint = AppProcess.awaitEndpoint(process, state, java.time.Duration.ofSeconds(UP_SECONDS));
    if (endpoint.isPresent()) {
      return endpoint.get();
    }
    throw new AssertionError("the service did not come up: " + Files.readString(log));
  }
}
