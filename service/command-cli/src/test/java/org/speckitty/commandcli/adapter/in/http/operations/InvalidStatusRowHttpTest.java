package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Every invalid {@code status_append} row of the package's fixtures, carried by a referenced transition row over real HTTP: refused
 * {@code 400 REQUEST_MALFORMED} with its fixed detail, and the log is left byte-identical.
 */
class InvalidStatusRowHttpTest {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Path APPEND_FIXTURES = repositoryPath("src/spec_kitty_events/conformance/fixtures/status_append/invalid");
  private static WriteRig rig;

  @BeforeAll
  static void start() {
    rig = WriteRig.start();
  }

  @AfterAll
  static void stop() throws Exception {
    rig.close();
  }

  @TestFactory
  Stream<DynamicTest> invalidStatusRows() throws IOException {
    List<Path> paths;
    try (Stream<Path> listed = Files.list(APPEND_FIXTURES)) {
      paths = listed.sorted().toList();
    }
    assertThat(paths).as("the invalid status_append fixtures").hasSize(5);
    return paths.stream().map(path -> DynamicTest.dynamicTest(path.getFileName().toString(), () -> {
      rig.replaceMission(WriteRig.MISSION, "mission", WriteRig.priorPlannedLine().getBytes(StandardCharsets.UTF_8));
      String fixture = JSON.readTree(Files.readString(path)).required("input_json").asString();
      String row = WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2EZ");
      row = row.substring(0, row.length() - 1) + "," + fixture.substring(1, fixture.length() - 1) + "}";
      byte[] before = Files.readAllBytes(rig.log());
      RawClient.Reply reply = rig.post("unit", WriteRig.unit(row));
      assertThat(reply.status()).as(reply.text()).isEqualTo(400);
      JsonNode refusal = JSON.readTree(reply.body());
      assertThat(refusal.get("code").asString()).isEqualTo("REQUEST_MALFORMED");
      String expectedDetail = switch (path.getFileName().toString()) {
        case "non_finite_nan.json", "non_finite_infinity.json" -> "The body is not one JSON object.";
        case "non_finite_overflow.json" -> "A row must not contain a non-finite number.";
        case "session_pair_naive_then_aware.json", "session_pair_aware_then_naive.json" ->
            "A row's session timestamps must both be naive or both be aware.";
        default -> throw new AssertionError("unknown invalid status fixture");
      };
      assertThat(refusal.path("detail").asString()).isEqualTo(expectedDetail);
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
    }));
  }

  private static Path repositoryPath(String relative) {
    Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
    while (current != null) {
      if (Files.isRegularFile(current.resolve("pyproject.toml"))) return current.resolve(relative);
      current = current.getParent();
    }
    throw new IllegalStateException("repository root not found");
  }
}
