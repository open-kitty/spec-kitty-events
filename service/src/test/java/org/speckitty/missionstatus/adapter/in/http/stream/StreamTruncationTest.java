package org.speckitty.missionstatus.adapter.in.http.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.speckitty.missionstatus.testsupport.http.StreamRig.BOUND;

import java.nio.charset.StandardCharsets;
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

/**
 * AC-3c: a log that shrinks, or whose last consumed line is rewritten, under an open stream is a log-truncated event without an id; so is
 * a resume from an {@code event_id} the ledger does not hold (Q-6). Its reset cursor is null.
 */
class StreamTruncationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String ROW1 = Rows.status(Rows.id(1), "2026-09-01T10:00:00+00:00", "WP01", "planned", "claimed");
  private static final String ROW2 = Rows.status(Rows.id(2), "2026-09-01T10:01:00+00:00", "WP01", "claimed", "in_progress");
  private static final String ROW3 = Rows.status(Rows.id(3), "2026-09-01T10:02:00+00:00", "WP02", "planned", "claimed");
  private static final String HISTORY = ROW1 + ROW2 + ROW3;

  private StreamRig rig;

  @BeforeEach
  void start() {
    rig = StreamRig.of(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, HISTORY)));
  }

  @AfterEach
  void stop() {
    rig.close();
  }

  private static long size(String text) {
    return text.getBytes(StandardCharsets.UTF_8).length;
  }

  @Test
  void aShrunkLogYieldsLogTruncatedWithoutAnIdAndTheResetCursorInsideItsData() {
    try (SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.replace("alpha", ROW1);
      rig.tick();

      SseClient.Event event = ValidatedEvents.valid(client.nextEvent(BOUND));

      assertThat(event.name()).isEqualTo("log-truncated");
      assertThat(event.id()).as("a log-truncated event never carries an id line").isNull();
      assertThat(event.raw()).doesNotContain("id:");
      JsonNode data = JSON.readTree(event.data());
      assertThat(data.get("missionId").asString()).isEqualTo(Rows.ALPHA_ID);
      assertThat(data.get("reason").asString()).isEqualTo("size_shrink");
      assertThat(data.has("detectedAtOffset")).as("no byte offset is served (Q-6)").isFalse();
      assertThat(data.get("streamCursor").isNull()).as("the reset cursor").isTrue();
    }
  }

  @Test
  void aReconnectWithThePreTruncationIdIsResetAgainAndGoesOnLive() {
    try (SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.replace("alpha", ROW1);
      rig.tick();
      assertThat(client.nextEvent(BOUND)).isNotNull();
    }
    try (SseClient again = rig.scopedFrom(Rows.ALPHA_ID, Cursors.after(HISTORY, 3))) {
      assertThat(again.status()).isEqualTo(200);
      SseClient.Event reset = ValidatedEvents.valid(again.nextEvent(BOUND));
      assertThat(reset.name()).isEqualTo("log-truncated");
      assertThat(reset.id()).isNull();
      assertThat(JSON.readTree(reset.data()).get("reason").asString()).isEqualTo("unknown_event_id");
      assertThat(again.next(StreamRig.QUIET)).as("nothing of the ledger is replayed after the reset").isNull();

      rig.append("alpha", ROW2);
      rig.tick();
      SseClient.Event live = ValidatedEvents.valid(again.nextEvent(BOUND));
      assertThat(live.name()).isEqualTo("row");
      assertThat(live.id()).isEqualTo(Rows.id(2));
    }
  }

  @Test
  void aResumeFromAnIdTheLedgerHoldsDeliversTheRowsAfterIt() {
    try (SseClient client = rig.scopedFrom(Rows.ALPHA_ID, Rows.id(1))) {
      assertThat(client.events(2, BOUND)).extracting(SseClient.Event::id).containsExactly(Rows.id(2), Rows.id(3));
      assertThat(client.next(StreamRig.QUIET)).isNull();
    }
  }

  @Test
  void aSameLengthRewriteOfTheLastConsumedLineYieldsContentMismatchAndAReconnectIsReset() {
    String rewritten = ROW1 + ROW2 + ROW3.replace(Rows.id(3), Rows.id(4));
    assertThat(size(rewritten)).isEqualTo(size(HISTORY));
    try (SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.replace("alpha", rewritten);
      rig.tick();

      SseClient.Event event = ValidatedEvents.valid(client.nextEvent(BOUND));

      assertThat(event.name()).isEqualTo("log-truncated");
      assertThat(event.id()).isNull();
      JsonNode data = JSON.readTree(event.data());
      assertThat(data.get("reason").asString()).isEqualTo("content_mismatch");
      assertThat(data.get("streamCursor").isNull()).isTrue();
    }
    // the rewritten ledger no longer holds the id the stream served last: a reconnect with it is reset
    try (SseClient again = rig.scopedFrom(Rows.ALPHA_ID, Cursors.after(HISTORY, 3))) {
      assertThat(again.status()).isEqualTo(200);
      SseClient.Event reset = ValidatedEvents.valid(again.nextEvent(BOUND));
      assertThat(reset.name()).isEqualTo("log-truncated");
      assertThat(JSON.readTree(reset.data()).get("reason").asString()).isEqualTo("unknown_event_id");
    }
    // the id of a line the rewrite kept still resumes, after the scan finds it
    try (SseClient again = rig.scopedFrom(Rows.ALPHA_ID, Rows.id(2))) {
      SseClient.Event row = ValidatedEvents.valid(again.nextEvent(BOUND));
      assertThat(row.name()).isEqualTo("row");
      assertThat(row.id()).isEqualTo(Rows.id(4));
    }
  }

  @Test
  void afterATruncationTheStreamIsRebaselinedAndDeliversTheNextRowWithAnIdInTheNewLog() {
    try (SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.replace("alpha", ROW1);
      rig.tick();
      assertThat(client.nextEvent(BOUND).name()).isEqualTo("log-truncated");

      rig.append("alpha", ROW2);
      rig.tick();
      SseClient.Event next = ValidatedEvents.valid(client.nextEvent(BOUND));

      assertThat(next.name()).isEqualTo("row");
      assertThat(next.id()).isEqualTo(Cursors.text(ROW1 + ROW2, 2));
      assertThat(client.next(StreamRig.QUIET)).isNull();
    }
  }

  @Test
  void aDeletedLedgerFileWhileTheMissionFolderRemainsDropsTheMission() throws Exception {
    // a Mission of the storage is a folder that holds a ledger (#418): without its ledger it is gone, not shrunk
    try (SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      java.nio.file.Files.delete(rig.ledger("alpha"));
      rig.tick();

      SseClient.Event event = ValidatedEvents.valid(client.nextEvent(BOUND));

      assertThat(event.name()).isEqualTo("mission-dropped");
      assertThat(JSON.readTree(event.data()).get("code").asString()).isEqualTo("mission_vanished");
    }
  }

  @Test
  void anUnscopedStreamSendsLogTruncatedToo() {
    try (SseClient client = rig.unscoped()) {
      rig.replace("alpha", ROW1);
      rig.tick();

      SseClient.Event event = ValidatedEvents.valid(client.nextEvent(BOUND));

      assertThat(event.name()).isEqualTo("log-truncated");
      assertThat(event.id()).isNull();
    }
  }
}
