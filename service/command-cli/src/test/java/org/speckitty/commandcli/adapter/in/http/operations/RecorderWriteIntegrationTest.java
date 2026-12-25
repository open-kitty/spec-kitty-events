package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import org.speckitty.commandcli.adapter.out.statuslog.EventLogRowCodec;
import org.speckitty.commandcli.domain.authority.LogLine;
import org.speckitty.commandcli.domain.authority.WriteFold;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The write service as a recorder (spec-kitty-events#380; Operator rulings "Recorder only" and "Operational facts in Events 13", 24
 * December 2026), through the real HTTP boundary: a referenced row is recorded with representation and continuity checks only, an
 * operational fact with its structure only, and a log that holds both stays writable.
 */
class RecorderWriteIntegrationTest {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String STALE = "urn:spec-kitty:write-refusal:stale_from_lane";

  @Test
  void aReferencedResearchInquiryJourneyIsRecordedAndRefusesADiscontinuousRow() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String[][] journey = {{null, "proposed"}, {"proposed", "investigating"}, {"investigating", "challenged"},
          {"challenged", "investigating"}, {"investigating", "accepted"}};
      for (int i = 0; i < journey.length; i++) {
        RawClient.Reply reply = rig.post("unit", WriteRig.unit("WP02", referenced(i, journey[i][0], journey[i][1], false)));
        assertThat(reply.status()).as(reply.text()).isEqualTo(201);
        assertThat(ContractSchemas.violations("DurabilityAck", reply.body())).isEmpty();
      }
      assertThat(Files.readString(rig.log())).endsWith(WriteRig.encodedRow(referenced(4, "investigating", "accepted", false)));
      assertThat(WriteFold.fold(lines(rig)).of("WP02").heldState()).isEqualTo("accepted");

