package org.speckitty.missionstatus.adapter.in.http.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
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
 * The history routes' own parameters (FR-021, FR-022): the opaque full-position cursor, the work-package filter of the all-work-packages
 * route, and Mission history's {@code eventType} filter and {@code order}. A cursor this service did not issue is 400
 * {@code invalid_history_cursor} on every history route.
 */
class HistoryRoutesTest {

  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();
  private static final String AT = "2026-09-02T10:00:00+00:00";

  private static String encoded(String text) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.US_ASCII));
  }

  @Test
  void aCursorThisServiceDidNotIssueIsRefusedOnEveryHistoryRoute() {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 2));
    List<String> forged = List.of("%21%21%21", encoded("not a position"), encoded(Rows.id(1)), encoded(Rows.id(1) + ".0"),
        encoded(Rows.ALPHA_ID.toLowerCase(java.util.Locale.ROOT) + ".1"), encoded(Rows.id(1) + ".-1"), "A".repeat(200), "");
    Map<String, String> routes = Map.of(
        "/missions/" + Rows.ALPHA_ID + "/work-packages/history", "/missions/{missionId}/work-packages/history",
        "/missions/" + Rows.ALPHA_ID + "/work-packages/WP01/history", "/missions/{missionId}/work-packages/{wpId}/history",
        "/missions/" + Rows.ALPHA_ID + "/history", "/missions/{missionId}/history");
    try (HttpHarness server = HttpHarness.start(built)) {
      routes.forEach((route, template) -> {
        for (String after : forged) {
          HttpHarness.Response response = server.get("/api/v1" + route + "?after=" + after);
          assertThat(response.status()).as(route + " after=" + after).isEqualTo(400);
          RouteSupport.assertProblem(response, 400, "invalid_history_cursor", built);
          assertThat(CONTRACT.validate(CONTRACT.responseSchema(template, "400", "application/problem+json"), response.text())).as(route + " " + after)
              .isEmpty();
        }
      });
    }
  }

  @Test
  void theAllWorkPackagesRouteServesTheWorkPackagesItNames() {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 3));
    try (HttpHarness server = HttpHarness.start(built)) {
      JsonNode page = RouteSupport.tree(server.get("/api/v1/missions/" + Rows.ALPHA_ID + "/work-packages/history?wpId=WP03&wpId=WP01"));
      List<String> served = new ArrayList<>();
      page.get("rows").forEach(item -> served.add(item.get("row").get("wp_id").asString()));
      assertThat(served).containsExactly("WP01", "WP03");
      assertThat(page.get("lastSeq").asLong()).as("the ledger's last line, whatever the filter").isEqualTo(3);
    }
  }

  @Test
  void missionHistoryFiltersByEventTypeAndPagesInEitherOrder() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    Files.writeString(FilesystemFixtureFactory.storage(built.root()).resolve(Rows.ALPHA_ID).resolve("mission.events.jsonl"),
        MissionRows.stored(Rows.id(11), "MissionCreated", Rows.ALPHA_ID, AT, Map.of())
            + MissionRows.stored(Rows.id(12), "MissionRunStarted", Rows.ALPHA_ID, AT, Map.of())
            + MissionRows.stored(Rows.id(13), "DecisionInputAnswered", Rows.ALPHA_ID, AT, Map.of()));
    String base = "/api/v1/missions/" + Rows.ALPHA_ID + "/history";
    try (HttpHarness server = HttpHarness.start(built)) {
      assertThat(ids(RouteSupport.tree(server.get(base + "?eventType=DecisionInputAnswered&eventType=MissionCreated"))))
          .containsExactly(Rows.id(11), Rows.id(13));
      assertThat(ids(RouteSupport.tree(server.get(base + "?order=desc")))).containsExactly(Rows.id(13), Rows.id(12), Rows.id(11));

      List<String> paged = new ArrayList<>();
      String after = null;
      do {
        JsonNode page = RouteSupport.tree(server.get(base + "?order=desc&limit=1" + (after == null ? "" : "&after=" + after)));
        paged.addAll(ids(page));
        after = page.get("next").isNull() ? null : page.get("next").asString();
      } while (after != null);
      assertThat(paged).as("a descending page continues after its cursor").containsExactly(Rows.id(13), Rows.id(12), Rows.id(11));
    }
  }

  private static List<String> ids(JsonNode page) {
    List<String> ids = new ArrayList<>();
    page.get("rows").forEach(item -> ids.add(item.get("event_id").asString()));
    return ids;
  }
}
