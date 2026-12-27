package org.speckitty.missionstatus.adapter.in.http.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.testsupport.CanonicalJson;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;
import tools.jackson.databind.JsonNode;

/**
 * AC-4d, the HTTP leg: while a writer appends to a Mission's ledger, every answer is 200 and its body carries ONE prefix of complete
 * lines of the FINAL log (eventCount, stateCounts, lastEventId and streamCursor all from the same prefix). An unterminated last line is
 * not yet written (#404: the write service appends in another process), so it is never served, counted or refused. A latch-controlled
 * writer makes the half row, the whole row without its newline and the completed row separate reads.
 */
class TornTailConcurrencyHttpTest {

  private static final int ROWS = 40;
  private static final List<String> TUPLE = List.of("transitionCount", "stateCounts", "lastTransition", "streamCursor", "lastSeq");

  private static List<String> lines() {
    List<String> rows = new ArrayList<>();
    for (int i = 0; i < ROWS; i++) {
      rows.add(Rows.status(Rows.id(500 + i), String.format("2026-09-01T10:%02d:00+00:00", i), "WP" + String.format("%02d", i % 12 + 1), i < 12 ? "planned" : "claimed", i < 12 ? "claimed" : "in_progress"));
    }
    return rows;
  }

  private static FixtureSpec spec(String ledger) {
    return FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, ledger), PortFixtures.mission("beta", Rows.BETA_ID, "2026-09-03T10:00:00+00:00", RouteSupport.moves(900, 1)));
  }

  /** The four-field tuple of the item for each prefix of complete lines, computed from the final log by the port. */
  private static List<JsonNode> expectedTuples(List<String> rows) {
    List<JsonNode> tuples = new ArrayList<>();
    for (int k = 0; k <= rows.size(); k++) {
      FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromSpec(spec(String.join("", rows.subList(0, k))));
      MissionOverview alpha = built.query().missions(new PageRequest(50, null)).items().stream().filter(i -> i.missionId().value().equals(org.speckitty.missionstatus.testsupport.Rows.ALPHA_ID)).findFirst().orElseThrow();
      tools.jackson.databind.node.ObjectNode item = RouteSupport.JSON.createObjectNode();
      item.put("transitionCount", alpha.transitionCount());
      item.set("stateCounts", RouteSupport.JSON.valueToTree(alpha.stateCounts()));
      item.put("lastTransition", alpha.lastTransitionEventId());
      tools.jackson.databind.node.ObjectNode cursor = RouteSupport.JSON.createObjectNode();
      cursor.put("invariant", alpha.streamCursor().invariant());
      cursor.put("offset", alpha.streamCursor().offset());
      item.set("streamCursor", cursor);
      item.put("lastSeq", alpha.ledgerFold().lastSeq());
      tuples.add(tuple(item));
    }
    return tuples;
  }

  private static JsonNode tuple(JsonNode item) {
    tools.jackson.databind.node.ObjectNode out = RouteSupport.JSON.createObjectNode();
    for (String name : TUPLE) {
      out.set(name, item.get(name));
    }
    // as text, so a number compares by its value whatever node type built it
    return RouteSupport.JSON.readTree(RouteSupport.JSON.writeValueAsString(out));
  }

  private static JsonNode alphaTuple(HttpHarness.Response response) {
    for (JsonNode item : RouteSupport.tree(response).get("items")) {
      if (item.get("missionId").asString().equals(org.speckitty.missionstatus.testsupport.Rows.ALPHA_ID)) {
        // the last transition by its event_id, as the port tuple holds it
        tools.jackson.databind.node.ObjectNode copy = (tools.jackson.databind.node.ObjectNode) item.deepCopy();
        JsonNode last = item.get("lastTransition");
        if (last.isNull()) copy.putNull("lastTransition"); else copy.put("lastTransition", last.get("eventId").asString());
        return tuple(copy);
      }
    }
    throw new AssertionError("alpha is missing from the page");
  }

  private static void append(Path ledger, String text) throws IOException {
    Files.write(ledger, text.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
  }

  @Test
  @Timeout(120)
  void freeRunningAppendsAreAlwaysServedAsOneCompletePrefix() throws Exception {
    List<String> rows = lines();
    List<JsonNode> expected = expectedTuples(rows);
    FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromSpec(spec(""));
    Path ledger = built.root().resolve("kitty-events/" + org.speckitty.missionstatus.testsupport.Rows.ALPHA_ID + "/status.events.jsonl");
    AtomicBoolean done = new AtomicBoolean();
    Thread writer =
        new Thread(
            () -> {
              try {
                for (String row : rows) {
                  append(ledger, row);
                  Thread.sleep(3);
                }
              } catch (IOException | InterruptedException failure) {
                throw new IllegalStateException(failure);
              } finally {
                done.set(true);
              }
            });
    int served = 0;
    int calls = 0;
    try (HttpHarness server = HttpHarness.start(built)) {
      writer.start();
      while (calls < 200 || !done.get()) {
        HttpHarness.Response response = server.get("/api/v1/missions");
        calls++;
        assertThat(response.status()).as("an append in flight is never refused").isEqualTo(200);
        assertThat(expected).as("the served tuple is the tuple of one prefix of the final log").contains(alphaTuple(response));
        served++;
      }
      writer.join();
      assertThat(alphaTuple(server.get("/api/v1/missions"))).isEqualTo(expected.get(ROWS));
    }
    assertThat(calls).isGreaterThanOrEqualTo(200);
    assertThat(served).as("some reads landed between appends").isPositive();
  }

  @Test
  @Timeout(60)
  void aLatchedWriterMakesTheTornStageTheUnterminatedStageAndTheCompletedRowThreeSeparateReads() throws Exception {
    List<String> rows = lines();
    List<JsonNode> expected = expectedTuples(rows);
    int base = 5;
    FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromSpec(spec(String.join("", rows.subList(0, base))));
    Path ledger = built.root().resolve("kitty-events/" + org.speckitty.missionstatus.testsupport.Rows.ALPHA_ID + "/status.events.jsonl");
    String next = rows.get(base);
    String body = next.substring(0, next.length() - 1);
    List<String> stages = new ArrayList<>();
    try (HttpHarness server = HttpHarness.start(built)) {
      assertThat(alphaTuple(server.get("/api/v1/missions"))).isEqualTo(expected.get(base));

      append(ledger, body.substring(0, body.length() / 2));
      assertThat(alphaTuple(server.get("/api/v1/missions"))).as("a half row is not yet written").isEqualTo(expected.get(base));
      stages.add("L4 half row");

      append(ledger, body.substring(body.length() / 2));
      assertThat(alphaTuple(server.get("/api/v1/missions"))).as("a whole row without its newline is not yet written").isEqualTo(expected.get(base));
      stages.add("L4b whole row without newline");

      append(ledger, "\n");
      HttpHarness.Response complete = server.get("/api/v1/missions");
      assertThat(complete.status()).isEqualTo(200);
      assertThat(alphaTuple(complete)).isEqualTo(expected.get(base + 1));
      stages.add("complete row");
    }
    assertThat(stages).as("every stage was a read of its own").containsExactly("L4 half row", "L4b whole row without newline", "complete row");
  }
}
