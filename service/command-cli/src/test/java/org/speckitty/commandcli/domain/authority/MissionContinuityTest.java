package org.speckitty.commandcli.domain.authority;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.speckitty.commandcli.domain.service.RefusalReason;
import org.speckitty.missionstatus.domain.fold.LedgerFold;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import org.speckitty.missionstatus.domain.wire.StoredLine;
import org.speckitty.missionstatus.domain.wire.WireValues;

/**
 * Mission continuity (spec-kitty-events#402, Operator rulings of 25 December 2026): state-valued and per Mission, ledger checks only. Each
 * refusal below fails if its check is removed: the stale and null-from cases if the {@code from_step} comparison goes, the tail case if
 * the expected-tail check goes, the batch case if a write's earlier moves stop moving the held position, the order case if the fold reads
 * lines by position instead of event_id (FR-020). No row's at is checked or compared here: the edge checks its form (FR-026).
 */
class MissionContinuityTest {

  private static final String AT = "2026-12-25T21:00:00+00:00";
  private static final String MISSION = "01J0000000000000000000MSN1";

  @Test
  void aFirstMoveNamesNoStepAndANamedFirstMoveIsStale() {
    assertThat(judge(List.of(), List.of(issued(null, "assess")))).isInstanceOf(Judgement.Accepted.class);
    assertStale(judge(List.of(), List.of(issued("assess", "report"))), 0);
  }

  @Test
  void aMoveMustNameTheRecordedStepAndANullFromStepIsStaleOnceAStepIsHeld() {
    List<StoredLine> log = log(issued(null, "assess"));
    assertThat(judge(log, List.of(issued("assess", "report")))).isInstanceOf(Judgement.Accepted.class);
    assertStale(judge(log, List.of(issued("specify", "report"))), 0);
    assertStale(judge(log, List.of(issued(null, "report"))), 0);
  }

  @Test
  void aBackEdgeIsRecordedLikeAnyMoveThatNamesTheHeldStep() {
    List<StoredLine> log = log(issued(null, "assess"), issued("assess", "report"));
    assertThat(judge(log, List.of(issued("report", "assess")))).isInstanceOf(Judgement.Accepted.class);
  }

  @Test
  void anEndedPositionCountsAsTheStepItEndedFromWithNoReservedValue() {
    List<StoredLine> log = log(issued(null, "assess"), completed("assess"));
    assertThat(held(log)).contains(new MissionPosition(MissionPosition.State.ENDED, "assess", "next", id(2), AT));
    assertThat(judge(log, List.of(issued("assess", "report")))).isInstanceOf(Judgement.Accepted.class);
    assertStale(judge(log, List.of(issued("report", "assess"))), 0);
    assertStale(judge(log, List.of(completed("report"))), 0);
  }

  @Test
  void anEndNamesTheHeldStepToo() {
    List<StoredLine> log = log(issued(null, "assess"));
    assertThat(judge(log, List.of(completed("assess")))).isInstanceOf(Judgement.Accepted.class);
    assertStale(judge(log, List.of(completed("report"))), 0);
  }

  @Test
  void withinOneWriteEachMoveIsCheckedAgainstThePositionTheEarlierMovesLeave() {
    List<Map<String, Object>> advance = List.of(answered(), autocompleted("assess"), issued(null, "assess"), issued("assess", "report"),
        completed("report"));
    assertThat(judge(List.of(), advance)).isInstanceOf(Judgement.Accepted.class);
    // the second move names the position before the first: stale against the position the first left
    assertStale(judge(List.of(), List.of(issued(null, "assess"), issued(null, "report"))), 1);
  }

  @Test
  void rowsThatMoveNothingHaveNoContinuity() {
    List<StoredLine> log = log(issued(null, "assess"));
    assertThat(judge(log, List.of(created(), runStarted(), autocompleted("elsewhere"), answered()))).isInstanceOf(Judgement.Accepted.class);
  }

  /**
   * A refused step transition (#393, Q-13) names a from_step as a move does, but takes no step: it is not checked against the held position
   * (a stale one is recorded as written) and leaves the position where it was, so the next move still names the held step.
   */
  @Test
  void aRefusedStepTransitionIsNoMoveAndLeavesThePositionWhereItWas() {
    List<StoredLine> log = log(issued(null, "assess"));
    assertThat(judge(log, List.of(refused("elsewhere"), issued("assess", "report")))).isInstanceOf(Judgement.Accepted.class);
    assertStale(judge(log, List.of(refused("assess"), issued("elsewhere", "report"))), 1);
    List<StoredLine> after = log(issued(null, "assess"), refused("assess"));
    assertThat(held(after)).contains(new MissionPosition(MissionPosition.State.AT, "assess", "next", id(1), AT));
  }

