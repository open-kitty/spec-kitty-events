package org.speckitty.missionstatus.adapter.in.http.rest;

import org.speckitty.missionstatus.testsupport.Directories;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.testsupport.CanonicalJson;
import org.speckitty.missionstatus.testsupport.ConformanceTree;
import org.speckitty.missionstatus.testsupport.ConformanceTree.TreeFixture;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;

/**
 * The history route against the package (spec-kitty-events#380): for every fixture of the {@code referenced} class, each committed
 * {@code golden/history/<wpId>.json} (hand-derived from {@code diary.reduce} over the package's {@code status_diary/referenced} goldens) is
 * the RAW body the real service serves over the real filesystem adapter, and it validates against the served contract. A work package with
 * no row, an unknown Mission and ill-formed ids are the contract's 404; a log the overview refuses is refused here with the same code, and a
 * log written for Events 12 is refused with 422.
 */
class HistoryGoldenTest {

  private static final String HISTORY = "history";
  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();

  record Case(TreeFixture fixture, String missionId, String wpId, Path golden) {
    @Override
    public String toString() {
      return fixture.key() + "#" + wpId;
    }
  }

  static Stream<Case> cases() {
    List<Case> cases = new ArrayList<>();
    for (TreeFixture fixture : ConformanceTree.fixturesOf("referenced")) {
      Path dir = fixture.dir().resolve(ConformanceTree.GOLDEN_DIR).resolve(HISTORY);
      if (!Files.isDirectory(dir)) {
        continue; // mixed-log: a log written for Events 12 has no history, it is refused (below)
      }
      try (Stream<Path> files = Files.list(dir)) {
        for (Path golden : files.sorted().toList()) {
          @SuppressWarnings("unchecked")
          Map<String, Object> document = (Map<String, Object>) CanonicalJson.parse(Files.readAllBytes(golden));
          cases.add(new Case(fixture, (String) document.get("missionId"), (String) document.get("wpId"), golden));
        }
      } catch (IOException failure) {
        throw new UncheckedIOException(failure);
      }
    }
    return cases.stream();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void theRouteServesTheGoldenBytesAndTheyValidate(Case c) throws IOException {
    FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromTreeRecording(c.fixture().dir());
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response response = server.get(path(c.missionId(), c.wpId()));

      assertThat(response.status()).as(c.toString()).isEqualTo(200);
      assertThat(response.header("Content-Type")).startsWith("application/json");
      CanonicalJson.assertBodyEqualsGolden(response.body(), Files.readAllBytes(c.golden()));
      assertThat(CONTRACT.validateWorkPackageHistory(response.text())).as(c.toString()).isEmpty();
    }
    assertThat(built.handles().allowlistViolations()).isEmpty();
  }

  @Test
  void everyReferencedFixtureHasAHistoryOfEachOfItsWorkPackages() {
    assertThat(cases().map(Case::toString))
        .contains(
            "referenced/research-inquiry#WP01",
            "referenced/research-inquiry#WP02",
            "referenced/anomalies#WP03",
            "referenced/operational-facts#WP02",
            "referenced/operational-facts#WP03");
  }

  @Test
  void aWorkPackageWithNoRowAnUnknownMissionAndIllFormedIdsAreTheContracts404() {
    Case first = cases().findFirst().orElseThrow();
    FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromTree(first.fixture().dir());
    try (HttpHarness server = HttpHarness.start(built)) {
      for (String path :
          List.of(
              path(first.missionId(), "WP99"),
              path("01J3800000000000000000000Z", "WP01"),
              path("not-a-ulid", "WP01"),
              path(first.missionId(), "wp01"),
              path(first.missionId(), "WP" + "1".repeat(63)))) {
        HttpHarness.Response response = server.get(path);
        assertThat(response.status()).as(path).isEqualTo(404);
        assertThat(response.header("Content-Type")).startsWith("application/problem+json");
        assertThat(response.text()).as(path).contains("\"code\":\"not_found\"");
        assertThat(CONTRACT.validateWorkPackageHistoryRefusal(404, response.text())).as(path).isEmpty();
      }
    }
  }

  @Test
  void aLogTheOverviewRefusesIsRefusedWithTheSameCode() {
    TreeFixture unknownKind = ConformanceTree.fixturesOf("malformed-rows").stream().filter(f -> f.name().equals("unknown-kind")).findFirst().orElseThrow();
    String missionId = missionIdOf(unknownKind);
    FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromTree(unknownKind.dir());
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response response = server.get(path(missionId, "WP01"));

      assertThat(response.status()).isEqualTo(500);
      assertThat(response.text()).contains("\"code\":\"ledger_unparseable\"");
      assertThat(CONTRACT.validateWorkPackageHistoryRefusal(500, response.text())).isEmpty();
    }
  }

  /**
   * Operator ruling of 25 December 2026: a log holding a lane row without a definition (here a 12.x history followed by referenced rows)
   * was written for Events 12. Both history routes refuse it with 422 {@code EVENTS_12_LOG}; nothing of it is served or folded.
   */
  @Test
  void aLogWrittenForEvents12IsRefusedWith422OnBothHistoryRoutes() {
    TreeFixture mixed = ConformanceTree.fixturesOf("referenced").stream().filter(f -> f.name().equals("mixed-log")).findFirst().orElseThrow();
    String missionId = missionIdOf(mixed);
    FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromTree(mixed.dir());
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response wp = server.get(path(missionId, "WP02"));
      assertThat(wp.status()).isEqualTo(422);
      assertThat(wp.header("Content-Type")).startsWith("application/problem+json");
      assertThat(wp.text()).contains("\"code\":\"EVENTS_12_LOG\"").contains("Events 12");
      assertThat(CONTRACT.validateWorkPackageHistoryRefusal(422, wp.text())).isEmpty();

      HttpHarness.Response mission = server.get("/api/v1/missions/" + missionId + "/history?" + Directories.query(mixed.dir(), missionId));
      assertThat(mission.status()).isEqualTo(422);
      assertThat(mission.text()).contains("\"code\":\"EVENTS_12_LOG\"");
      assertThat(CONTRACT.validateMissionHistoryRefusal(422, mission.text())).isEmpty();
    }
  }

  /** The route, with the Mission directory a caller names: the one of the referenced fixture that holds the Mission. */
  private static String path(String missionId, String wpId) {
    String directory = "kitty-specs/absent";
    for (TreeFixture fixture : ConformanceTree.fixtures()) {
      String found = Directories.find(fixture.dir(), missionId);
      if (!found.startsWith("kitty-specs/absent-")) {
        directory = found;
        break;
      }
    }
    return "/api/v1/missions/" + missionId + "/work-packages/" + wpId + "/history?missionDirectory=" + directory;
  }

  private static String missionIdOf(TreeFixture fixture) {
    try (Stream<Path> metas = Files.walk(fixture.dir().resolve("kitty-specs"))) {
      Path meta = metas.filter(p -> p.getFileName().toString().equals("meta.json")).findFirst().orElseThrow();
      @SuppressWarnings("unchecked")
      Map<String, Object> document = (Map<String, Object>) CanonicalJson.parse(Files.readAllBytes(meta));
      return (String) document.get("mission_id");
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

}
