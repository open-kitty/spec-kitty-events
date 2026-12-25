package org.speckitty.missionstatus.domain.readmodel.reducer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.speckitty.missionstatus.domain.model.CodePoints;
import org.speckitty.missionstatus.domain.model.HistoryAnomaly;
import org.speckitty.missionstatus.domain.model.PyText;
import org.speckitty.missionstatus.domain.model.ReferencedEvent;
import org.speckitty.missionstatus.domain.model.WpState;

/**
 * The record-level continuity fold ({@code spec_kitty_events.diary}: {@code _dedup_referenced} and {@code _fold_continuity}). Every lane row
 * carries a {@code definition}; each folds by continuity only: it applies when its {@code from} names the state held (null for none), and is
 * otherwise reported, never applied. No force, seed or approval rule runs, and no state name is read as a lane.
 */
final class ReferencedFold {

  /** {@code _canonical_key}: the order that picks the canonical-minimum of a group of rows sharing an id. */
  static final Comparator<ReferencedEvent> CANONICAL_ORDER = Comparator.comparing((ReferencedEvent row) -> row.detail().canonicalKey(), CodePoints::compare);

  /** The rows the record keeps, in group order, and the disagreeing duplicates it reported (ordered by id, then content). */
  record Dedup(List<ReferencedEvent> unique, List<HistoryAnomaly> anomalies) {}

  private ReferencedFold() {}

  /**
   * {@code _dedup_referenced}: a group of rows sharing an {@code event_id} keeps its canonical-minimum row whatever the input order; each row
   * whose content differs is reported once.
   */
  static Dedup dedup(List<ReferencedEvent> rows) {
    Map<String, List<ReferencedEvent>> groups = new LinkedHashMap<>();
    for (ReferencedEvent row : rows) {
      groups.computeIfAbsent(row.eventId(), id -> new ArrayList<>()).add(row);
    }
    List<ReferencedEvent> unique = new ArrayList<>();
    List<Reported> reported = new ArrayList<>();
    for (List<ReferencedEvent> group : groups.values()) {
      List<ReferencedEvent> sorted = new ArrayList<>(group);
      sorted.sort(CANONICAL_ORDER);
      ReferencedEvent kept = sorted.getFirst();
      unique.add(kept);
      Set<String> seen = new HashSet<>();
      seen.add(kept.detail().canonicalKey());
      for (ReferencedEvent row : sorted) {
        if (seen.add(row.detail().canonicalKey())) {
          reported.add(new Reported(PyText.jsonQuote(row.eventId()), row.detail().canonicalKey(), anomaly(row, null, HistoryAnomaly.Reason.DUPLICATE_EVENT_ID_DISAGREES)));
        }
      }
    }
    reported.sort(Comparator.comparing(Reported::group, CodePoints::compare).thenComparing(Reported::content, CodePoints::compare));
    return new Dedup(unique, reported.stream().map(Reported::anomaly).toList());
  }

  private record Reported(String group, String content, HistoryAnomaly anomaly) {}

  /**
   * {@code _fold_continuity}: in the given order, a row applies when its {@code from} names the state the record holds for its work package
   * (null standing for none); otherwise it is reported as {@code discontinuous} with the state in force. A change of definition is recorded
   * as it is.
   */
  static void fold(List<ReferencedEvent> ordered, Map<String, WpState> states, List<HistoryAnomaly> anomalies) {
    for (ReferencedEvent row : ordered) {
      WpState current = states.get(row.wpId());
      String held = current == null ? null : current.state();
      if (Objects.equals(held, row.fromState())) {
        states.put(row.wpId(), WpState.of(row.toState(), row.definition(), row.at(), row.eventId()));
      } else {
        anomalies.add(anomaly(row, held, HistoryAnomaly.Reason.DISCONTINUOUS));
      }
    }
  }

  private static HistoryAnomaly anomaly(ReferencedEvent row, String stateInForce, HistoryAnomaly.Reason reason) {
    return new HistoryAnomaly.Transition(reason, row.eventId(), row.wpId(), row.fromState(), row.toState(), stateInForce);
  }
}
