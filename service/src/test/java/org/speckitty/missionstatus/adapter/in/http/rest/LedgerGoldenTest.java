package org.speckitty.missionstatus.adapter.in.http.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.testsupport.ConformanceTree;
import org.speckitty.missionstatus.testsupport.ConformanceTree.TreeFixture;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The golden ledgers (#436 T040, {@code service/event-log/src/test/resources/ledger-goldens}) over the real filesystem adapter and HTTP: for
 * each fixture, every read route of each of its Missions (the listing, the overview, each work package's state, work-package history and
 * Mission history, one page of up to 500 lines) answers what {@code golden/routes.json} holds, status and body, and every body validates
 * against the served contract. The goldens are written by this test when {@code LEDGER_GOLDENS_WRITE=true} is set and reviewed by hand; a run
 * without it compares and never writes.
 */
class LedgerGoldenTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();
  private static final String GOLDEN = "routes.json";
  private static final boolean WRITE = "true".equals(System.getenv("LEDGER_GOLDENS_WRITE"));

  static Stream<TreeFixture> fixtures() {
    // a fixture whose tree needs links is materialised by the factory from its SYMLINK_PLAN
    return ConformanceTree.fixtures().stream();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fixtures")
  void everyRouteAnswersItsGoldenAndConforms(TreeFixture fixture) throws IOException {
    FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromTree(fixture);
    ObjectNode routes = JSON.createObjectNode();
    try (HttpHarness server = HttpHarness.start(built)) {
      record("/missions", "/missions", server, routes);
      for (String missionId : missionIds(fixture)) {
        String base = "/missions/" + missionId;
        JsonNode overview = record(base, "/missions/{missionId}", server, routes);
        record(base + "/work-packages/history?limit=500", "/missions/{missionId}/work-packages/history", server, routes);
        record(base + "/history?limit=500", "/missions/{missionId}/history", server, routes);
        JsonNode workPackages = overview.path("workPackages");
        if (workPackages.isArray()) {
          for (JsonNode wp : workPackages) {
            String wpId = wp.get("wpId").asString();
            record(base + "/work-packages/" + wpId, "/missions/{missionId}/work-packages/{wpId}", server, routes);
          }
        }
      }
    }
    Path golden = fixture.dir().resolve(ConformanceTree.GOLDEN_DIR).resolve(GOLDEN);
    if (WRITE) {
      Path source = sourceDir(fixture).resolve(ConformanceTree.GOLDEN_DIR).resolve(GOLDEN);
      Files.createDirectories(source.getParent());
      Files.writeString(source, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(routes) + "\n");
      return;
    }
    assertThat(golden).as(fixture + ": golden/routes.json").exists();
    JsonNode expected = JSON.readTree(Files.readString(golden));
    assertThat(routes.propertyNames()).as(fixture + ": the routes served").containsExactlyInAnyOrderElementsOf(expected.propertyNames());
    for (String route : expected.propertyNames()) {
      assertThat(routes.get(route)).as(fixture + " " + route).isEqualTo(expected.get(route));
    }
  }

  /** The golden set pins every fixture: a fixture without its golden fails (a write run makes them). */
  @Test
  void everyFixtureHasItsGolden() {
    if (WRITE) return;
    assertThat(fixtures().filter(fixture -> !Files.exists(fixture.dir().resolve(ConformanceTree.GOLDEN_DIR).resolve(GOLDEN))).map(TreeFixture::key))
        .isEmpty();
  }

  /**
   * T076 / SC-011: a conflicting identity is the same under permutation. The two Missions of {@code fold/duplicates-conflict} hold the same
   * lines in different orders: their overviews and work-package states are equal, the Mission id and every {@code seq} (a line position)
   * aside, and both carry the conflict.
   */
  @Test
  void aConflictingIdentityGivesTheSameProjectionsUnderPermutation() throws IOException {
    TreeFixture fixture = fixture("fold", "duplicates-conflict");
    FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromTree(fixture);
    try (HttpHarness server = HttpHarness.start(built)) {
      List<String> ids = missionIds(fixture);
      assertThat(ids).hasSize(2);
      JsonNode first = positionFree(body(server, "/missions/" + ids.get(0)));
      JsonNode second = positionFree(body(server, "/missions/" + ids.get(1)));
      assertThat(first).isEqualTo(second);
      assertThat(first.get("conflicts")).as("the overview reflects the conflict").isNotEmpty();
      for (JsonNode wp : first.get("workPackages")) {
        String wpId = wp.get("wpId").asString();
        assertThat(positionFree(body(server, "/missions/" + ids.get(0) + "/work-packages/" + wpId)))
            .isEqualTo(positionFree(body(server, "/missions/" + ids.get(1) + "/work-packages/" + wpId)));
      }
    }
  }

  /**
   * T075 / SC-011: a run of lines sharing one event_id, split by {@code limit} at every boundary, pages to the end with every terminated
   * non-blank line exactly once, in work-package history and in Mission history in both orders.
   */
  @Test
  void historyPagesThroughARunOfDuplicatesAtEveryBoundary() throws IOException {
    TreeFixture fixture = fixture("fold", "page-boundary");
    FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromTree(fixture);
    String missionId = missionIds(fixture).getFirst();
    try (HttpHarness server = HttpHarness.start(built)) {
      for (String route : List.of("/work-packages/history?", "/history?", "/history?order=desc&")) {
        String base = "/missions/" + missionId + route;
        List<String> whole = positions(body(server, base + "limit=500"));
        assertThat(whole).as(route).hasSizeGreaterThan(3);
        assertThat(new TreeSet<>(whole)).as(route + ": every line once").hasSize(whole.size());
        for (int limit = 1; limit <= whole.size(); limit++) {
          List<String> paged = new ArrayList<>();
          String after = null;
          do {
            JsonNode page = body(server, base + "limit=" + limit + (after == null ? "" : "&after=" + after));
            assertThat(CONTRACT.validate(CONTRACT.responseSchema(route.startsWith("/work") ? "/missions/{missionId}/work-packages/history"
                : "/missions/{missionId}/history", "200", "application/json"), JSON.writeValueAsString(page))).isEmpty();
            paged.addAll(positions(page));
            after = page.get("next").isNull() ? null : page.get("next").asString();
          } while (after != null);
          assertThat(paged).as(route + " limit " + limit).containsExactlyElementsOf(whole);
        }
      }
    }
  }

  private static JsonNode record(String route, String template, HttpHarness server, ObjectNode routes) {
    HttpHarness.Response response = server.get("/api/v1" + route);
    String text = new String(response.body(), StandardCharsets.UTF_8);
    String status = Integer.toString(response.status());
    String type = response.status() == 200 ? "application/json" : "application/problem+json";
    JsonNode body = JSON.readTree(text);
    assertThat(CONTRACT.validate(CONTRACT.responseSchema(template, status, type), text)).as(route + " " + status)
        .allSatisfy(violation -> assertThat(servedWithAnomaly(body, violation)).as(violation).isTrue());
    ObjectNode entry = routes.putObject(route);
    entry.put("status", response.status());
    entry.set("body", body);
    return body;
  }

  /**
   * Whether a contract violation is inside the row of a history item that the page reports as an F13 anomaly (fact_type_unknown,
   * value_unknown): such a line is served as written (Q-2, "Serve with anomaly") and is outside what the 13.x contract types.
   */
  private static boolean servedWithAnomaly(JsonNode body, String violation) {
    JsonNode rows = body.path("rows");
    for (int index = 0; index < rows.size(); index++) {
      if (!violation.startsWith("/rows/" + index + "/row")) continue;
      long seq = rows.get(index).get("seq").asLong();
      for (JsonNode anomaly : body.path("anomalies")) {
        String reason = anomaly.get("reason").asString();
        if (!reason.equals("fact_type_unknown") && !reason.equals("value_unknown")) continue;
        for (JsonNode each : anomaly.get("seqs")) {
          if (each.asLong() == seq) return true;
        }
      }
    }
    return false;
  }

  private static JsonNode body(HttpHarness server, String route) {
    HttpHarness.Response response = server.get("/api/v1" + route);
    assertThat(response.status()).as(route + ": " + response.text()).isEqualTo(200);
    return JSON.readTree(response.body());
  }

  /** The (event_id, seq) of each item of a history page, in the order served. */
  private static List<String> positions(JsonNode page) {
    List<String> positions = new ArrayList<>();
    page.get("rows").forEach(item -> positions.add(item.get("event_id").asString() + "#" + item.get("seq").asLong()));
    return positions;
  }

  /** The document with the Mission's own id, its mid8 and every {@code seq} (a line position) left out. */
  private static JsonNode positionFree(JsonNode node) {
    if (node instanceof ObjectNode object) {
      Map<String, JsonNode> kept = new TreeMap<>();
      for (Map.Entry<String, JsonNode> member : object.properties()) {
        if (List.of("seq", "lastSeq", "missionId", "mid8", "streamCursor").contains(member.getKey())) continue;
        kept.put(member.getKey(), positionFree(member.getValue()));
      }
      ObjectNode copy = JSON.createObjectNode();
      kept.forEach(copy::set);
      return copy;
    }
    if (node instanceof ArrayNode array) {
      ArrayNode copy = JSON.createArrayNode();
      array.forEach(item -> copy.add(positionFree(item)));
      return copy;
    }
    return node;
  }

  private static TreeFixture fixture(String tag, String name) {
    return ConformanceTree.fixturesOf(tag).stream().filter(fixture -> fixture.name().equals(name)).findFirst().orElseThrow();
  }

  /** The Missions of a fixture: the folders of its storage directory whose name is a Mission id. */
  private static List<String> missionIds(TreeFixture fixture) {
    Path storage = fixture.dir().resolve("kitty-events");
    if (!Files.isDirectory(storage)) return List.of();
    try (Stream<Path> entries = Files.list(storage)) {
      return entries.map(path -> path.getFileName().toString()).filter(name -> name.matches("[0-9A-HJKMNP-TV-Z]{26}")).sorted().toList();
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  /** The fixture's directory in the source tree (the event-log module's test resources), where a write run puts the goldens. */
  private static Path sourceDir(TreeFixture fixture) {
    Path root = Path.of(System.getProperty("missionStatus.contractRoot", "../contracts")).getParent();
    return root.resolve("service/event-log/src/test/resources/ledger-goldens").resolve(fixture.tag()).resolve(fixture.name());
  }
}