  @Test
  void theExpectedTailIsCheckedOnlyWhenNamed() {
    List<StoredLine> log = log(issued(null, "assess"));
    assertThat(MissionContinuity.judge(fold(log), List.of(answered()), id(1))).isInstanceOf(Judgement.Accepted.class);
    assertThat(MissionContinuity.judge(fold(log), List.of(answered()), null)).isInstanceOf(Judgement.Accepted.class);
    Judgement stale = MissionContinuity.judge(fold(log), List.of(answered()), id(2));
    assertThat(((Judgement.Refused) stale).refusal().reason()).isEqualTo(RefusalReason.STALE_PREVIOUS_EVENT);
    assertThat(((Judgement.Refused) stale).refusal().code()).isEqualTo(RefusalCode.TRANSITION_REJECTED);
    assertThat(((Judgement.Refused) MissionContinuity.judge(fold(List.of()), List.of(answered()), id(1))).refusal().reason())
        .isEqualTo(RefusalReason.STALE_PREVIOUS_EVENT);
    // the last row is the one with the greatest event_id, wherever its line stands
    List<StoredLine> reversed = new ArrayList<>(log(issued(null, "assess"), answered()));
    java.util.Collections.reverse(reversed);
    assertThat(MissionContinuity.judge(fold(reversed), List.of(answered()), id(2))).isInstanceOf(Judgement.Accepted.class);
  }

  @Test
  void thePositionHeldIsTheLastMoveInEventIdOrderWhateverTheLineOrder() {
    List<StoredLine> log = new ArrayList<>(log(issued(null, "assess"), issued("assess", "report")));
    java.util.Collections.reverse(log);
    assertThat(held(log)).map(MissionPosition::step).contains("report");
    assertThat(judge(log, List.of(issued("report", "close")))).isInstanceOf(Judgement.Accepted.class);
    assertStale(judge(log, List.of(issued("assess", "close"))), 0);
  }

  @Test
  void noRowsAtIsComparedWithTheClockOrAnotherRows() {
    Map<String, Object> ahead = answered();
    ahead.put("at", "9999-12-31T23:59:59+00:00");
    Map<String, Object> earlier = issued(null, "assess");
    earlier.put("at", "2000-01-01T00:00:00+00:00");
    assertThat(judge(log(answered()), List.of(ahead, earlier))).as("FR-026: no clock-ahead check, a delayed observation recorded")
        .isInstanceOf(Judgement.Accepted.class);
  }

  @Test
  void anEndFromNoStepIsNoMoveEvenAsTheFirstOne() {
    // the form refuses it at the edge (Operator ruling of 26 December 2026); the authority does too, by its index, never a 500
    Judgement judged = judge(List.of(), List.of(answered(), completed(null)));
    assertThat(((Judgement.Refused) judged).refusal().code()).isEqualTo(RefusalCode.REQUEST_MALFORMED);
    assertThat(((Judgement.Refused) judged).refusal().unitIndex()).isEqualTo(1);
  }

