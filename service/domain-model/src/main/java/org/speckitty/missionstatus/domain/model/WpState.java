package org.speckitty.missionstatus.domain.model;

import java.util.Objects;

/**
 * The recorded state of one work package: the open state its last applied lane row entered, as written, with that row's
 * {@code definition}, {@code at} and {@code event_id}. A row's {@code force} is recorded in its history and does not change what the record
 * holds, so it is not counted here. A work package known only
 * from annotations holds no state: {@code state}, {@code definition}, {@code lastTransitionAt} and {@code lastEventId} are null.
 */
public record WpState(String state, DefinitionRef definition, String lastTransitionAt, String lastEventId) {

  public WpState {
    if ((state == null) != (definition == null) || (state == null) != (lastEventId == null)) {
      throw new IllegalArgumentException("a state is held with the definition and the event id of the row that entered it, or none is");
    }
  }

  /** A work package with annotations and no applied lane row. */
  public static WpState annotationsOnly() {
    return new WpState(null, null, null, null);
  }

  /** The state a row entered. */
  public static WpState of(String state, DefinitionRef definition, String lastTransitionAt, String lastEventId) {
    return new WpState(Objects.requireNonNull(state, "state"), Objects.requireNonNull(definition, "definition"), lastTransitionAt, Objects.requireNonNull(lastEventId, "lastEventId"));
  }

  /** Whether a lane row is applied for it: a work package known only from annotations has none. */
  public boolean hasTransition() {
    return state != null;
  }
}