      byte[] before = Files.readAllBytes(rig.log());
      assertRefused(rig.post("unit", WriteRig.unit("WP02", referenced(5, "investigating", "challenged", false))), 409, STALE);
      assertRefused(rig.post("unit", WriteRig.unit("WP02", referenced(5, "investigating", "challenged", true))), 409, STALE);
      assertThat(Files.readAllBytes(rig.log())).as("nothing written").isEqualTo(before);
    }
  }

  @Test
  void aRowWithoutADefinitionIsMalformedAndAnEvents12LogIsRefusedWhole() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String events12 = WriteRig.transitionRow("01J6XW9KQT7M0YB3N4R5CQZ2EY", "WP01", "planned", "claimed", "java-jenny")
          .replace(",\"definition\":" + WriteRig.DEFINITION, "");
      RawClient.Reply malformed = rig.post("unit", WriteRig.unit(events12));
      assertThat(malformed.status()).as(malformed.text()).isEqualTo(400);
      assertThat(JSON.readTree(malformed.body()).path("detail").asString()).contains("definition").contains("Events 12");
      assertThat(Files.readString(rig.log())).isEqualTo(WriteRig.priorPlannedLine());

      String log = WriteRig.priorPlannedLine().replace(WriteRig.ENCODED_DEFINITION, "");
      rig.seedLog(log);
      for (RawClient.Reply refused : List.of(rig.post("unit", WriteRig.unit(WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2EZ"))),
          rig.post("annotation", WriteRig.annotation("WP01", WriteRig.annotationRow("01J6XW9KQT7M0YB3N4R5CQZ2F0", "WP01", "n"))),
          rig.repair())) {
        assertThat(refused.status()).as(refused.text()).isEqualTo(409);
        JsonNode body = JSON.readTree(refused.body());
        assertThat(body.path("code").asString()).isEqualTo("EVENTS_12_LOG");
        assertThat(body.path("detail").asString()).contains("Events 12").contains("service-v0.1.0-rc.5");
      }
      assertThat(Files.readString(rig.log())).as("nothing written, nothing repaired").isEqualTo(log);
    }
  }

  @Test
  void aReferencedRowWhoseFormIsMalformedIsRefusedBeforeTheAuthority() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      assertMalformed(rig.post("unit", WriteRig.unit("WP02", referenced(0, null, "two words", false))));
      assertMalformed(rig.post("unit", WriteRig.unit("WP02",
          referenced(0, null, "proposed", false).replace("\"revision\":\"sha256:1f0c6e0d\"", "\"revision\":\"\""))));
      assertMalformed(rig.post("unit", WriteRig.unit("WP02", referenced(0, null, "proposed", false).replace("\"from_lane\":null", "\"from_lane\":3"))));
      assertThat(Files.readString(rig.log())).isEqualTo(WriteRig.priorPlannedLine());
    }
  }

  @Test
  void anAtThatWouldMisorderOrBlockTheRecordIsRefusedThroughTheService() throws Exception {
    // the service reads the write's instant from its clock and the authority bounds the at against it; the edge checks the spelling
    try (WriteRig rig = WriteRig.start()) {
      String farFuture = WriteRig.referencedRow(id(0), "WP02", null, "proposed", "9999-12-31T23:59:59+00:00", false);
      String zulu = WriteRig.referencedRow(id(0), "WP02", null, "proposed", "2026-12-24T10:00:00Z", false);
      for (String row : List.of(farFuture, zulu)) {
        assertMalformed(rig.post("unit", WriteRig.unit("WP02", row)));
      }
      assertThat(Files.readString(rig.log())).as("nothing written").isEqualTo(WriteRig.priorPlannedLine());
    }
  }

  @Test
  void eachOperationalFactTypeIsRecordedAndReplayed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      List<String> facts = List.of(
          WriteRig.factRow(id(10), "WP01", "admission", "{\"decision\":\"admit\",\"content_revision\":\"4b825dc6\","
              + "\"basis\":{\"kind\":\"review\",\"ref\":\"review-cycle://WP01/1\"},\"lane_event_id\":\"01JQPFT0000000000000000W99\"}", null),
          WriteRig.factRow(id(11), "WP01", "contribution_boundary", "{\"contribution_id\":\"WP01-c2\"}", null),
          WriteRig.factRow(id(12), "WP01", "landing", "{\"consolidation_id\":\"cons-1\",\"content_revision\":\"4b825dc6\","
              + "\"target\":\"refs/heads/main\",\"target_revision\":\"9fceb02d\",\"strategy\":\"squash\"}", null),
          WriteRig.factRow(id(13), "WP01", "progression_outcome", "{\"occurrence\":\"requested\",\"from_state\":\"investigating\","
              + "\"transition\":{\"to\":\"accepted\",\"event\":\"accept\"},\"result\":\"refused\",\"reason\":\"blocking guard failed\","
              + "\"guard_outcomes\":[{\"guard\":\"evidence-cited\",\"result\":\"fail\",\"blocking\":true}]}", WriteRig.DEFINITION));
      for (String fact : facts) {
        RawClient.Reply reply = rig.post("fact", WriteRig.fact("WP01", fact));
        assertThat(reply.status()).as(reply.text()).isEqualTo(201);
        assertThat(JSON.readTree(reply.body()).get("appendedLines").asInt()).isOne();
        assertThat(ContractSchemas.violations("DurabilityAck", reply.body())).isEmpty();
        assertThat(Files.readString(rig.log())).endsWith(WriteRig.encodedRow(fact));
      }
      byte[] before = Files.readAllBytes(rig.log());
      JsonNode replay = JSON.readTree(rig.post("fact", WriteRig.fact("WP01", facts.getFirst())).body());
      assertThat(replay.get("replayed").asBoolean()).isTrue();
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
    }
  }

  @Test
  void aMalformedOrMisroutedFactIsRefusedAndNothingIsWritten() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String boundary = WriteRig.factRow(id(10), "WP01", "contribution_boundary", "{\"contribution_id\":\"WP01-c2\"}", null);
      RawClient.Reply blocking = rig.post("fact", WriteRig.fact("WP01", WriteRig.factRow(id(10), "WP01", "progression_outcome",
          "{\"occurrence\":\"requested\",\"transition\":{\"to\":\"accepted\",\"event\":\"accept\"},\"result\":\"taken\","
              + "\"guard_outcomes\":[{\"guard\":\"g\",\"result\":\"pass\",\"blocking\":\"yes\"}]}", WriteRig.DEFINITION)));
      assertMalformed(blocking);
      assertThat(JSON.readTree(blocking.body()).get("detail").asString()).contains("payload.guard_outcomes").doesNotContain("yes");
      assertMalformed(rig.post("fact", WriteRig.fact("WP01", boundary.replace("\"payload\":{\"contribution_id\":\"WP01-c2\"}", "\"payload\":{}"))));
      assertMalformed(rig.post("fact", WriteRig.fact("WP01", boundary.replace(WriteRig.MISSION, "01J6XW9KQT7M0YB3N4R5CQZ2EZ"))));
      assertMalformed(rig.post("fact", WriteRig.fact("WP01", WriteRig.annotationRow(id(11), "WP01", "note"))));
      assertMalformed(rig.post("annotation", WriteRig.annotation("WP01", boundary)));
      assertMalformed(rig.post("unit", "{\"wpId\":\"WP01\",\"rows\":[" + WriteRig.claimRow(id(12)) + "," + boundary + "],\"context\":"
          + WriteRig.context() + "}"));
      assertThat(Files.readString(rig.log())).isEqualTo(WriteRig.priorPlannedLine());
    }
  }

  @Test
  void aLogHoldingFactsAndReferencedRowsStaysWritable() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      assertThat(rig.post("unit", WriteRig.unit("WP02", referenced(0, null, "proposed", false))).status()).isEqualTo(201);
      assertThat(rig.post("fact", WriteRig.fact("WP02",
          WriteRig.factRow(id(10), "WP02", "contribution_boundary", "{\"contribution_id\":\"WP02-c2\"}", null))).status()).isEqualTo(201);
      assertThat(rig.post("annotation", WriteRig.annotation("WP02", WriteRig.annotationRow(id(11), "WP02", "note"))).status()).isEqualTo(201);

      RawClient.Reply claim = rig.post("unit", WriteRig.unit(WriteRig.claimRow(id(12))));
      assertThat(claim.status()).as("a 12.x write to another work package").isEqualTo(201);
      RawClient.Reply next = rig.post("unit", WriteRig.unit("WP02", referenced(1, "proposed", "investigating", false)));
      assertThat(next.status()).as(next.text()).isEqualTo(201);
      assertThat(rig.repair().status()).as("the explicit repair reads the log too").isEqualTo(200);
    }
  }

  /**
   * Operator ruling of 25 December 2026: Events records {@code force} and {@code reason} as written and never refuses a row because of
   * them; whether a forced move needs a reason is Core's write policy. A forced row with a null or blank reason that continues the
   * record is recorded byte for byte.
   */
  @Test
  void aForcedRowIsRecordedWhateverItsReason() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String first = referenced(0, null, "proposed", true).replace("\"reason\":\"operator override\"", "\"reason\":null");
      String second = referenced(1, "proposed", "investigating", true).replace("\"reason\":\"operator override\"", "\"reason\":\"\"");
      for (String row : List.of(first, second)) {
        RawClient.Reply reply = rig.post("unit", WriteRig.unit("WP02", row));
        assertThat(reply.status()).as(reply.text()).isEqualTo(201);
        assertThat(Files.readString(rig.log())).endsWith(WriteRig.encodedRow(row));
      }
    }
  }

  /** A referenced row of WP02, the {@code n}th of its history (each later than the one before). */
  private static String referenced(int n, String from, String to, boolean force) {
    return WriteRig.referencedRow(id(n), "WP02", from, to, String.format("2026-12-24T10:%02d:00+00:00", n), force);
  }

  private static String id(int n) {
    return String.format("01JRSRCH%018d", n);
  }

  private static List<LogLine> lines(WriteRig rig) throws Exception {
    List<LogLine> lines = new ArrayList<>();
    new EventLogRowCodec().decode(Files.readString(rig.log()).getBytes(StandardCharsets.UTF_8)).values().forEach(lines::add);
    return lines;
  }

  private static void assertMalformed(RawClient.Reply reply) {
    assertThat(reply.status()).as(reply.text()).isEqualTo(400);
    assertThat(JSON.readTree(reply.body()).get("code").asString()).isEqualTo("REQUEST_MALFORMED");
    assertThat(ContractSchemas.violations("WriteRefusal", reply.body())).isEmpty();
  }

  private static void assertRefused(RawClient.Reply reply, int status, String type) {
    assertThat(reply.status()).as(reply.text()).isEqualTo(status);
    JsonNode refusal = JSON.readTree(reply.body());
    assertThat(refusal.get("code").asString()).isEqualTo("TRANSITION_REJECTED");
    assertThat(refusal.get("type").asString()).isEqualTo(type);
    assertThat(ContractSchemas.violations("WriteRefusal", reply.body())).isEmpty();
  }
}
