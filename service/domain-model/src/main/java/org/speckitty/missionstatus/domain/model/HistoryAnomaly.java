package org.speckitty.missionstatus.domain.model;

import java.util.Map;
import java.util.Objects;

/**
 * What the record could not keep consistent, or what reading a fact row reported, with why (the package's {@code State.anomalies},
 * spec-kitty-events#377 and #379). Reported, never refused: Events records and does not adjudicate (open-kitty/wayfinder ADR-0008 §3,
 * proposed).
 */
public sealed interface HistoryAnomaly {

  /** The closed set of reasons, by their wire names. */
  enum Reason {
    DISCONTINUOUS("discontinuous"),
    DUPLICATE_EVENT_ID_DISAGREES("duplicate_event_id_disagrees"),
    LANE_EVENT_ID_UNKNOWN("lane_event_id_unknown"),
    TAKEN_WITHOUT_LANE_EVENT_ID("taken_without_lane_event_id"),
    REFUSED_WITH_LANE_EVENT_ID("refused_with_lane_event_id"),
    EVENT_ID_SHARED_WITH_LANE_ROW("event_id_shared_with_lane_row"),
    FACT_TYPE_UNKNOWN("fact_type_unknown"),
    VALUE_UNKNOWN("value_unknown");

    private final String wire;

    Reason(String wire) {
      this.wire = wire;
    }

    public String wire() {
      return wire;
    }
  }

  Reason reason();

  String wpId();

  /**
   * A lane row not applied ({@code discontinuous}: its {@code fromState} is not the state in force, null for none) or a disagreeing duplicate
   * not kept ({@code duplicate_event_id_disagrees}, {@code stateInForce} null). The names are as written.
   */
  record Transition(Reason reason, String eventId, String wpId, String fromState, String toState, String stateInForce) implements HistoryAnomaly {
    public Transition {
      Objects.requireNonNull(reason, "reason");
      Objects.requireNonNull(eventId, "eventId");
      Objects.requireNonNull(wpId, "wpId");
      Objects.requireNonNull(toState, "toState");
    }
  }

  /**
   * An operational fact the record cannot keep consistent. {@code fact} is the fact reported: the kept one, or for
   * {@code duplicate_event_id_disagrees} the row that was not kept, as written.
   */
  record Fact(Reason reason, OperationalFact fact) implements HistoryAnomaly {
    public Fact {
      Objects.requireNonNull(reason, "reason");
      Objects.requireNonNull(fact, "fact");
    }

    @Override
    public String wpId() {
      return fact.wpId();
    }
  }

  /**
   * What tolerant reading of an operational-fact row reported ({@code operational_fact.read_fact}, the Operator's decision of 24 December
   * 2026): {@code fact_type_unknown}, a {@code fact_type} this reader does not know, whose row is not recorded ({@code row} is the row as
   * written; {@code path} and {@code value} are null); or {@code value_unknown}, a value of a closed member this reader does not know, whose
   * fact is recorded with the value as written ({@code path} is its dotted path, such as {@code payload.decision}, and {@code value} the
   * value, a non-empty text; {@code row} is null). {@code canonicalKey} is {@code json.dumps(report, sort_keys=True)} of the package's
   * report, by which reports are deduplicated and, after the {@code eventId}, ordered.
   */
  record FactReading(
      Reason reason, String eventId, String wpId, String factType, String path, String value, Map<String, Object> row, String canonicalKey)
      implements HistoryAnomaly {
    public FactReading {
      Objects.requireNonNull(reason, "reason");
      Objects.requireNonNull(eventId, "eventId");
      Objects.requireNonNull(wpId, "wpId");
      Objects.requireNonNull(factType, "factType");
      Objects.requireNonNull(canonicalKey, "canonicalKey");
      if (reason != Reason.FACT_TYPE_UNKNOWN && reason != Reason.VALUE_UNKNOWN) {
        throw new IllegalArgumentException("not a reading reason: " + reason);
      }
      if ((reason == Reason.FACT_TYPE_UNKNOWN) != (row != null) || (reason == Reason.VALUE_UNKNOWN) != (path != null && value != null)) {
        throw new IllegalArgumentException("fact_type_unknown carries its row, value_unknown its path");
      }
    }
  }
}
