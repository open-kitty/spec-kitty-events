package org.speckitty.missionstatus.domain.fold;

import java.util.List;
import java.util.Objects;

/**
 * What the fold reports and never refuses (F2, F3, F12, F13): the reason, the {@code event_id} of the rows concerned, every {@code seq} of
 * the lines concerned (all the lines of a duplicate identity), and, where the reason has them, the work package ({@code wpId}, null when
 * the lines name several), the state held ({@code discontinuous}), and the dotted path and the value as written ({@code value_unknown}).
 * Each is reported once.
 */
public record FoldAnomaly(Reason reason, String eventId, List<Long> seqs, String wpId, String stateHeld, String path, String value) {

  /** {@code FoldAnomalyReason}: open in the contract (a reader shows a reason it does not know), each named by its wire value. */
  public enum Reason {
    /** F2: lines share an {@code event_id} and are not JCS-equal: a conflicting identity, none of which folds. */
    DUPLICATE_EVENT_ID_DISAGREES("duplicate_event_id_disagrees"),
    /** F3: a transition whose {@code from_lane} is not the state held. */
    DISCONTINUOUS("discontinuous"),
    /** F12: a fact's {@code lane_event_id} names no transition of its work package earlier in record order. */
    LANE_EVENT_ID_UNKNOWN("lane_event_id_unknown"),
    /** F12: a progression outcome {@code taken} that names no {@code lane_event_id}. */
    TAKEN_WITHOUT_LANE_EVENT_ID("taken_without_lane_event_id"),
    /** F12: a progression outcome {@code refused} that names a {@code lane_event_id}. */
    REFUSED_WITH_LANE_EVENT_ID("refused_with_lane_event_id"),
    /** F12: a fact shares its {@code event_id} with a transition (a conflicting identity, F2, reported with this too). */
    EVENT_ID_SHARED_WITH_LANE_ROW("event_id_shared_with_lane_row"),
    /** F13: a fact of a {@code fact_type} this reader does not know, served as written. */
    FACT_TYPE_UNKNOWN("fact_type_unknown"),
    /** F13: a closed value of a fact this reader does not know, served as written. */
    VALUE_UNKNOWN("value_unknown");

    private final String wire;

    Reason(String wire) {
      this.wire = wire;
    }

    public String wire() {
      return wire;
    }
  }

  public FoldAnomaly {
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(eventId, "eventId");
    seqs = List.copyOf(seqs);
    if (seqs.isEmpty()) throw new IllegalArgumentException("an anomaly names the lines it is about");
  }
}
