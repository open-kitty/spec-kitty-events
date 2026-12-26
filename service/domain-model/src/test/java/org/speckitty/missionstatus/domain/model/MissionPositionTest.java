package org.speckitty.missionstatus.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Which Mission-level row moves its Mission, and where to (spec-kitty-events#402): the one rule the write service's continuity and the read
 * service's {@code missionPosition} share. A move whose payload does not say where it moves from cannot be read.
 */
class MissionPositionTest {

  @Test
  void nextStepIssuedPutsTheMissionAtItsStepAndMissionRunCompletedEndsItFromItsFromStep() {
    assertThat(MissionPosition.of(row("NextStepIssued", "assess", "report")))
        .contains(new MissionPosition(MissionPosition.State.AT, "report", "next", "01J0000000000000000000G001", "2026-12-25T21:00:00+00:00"));
    Map<String, Object> completed = row("MissionRunCompleted", "report", null);
    assertThat(MissionPosition.of(completed))
        .contains(new MissionPosition(MissionPosition.State.ENDED, "report", "next", "01J0000000000000000000G001", "2026-12-25T21:00:00+00:00"));
    assertThat(MissionPosition.State.ENDED.wire()).isEqualTo("ended");
    assertThat(MissionPosition.fromStep(completed)).isEqualTo("report");
    assertThat(MissionPosition.fromStep(row("NextStepIssued", null, "assess"))).isNull();
  }

  @Test
  void everyOtherRowMovesNothing() {
    for (String type : MissionPosition.LEDGER_TYPES) {
      if (type.equals(MissionPosition.NEXT_STEP_ISSUED) || type.equals(MissionPosition.MISSION_RUN_COMPLETED)) {
        continue;
      }
      // the rows of #427 and #428 included (PhaseEntered too: a phase is no step): none moves the position, whatever members it carries
      assertThat(MissionPosition.moves(row(type, "assess", "report"))).as(type).isFalse();
      assertThat(MissionPosition.of(row(type, "assess", "report"))).as(type).isEmpty();
    }
    assertThat(MissionPosition.LEDGER_TYPES).doesNotHaveDuplicates();
    assertThat(MissionPosition.moves(Map.of("type", "NextStepIssued"))).isFalse();
  }

  /**
   * The ledger's types are the package's Mission-level types, read from its producer-contract registry (the one authoritative list): every
   * registered {@code .v2} type of Mission scope in the lifecycle, decision or journal envelope, by the {@code event_type} its persisted-row
   * form ({@code composed/legacy}) fixes. A type added to or removed from the registry without the service, or the reverse, fails here.
   */
  @Test
  void theLedgerTypesAreThePackagesMissionLevelTypes() throws IOException {
    Path contract = Path.of(System.getProperty("producerContract.dir", "../../src/spec_kitty_events/producer_contract"));
    JsonMapper json = JsonMapper.builder().build();
    JsonNode registry = json.readTree(contract.resolve("registry.json").toFile());
    Set<String> envelopes = Set.of("lifecycle_envelope", "decision_envelope", "journal_envelope");
    List<String> registered = new ArrayList<>();
    for (JsonNode type : registry.get("types")) {
      if (type.get("name").asString().endsWith(".v2") && type.get("scope").asString().equals("mission")
          && envelopes.contains(type.get("legacy").get("shape").asString())) {
        JsonNode form = json.readTree(contract.resolve("composed/legacy").resolve(type.get("name").asString() + ".legacy.schema.json").toFile());
        registered.add(form.get("properties").get("event_type").get("const").asString());
      }
    }
    assertThat(registered).as("the registry's Mission-level types").isNotEmpty();
    assertThat(MissionPosition.LEDGER_TYPES).containsExactlyInAnyOrderElementsOf(registered);
  }

  @Test
  void aDecisionRowsTimeIsItsAtAndEveryOtherRowsItsTimestamp() {
    // #427: the decision envelope names its time at; the journal and lifecycle envelopes name it timestamp
    for (String type : MissionPosition.LEDGER_TYPES) {
      Map<String, Object> row = new LinkedHashMap<>(Map.of("event_type", type, "timestamp", "T", "at", "A"));
      assertThat(MissionPosition.recordedTime(row)).as(type).isEqualTo(MissionPosition.DECISION_ENVELOPE_TYPES.contains(type) ? "A" : "T");
    }
    assertThat(MissionPosition.DECISION_ENVELOPE_TYPES).containsExactlyInAnyOrder("DecisionPointOpened", "DecisionPointResolved",
        "DecisionPointDeferred", "DecisionPointCanceled");
    assertThat(MissionPosition.LEDGER_TYPES).containsAll(MissionPosition.DECISION_ENVELOPE_TYPES);
  }

  @Test
  void aMoveThatDoesNotSayWhereItMovesFromOrToCannotBeRead() {
    Map<String, Object> noPayload = row("NextStepIssued", null, "assess");
    noPayload.remove("payload");
    assertThatThrownBy(() -> MissionPosition.of(noPayload)).isInstanceOf(IllegalArgumentException.class);
    Map<String, Object> noFrom = row("NextStepIssued", null, "assess");
    payload(noFrom).remove("from_step");
    assertThatThrownBy(() -> MissionPosition.of(noFrom)).isInstanceOf(IllegalArgumentException.class);
    Map<String, Object> numericFrom = row("NextStepIssued", null, "assess");
    payload(numericFrom).put("from_step", 3);
    assertThatThrownBy(() -> MissionPosition.of(numericFrom)).isInstanceOf(IllegalArgumentException.class);
    Map<String, Object> noEvent = row("MissionRunCompleted", "assess", null);
    payload(noEvent).put("event", null);
    assertThatThrownBy(() -> MissionPosition.of(noEvent)).isInstanceOf(IllegalArgumentException.class);
    // the final move always leaves a step (Operator ruling of 26 December 2026): ending from no step is no readable move
    Map<String, Object> endedFromNone = row("MissionRunCompleted", null, null);
    assertThatThrownBy(() -> MissionPosition.of(endedFromNone)).isInstanceOf(IllegalArgumentException.class);
    Map<String, Object> noStep = row("NextStepIssued", "assess", null);
    payload(noStep).remove("step_id");
    assertThatThrownBy(() -> MissionPosition.of(noStep)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new MissionPosition(null, "a", "next", null, null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void anIdOrATimeThatIsNoTextIsReadAsNone() {
    Map<String, Object> row = row("NextStepIssued", null, "assess");
    row.put("event_id", 7);
    row.remove("timestamp");
    MissionPosition position = MissionPosition.of(row).orElseThrow();
    assertThat(position.eventId()).isNull();
    assertThat(position.at()).isNull();
  }

  private static Map<String, Object> row(String type, String from, String to) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("from_step", from);
    if (to != null) payload.put("step_id", to);
    payload.put("event", "next");
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("event_id", "01J0000000000000000000G001");
    row.put("event_type", type);
    row.put("timestamp", "2026-12-25T21:00:00+00:00");
    row.put("payload", payload);
    return row;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> payload(Map<String, Object> row) {
    return (Map<String, Object>) row.get("payload");
  }
}
