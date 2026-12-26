package org.speckitty.missionstatus.domain.readmodel.reducer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.speckitty.missionstatus.domain.readmodel.reducer.Events.forced;
import static org.speckitty.missionstatus.domain.readmodel.reducer.Events.move;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.model.Actor;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.HistoryAnomaly;
import org.speckitty.missionstatus.domain.model.HistoryRecord;
import org.speckitty.missionstatus.domain.model.LedgerLine;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MalformedReason;
import org.speckitty.missionstatus.domain.model.MissionEvent;
import org.speckitty.missionstatus.domain.model.ReferencedEvent;
import org.speckitty.missionstatus.domain.model.StatusSnapshot;
import org.speckitty.missionstatus.domain.model.WorkPackageHistory;
import org.speckitty.missionstatus.domain.model.WpState;

/**
 * Pure unit tests of the reduction of referenced rows (no Spring context, AC-5c). Expectations follow the package's {@code diary.reduce}
 * 13.0.0: dedup to the canonical minimum, order by {@code (at, event_id)} as text, fold by record-level continuity only, then the
 * annotation pass. The conformance fixtures check the same against the live package ({@code tests/test_read_service_goldens.py}).
 */
class StatusReducerTest {

  private static final String T1 = "2026-09-01T09:00:00Z";
  private static final String T2 = "2026-09-01T10:00:00Z";
  private static final String T3 = "2026-09-01T11:00:00Z";

  private static final StatusReducer reducer = new StatusReducer(new AtThenEventId());

  /** The interleaved shape: five work packages, each isolating one ordering or dedup rule. */
  static List<ReferencedEvent> interleaved() {
    return List.of(
        // WP01: equal at, different event_id; file order is the reverse of sort order. Sorted: A (none->claimed), B (none->blocked);
        // B does not continue the state in force, so it is discontinuous.
        move("B", T1, "WP01", null, "blocked"),
        move("A", T1, "WP01", null, "claimed"),
        // WP02: a duplicated event_id with different content: the canonical minimum is kept ("D|2026-09-01T09..." < "D|2026-09-01T10...").
        move("D", T2, "WP02", "claimed", "done"),
        move("D", T1, "WP02", null, "claimed"),
        // WP03: a +02:00 row against a Z row. As text Z1 < Z2, although the instant of Z2 is earlier: Z1 applies, Z2 is discontinuous.
        move("Z1", "2026-09-01T09:00:00Z", "WP03", null, "claimed"),
        move("Z2", "2026-09-01T10:30:00+02:00", "WP03", null, "blocked"),
        // WP04: two rows differing only in the fractional-second digit count. As text ".5Z" < "Z": F2 applies, F1 is discontinuous.
        move("F1", "2026-09-01T10:00:00Z", "WP04", null, "blocked"),
        move("F2", "2026-09-01T10:00:00.5Z", "WP04", null, "claimed"),
        // WP05: sort order differs from file order by time.
        move("L2", T3, "WP05", "claimed", "in_progress"),
        move("L1", T1, "WP05", null, "claimed"));
  }

  /** The assertions of the interleaved shape; a wrong ordering or a file-order dedup makes them fail. */
  static void assertInterleaved(StatusSnapshot snapshot) {
    assertThat(snapshot.workPackages().get("WP01").state()).isEqualTo("claimed");
    assertThat(snapshot.workPackages().get("WP01").lastEventId()).isEqualTo("A");
    assertThat(snapshot.workPackages().get("WP02").state()).isEqualTo("claimed");
    assertThat(snapshot.workPackages().get("WP03").state()).isEqualTo("claimed");
    assertThat(snapshot.workPackages().get("WP03").lastEventId()).isEqualTo("Z1");
    assertThat(snapshot.workPackages().get("WP04").state()).isEqualTo("claimed");
    assertThat(snapshot.workPackages().get("WP04").lastEventId()).isEqualTo("F2");
    assertThat(snapshot.workPackages().get("WP05").state()).isEqualTo("in_progress");
    assertThat(snapshot.eventCount()).isEqualTo(9);
  }

  @Test
  void theInterleavedShapeReducesToTheHandDerivedStates() {
    assertInterleaved(reduce(interleaved()));
  }

  @Test
  void aWrongOrderingIsDetectedByTheInterleavedShape() {
    StatusReducer byIdOnly = new StatusReducer((left, right) -> left.eventId().compareTo(right.eventId()));
    StatusSnapshot wrong = reduce(byIdOnly, interleaved());
    assertThatThrownBy(() -> assertInterleaved(wrong)).isInstanceOf(AssertionError.class);
  }

  @Test
  void theResultDoesNotDependOnTheInputPermutation() {
    StatusSnapshot expected = reduce(interleaved());
    for (long seed = 0; seed < 20; seed++) {
      List<ReferencedEvent> shuffled = new ArrayList<>(interleaved());
      Collections.shuffle(shuffled, new java.util.Random(seed));
      assertThat(reduce(shuffled)).as("seed %d", seed).isEqualTo(expected);
    }
  }

