package org.speckitty.missionstatus.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The one rule of a Mission-ledger line both services apply (spec-kitty-events#402, #436): exactly a stored Mission-level row of the Mission
 * is a row; each refusal below fails if its condition is dropped from the rule, and the controls show a row of each type is accepted. The
 * position the ledger holds is the one fold's ({@code LedgerFoldTest}).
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
    Map<String, Object> retired = row("MissionNextInvoked");
    Map<String, Object> project = row("ProjectInitialized");
    Map<String, Object> workPackage = new LinkedHashMap<>(Map.of("kind", "transition", "mission_id", MISSION));
    Map<String, Object> noMission = row("MissionRunStarted");
    noMission.remove("mission_id");
    Map<String, Object> missionInPayloadOnly = row("MissionRunStarted");
    missionInPayloadOnly.remove("mission_id");
    MissionPositionTest.payload(missionInPayloadOnly).put("mission_id", MISSION);
    Map<String, Object> endedFromNone = row("MissionRunCompleted");
    MissionPositionTest.payload(endedFromNone).put("from_step", null);
    for (Map<String, Object> row : List.of(retired, project, workPackage, noMission, missionInPayloadOnly, endedFromNone)) {
      assertThat(MissionLedgerLine.of(row, MISSION)).as(String.valueOf(row)).isEqualTo(MissionLedgerLine.Verdict.NOT_A_ROW);
    }
    assertThat(MissionLedgerLine.of(null, MISSION)).isEqualTo(MissionLedgerLine.Verdict.NOT_A_ROW);
  }

  @Test
  void aRowOfAnotherMissionIsTold() {
    assertThat(MissionLedgerLine.of(row("MissionCreated"), "01J0000000000000000000MSN2")).isEqualTo(MissionLedgerLine.Verdict.OTHER_MISSION);
  }

  private static Map<String, Object> row(String type) {
    return MissionPositionTest.row(type, "assess", "report");
  }

  private static Map<String, Object> move(String from, String to) {
    return MissionPositionTest.row("NextStepIssued", from, to);
  }
}
