package org.speckitty.missionstatus.adapter.in.http.flow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.SseClient;
import org.speckitty.missionstatus.testsupport.http.StreamRig;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Landing fold A5: the contract bounds {@code eventId} and {@code wpId} of a stream event to 64 characters. A row whose id is longer is
 * dropped with one {@code projection_refused} diagnostic, as a row whose {@code at} is no instant is (J6), and the next row is delivered.
 * The oracle forwards such an id; the divergence is recorded in the service README.
 */
@ExtendWith(OutputCaptureExtension.class)
class StreamIdBoundsTest {

  private static final String MID8 = Rows.ALPHA_ID.substring(0, 8);
  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();

  private static FixtureSpec spec() {
    return FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, Rows.status(Rows.id(1), "2026-09-01T10:00:00Z", "WP01", "planned", "claimed")));
  }

  @Test
  void aLaneRowWithAnEventIdOrAWpIdOverSixtyFourCharactersEndsTheMissionOnTheStreamAndAMissionLevelRowIsServedAsWritten(CapturedOutput output) throws Exception {
    String longEventId = "E".repeat(65);
    String longWpId = "WP" + "1".repeat(63);
    for (String unservable :
        List.of(
            Rows.status(longEventId, "2026-09-01T11:55:00Z", "WP01", "in_progress", "for_review"),
            Rows.status(Rows.id(3), "2026-09-01T11:55:00Z", longWpId, "planned", "claimed"))) {
      try (StreamRig rig = StreamRig.of(spec());
          SseClient client = rig.scoped(Rows.ALPHA_ID)) {
        rig.append("alpha", Rows.lifecycle("L".repeat(65), "PlanStarted", "2026-09-01T11:45:00Z"));
        rig.append("alpha", Rows.status("F".repeat(64), "2026-09-01T11:50:00Z", "WP01", "claimed", "in_progress"));
        rig.append("alpha", unservable);
        rig.append("alpha", Rows.status(Rows.id(5), "2026-09-01T12:00:00Z", "WP01", "in_progress", "for_review"));
        rig.tick();

        // a Mission-level row is a record served as written: an id the service cannot serve as an id is null, the row keeps it
        SseClient.Event missionLevel = client.nextEvent(StreamRig.BOUND);
        assertThat(missionLevel.name()).isEqualTo("mission-event");
        assertThat(missionLevel.eventId()).isNull();
        assertThat(CONTRACT.validateEventData("mission-event", missionLevel.data())).isEmpty();
        SseClient.Event atTheBound = client.nextEvent(StreamRig.BOUND);
        assertThat(atTheBound.data()).as("an id of exactly 64 characters is served").contains("F".repeat(64));
        assertThat(CONTRACT.validateEventData("transition", atTheBound.data())).isEmpty();
        // the row that cannot be served is not skipped while the stream goes on past it (#387): the Mission ends on the stream
        SseClient.Event dropped = client.nextEvent(StreamRig.BOUND);
        assertThat(dropped.name()).isEqualTo("mission-dropped");
        assertThat(dropped.id()).isNull();
        assertThat(dropped.data()).contains("\"code\":\"projection_refused\"");
        assertThat(CONTRACT.validateEventData("mission-dropped", dropped.data())).isEmpty();
        assertThat(client.awaitEnd(StreamRig.BOUND)).as("a Mission-scoped stream ends after it").isTrue();
        assertThat(client.transcript()).doesNotContain(longEventId).doesNotContain(longWpId).doesNotContain(Rows.id(5));
      }
    }
    assertThat(output.getAll().split("code=projection_refused mid8=" + MID8, -1)).as("one diagnostic per unservable row").hasSize(3);
  }
}
