package org.speckitty.missionstatus.adapter.in.http.stream;

import org.speckitty.missionstatus.testsupport.Directories;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.SseClient;
import org.speckitty.missionstatus.testsupport.http.StreamRig;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** AC-3d: one request per refusal code returns the status the contract fixes, with no event sent. */
class StreamRefusalTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String HISTORY = Rows.status(Rows.id(1), "2026-09-01T10:00:00+00:00", "WP01", "planned", "claimed") + Rows.status(Rows.id(2), "2026-09-01T10:01:00+00:00", "WP01", "claimed", "in_progress");

  private StreamRig rig;

  @BeforeEach
  void start() {
    rig = StreamRig.of(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, HISTORY)));
  }

  @AfterEach
  void stop() {
    rig.close();
  }

  private JsonNode refused(String query, int status, String code, String... headers) {
    try (SseClient client = SseClient.open(rig.http, "/api/v1/events" + query, headers)) {
      assertThat(client.status()).as(query).isEqualTo(status);
      assertThat(client.header("Content-Type")).startsWith("application/problem+json");
      String body = client.body();
      assertThat(client.items()).as("no event was sent").isEmpty();
      assertThat(ValidatedEvents.contract().validateStreamRefusal(status, body)).as("the refusal validates against the contract").isEmpty();
      JsonNode problem = JSON.readTree(body);
      assertThat(problem.get("code").asString()).isEqualTo(code);
      assertThat(problem.get("status").asInt()).isEqualTo(status);
      assertThat(body).doesNotContain(rig.built.root().toString()).doesNotContain("kitty-specs");
      return problem;
    }
  }

  @Test
  void aCursorThatIsNoEventIdIs400InvalidStreamCursor() {
    // the former byte cursor, a lower-case id, an id one character short, an empty-looking text: none is an event_id (Q-6)
    for (String text : List.of("0:" + "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", "01j01000000000000000000001",
        Rows.id(1).substring(1), "not-a-cursor", "01J0900000000000000000000U")) {
      JsonNode problem = refused("?missionId=" + Rows.ALPHA_ID + "&streamCursor=" + text, 400, "invalid_stream_cursor");
      assertThat(problem.get("detail").asString()).isEqualTo("The stream cursor is not an event_id.");
    }
    refused("?missionId=" + Rows.ALPHA_ID, 400, "invalid_stream_cursor", "Last-Event-ID", "5:abc");
  }

  @Test
  void cursorWithoutMissionIs400() {
    refused("?streamCursor=" + Cursors.text(HISTORY, 1), 400, "cursor_without_mission");
    refused("", 400, "cursor_without_mission", "Last-Event-ID", Cursors.text(HISTORY, 1));
  }

  @Test
  void anEventIdTheLedgerDoesNotHoldIsNoRefusal() {
    // Q-6: it opens the stream with a log-truncated reset (StreamTruncationTest), so the status is 200
    try (SseClient client = rig.scopedFrom(Rows.ALPHA_ID, Rows.id(9))) {
      assertThat(client.status()).isEqualTo(200);
    }
  }

  @Test
  void anUnknownMissionIs404BeforeAnyEvent() {
    String unknown = "01J09000000000000000000009";
    try (SseClient client = rig.scoped(unknown)) {
      assertThat(client.status()).isEqualTo(404);
      assertThat(client.header("Content-Type")).startsWith("application/problem+json");
      assertThat(ValidatedEvents.contract().validateStreamRefusal(404, client.body())).isEmpty();
      assertThat(client.items()).isEmpty();
    }
    assertThat(rig.built.handles().diagnostics()).as("a plainly unknown id writes no diagnostic").isEmpty();
  }

  @Test
  void aMissionIdThatIsNotAUlidIsTheSame404() {
    try (SseClient client = SseClient.open(rig.http, "/api/v1/events?missionId=not-an-id")) {
      assertThat(client.status()).isEqualTo(404);
    }
  }

  @Test
  void eachRefusalIsOneRequestAndNoSubscriptionIsLeftOpen() {
    refused("?missionId=" + Rows.ALPHA_ID + "&streamCursor=zz", 400, "invalid_stream_cursor");
    refused("?streamCursor=" + Rows.id(1), 400, "cursor_without_mission");
    assertThat(rig.spy.openSubscriptions()).isZero();
  }
}
