package org.speckitty.missionstatus.domain.model;

import java.util.Map;
import java.util.Objects;

/** One record of a work package's history (spec-kitty-events#380): a lane transition or an operational fact, as the log keeps it. */
public sealed interface HistoryRecord {

  String eventId();

  String at();

  /**
   * A lane transition the record keeps (after deduplication), applied or not. {@code fromState} and {@code toState} are the row's open state
   * names as written; {@code fromState} is null when the row starts from no state held. {@code definition} is the row's own. {@code
   * reviewVerdict} and {@code policyMetadata} are the row's own ({@link TransitionDetail}), and so are {@code evidence}, {@code reviewRef},
   * {@code reviewResult} and {@code executionMode}, served as written (spec-kitty-events#411).
   */
  record Transition(
      String eventId,
      String at,
      String fromState,
      String toState,
      DefinitionRef definition,
      Actor actor,
      boolean force,
      String reason,
      String reviewVerdict,
      Map<String, Object> policyMetadata,
      Map<String, Object> evidence,
      String reviewRef,
      Map<String, Object> reviewResult,
      String executionMode)
      implements HistoryRecord {

    public Transition {
      Objects.requireNonNull(eventId, "eventId");
      Objects.requireNonNull(at, "at");
      Objects.requireNonNull(toState, "toState");
      Objects.requireNonNull(definition, "definition");
      Objects.requireNonNull(actor, "actor");
    }

    /** The record of a referenced row. */
    public static Transition of(ReferencedEvent event) {
      return new Transition(
          event.eventId(),
          event.at(),
          event.fromState(),
          event.toState(),
          event.definition(),
          event.actor(),
          event.force(),
          event.reason(),
          event.detail().reviewVerdict(),
          event.detail().policyMetadata(),
          event.detail().evidence(),
          event.detail().reviewRef(),
          event.detail().reviewResult(),
          event.detail().executionMode());
    }
  }

  /** An operational fact the record keeps. */
  record Fact(OperationalFact fact) implements HistoryRecord {

    public Fact {
      Objects.requireNonNull(fact, "fact");
    }

    @Override
    public String eventId() {
      return fact.eventId();
    }

    @Override
    public String at() {
      return fact.at();
    }
  }
}
