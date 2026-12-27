package org.speckitty.missionstatus.domain.fold;

import java.util.Map;
import java.util.Objects;

/**
 * F4: the applied transition a projection names, its members as written: the work package, the stored {@code event_id}, the {@code seq} of
 * its first line, {@code at}, the full {@code actor} (a text or the record), {@code force}, {@code reason}, {@code reason_source},
 * {@code review_ref}, {@code execution_mode}, {@code authority} (null when the row has none) and {@code definition}.
 */
public record LastTransition(
    String wpId,
    String eventId,
    long seq,
    String at,
    Object actor,
    boolean force,
    String reason,
    String reasonSource,
    String reviewRef,
    String executionMode,
    Map<String, Object> authority,
    Map<String, Object> definition) {

  public LastTransition {
    Objects.requireNonNull(wpId, "wpId");
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(actor, "actor");
    Objects.requireNonNull(definition, "definition");
  }
}
