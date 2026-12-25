package org.speckitty.missionstatus.domain.readmodel.reducer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.speckitty.missionstatus.domain.model.CodePoints;
import org.speckitty.missionstatus.domain.model.HistoryAnomaly;
import org.speckitty.missionstatus.domain.model.OperationalFact;

/**
 * {@code diary._fold_facts} (spec-kitty-events#379): operational facts are recorded, in {@code (at, event_id)} order, and what is
 * inconsistent is reported, never refused. Rows sharing an {@code event_id} that agree are one fact; rows that disagree keep the
 * canonical-minimum row and report each other one. Reported: a {@code payload.lane_event_id} that names no lane row of the log, a
 * {@code taken} progression that names none, a {@code refused} one that names one, and a fact sharing its {@code event_id} with a lane row.
 * Nothing else is judged; facts move no lane and no marker.
 */
final class FactFold {

  /** The facts kept, in record order, and the anomalies in the package's order. */
  record Folded(List<OperationalFact> kept, List<HistoryAnomaly> anomalies) {}

  private static final Comparator<OperationalFact> RECORD_ORDER =
      Comparator.comparing(OperationalFact::at, CodePoints::compare).thenComparing(OperationalFact::eventId, CodePoints::compare);
  private static final String PROGRESSION = "progression_outcome";

  private FactFold() {}

  /**
   * What tolerant reading of the fact rows reported ({@code fact_type_unknown}, {@code value_unknown}), as {@code reduce_parsed} orders it:
   * a report made twice (a row read twice) once, ordered by {@code event_id} and then by its canonical JSON.
   */
  static List<HistoryAnomaly.FactReading> readingOrder(List<HistoryAnomaly.FactReading> readings) {
    Map<String, HistoryAnomaly.FactReading> unique = new java.util.LinkedHashMap<>();
    readings.forEach(reading -> unique.putIfAbsent(reading.canonicalKey(), reading));
    List<HistoryAnomaly.FactReading> ordered = new ArrayList<>(unique.values());
    ordered.sort(
        Comparator.comparing(HistoryAnomaly.FactReading::eventId, CodePoints::compare)
            .thenComparing(HistoryAnomaly.FactReading::canonicalKey, CodePoints::compare));
    return List.copyOf(ordered);
  }

  static Folded fold(List<OperationalFact> facts, Set<String> laneEventIds) {
    Map<String, List<OperationalFact>> groups = new TreeMap<>(CodePoints::compare);
    for (OperationalFact fact : facts) {
      groups.computeIfAbsent(fact.eventId(), id -> new ArrayList<>()).add(fact);
    }
    List<OperationalFact> kept = new ArrayList<>();
    List<HistoryAnomaly> anomalies = new ArrayList<>();
    for (List<OperationalFact> group : groups.values()) {
      List<OperationalFact> rows = new ArrayList<>(group);
      rows.sort(Comparator.comparing(OperationalFact::canonicalKey, CodePoints::compare));
      kept.add(rows.getFirst());
      Set<String> seen = new HashSet<>();
      for (OperationalFact row : rows) {
        if (seen.add(row.canonicalKey()) && row != rows.getFirst()) {
          anomalies.add(new HistoryAnomaly.Fact(HistoryAnomaly.Reason.DUPLICATE_EVENT_ID_DISAGREES, row));
        }
      }
    }
    kept.sort(RECORD_ORDER);
    for (OperationalFact fact : kept) {
      String laneEventId = fact.laneEventId();
      if (laneEventIds.contains(fact.eventId())) {
        anomalies.add(new HistoryAnomaly.Fact(HistoryAnomaly.Reason.EVENT_ID_SHARED_WITH_LANE_ROW, fact));
      }
      if (fact.factType().equals(PROGRESSION)) {
        Object result = fact.payload().get("result");
        if ("taken".equals(result) && laneEventId == null) {
          anomalies.add(new HistoryAnomaly.Fact(HistoryAnomaly.Reason.TAKEN_WITHOUT_LANE_EVENT_ID, fact));
        }
        if ("refused".equals(result) && laneEventId != null) {
          anomalies.add(new HistoryAnomaly.Fact(HistoryAnomaly.Reason.REFUSED_WITH_LANE_EVENT_ID, fact));
        }
      }
      if (laneEventId != null && !laneEventIds.contains(laneEventId)) {
        anomalies.add(new HistoryAnomaly.Fact(HistoryAnomaly.Reason.LANE_EVENT_ID_UNKNOWN, fact));
      }
    }
    return new Folded(List.copyOf(kept), List.copyOf(anomalies));
  }
}