  @Test
  void anEmptyLogIsAnEmptySnapshot() {
    StatusSnapshot snapshot = reduce(List.of());
    assertThat(snapshot.workPackages()).isEmpty();
    assertThat(snapshot.eventCount()).isZero();
    assertThat(snapshot.lastEventId()).isNull();
    assertThat(snapshot.materializedAt()).isEmpty();
    assertThat(snapshot.stateCounts()).isEmpty();
  }

  @Test
  void continuityAloneDecidesWhatAppliesAndTheStateCarriesItsDefinition() {
    // No transition is legal or illegal here: any move whose from names the state held applies, back to the start included.
    DefinitionRef revised = new DefinitionRef("research-inquiry", "charter:research-inquiry", "2");
    StatusSnapshot snapshot =
        reduce(
            List.of(
                move("1", T1, "WP01", null, "proposed"),
                move("2", T2, "WP01", "proposed", "done"),
                Events.row("3", T3, "WP01", "done", "proposed", false, revised, "3"),
                move("4", "2026-09-01T12:00:00Z", "WP01", "done", "archived")));
    WpState wp01 = snapshot.workPackages().get("WP01");
    assertThat(wp01.state()).isEqualTo("proposed");
    assertThat(wp01.definition()).isEqualTo(revised);
    assertThat(wp01.lastEventId()).isEqualTo("3");
    assertThat(wp01.lastTransitionAt()).isEqualTo(T3);
    // the discontinuous row still counts as recorded and moves the log's last event
    assertThat(snapshot.eventCount()).isEqualTo(4);
    assertThat(snapshot.lastEventId()).isEqualTo("4");
    assertThat(snapshot.stateCounts()).containsExactly(Map.entry("proposed", 1));
  }

  @Test
  void aForcedRowFoldsByContinuityLikeAnyOther() {
    // force is recorded (the history serves it) and exempts nothing: a forced row that does not continue is not applied
    StatusSnapshot snapshot = reduce(List.of(forced("1", T1, "WP01", null, "a"), forced("2", T2, "WP01", "x", "b")));
    assertThat(snapshot.workPackages().get("WP01").state()).isEqualTo("a");
    assertThat(snapshot.workPackages().get("WP01").lastEventId()).isEqualTo("1");
  }

  @Test
  void stateCountsCountHeldNamesInCodePointOrder() {
    StatusSnapshot snapshot =
        reduce(List.of(move("1", T1, "WP01", null, "b"), move("2", T1, "WP02", null, "B"), move("3", T1, "WP03", null, "b"), move("4", T1, "WP04", null, "é")));
    assertThat(snapshot.stateCounts()).containsExactly(Map.entry("B", 1), Map.entry("b", 2), Map.entry("é", 1));
  }

  @Test
  void theHistoryHoldsEveryKeptRowAppliedOrNotAndTheAnomaliesSayWhichDidNotApply() {
    List<LedgerLine> lines = lines(List.of(move("2", T2, "WP01", "x", "y"), move("1", T1, "WP01", null, "a"), move("3", T1, "WP02", null, "a")));
    WorkPackageHistory history = reducer.historyOf(lines, "WP01");
    assertThat(history.records()).extracting(HistoryRecord::eventId).containsExactly("1", "2");
    assertThat(history.anomalies())
        .singleElement()
        .isEqualTo(new HistoryAnomaly.Transition(HistoryAnomaly.Reason.DISCONTINUOUS, "2", "WP01", "x", "y", "a"));
  }

  // ------------------------------------------------------------------ annotation pass

  @Test
  void anAnnotationOnlyWorkPackageIsListedWithNoState() {
    StatusSnapshot snapshot = reducer.reduceLines(List.of(line(1, new LineKind.Referenced(move("1", T1, "WP01", null, "claimed"))), line(2, annotation("WP09"))));
    assertThat(snapshot.workPackages()).containsOnlyKeys("WP01", "WP09");
    WpState wp09 = snapshot.workPackages().get("WP09");
    assertThat(wp09.hasTransition()).isFalse();
    assertThat(wp09.state()).isNull();
    assertThat(wp09.definition()).isNull();
    assertThat(wp09.lastTransitionAt()).isNull();
    assertThat(snapshot.stateCounts()).containsExactly(Map.entry("claimed", 1));
    assertThat(snapshot.eventCount()).isEqualTo(1);
    assertThat(snapshot.lastEventId()).isEqualTo("1");
  }

  @Test
  void anAnnotationForAWorkPackageWithATransitionChangesNothing() {
    StatusSnapshot snapshot = reducer.reduceLines(List.of(line(1, annotation("WP01")), line(2, new LineKind.Referenced(move("1", T1, "WP01", null, "claimed")))));
    assertThat(snapshot.workPackages()).containsOnlyKeys("WP01");
    assertThat(snapshot.workPackages().get("WP01").state()).isEqualTo("claimed");
    assertThat(snapshot.workPackages().get("WP01").lastEventId()).isEqualTo("1");
  }

  // ------------------------------------------------------------------ ledger lines

