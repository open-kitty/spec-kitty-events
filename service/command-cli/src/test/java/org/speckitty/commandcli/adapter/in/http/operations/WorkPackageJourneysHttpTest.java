package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The work-package write journeys of #436 over HTTP, on a running service: continuity in event_id order (FR-008, FR-016, FR-025, SC-004),
 * the occurrence time never compared (FR-026), the keyed retry decided from the ledger (FR-037, SC-012), the transition unit ending the
 * same however it was interrupted (FR-038, SC-014), and the annotation's policy_metadata and authority recorded as written (FR-003, T080).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WorkPackageJourneysHttpTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String ID2 = "01J6XW9KQT7M0YB3N4R5CQZ2EY";
  private static final String ID3 = "01J6XW9KQT7M0YB3N4R5CQZ2EZ";
  private static final String CLAIM = "{\"agent\":\"claude\",\"shell_pid\":4242,\"role\":\"implementer\"}";

  private WriteRig server;

  @BeforeAll
  void start() {
    server = WriteRig.start();
  }

  @AfterAll
  void stop() throws Exception {
    server.close();
  }

  private String ledger() throws Exception {
    return Files.readString(server.log());
  }

  private static JsonNode body(RawClient.Reply reply) {
    return JSON.readTree(reply.body());
  }

  private static String move(String from, String to, String at) {
    return WriteRig.referencedRow("x", "WP01", from, to, at, false);
  }

  @Test
  void aTransitionFromAStateTheRecordDoesNotHoldIsRefusedStaleFromLaneAndNothingIsWritten() throws Exception {
    server.seedLog(WriteRig.priorPlannedLine());

    RawClient.Reply reply = server.post("unit", WriteRig.unit(move("claimed", "in_progress", "2026-11-07T10:00:00+00:00")));

    assertThat(reply.status()).isEqualTo(409);
    assertThat(body(reply).get("code").asString()).isEqualTo("TRANSITION_REJECTED");
    assertThat(body(reply).get("reason").asString()).isEqualTo("stale_from_lane");
    assertThat(ContractSchemas.violations("WriteRefusal", reply.body())).isEmpty();
    assertThat(ledger()).isEqualTo(WriteRig.priorPlannedLine());
  }

  @Test
  void aDelayedObservationWhoseAtIsEarlierThanTheRecordsIsAccepted() throws Exception {
    server.seedLog(WriteRig.priorPlannedLine());

    // the seeded row is at 09:00; this one was observed earlier and reported late, and also lies far before any clock
    RawClient.Reply reply = server.post("unit", WriteRig.unit(move("planned", "claimed", "2026-11-07T08:00:00+00:00")));

    assertThat(reply.status()).isEqualTo(201);
    assertThat(ledger().lines()).hasSize(2);
  }

  @Test
  void aLedgerWhoseLinesAreOutOfEventIdOrderFoldsInEventIdOrder() throws Exception {
    // the claim (ID3) is the first line, the move to planned (ID2) the second: in event_id order WP01 holds claimed
    server.seedLog(WriteRig.encodedRow(WriteRig.referencedRow(ID3, "WP01", "planned", "claimed", "2026-11-07T09:30:00+00:00", false))
        + WriteRig.encodedRow(WriteRig.referencedRow(ID2, "WP01", null, "planned", "2026-11-07T09:00:00+00:00", false)));

    assertThat(server.post("unit", WriteRig.unit(move("planned", "claimed", "2026-11-07T10:00:00+00:00"))).status())
        .as("planned is not what the record holds in event_id order").isEqualTo(409);
    assertThat(server.post("unit", WriteRig.unit(move("claimed", "in_progress", "2026-11-07T10:00:00+00:00"))).status()).isEqualTo(201);
  }

  @Test
  void twoLinesThatShareAnEventIdAndDifferAsJcsAreAConflictThatFoldsNeither() throws Exception {
    // #438: the two claims were equal under the old key (which ignored the stored key) and are unequal as JCS
    String claimed = WriteRig.referencedRow(ID3, "WP01", "planned", "claimed", "2026-11-07T09:30:00+00:00", false);
    server.seedLog(WriteRig.priorPlannedLine() + WriteRig.storedLine(claimed, "retry-1") + WriteRig.encodedRow(claimed));

    assertThat(server.post("unit", WriteRig.unit(move("claimed", "in_progress", "2026-11-07T10:00:00+00:00"))).status())
        .as("neither claim folds, so WP01 still holds planned").isEqualTo(409);
    assertThat(server.post("unit", WriteRig.unit(move("planned", "claimed", "2026-11-07T10:00:00+00:00"))).status()).isEqualTo(201);
  }

  /**
   * The Operator's ruling Q-30, "Accept and report": a recorded conflict is reported, never decided by the service. Writes to the work
   * package it touches stay accepted, judged against the state its other rows fold to, and the conflict stays in the ledger as the anomaly
   * both services read (duplicate_event_id_disagrees), beside the rows written after it.
   */
  @Test
  void aWorkPackageWithARecordedConflictStillAcceptsATransitionAndTheAnomalyStays() throws Exception {
    String claimed = WriteRig.referencedRow(ID3, "WP01", "planned", "claimed", "2026-11-07T09:30:00+00:00", false);
    server.seedLog(WriteRig.priorPlannedLine() + WriteRig.storedLine(claimed, "retry-1") + WriteRig.encodedRow(claimed));

    assertThat(server.post("unit", WriteRig.unit(move("planned", "claimed", "2026-11-07T10:00:00+00:00"))).status()).isEqualTo(201);
    assertThat(server.post("unit", WriteRig.unit(move("claimed", "in_progress", "2026-11-07T10:05:00+00:00"))).status()).isEqualTo(201);

    var lines = new org.speckitty.commandcli.adapter.out.statuslog.EventLogRowCodec().decode(Files.readAllBytes(server.log())).values();
    var folded = (org.speckitty.missionstatus.domain.fold.LedgerFold.Read) org.speckitty.missionstatus.domain.fold.LedgerFold.workPackages(lines);
    assertThat(folded.ledger().conflicts()).containsExactly(ID3);
    assertThat(folded.ledger().anomalies()).anySatisfy(anomaly -> {
      assertThat(anomaly.reason()).isEqualTo(org.speckitty.missionstatus.domain.fold.FoldAnomaly.Reason.DUPLICATE_EVENT_ID_DISAGREES);
      assertThat(anomaly.eventId()).isEqualTo(ID3);
    });
    assertThat(folded.ledger().workPackages()).singleElement().satisfies(wp -> assertThat(wp.state()).isEqualTo("in_progress"));
  }

  @Test
  void aKeyedUnitRetriedAfterALostResponseIsAnsweredByteForByteAndAppendsNothing() throws Exception {
    server.seedLog(WriteRig.priorPlannedLine());
    String unit = WriteRig.unitWithAnnotation(move("planned", "claimed", "2026-11-07T10:00:00+00:00"), CLAIM);

    RawClient.Reply first = server.postKeyed("unit", unit, "claim-1");
    String afterFirst = ledger();
    RawClient.Reply retry = server.postKeyed("unit", unit, "claim-1");

    assertThat(first.status()).isEqualTo(201);
    assertThat(WriteRig.ackedIds(first)).hasSize(2);
    assertThat(retry.status()).isEqualTo(201);
    assertThat(retry.body()).isEqualTo(first.body());
    assertThat(ledger()).isEqualTo(afterFirst);
    assertThat(afterFirst.lines()).hasSize(3).allSatisfy(line -> assertThat(line).doesNotContain("\"replayed\""));
    assertThat(afterFirst.lines().skip(1)).allSatisfy(line -> assertThat(line).contains("\"idempotency_key\":\"claim-1\""));

    // the key reused for another request is refused, and nothing is written
    RawClient.Reply reused = server.postKeyed("unit", WriteRig.unit(move("planned", "claimed", "2026-11-07T10:00:00+00:00")), "claim-1");
    assertThat(reused.status()).isEqualTo(422);
    assertThat(body(reused).get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
    assertThat(ledger()).isEqualTo(afterFirst);
  }

  @Test
  void aKeyedUnitCutShortBetweenItsRowsIsCompletedOnceByItsRetry() throws Exception {
    // the service stopped after the transition line of a keyed unit and before its annotation line
    String transition = WriteRig.referencedRow(ID2, "WP01", "planned", "claimed", "2026-11-07T10:00:00+00:00", false);
    server.seedLog(WriteRig.priorPlannedLine() + WriteRig.storedLine(transition, "claim-2"));
    String unit = WriteRig.unitWithAnnotation(WriteRig.sent(transition), CLAIM);

    RawClient.Reply completed = server.postKeyed("unit", unit, "claim-2");
    String afterCompletion = ledger();
    RawClient.Reply again = server.postKeyed("unit", unit, "claim-2");

    assertThat(completed.status()).isEqualTo(201);
    List<String> ids = WriteRig.ackedIds(completed);
    assertThat(ids).hasSize(2).first().isEqualTo(ID2);
    assertThat(afterCompletion.lines()).hasSize(3);
    assertThat(afterCompletion.lines().toList().get(2)).contains("\"kind\":\"annotation\"").contains(ids.get(1));
    assertThat(again.body()).as("the answer to a complete unit is the completing answer").isEqualTo(completed.body());
    assertThat(ledger()).isEqualTo(afterCompletion);
  }

  @Test
  void anUnkeyedWriteRetriedAfterALostResponseIsAppendedAgain() throws Exception {
    server.seedLog(WriteRig.priorPlannedLine());
    String note = WriteRig.annotationRow("x", "WP01", "seen");

    RawClient.Reply first = server.post("annotation", note);
    RawClient.Reply second = server.post("annotation", note);

    assertThat(first.status()).isEqualTo(201);
    assertThat(second.status()).isEqualTo(201);
    assertThat(WriteRig.ackedIds(second)).doesNotContainAnyElementsOf(WriteRig.ackedIds(first));
    assertThat(ledger().lines()).hasSize(3);
  }

  @Test
  void anAnnotationOnACanceledWorkPackageRecordsItsPolicyMetadataAndAuthorityAsWritten() throws Exception {
    server.seedLog(WriteRig.priorPlannedLine()
        + WriteRig.encodedRow(WriteRig.referencedRow(ID2, "WP01", "planned", "canceled", "2026-11-07T09:30:00+00:00", true)));
    String attestation = "{\"kind\":\"annotation\"," + WriteRig.MISSION_MEMBER + "\"wp_id\":\"WP01\",\"at\":\"2026-11-07T10:00:00+00:00\","
        + "\"actor\":\"claude\",\"delta\":{\"note\":\"Superseded by WP03.\"},\"policy_metadata\":{\"attestation\":\"canceled_superseded\","
        + "\"a_hosts_own_member\":[1,{\"x\":null}]},\"authority\":{\"kind\":\"operator\",\"basis\":\"asserted\"}}";

    RawClient.Reply reply = server.post("annotation", attestation);

    assertThat(reply.status()).isEqualTo(201);
    String stored = ledger().lines().toList().get(2);
    assertThat(stored).isEqualTo(WriteRig.encodedRow("{\"event_id\":\"" + WriteRig.ackedIds(reply).getFirst() + "\"," + attestation.substring(1)).strip());
    // the annotation moves nothing: WP01 still holds canceled
    assertThat(server.post("unit", WriteRig.unit(WriteRig.referencedRow("x", "WP01", "canceled", "planned", "2026-11-07T10:05:00+00:00", true)))
        .status()).isEqualTo(201);
  }

  @Test
  void anAnnotationWhoseAuthorityIsOutOfItsFormIsRefusedAndNothingIsWritten() throws Exception {
    server.seedLog(WriteRig.priorPlannedLine());
    String malformed = WriteRig.annotationRow("x", "WP01", "n").replace("}}", "},\"authority\":{\"kind\":\"operator\",\"basis\":\"verified\"}}");

    RawClient.Reply reply = server.post("annotation", malformed);

    assertThat(reply.status()).as("a verified authority names its source").isEqualTo(400);
    assertThat(body(reply).get("code").asString()).isEqualTo("REQUEST_MALFORMED");
    assertThat(ledger()).isEqualTo(WriteRig.priorPlannedLine());
  }
}
