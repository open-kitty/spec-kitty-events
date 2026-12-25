package org.speckitty.missionstatus.adapter.in.http.flow;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.SseClient;
import org.speckitty.missionstatus.testsupport.http.StreamRig;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The one served date-time is the Mission's {@code createdAt}, which needs an offset (RFC 3339; a meta.json without one is refused). A
 * row's {@code at} is a record and is served as written: the records are ordered by it as text, never as a parsed instant, so an
 * offset-less {@code at} is neither nulled nor dropped (#380, "Records + factual views"; this retires landing fold R-7 for record times).
 */
@ExtendWith(OutputCaptureExtension.class)
class ServedInstantsTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();

  @Test
  void anOffsetLessAtIsServedAsWrittenAndTheBodyValidates() throws Exception {
    FixtureSpec spec = FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, Rows.status(Rows.id(1), "2026-09-01T10:00:00", "WP01", null, "claimed")));
    try (StreamRig rig = StreamRig.of(spec)) {
      var missions = rig.http.get("/api/v1/missions");
      assertThat(missions.status()).isEqualTo(200);
      JsonNode wp = JSON.readTree(missions.text()).get("items").get(0).get("workPackages").get(0);
      assertThat(wp.get("lastTransitionAt").asString()).isEqualTo("2026-09-01T10:00:00");
      assertThat(CONTRACT.validateMissions(missions.text())).isEmpty();
      assertThat(rig.diagnostics(DiagnosticCode.PROJECTION_REFUSED)).isEmpty();
    }
  }

  @Test
  void anOffsetLessAtIsStreamedAsWritten(CapturedOutput output) throws Exception {
    FixtureSpec spec = FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, Rows.status(Rows.id(1), "2026-09-01T10:00:00Z", "WP01", null, "claimed")));
    try (StreamRig rig = StreamRig.of(spec);
        SseClient client = rig.scoped(Rows.ALPHA_ID)) {
      rig.append("alpha", Rows.status(Rows.id(2), "2026-09-01T11:00:00", "WP01", "claimed", "in_progress"));
      rig.tick();

      SseClient.Event event = client.nextEvent(StreamRig.BOUND);
      assertThat(event.data()).contains(Rows.id(2)).contains("\"at\":\"2026-09-01T11:00:00\"");
      assertThat(output.getAll()).doesNotContain("code=projection_refused");
    }
  }
}
