package org.speckitty.missionstatus.adapter.in.http.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.speckitty.missionstatus.testsupport.http.StreamRig.BOUND;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.SseClient;
import org.speckitty.missionstatus.testsupport.http.StreamRig;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * FR-011 / AC-11a, the stream leg (SC-003): the data of every event received over the real socket validates against the schema of its
 * event name in {@code paths/events.yaml}. The floor: at least one event of each of the three names was validated (zero validated fails,
 * so a suite that stopped calling the validator cannot pass). The control: one added unknown property fails the same validation.
 */
class EventDataContractTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private static final String FACT = fact("01JQPFT0000000000000000F03", "{\"contribution_id\":\"c\",\"fact_type\":\"contribution_boundary\"}");

  private static String fact(String eventId, String payload) {
    return Rows.stored(eventId, "{\"actor\":\"claude\",\"at\":\"2026-09-01T10:01:30+00:00\",\"kind\":\"operational_fact\",\"mission_id\":\"" + Rows.ALPHA_ID
        + "\",\"payload\":" + payload + ",\"run_id\":\"run-1\",\"wp_id\":\"WP01\"}");
  }

  /** One row of each kind: a transition, an operational fact and an annotation. */
  private static String threeRows() {
    return Rows.status(Rows.id(2), "2026-09-01T10:01:00+00:00", "WP01", "claimed", "in_progress")
        + FACT
        + Rows.annotation(Rows.id(4), "2026-09-01T10:01:45+00:00", "WP01");
  }

  @Test
  void everyEventNameIsReceivedOverTheSocketAndItsDataValidatesAgainstItsSchema() {
    ValidatedEvents.reset();
    String history = Rows.status(Rows.id(1), "2026-09-01T10:00:00+00:00", "WP01", "planned", "claimed");
    try (StreamRig rig = StreamRig.of(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, history)));
        SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.append("alpha", threeRows());
      rig.tick();
      List<SseClient.Event> events = client.events(3, BOUND);
      events.forEach(ValidatedEvents::valid);

      rig.replace("alpha", history);
      rig.tick();
      ValidatedEvents.valid(client.nextEvent(BOUND));

      // an unparseable line ends the Mission on the stream, with mission-dropped as its last event
      rig.append("alpha", Rows.events12(Rows.id(9), "2026-09-01T10:09:00+00:00", "WP01", "claimed", "in_progress"));
      rig.tick();
      SseClient.Event dropped = client.nextEvent(BOUND);
      assertThat(dropped.name()).isEqualTo("mission-dropped");
      assertThat(dropped.id()).isNull();
      ValidatedEvents.valid(dropped);
    }

    for (String name : List.of("row", "log-truncated", "mission-dropped")) {
      assertThat(ValidatedEvents.count(name)).as(name + " events validated").isPositive();
    }
  }

  @Test
  void controlAnEventWithOneAddedUnknownPropertyFailsTheValidation() {
    String history = Rows.status(Rows.id(1), "2026-09-01T10:00:00+00:00", "WP01", "planned", "claimed");
    try (StreamRig rig = StreamRig.of(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, history)));
        SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.append("alpha", threeRows());
      rig.tick();
      rig.replace("alpha", history);
      rig.tick();
      List<SseClient.Event> events = client.events(4, BOUND);
      assertThat(events).extracting(SseClient.Event::name).containsExactly("row", "row", "row", "log-truncated");

      for (SseClient.Event event : events) {
        assertThat(ValidatedEvents.contract().validateEventData(event.name(), event.data())).as(event.name() + " as received").isEmpty();
        ObjectNode withExtra = (ObjectNode) JSON.readTree(event.data());
        withExtra.put("unexpected", true);
        assertThat(ValidatedEvents.contract().validateEventData(event.name(), JSON.writeValueAsString(withExtra))).as(event.name() + " with one more property").isNotEmpty();
      }
    }
  }

  @Test
  void controlAnEventNameOutsideTheThreeIsNotValidated() {
    assertThat(org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator.EVENT_NAMES).containsExactly("row", "log-truncated", "mission-dropped");
  }

  /**
   * #387 and Q-2 ("Serve with anomaly"): a fact row of a fact_type this reader does not know is forwarded as written, and the stream goes on
   * past it. The row is outside what the 13.x contract types, so its data fails the strict schema: that is what a strict client sees.
   */
  @Test
  void aFactOfAnUnknownTypeIsForwardedAsWrittenAndTheStreamGoesOn() {
    String unknown = fact("01JQPFT0000000000000000F09", "{\"fact_type\":\"a_later_fact\",\"x\":\"y\"}");
    String history = Rows.status(Rows.id(1), "2026-09-01T10:00:00+00:00", "WP01", "planned", "claimed");
    try (StreamRig rig = StreamRig.of(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, history)));
        SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.append("alpha", unknown + Rows.status(Rows.id(2), "2026-09-01T10:02:00+00:00", "WP01", "claimed", "in_progress"));
      rig.tick();
      List<SseClient.Event> events = client.events(2, BOUND);

      assertThat(events).extracting(SseClient.Event::name).containsExactly("row", "row");
      var data = JSON.readTree(events.getFirst().data());
      assertThat(data.get("row").get("payload").get("fact_type").asString()).isEqualTo("a_later_fact");
      assertThat(events.getFirst().id()).as("its cursor is a position like any row's").isNotNull();
      ValidatedEvents.valid(events.getLast());
    }
  }
}
