package org.speckitty.missionstatus.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The one rule of a Mission-ledger line both services apply (spec-kitty-events#402, #436): exactly a stored Mission-level row of the Mission
 * is a row; each refusal below fails if its condition is dropped from the rule, and the controls show a row of each type is accepted. The
 * position the ledger holds is folded in event_id order, never by line position (FR-020), with duplicates by FR-016.
 */
class MissionLedgerLineTest {

  private static final String MISSION = "01J0000000000000000000MSN1";

  @Test
  void aRowOfEachMissionLevelTypeNamingTheMissionIsARow() {
    for (String type : MissionPosition.LEDGER_TYPES) {
      assertThat(MissionLedgerLine.of(row(type), MISSION)).as(type).isEqualTo(MissionLedgerLine.Verdict.ROW);
      assertThat(MissionLedgerLine.ofDocument(document("01J0000000000000000000G001", row(type)), MISSION)).as(type)
          .isEqualTo(MissionLedgerLine.Verdict.ROW);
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
    // a flat row of an earlier release (no stored form), a document with no event_id, and no object at all
    Map<String, Object> flat = row("NextStepIssued");
    flat.put("event_id", "01J0000000000000000000G001");
    Map<String, Object> noId = document("01J0000000000000000000G001", row("NextStepIssued"));
    noId.remove("event_id");
    for (Object document : List.of(flat, noId, Map.of(), List.of(), "NextStepIssued")) {
      assertThat(MissionLedgerLine.ofDocument(document, MISSION)).as(String.valueOf(document)).isEqualTo(MissionLedgerLine.Verdict.NOT_A_ROW);
    }
  }

  @Test
  void aRowOfAnotherMissionIsTold() {
    assertThat(MissionLedgerLine.of(row("MissionCreated"), "01J0000000000000000000MSN2")).isEqualTo(MissionLedgerLine.Verdict.OTHER_MISSION);
  }

  @Test
  void theHeldPositionIsTheLastMoveInEventIdOrderWhateverTheLineOrder() {
    MissionLedgerLine.Stored first = stored("01J0000000000000000000G001", move(null, "assess"));
    MissionLedgerLine.Stored second = stored("01J0000000000000000000G002", move("assess", "report"));
    MissionLedgerLine.Stored other = stored("01J0000000000000000000G003", row("PhaseEntered"));
    List<MissionLedgerLine.Stored> lines = new ArrayList<>(List.of(first, second, other));
    for (int turn = 0; turn < 3; turn++) {
      assertThat(MissionLedgerLine.held(lines)).map(MissionPosition::step).as(lines.toString()).contains("report");
      Collections.rotate(lines, 1);
    }
    assertThat(MissionLedgerLine.held(List.of())).isEmpty();
  }

  @Test
  void aDuplicateFoldsOnceAndAConflictingIdentityMovesNothing() {
    MissionLedgerLine.Stored first = stored("01J0000000000000000000G001", move(null, "assess"));
    MissionLedgerLine.Stored second = stored("01J0000000000000000000G002", move("assess", "report"));
    assertThat(MissionLedgerLine.held(List.of(first, second, second))).map(MissionPosition::step).contains("report");
    // the same event_id with another row: neither line moves the position, and none is chosen by its position in the ledger
    MissionLedgerLine.Stored conflicting = stored("01J0000000000000000000G002", move("assess", "elsewhere"));
    assertThat(MissionLedgerLine.held(List.of(first, second, conflicting))).map(MissionPosition::step).contains("assess");
    assertThat(MissionLedgerLine.held(List.of(conflicting, first, second))).map(MissionPosition::step).contains("assess");
  }

  private static Map<String, Object> row(String type) {
    return MissionPositionTest.row(type, "assess", "report");
  }

  private static Map<String, Object> move(String from, String to) {
    return MissionPositionTest.row("NextStepIssued", from, to);
  }

  private static Map<String, Object> document(String eventId, Map<String, Object> row) {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("event_id", eventId);
    document.put("row", row);
    return document;
  }

  /** A stored row whose canonical form stands for its JCS form: equal for equal rows, different for different ones. */
  private static MissionLedgerLine.Stored stored(String eventId, Map<String, Object> row) {
    return new MissionLedgerLine.Stored(eventId, row, (eventId + row).getBytes(StandardCharsets.UTF_8));
  }
}
