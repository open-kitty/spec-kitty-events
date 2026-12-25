package org.speckitty.missionstatus.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The value rules spec-kitty-events#380 adds to the shared model: a work package holds a state written under a definition, or none. */
class ReferencedValueObjectsTest {

  private static final DefinitionRef RESEARCH = new DefinitionRef("research-inquiry", "kitty-specs/044/mission-type/", "sha256:ab");

  @Test
  void aWorkPackageHoldsAStateWithItsDefinitionAndEventIdOrNoneOfThem() {
    assertThatThrownBy(() -> new WpState("proposed", null, "t", "e")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new WpState(null, RESEARCH, "t", "e")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new WpState("proposed", RESEARCH, "t", null)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new WpState(null, null, null, "e")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DefinitionRef("a", "b", null)).isInstanceOf(NullPointerException.class);

    WpState state = WpState.of("done", RESEARCH, "t", "e");
    assertThat(state.hasTransition()).isTrue();
    assertThat(state.state()).isEqualTo("done");
    assertThat(WpState.annotationsOnly().hasTransition()).isFalse();
  }

  @Test
  void stateCountsCountEveryRecordedStateByItsNameAndNoWorkPackageWithoutATransition() {
    Map<String, WpState> wps = new LinkedHashMap<>();
    wps.put("WP01", WpState.of("done", new DefinitionRef("software-dev", "charter:software-dev", "1"), "t", "e1"));
    wps.put("WP02", WpState.of("done", RESEARCH, "t", "e2"));
    wps.put("WP03", WpState.of("accepted", RESEARCH, "t", "e3"));
    wps.put("WP04", WpState.annotationsOnly());
    StatusSnapshot snapshot = new StatusSnapshot(wps, 3, "e3", "t");

    // the same name under two definitions is one key: a count of names, never a classification
    assertThat(snapshot.stateCounts()).containsExactly(Map.entry("accepted", 1), Map.entry("done", 2));
    assertThat(snapshot.workPackages().get("WP04").hasTransition()).isFalse();
  }

  @Test
  void anOpenStateNameIsNonEmptyTextWithoutWhitespaceOrNonPrintableCharacters() {
    assertThat(PyText.isOpenStateName("investigating")).isTrue();
    assertThat(PyText.isOpenStateName("état-1")).isTrue();
    for (String refused : new String[] {null, "", "in review", "a\tb", "a\u00a0b", "a\u200bb", "a\u2028b", "a\u0085b", "a\u0000b"}) {
      assertThat(PyText.isOpenStateName(refused)).as(String.valueOf(refused)).isFalse();
    }
    assertThat(PyText.isPrintable(' ')).as("the ASCII space is printable, as in Python").isTrue();
    assertThat(PyText.isPrintable(0xE000)).as("a private-use character is not").isFalse();
  }

  @Test
  void aJsonQuoteIsPythonsEnsureAsciiSpelling() {
    assertThat(PyText.jsonQuote("a\"b\\c\n\r\t\b\f\u0001é")).isEqualTo("\"a\\\"b\\\\c\\n\\r\\t\\b\\f\\u0001\\u00e9\"");
  }

  @Test
  void aTransitionWithoutDetailHasAnEmptyKeyAndAFactNamesItsLaneRow() {
    assertThat(new TransitionDetail(null, null, null).canonicalKey()).isEmpty();
    ReferencedEvent event = new ReferencedEvent("e", "t", "WP01", null, "proposed", RESEARCH, false, null, Actor.NONE, TransitionDetail.NONE);
    assertThat(HistoryRecord.Transition.of(event).definition()).isEqualTo(RESEARCH);

    OperationalFact fact = new OperationalFact("f", "t", "WP01", "admission", Actor.NONE, null, Map.of("lane_event_id", "e"), "{}");
    assertThat(fact.laneEventId()).isEqualTo("e");
    HistoryRecord.Fact record = new HistoryRecord.Fact(fact);
    assertThat(record.eventId()).isEqualTo("f");
    assertThat(record.at()).isEqualTo("t");
    assertThat(new HistoryAnomaly.Fact(HistoryAnomaly.Reason.LANE_EVENT_ID_UNKNOWN, fact).wpId()).isEqualTo("WP01");
    assertThat(HistoryAnomaly.Reason.EVENT_ID_SHARED_WITH_LANE_ROW.wire()).isEqualTo("event_id_shared_with_lane_row");
    assertThat(new WorkPackageHistory(java.util.List.of(), java.util.List.of()).isEmpty()).isTrue();
  }

  @Test
  void aReadingReportCarriesWhatItsReasonNamesAndAFactRowNotRecordedIsReported() {
    Map<String, Object> row = Map.of("fact_type", "override");
    HistoryAnomaly.FactReading unknownType = new HistoryAnomaly.FactReading(HistoryAnomaly.Reason.FACT_TYPE_UNKNOWN, "f", "WP01", "override", null, null, row, "{}");
    HistoryAnomaly.FactReading unknownValue = new HistoryAnomaly.FactReading(HistoryAnomaly.Reason.VALUE_UNKNOWN, "f", "WP01", "admission", "payload.decision", "defer", null, "{}");
    assertThat(unknownType.wpId()).isEqualTo("WP01");
    assertThat(HistoryAnomaly.Reason.VALUE_UNKNOWN.wire()).isEqualTo("value_unknown");

    // a reason that is not tolerant reading's, a fact_type_unknown without its row, a value_unknown without its path or value
    assertThatThrownBy(() -> new HistoryAnomaly.FactReading(HistoryAnomaly.Reason.DISCONTINUOUS, "f", "WP01", "admission", null, null, row, "{}")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new HistoryAnomaly.FactReading(HistoryAnomaly.Reason.FACT_TYPE_UNKNOWN, "f", "WP01", "override", null, null, null, "{}")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new HistoryAnomaly.FactReading(HistoryAnomaly.Reason.FACT_TYPE_UNKNOWN, "f", "WP01", "override", "payload.x", "y", row, "{}")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new HistoryAnomaly.FactReading(HistoryAnomaly.Reason.VALUE_UNKNOWN, "f", "WP01", "admission", "payload.decision", null, null, "{}")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new HistoryAnomaly.FactReading(HistoryAnomaly.Reason.VALUE_UNKNOWN, "f", "WP01", "admission", null, "defer", null, "{}")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new HistoryAnomaly.FactReading(HistoryAnomaly.Reason.VALUE_UNKNOWN, "f", "WP01", "admission", "payload.decision", "defer", row, "{}")).isInstanceOf(IllegalArgumentException.class);

    OperationalFact fact = new OperationalFact("f", "t", "WP01", "admission", Actor.NONE, null, Map.of("decision", "defer"), "{}");
    assertThat(new LineKind.Fact(fact).reports()).isEmpty();
    assertThat(new LineKind.Fact(fact, java.util.List.of(unknownValue)).reports()).containsExactly(unknownValue);
    assertThat(new LineKind.Fact(null, java.util.List.of(unknownType)).fact()).isNull();
    assertThatThrownBy(() -> new LineKind.Fact(null, java.util.List.of())).as("a row not recorded is reported").isInstanceOf(IllegalArgumentException.class);
    assertThat(new WorkPackageHistory(java.util.List.of(), java.util.List.of(unknownType)).isEmpty()).as("a work package whose only row is unknown has a history").isFalse();
  }
}