  /** F0 of the one fold for a Mission's ledger, as the read service applies it: anything but a stored Mission-level row is unparseable. */
  @Test
  void aLedgerLineThatIsNoRowOfTheMissionMakesTheLedgerUnparseable() {
    Map<String, Object> noFrom = issued(null, "assess");
    payload(noFrom).remove("from_step");
    Map<String, Object> foo = journal("Foo");
    Map<String, Object> noMission = answered();
    noMission.remove("mission_id");
    Map<String, Object> otherMission = answered();
    otherMission.put("mission_id", "01J0000000000000000000MSN2");
    Map<String, Object> endedFromNone = completed(null);
    Map<String, Object> workPackage = new LinkedHashMap<>(Map.of("kind", "transition", "mission_id", MISSION));
    Map<String, Object> flat = answered();
    flat.put("event_id", id(1));
    List<List<StoredLine>> unreadable = List.of(List.of(new StoredLine.Unparseable("not JSON")), log(noFrom), log(foo),
        List.of(StoredLine.read("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8))),
        List.of(StoredLine.read(WireValues.jcs(flat))), log(workPackage), log(noMission), log(endedFromNone));
    for (List<StoredLine> log : unreadable) {
      assertThat(LedgerFold.mission(log, MISSION)).as(log.toString()).isInstanceOf(LedgerFold.Unparseable.class);
    }
    // a row of another Mission is no row of this Mission's ledger: the identity check refuses it first (MISSION_NOT_FOUND)
    assertThat(LedgerFold.mission(log(otherMission), MISSION)).isInstanceOf(LedgerFold.OtherMission.class);
    // the controls: blank lines and the rows of the Mission are read
    assertThat(held(List.of(new StoredLine.Blank()))).isEmpty();
    assertThat(held(log(answered(), issued(null, "assess")))).map(MissionPosition::step).contains("assess");
    assertThat(LedgerIdentity.holdsAnotherMissionLevel(log(otherMission), MISSION)).isTrue();
    assertThat(LedgerIdentity.holdsAnotherMissionLevel(log(foo, noMission), MISSION)).isFalse();
  }

  private static Judgement judge(List<StoredLine> log, List<Map<String, Object>> rows) {
    return new Authority().judgeMission(fold(log), rows, null);
  }

  /** The Mission ledger as the one fold reads it (FR-010), which the write service judges a write against. */
  private static LedgerFold.MissionLedger fold(List<StoredLine> log) {
    return ((LedgerFold.MissionRead) LedgerFold.mission(log, MISSION)).ledger();
  }

  private static java.util.Optional<MissionPosition> held(List<StoredLine> log) {
    return java.util.Optional.ofNullable(fold(log).position());
  }

  /**
   * A stale move, named by its index. Its detail tells the client what to do (re-read missionPosition) and echoes no step, neither the
   * recorded position nor the row's from_step (WriteRefusal: the body never echoes row content): every step these tests use is checked.
   */
  private static void assertStale(Judgement judgement, int index) {
    assertThat(judgement).isInstanceOf(Judgement.Refused.class);
    Refusal refusal = ((Judgement.Refused) judgement).refusal();
    assertThat(refusal.reason()).isEqualTo(RefusalReason.STALE_FROM_STEP);
    assertThat(refusal.code()).isEqualTo(RefusalCode.TRANSITION_REJECTED);
    assertThat(refusal.unitIndex()).isEqualTo(index);
    assertThat(refusal.detail()).contains("missionPosition");
    for (String step : List.of("assess", "report", "specify", "elsewhere")) {
      assertThat(refusal.detail()).as(step).doesNotContain(step);
      assertThat(refusal.message()).as(step).doesNotContain(step);
    }
  }

  /** The rows stored as the service stores them, {@code {event_id, row}}, with the ids {@link #id} 1, 2, ... in order. */
  @SafeVarargs
  private static List<StoredLine> log(Map<String, Object>... rows) {
    List<StoredLine> lines = new ArrayList<>();
    int n = 1;
    for (Map<String, Object> row : rows) {
      Map<String, Object> stored = new LinkedHashMap<>();
      stored.put("event_id", id(n++));
      stored.put("sent_at", "2026-12-26T10:00:01+00:00");
      stored.put("row", row);
      lines.add(StoredLine.read(WireValues.jcs(stored)));
    }
    return lines;
  }

  private static String id(int n) {
    return String.format("01J0000000000000000000G%03d", n);
  }

  static Map<String, Object> issued(String from, String to) {
    Map<String, Object> row = journal("NextStepIssued");
    payload(row).put("step_id", to);
    payload(row).put("from_step", from);
    payload(row).put("event", "next");
    return row;
  }

  static Map<String, Object> completed(String from) {
    Map<String, Object> row = journal("MissionRunCompleted");
    payload(row).put("from_step", from);
    payload(row).put("event", "next");
    return row;
  }

  /** A refused transition, with even a step_id (the edge refuses one; this check reads the event_type alone): still no move. */
  private static Map<String, Object> refused(String from) {
    Map<String, Object> row = journal(MissionPosition.STEP_TRANSITION_REFUSED);
    payload(row).put("from_step", from);
    payload(row).put("event", "next");
    payload(row).put("step_id", "report");
    return row;
  }

  private static Map<String, Object> autocompleted(String step) {
    Map<String, Object> row = journal("NextStepAutoCompleted");
    payload(row).put("step_id", step);
    return row;
  }

  private static Map<String, Object> answered() {
    return journal("DecisionInputAnswered");
  }

  private static Map<String, Object> runStarted() {
    return journal("MissionRunStarted");
  }

  private static Map<String, Object> created() {
    return journal("MissionCreated");
  }

  /** A row of {@code type} with the envelope members this check reads; the rest of a row's form is the edge's. */
  private static Map<String, Object> journal(String type) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("event_type", type);
    row.put("mission_id", MISSION);
    row.put("at", AT);
    row.put("definition", Map.of("marker", "ungoverned"));
    row.put("payload", new LinkedHashMap<>());
    return row;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> payload(Map<String, Object> row) {
    return (Map<String, Object>) row.get("payload");
  }
}
