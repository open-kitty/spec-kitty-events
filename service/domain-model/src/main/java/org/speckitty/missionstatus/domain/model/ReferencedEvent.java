package org.speckitty.missionstatus.domain.model;

import java.util.Objects;

/**
 * One referenced lane transition (spec-kitty-events#377): a row that carries a {@code definition}. Its state names are open, kept as
 * written (any non-empty text without whitespace or control characters); {@code fromState} is null when the row starts from no state
 * held. It folds by record-level continuity only. {@code at} is text and is compared as text.
 */
public record ReferencedEvent(
    String eventId,
    String at,
    String wpId,
    String fromState,
    String toState,
    DefinitionRef definition,
    boolean force,
    String reason,
    Actor actor,
    TransitionDetail detail) {

  public ReferencedEvent {
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(wpId, "wpId");
    Objects.requireNonNull(toState, "toState");
    Objects.requireNonNull(definition, "definition");
    Objects.requireNonNull(actor, "actor");
    Objects.requireNonNull(detail, "detail");
  }
}
