package org.speckitty.missionstatus.adapter.in.http.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.speckitty.missionstatus.testsupport.http.StreamRig.BOUND;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.domain.wire.EventIds;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;
import org.speckitty.missionstatus.testsupport.http.SseClient;
import org.speckitty.missionstatus.testsupport.http.StreamRig;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Q-7 over HTTP and the real filesystem: the overview of a work-package ledger with no row serves the all-zero ULID as its
 * {@code streamCursor}, and a stream resumed from it delivers every row of the ledger from the start, so a row appended between reading
 * the overview and connecting is not missed.
 */
class StreamStartTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();
  private static final String ZERO = "00000000000000000000000000";

  private StreamRig rig;

  @BeforeEach
  void start() {
    rig = StreamRig.of(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, null)), StreamRig.NO_HEARTBEAT);
  }

  @AfterEach
  void stop() {
    rig.close();
  }

  private static String row(int n) {
    return Rows.status(Rows.id(n), "2026-09-01T10:00:00+00:00", "WP01", "planned", "claimed");
  }

  private String overviewCursor() {
    HttpHarness.Response response = rig.http.get("/api/v1/missions/" + Rows.ALPHA_ID);
    assertThat(response.status()).isEqualTo(200);
    String body = new String(response.body(), StandardCharsets.UTF_8);
    assertThat(CONTRACT.validate(CONTRACT.responseSchema("/missions/{missionId}", "200", "application/json"), body)).isEmpty();
    return JSON.readTree(body).get("streamCursor").asString();
  }

  @Test
  void theOverviewOfALedgerWithNoRowServesTheZeroUlidWhichIsAValidEventId() {
    assertThat(overviewCursor()).isEqualTo(ZERO).isEqualTo(EventIds.ZERO);
    assertThat(EventIds.valid(ZERO)).isTrue();
  }

  @Test
  void aRowAppendedBetweenTheOverviewAndTheConnectIsDeliveredByAResumeFromTheZeroUlid() {
    String cursor = overviewCursor();
    rig.append("alpha", row(1));

    try (SseClient client = rig.scoped(Rows.ALPHA_ID, "Last-Event-ID", cursor)) {
      assertThat(client.status()).isEqualTo(200);
      SseClient.Event first = ValidatedEvents.valid(client.nextEvent(BOUND));
      assertThat(first.name()).isEqualTo("row");
      assertThat(first.id()).isEqualTo(Rows.id(1));

      rig.append("alpha", row(2));
      rig.tick();
      assertThat(ValidatedEvents.valid(client.nextEvent(BOUND)).id()).as("then live, the first row not again").isEqualTo(Rows.id(2));
      assertThat(client.next(StreamRig.QUIET)).isNull();
    }
  }

  @Test
  void theZeroUlidOnALedgerThatHoldsRowsReplaysThemAllAndSendsNoReset() {
    rig.append("alpha", row(1) + row(2) + row(3));
    assertThat(overviewCursor()).isEqualTo(Rows.id(3));

    try (SseClient client = rig.scopedFrom(Rows.ALPHA_ID, ZERO)) {
      List<SseClient.Event> events = client.events(3, BOUND);
      events.forEach(ValidatedEvents::valid);
      assertThat(events).extracting(SseClient.Event::name).containsOnly("row");
      assertThat(events).extracting(SseClient.Event::id).containsExactly(Rows.id(1), Rows.id(2), Rows.id(3));
      assertThat(client.next(StreamRig.QUIET)).isNull();
    }
  }

  @Test
  void rowsAppendedConcurrentlyWithTheConnectAreEachDeliveredOnceInLedgerOrder() throws Exception {
    // the race itself: a writer appends while the client, holding the empty overview's cursor, connects; whatever the interleaving, the
    // catch-up and the watch between them deliver every row exactly once
    int count = 40;
    String cursor = overviewCursor();
    CountDownLatch go = new CountDownLatch(1);
    CompletableFuture<Void> writer = CompletableFuture.runAsync(() -> {
      try {
        go.await();
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        return;
      }
      for (int n = 1; n <= count; n++) {
        rig.append("alpha", row(n));
      }
    });
    go.countDown();
    try (SseClient client = rig.scopedFrom(Rows.ALPHA_ID, cursor)) {
      writer.get();
      rig.tick();
      List<String> ids = new ArrayList<>();
      for (SseClient.Event event : client.events(count, BOUND)) {
        ids.add(ValidatedEvents.valid(event).id());
      }
      List<String> expected = new ArrayList<>();
      for (int n = 1; n <= count; n++) {
        expected.add(Rows.id(n));
      }
      assertThat(ids).containsExactlyElementsOf(expected);
      assertThat(client.next(StreamRig.QUIET)).as("nothing twice").isNull();
    }
  }
}
