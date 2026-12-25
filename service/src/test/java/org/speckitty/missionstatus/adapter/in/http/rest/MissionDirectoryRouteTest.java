package org.speckitty.missionstatus.adapter.in.http.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;
import org.speckitty.missionstatus.testsupport.http.SseClient;
import org.speckitty.missionstatus.testsupport.http.StreamRig;

/**
 * The caller names the ledger (Operator ruling of 25 December 2026, "The caller passes the ledger path", #387): every per-Mission route
 * reads the status log of the Mission directory in {@code missionDirectory}, wherever in the project it is, and resolves nothing of Core's
 * layout. A directory that is absent or not of the form is {@code 400 invalid_mission_directory} before any file is read; one that holds
 * no {@code meta.json} of the Mission is an unknown Mission.
 */
class MissionDirectoryRouteTest {

  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();
  private static final String COORD = ".worktrees/alpha-01J01000-coord/kitty-specs/alpha";
  private static final String PRIMARY_ROW = Rows.status(Rows.id(1), "2026-09-01T10:00:00Z", "WP01", "planned", "claimed");
  private static final String COORD_ROWS = PRIMARY_ROW + Rows.status(Rows.id(2), "2026-09-01T10:01:00Z", "WP01", "claimed", "in_progress");

  /** alpha's own directory holds one row; a coordination directory elsewhere in the project holds two, and a meta.json of the same Mission. */
  private static FilesystemFixtureFactory.Built project() throws IOException {
    FilesystemFixtureFactory.Built built =
        FilesystemFixtureFactory.fromSpec(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, PRIMARY_ROW)));
    Path coord = Files.createDirectories(built.root().resolve(COORD));
    Files.writeString(coord.resolve("meta.json"), Rows.meta(Rows.ALPHA_ID, "alpha", PortFixtures.CREATED), StandardCharsets.UTF_8);
    Files.writeString(coord.resolve("status.events.jsonl"), COORD_ROWS, StandardCharsets.UTF_8);
    return built;
  }

  private static String history(String directory) {
    return "/api/v1/missions/" + Rows.ALPHA_ID + "/work-packages/WP01/history" + (directory == null ? "" : "?missionDirectory=" + directory);
  }

  @Test
  void theHistoryIsReadFromTheDirectoryTheCallerNamesAndTheListingFromKittySpecs() throws IOException {
    FilesystemFixtureFactory.Built built = project();
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response own = server.get(history("kitty-specs/alpha"));
      HttpHarness.Response named = server.get(history(COORD));

      assertThat(own.status()).isEqualTo(200);
      assertThat(own.text()).contains(Rows.id(1)).doesNotContain(Rows.id(2));
      assertThat(named.status()).isEqualTo(200);
      assertThat(named.text()).contains(Rows.id(1)).contains(Rows.id(2));
      assertThat(CONTRACT.validateWorkPackageHistory(named.text())).isEmpty();
      // the listing knows nothing of a coordination worktree: it reads the log beside each meta.json under kitty-specs/
      assertThat(server.get("/api/v1/missions").text()).contains("\"transitionCount\":1");
    }
    assertThat(built.handles().allowlistViolations()).isEmpty();
  }

  @Test
  void anAbsentOrMalformedDirectoryIs400InvalidMissionDirectoryOnEveryPerMissionRoute() throws IOException {
    FilesystemFixtureFactory.Built built = project();
    List<String> refused = List.of("", "/abs", "kitty-specs/../alpha", "kitty-specs//alpha", "kitty-specs/./alpha", "kitty-specs\\alpha", "C:/x", "kitty-specs/alpha/");
    try (HttpHarness server = HttpHarness.start(built)) {
      for (String path :
          List.of(history(null), "/api/v1/missions/" + Rows.ALPHA_ID + "/history")) {
        HttpHarness.Response response = server.get(path);
        RouteSupport.assertProblem(response, 400, "invalid_mission_directory", built);
        assertThat(CONTRACT.validateProblem(response.text())).isEmpty();
      }
      for (String directory : refused) {
        HttpHarness.Response response = server.get(history(java.net.URLEncoder.encode(directory, StandardCharsets.UTF_8)));
        assertThat(response.status()).as("[" + directory + "]").isEqualTo(400);
        assertThat(response.text()).as("[" + directory + "]").contains("\"code\":\"invalid_mission_directory\"").doesNotContain(directory.isEmpty() ? "\u0000" : directory);
      }
    }
  }

  @Test
  void aDirectoryWithoutTheMissionsMetaJsonIsAnUnknownMission() throws IOException {
    FilesystemFixtureFactory.Built built = project();
    Files.createDirectories(built.root().resolve("kitty-specs/elsewhere"));
    try (HttpHarness server = HttpHarness.start(built)) {
      for (String directory : List.of("kitty-specs/elsewhere", "kitty-specs/nowhere", ".worktrees")) {
        HttpHarness.Response response = server.get(history(directory));
        assertThat(response.status()).as(directory).isEqualTo(404);
        assertThat(response.text()).contains("\"code\":\"not_found\"");
      }
    }
  }

  @Test
  void theScopedStreamTakesTheDirectoryWithTheIdAndRefusesEitherWithoutTheOther() throws Exception {
    FilesystemFixtureFactory.Built built = project();
    try (StreamRig rig = StreamRig.over(built)) {
      for (String query : List.of("?missionId=" + Rows.ALPHA_ID, "?missionDirectory=" + COORD, "?missionId=" + Rows.ALPHA_ID + "&missionDirectory=..%2Fout")) {
        try (SseClient refused = SseClient.open(rig.http, "/api/v1/events" + query)) {
          assertThat(refused.status()).as(query).isEqualTo(400);
          assertThat(refused.body()).contains("\"code\":\"invalid_mission_directory\"");
          assertThat(CONTRACT.validateStreamRefusal(400, refused.body())).as(query).isEmpty();
        }
      }
      String start = "0:" + org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor.start().invariant();
      try (SseClient client = SseClient.open(rig.http, "/api/v1/events?missionId=" + Rows.ALPHA_ID + "&missionDirectory=" + COORD + "&streamCursor=" + start)) {
        assertThat(client.status()).isEqualTo(200);
        List<SseClient.Event> events = client.events(2, Duration.ofSeconds(5));
        assertThat(events).extracting(SseClient.Event::eventId).containsExactly(Rows.id(1), Rows.id(2));
      }
    }
  }
}