  @Test
  void missionLevelAndBlankLinesAreSkippedInPlace() {
    StatusSnapshot snapshot =
        reducer.reduceLines(
            List.of(
                line(1, new LineKind.Mission(new MissionEvent("L1", "MissionCreated", T1, Map.of()))),
                line(3, new LineKind.Blank()),
                line(4, new LineKind.Referenced(move("1", T1, "WP01", null, "claimed")))));
    assertThat(snapshot.eventCount()).isEqualTo(1);
    assertThat(snapshot.workPackages().get("WP01").state()).isEqualTo("claimed");
  }

  @Test
  void aMalformedLineAnEvents12RowIncludedMakesTheLogUnreducibleAndNamesTheLine() {
    for (MalformedReason reason : MalformedReason.values()) {
      assertThatThrownBy(
              () ->
                  reducer.reduceLines(
                      List.of(line(1, new LineKind.Referenced(move("1", T1, "WP01", null, "claimed"))), line(7, new LineKind.Malformed(reason)))))
          .isInstanceOfSatisfying(
              UnreducibleLedgerException.class,
              error -> {
                assertThat(error.lineNumber()).isEqualTo(7);
                assertThat(error.reason()).isEqualTo(reason);
              });
    }
  }

  /**
   * A stored Mission-level row (#436) belongs to the Mission's own ledger: in the work-package ledger it is an unusable row, as the write
   * service finds it, never a history record. A flat Mission-level row of the status log keeps deciding nothing until WP04.
   */
  @Test
  void aStoredMissionLevelRowInTheWorkPackageLedgerIsAnUnusableRow() {
    LedgerLine referenced = line(1, new LineKind.Referenced(move("1", T1, "WP01", null, "claimed")));
    LedgerLine stored = line(2, new LineKind.Mission(new org.speckitty.missionstatus.domain.model.MissionEvent("01J0000000000000000000G001",
        "MissionRunStarted", T1, java.util.Map.of("event_id", "01J0000000000000000000G001", "row", java.util.Map.of()), "{}")));
    LedgerLine flat = line(3, new LineKind.Mission(new org.speckitty.missionstatus.domain.model.MissionEvent(null, "MissionCreated", T1,
        java.util.Map.of())));
    assertThat(StatusReducer.refusal(List.of(referenced, stored)))
        .hasValueSatisfying(error -> {
          assertThat(error.reason()).isEqualTo(MalformedReason.UNUSABLE_ROW);
          assertThat(error.lineNumber()).isEqualTo(2);
        });
    assertThat(StatusReducer.refusal(List.of(referenced, flat))).isEmpty();
  }

  @Test
  void aMalformedRowOutranksAnEvents12RowBeforeItAndTheFirstEvents12RowNamesAnEvents12Log() {
    // parse_diary raises DiaryError on a malformed row as it meets it, and refuses the Events 12 rows only after reading every row
    LedgerLine events12 = line(2, new LineKind.Malformed(MalformedReason.EVENTS_12));
    LedgerLine unusable = line(5, new LineKind.Malformed(MalformedReason.UNUSABLE_ROW));
    LedgerLine laterEvents12 = line(6, new LineKind.Malformed(MalformedReason.EVENTS_12));
    LedgerLine referenced = line(1, new LineKind.Referenced(move("1", T1, "WP01", null, "claimed")));

    assertThat(StatusReducer.refusal(List.of(referenced, events12, unusable, laterEvents12)))
        .hasValueSatisfying(error -> assertThat(error.reason()).isEqualTo(MalformedReason.UNUSABLE_ROW));
    assertThat(StatusReducer.refusal(List.of(referenced, events12, laterEvents12)))
        .hasValueSatisfying(
            error -> {
              assertThat(error.reason()).isEqualTo(MalformedReason.EVENTS_12);
              assertThat(error.lineNumber()).isEqualTo(2);
            });
    assertThat(StatusReducer.refusal(List.of(referenced))).isEmpty();
    assertThatThrownBy(() -> reducer.reduceLines(List.of(referenced, events12, unusable)))
        .isInstanceOfSatisfying(UnreducibleLedgerException.class, error -> assertThat(error.lineNumber()).isEqualTo(5));
  }

  private static List<LedgerLine> lines(List<ReferencedEvent> events) {
    List<LedgerLine> lines = new ArrayList<>();
    for (ReferencedEvent event : events) {
      lines.add(line(lines.size() + 1L, new LineKind.Referenced(event)));
    }
    return lines;
  }

  private static StatusSnapshot reduce(StatusReducer reducer, List<ReferencedEvent> events) {
    return reducer.reduceLines(lines(events));
  }

  private static StatusSnapshot reduce(List<ReferencedEvent> events) {
    return reduce(reducer, events);
  }

  private static LedgerLine line(long number, LineKind kind) {
    return new LedgerLine(number, "0".repeat(64), 10, kind);
  }

  private static LineKind.Annotation annotation(String wpId) {
    return new LineKind.Annotation("01J00000000000000000000009", wpId, T1, Actor.NONE, Map.of());
  }
}
