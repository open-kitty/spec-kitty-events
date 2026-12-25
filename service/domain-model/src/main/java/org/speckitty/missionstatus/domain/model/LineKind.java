package org.speckitty.missionstatus.domain.model;

/** What one decoded physical line is. The domain never sees JSON text. */
public sealed interface LineKind {

  /** A Mission-level row (an envelope row or a retrospective row), recorded and not interpreted: it moves no work package. */
  record Mission(MissionEvent event) implements LineKind {
    public Mission {
      java.util.Objects.requireNonNull(event, "event");
    }
  }

  /**
   * An annotation row ({@code kind: annotation}) of one work package, as recorded: its {@code event_id} (a ULID), its work package, its
   * {@code at} when that is text (null otherwise: the package {@code str()}-coerces any other value), its actor and its {@code delta} object.
   * It moves no work package; a work package that has annotations but no transition is listed with no recorded state.
   */
  record Annotation(String eventId, String wpId, String at, Actor actor, java.util.Map<String, Object> delta) implements LineKind {
    public Annotation {
      java.util.Objects.requireNonNull(eventId, "eventId");
      java.util.Objects.requireNonNull(wpId, "wpId");
      java.util.Objects.requireNonNull(actor, "actor");
      delta = java.util.Collections.unmodifiableMap(java.util.Objects.requireNonNull(delta, "delta"));
    }
  }

  /** A referenced lane transition (a row with a {@code definition}, spec-kitty-events#377). It folds by continuity. */
  record Referenced(ReferencedEvent event) implements LineKind {
    public Referenced {
      java.util.Objects.requireNonNull(event, "event");
    }
  }

  /**
   * An operational-fact row ({@code kind: operational_fact}, spec-kitty-events#379), read tolerantly. It moves no lane; it is served in the
   * history only. {@code fact} is null when the row is not recorded (a {@code fact_type} this reader does not know); {@code reports} is what
   * reading it reported ({@code fact_type_unknown}, {@code value_unknown}), empty for a row this reader knows in full.
   */
  record Fact(OperationalFact fact, java.util.List<HistoryAnomaly.FactReading> reports) implements LineKind {
    public Fact {
      reports = java.util.List.copyOf(java.util.Objects.requireNonNull(reports, "reports"));
      if (fact == null && reports.isEmpty()) {
        throw new IllegalArgumentException("a fact row not recorded is reported");
      }
    }

    public Fact(OperationalFact fact) {
      this(java.util.Objects.requireNonNull(fact, "fact"), java.util.List.of());
    }
  }

  record Blank() implements LineKind {}

  record Malformed(MalformedReason reason) implements LineKind {}
}
