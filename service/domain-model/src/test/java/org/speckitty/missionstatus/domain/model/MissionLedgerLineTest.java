package org.speckitty.missionstatus.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The one rule of a Mission-ledger line both services apply (spec-kitty-events#402): exactly a Mission-level row of the Mission is a row;
 * each refusal below fails if its condition is dropped from the rule, and the controls show a row of each type is accepted.
 */
class MissionLedgerLineTest {

  private static final String MISSION = "01J0000000000000000000MSN1";

  @Test
  void aRowOfEachMissionLevelTypeNamingTheMissionIsARow() {
    for (String type : MissionPosition.LEDGER_TYPES) {
      assertThat(MissionLedgerLine.of(row(type), MISSION)).as(type).isEqualTo(MissionLedgerLine.Verdict.ROW);
    }
  }

  @Test
  void anythingElseIsNoRow() {
    Map<String, Object> foo = row("Foo");
    Map<String, Object> wp = row("WPStatusChanged");
    Map<String, Object> noId = row("NextStepIssued");
    noId.remove("event_id");
    Map<String, Object> emptyId = row("NextStepIssued");
    emptyId.put("event_id", "");
    Map<String, Object> noPayload = row("MissionRunStarted");
    noPayload.remove("payload");
    Map<String, Object> noMission = row("MissionRunStarted");
    payload(noMission).remove("mission_id");
    Map<String, Object> endedFromNone = row("MissionRunCompleted");
    payload(endedFromNone).put("from_step", null);
    for (Object line : List.of(Map.of(), List.of(), "NextStepIssued", foo, wp, noId, emptyId, noPayload, noMission, endedFromNone)) {
      assertThat(MissionLedgerLine.of(line, MISSION)).as(String.valueOf(line)).isEqualTo(MissionLedgerLine.Verdict.NOT_A_ROW);
    }
    assertThat(MissionLedgerLine.of(null, MISSION)).isEqualTo(MissionLedgerLine.Verdict.NOT_A_ROW);
  }

  @Test
  void aRowOfAnotherMissionIsTold() {
    assertThat(MissionLedgerLine.of(row("MissionCreated"), "01J0000000000000000000MSN2")).isEqualTo(MissionLedgerLine.Verdict.OTHER_MISSION);
  }

  private static Map<String, Object> row(String type) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("mission_id", MISSION);
    payload.put("from_step", "assess");
    payload.put("step_id", "report");
    payload.put("event", "next");
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("event_id", "01J0000000000000000000G001");
    row.put("event_type", type);
    row.put("payload", payload);
    return row;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> payload(Map<String, Object> row) {
    return (Map<String, Object>) row.get("payload");
  }
}
