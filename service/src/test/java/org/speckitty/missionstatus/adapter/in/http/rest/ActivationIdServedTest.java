package org.speckitty.missionstatus.adapter.in.http.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.MissionRows;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;
import tools.jackson.databind.JsonNode;

/**
 * spec-kitty-events#461: both histories serve each line's {@code activation_id} as written, so a reader can tell the project a ledger belongs
 * to. Lines of one ledger that differ in it, or have none, are served as they are and reported as no anomaly.
 */
class ActivationIdServedTest {

  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();

  @Test
  void bothHistoriesServeEachLinesOwnIdAndReportNoAnomaly() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    Path folder = Files.createDirectories(FilesystemFixtureFactory.storage(built.root()).resolve(Rows.GAMMA_ID));
    Files.writeString(folder.resolve("status.events.jsonl"), Rows.forMission(Rows.GAMMA_ID,
        inProject("checkout-7", Rows.status(Rows.id(1), "2026-09-01T10:00:00+00:00", "WP01", "planned", "claimed"))
            + inProject("checkout-8", Rows.status(Rows.id(2), "2026-09-01T10:01:00+00:00", "WP01", "claimed", "in_progress"))
            + Rows.status(Rows.id(3), "2026-09-01T10:02:00+00:00", "WP01", "in_progress", "for_review")));
    Files.writeString(folder.resolve("mission.events.jsonl"),
        inProject("checkout-7", MissionRows.stored(Rows.id(4), "MissionRunStarted", Rows.GAMMA_ID, "2026-09-01T10:00:00+00:00", Map.of())));
    try (HttpHarness server = HttpHarness.start(built)) {
      assertThat(served(server, "/missions/{missionId}/work-packages/history")).containsExactly("checkout-7", "checkout-8", null);
      assertThat(served(server, "/missions/{missionId}/history")).containsExactly("checkout-7");
    }
  }

  private static List<String> served(HttpHarness server, String path) {
    HttpHarness.Response response = server.get("/api/v1" + path.replace("{missionId}", Rows.GAMMA_ID));
    assertThat(response.status()).isEqualTo(200);
    String text = new String(response.body(), StandardCharsets.UTF_8);
    assertThat(CONTRACT.validate(CONTRACT.responseSchema(path, "200", "application/json"), text)).as(path).isEmpty();
    JsonNode page = RouteSupport.tree(response);
    assertThat(page.get("anomalies")).isEmpty();
    List<String> ids = new ArrayList<>();
    for (JsonNode item : page.get("rows")) ids.add(item.has("activation_id") ? item.get("activation_id").asString() : null);
    return ids;
  }

  /** The stored line {@code line} as a write that sent {@code Activation-Id: <id>} leaves it. */
  private static String inProject(String id, String line) {
    return "{\"activation_id\":\"" + id + "\"," + line.substring(1);
  }
}
