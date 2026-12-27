package org.speckitty.missionstatus.adapter.in.http.flow;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.SseClient;
import org.speckitty.missionstatus.testsupport.http.StreamRig;

/**
 * A row's {@code wp_id} is the contract's {@code WpId}, at most 64 characters (F0): a row at the bound is served, a longer one is no
 * work-package row, so the ledger is unparseable from that line and the Mission ends on the stream with {@code ledger_unparseable}; the
 * stream does not skip it and go on past it (#387).
 */
class StreamIdBoundsTest {

  private static final String MID8 = Rows.ALPHA_ID.substring(0, 8);
  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();

  private static FixtureSpec spec() {
    return FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, Rows.status(Rows.id(1), "2026-09-01T10:00:00+00:00", "WP01", "planned", "claimed")));
  }

  @Test
  void aRowWithAWpIdOverSixtyFourCharactersEndsTheMissionOnTheStream() throws Exception {
    String longWpId = "WP" + "1".repeat(63);
    String boundWpId = "WP" + "1".repeat(62);
    try (StreamRig rig = StreamRig.of(spec());
        SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.append("alpha", Rows.status(Rows.id(2), "2026-09-01T11:50:00+00:00", boundWpId, "planned", "claimed"));
      rig.append("alpha", Rows.status(Rows.id(3), "2026-09-01T11:55:00+00:00", longWpId, "planned", "claimed"));
      rig.append("alpha", Rows.status(Rows.id(5), "2026-09-01T12:00:00+00:00", "WP01", "in_progress", "for_review"));
      rig.tick();

      SseClient.Event atTheBound = client.nextEvent(StreamRig.BOUND);
      assertThat(atTheBound.data()).as("an id of exactly 64 characters is served").contains(boundWpId);
      assertThat(CONTRACT.validateEventData("row", atTheBound.data())).isEmpty();
      SseClient.Event dropped = client.nextEvent(StreamRig.BOUND);
      assertThat(dropped.name()).isEqualTo("mission-dropped");
      assertThat(dropped.id()).isNull();
      assertThat(dropped.data()).contains("\"code\":\"ledger_unparseable\"");
      assertThat(CONTRACT.validateEventData("mission-dropped", dropped.data())).isEmpty();
      assertThat(client.awaitEnd(StreamRig.BOUND)).as("a Mission-scoped stream ends after it").isTrue();
      assertThat(client.transcript()).doesNotContain(longWpId).doesNotContain(Rows.id(5));
      assertThat(rig.diagnostics(org.speckitty.missionstatus.domain.model.DiagnosticCode.LEDGER_UNPARSEABLE)).singleElement()
          .satisfies(diagnostic -> assertThat(diagnostic.mid8()).isEqualTo(MID8));
    }
  }
}
