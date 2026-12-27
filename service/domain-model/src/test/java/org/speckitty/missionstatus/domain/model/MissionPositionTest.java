package org.speckitty.missionstatus.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Which Mission-level row moves its Mission, and where to (spec-kitty-events#402): the one rule the write service's continuity and the read
 * service's {@code missionPosition} share. A move whose payload does not say where it moves from cannot be read.
 */
class MissionPositionTest {

  private static final String ID = "01J0000000000000000000G001";

  @Test
  void nextStepIssuedPutsTheMissionAtItsStepAndMissionRunCompletedEndsItFromItsFromStep() {
    assertThat(MissionPosition.of(ID, row("NextStepIssued", "assess", "report")))
        .contains(new MissionPosition(MissionPosition.State.AT, "report", "next", ID, "2026-12-25T21:00:00+00:00"));
    Map<String, Object> completed = row("MissionRunCompleted", "report", null);
    assertThat(MissionPosition.of(ID, completed))
        .contains(new MissionPosition(MissionPosition.State.ENDED, "report", "next", ID, "2026-12-25T21:00:00+00:00"));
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
      // every further row (PhaseEntered too: a phase is no step) moves nothing, whatever members it carries
      assertThat(MissionPosition.moves(row(type, "assess", "report"))).as(type).isFalse();
      assertThat(MissionPosition.of(ID, row(type, "assess", "report"))).as(type).isEmpty();
    }
    assertThat(MissionPosition.LEDGER_TYPES).doesNotHaveDuplicates();
    assertThat(MissionPosition.moves(Map.of("type", "NextStepIssued"))).isFalse();
  }

  /**
   * The ledger's types are the variants of the write contract's {@code MissionRow} (FR-004, #436), the one authoritative list: each
   * variant file it lists states its {@code event_type} as a const. A type added to or removed from the contract without the services, or
   * the reverse, fails here; so does a 34th variant, or a retired type coming back.
   */
  @Test
  void theLedgerTypesAreTheContractsMissionRowVariants() throws IOException {
    Path schemas = Path.of(System.getProperty("contracts.dir", "../../contracts")).resolve("mission-write/schemas");
    String envelope = Files.readString(schemas.resolve("MissionRow.yaml"));
    List<String> variants = new ArrayList<>();
    Matcher ref = Pattern.compile("(?m)^\\s*- \\$ref: (\\w+)\\.yaml$").matcher(envelope.substring(envelope.indexOf("oneOf:")));
    while (ref.find()) {
      String variant = Files.readString(schemas.resolve(ref.group(1) + ".yaml"));
      Matcher tag = Pattern.compile("(?m)^  event_type:\\n(?:    [^\\n]*\\n)*?    const: (\\w+)$").matcher(variant);
      assertThat(tag.find()).as("%s states its event_type as a const", ref.group(1)).isTrue();
      variants.add(tag.group(1));
    }
    assertThat(variants).hasSize(33);
    assertThat(MissionPosition.LEDGER_TYPES).containsExactlyInAnyOrderElementsOf(variants);
    assertThat(MissionPosition.LEDGER_TYPES).doesNotContain("MissionNextInvoked", "ProjectInitialized");
  }

  /**
   * A refused step transition (#393, Q-13) names the {@code from_step} and {@code event} a move names, and a step it did not take: it still
   * moves nothing, so the position read after it is the last move's.
   */
  @Test
  void aRefusedStepTransitionMovesNothingThoughItNamesAFromStepAndAnEvent() {
    Map<String, Object> refused = row(MissionPosition.STEP_TRANSITION_REFUSED, "report", "close");
    assertThat(MissionPosition.LEDGER_TYPES).contains(MissionPosition.STEP_TRANSITION_REFUSED);
    assertThat(MissionPosition.moves(refused)).isFalse();
    assertThat(MissionPosition.of(ID, refused)).isEmpty();
  }

  @Test
  void aMoveThatDoesNotSayWhereItMovesFromOrToCannotBeRead() {
    Map<String, Object> noPayload = row("NextStepIssued", null, "assess");
    noPayload.remove("payload");
    assertThatThrownBy(() -> MissionPosition.of(ID, noPayload)).isInstanceOf(IllegalArgumentException.class);
    Map<String, Object> noFrom = row("NextStepIssued", null, "assess");
    payload(noFrom).remove("from_step");
    assertThatThrownBy(() -> MissionPosition.of(ID, noFrom)).isInstanceOf(IllegalArgumentException.class);
    Map<String, Object> numericFrom = row("NextStepIssued", null, "assess");
    payload(numericFrom).put("from_step", 3);
    assertThatThrownBy(() -> MissionPosition.of(ID, numericFrom)).isInstanceOf(IllegalArgumentException.class);
    Map<String, Object> noEvent = row("MissionRunCompleted", "assess", null);
    payload(noEvent).put("event", null);
    assertThatThrownBy(() -> MissionPosition.of(ID, noEvent)).isInstanceOf(IllegalArgumentException.class);
    // the final move always leaves a step (Operator ruling of 26 December 2026): ending from no step is no readable move
    Map<String, Object> endedFromNone = row("MissionRunCompleted", null, null);
    assertThatThrownBy(() -> MissionPosition.of(ID, endedFromNone)).isInstanceOf(IllegalArgumentException.class);
    Map<String, Object> noStep = row("NextStepIssued", "assess", null);
    payload(noStep).remove("step_id");
    assertThatThrownBy(() -> MissionPosition.of(ID, noStep)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new MissionPosition(null, "a", "next", null, null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void aTimeThatIsNoTextIsReadAsNone() {
    Map<String, Object> row = row("NextStepIssued", null, "assess");
    row.remove("at");
    MissionPosition position = MissionPosition.of(null, row).orElseThrow();
    assertThat(position.eventId()).isNull();
    assertThat(position.at()).isNull();
  }

  static Map<String, Object> row(String type, String from, String to) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("from_step", from);
    if (to != null) payload.put("step_id", to);
    payload.put("event", "next");
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("event_type", type);
    row.put("mission_id", "01J0000000000000000000MSN1");
    row.put("at", "2026-12-25T21:00:00+00:00");
    row.put("definition", Map.of("marker", "ungoverned"));
    row.put("payload", payload);
    return row;
  }

  @SuppressWarnings("unchecked")
  static Map<String, Object> payload(Map<String, Object> row) {
    return (Map<String, Object>) row.get("payload");
  }
}
