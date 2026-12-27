package org.speckitty.missionstatus.adapter.in.http.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;
import tools.jackson.databind.JsonNode;

/**
 * {@code GET /missions/{missionId}} and {@code GET /missions/{missionId}/work-packages/{wpId}} over HTTP (spec-kitty-events#418): each body
 * is what the contract declares for its status, the overview is byte for byte the listing's item, and the refusals carry no path.
 */
class MissionRoutesTest {

  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();
  private static final String MISSION = "/missions/{missionId}";
  private static final String WORK_PACKAGE = "/missions/{missionId}/work-packages/{wpId}";

  private static String text(HttpHarness.Response response) {
    return new String(response.body(), StandardCharsets.UTF_8);
  }

  private static void assertConforms(String path, HttpHarness.Response response) {
    String status = Integer.toString(response.status());
    String media = response.status() == 200 ? "application/json" : "application/problem+json";
    assertThat(CONTRACT.validate(CONTRACT.responseSchema(path, status, media), text(response))).as(path + " " + status).isEmpty();
  }

  @Test
  void theOverviewIsTheListingsItemAndAWorkPackageItsEntry() {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 2));
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response one = server.get("/api/v1/missions/" + Rows.ALPHA_ID);
      assertThat(one.status()).isEqualTo(200);
      assertConforms(MISSION, one);
      JsonNode listed = null;
      for (JsonNode item : RouteSupport.tree(server.get("/api/v1/missions")).get("items")) {
        if (item.get("missionId").asString().equals(Rows.ALPHA_ID)) listed = item;
      }
      // the listing serves each overview without its work packages (workPackages null); the rest is the same document
      tools.jackson.databind.node.ObjectNode overview = (tools.jackson.databind.node.ObjectNode) RouteSupport.tree(one);
      JsonNode workPackages = overview.get("workPackages");
      overview.putNull("workPackages");
      assertThat(overview).isEqualTo(listed);

      HttpHarness.Response wp = server.get("/api/v1/missions/" + Rows.ALPHA_ID + "/work-packages/WP02");
      assertThat(wp.status()).isEqualTo(200);
      assertConforms(WORK_PACKAGE, wp);
      assertThat(RouteSupport.tree(wp)).isEqualTo(workPackages.get(1));
    }
  }

  @Test
  void anUnknownMissionOrWorkPackageIs404AndAnUnparseableLedgerIs409OnTheWorkPackageRoute() {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(Rows.events12(Rows.id(1), "2026-09-01T10:00:00+00:00", "WP01", "planned", "claimed"));
    try (HttpHarness server = HttpHarness.start(built)) {
      for (String path : new String[] {"/api/v1/missions/" + Rows.GAMMA_ID, "/api/v1/missions/not-an-id"}) {
        HttpHarness.Response unknown = server.get(path);
        RouteSupport.assertProblem(unknown, 404, "not_found", built);
        assertConforms(MISSION, unknown);
      }
      HttpHarness.Response noRows = server.get("/api/v1/missions/" + Rows.BETA_ID + "/work-packages/WP09");
      RouteSupport.assertProblem(noRows, 404, "not_found", built);
      assertConforms(WORK_PACKAGE, noRows);

      // F0: a 12.x row (no definition, flat) is no stored work-package row, so the ledger is unparseable
      HttpHarness.Response unparseable = server.get("/api/v1/missions/" + Rows.ALPHA_ID);
      assertThat(unparseable.status()).isEqualTo(200);
      assertThat(RouteSupport.tree(unparseable).get("ledger").asString()).isEqualTo("unparseable");
      HttpHarness.Response refused = server.get("/api/v1/missions/" + Rows.ALPHA_ID + "/work-packages/WP01");
      RouteSupport.assertProblem(refused, 409, "ledger_unparseable", built);
      assertConforms(WORK_PACKAGE, refused);
    }
  }
}
