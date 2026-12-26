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
 * event name in {@code paths/events.yaml}. The floor: at least one event of each of the five names was validated (zero validated fails,
 * so a suite that stopped calling the validator cannot pass). The control: one added unknown property fails the same validation.
 */
class EventDataContractTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private static final String FACT =
      Rows.nest("{\"actor\":\"claude\",\"at\":\"2026-09-01T10:01:30+00:00\",\"event_id\":\"01JQPFT0000000000000000F03\",\"fact_type\":\"contribution_boundary\",\"kind\":\"operational_fact\","
          + "\"mission_id\":\"" + Rows.ALPHA_ID + "\",\"mission_slug\":\"s\",\"payload\":{\"contribution_id\":\"c\"},\"wp_id\":\"WP01\"}\n");

  /** One row of each recorded kind: a transition, an operational fact, an annotation and a Mission-level row. */
  private static String fourRows() {
    return Rows.status(Rows.id(2), "2026-09-01T10:01:00Z", "WP01", "claimed", "in_progress")
        + FACT
        + Rows.annotation(Rows.id(4), "2026-09-01T10:01:45Z", "WP01")
        + Rows.lifecycle(Rows.id(3), "TasksCompleted", "2026-09-01T10:02:00Z");
  }

  @Test
  void everyEventNameIsReceivedOverTheSocketAndItsDataValidatesAgainstItsSchema() {
    ValidatedEvents.reset();
    String history = Rows.status(Rows.id(1), "2026-09-01T10:00:00Z", "WP01", "planned", "claimed");
    try (StreamRig rig = StreamRig.of(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, history)));
        SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.append("alpha", fourRows());
      rig.tick();
      List<SseClient.Event> events = client.events(4, BOUND);
      events.forEach(ValidatedEvents::valid);

      rig.replace("alpha", history);
      rig.tick();
      ValidatedEvents.valid(client.nextEvent(BOUND));

      // a row without a definition ends the Mission on the stream, with mission-dropped as its last event
      rig.append("alpha", Rows.events12(Rows.id(9), "2026-09-01T10:09:00Z", "WP01", "claimed", "in_progress"));
      rig.tick();
      SseClient.Event dropped = client.nextEvent(BOUND);
      assertThat(dropped.name()).isEqualTo("mission-dropped");
      assertThat(dropped.id()).isNull();
      ValidatedEvents.valid(dropped);
    }

    for (String name : List.of("transition", "operational-fact", "annotation", "mission-event", "log-truncated", "mission-dropped")) {
      assertThat(ValidatedEvents.count(name)).as(name + " events validated").isPositive();
    }
  }

  @Test
  void controlAnEventWithOneAddedUnknownPropertyFailsTheValidation() {
    String history = Rows.status(Rows.id(1), "2026-09-01T10:00:00Z", "WP01", "planned", "claimed");
    try (StreamRig rig = StreamRig.of(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, history)));
        SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.append("alpha", fourRows());
      rig.tick();
      rig.replace("alpha", history);
      rig.tick();
      List<SseClient.Event> events = client.events(5, BOUND);
      assertThat(events).extracting(SseClient.Event::name).containsExactly("transition", "operational-fact", "annotation", "mission-event", "log-truncated");

      for (SseClient.Event event : events) {
        assertThat(ValidatedEvents.contract().validateEventData(event.name(), event.data())).as(event.name() + " as received").isEmpty();
        ObjectNode withExtra = (ObjectNode) JSON.readTree(event.data());
        withExtra.put("unexpected", true);
        assertThat(ValidatedEvents.contract().validateEventData(event.name(), JSON.writeValueAsString(withExtra))).as(event.name() + " with one more property").isNotEmpty();
      }
    }
  }

  @Test
  void controlAnEventNameOutsideTheSixIsNotValidated() {
    assertThat(org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator.EVENT_NAMES)
        .containsExactly("transition", "operational-fact", "annotation", "mission-event", "log-truncated", "mission-dropped");
  }

  /**
   * #387: a fact row of a fact_type this reader does not know is forwarded too, with no record and with what reading reported
   * (fact_type_unknown, the row as written), and the stream goes on past it.
   */
  @Test
  void aFactOfAnUnknownTypeIsForwardedWithNoRecordAndItsReadingReport() {
    String unknown =
        Rows.nest("{\"actor\":\"claude\",\"at\":\"2026-09-01T10:01:30+00:00\",\"event_id\":\"01JQPFT0000000000000000F09\",\"fact_type\":\"a_later_fact\",\"kind\":\"operational_fact\","
            + "\"mission_id\":\"" + Rows.ALPHA_ID + "\",\"mission_slug\":\"s\",\"payload\":{\"x\":\"y\"},\"wp_id\":\"WP01\"}\n");
    String history = Rows.status(Rows.id(1), "2026-09-01T10:00:00Z", "WP01", "planned", "claimed");
    try (StreamRig rig = StreamRig.of(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, history)));
        SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.append("alpha", unknown + Rows.status(Rows.id(2), "2026-09-01T10:02:00Z", "WP01", "claimed", "in_progress"));
      rig.tick();
      List<SseClient.Event> events = client.events(2, BOUND);

      assertThat(events).extracting(SseClient.Event::name).containsExactly("operational-fact", "transition");
      SseClient.Event fact = ValidatedEvents.valid(events.getFirst());
      var data = JSON.readTree(fact.data());
      assertThat(data.get("record").isNull()).isTrue();
      assertThat(data.get("readingReports")).hasSize(1);
      assertThat(data.get("readingReports").get(0).get("reason").asString()).isEqualTo("fact_type_unknown");
      assertThat(data.get("readingReports").get(0).get("factType").asString()).isEqualTo("a_later_fact");
      assertThat(fact.id()).as("its cursor is a position like any row's").isNotNull();
      ValidatedEvents.valid(events.getLast());
    }
  }
}
