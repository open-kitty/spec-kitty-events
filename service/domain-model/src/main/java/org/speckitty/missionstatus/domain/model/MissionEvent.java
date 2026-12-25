package org.speckitty.missionstatus.domain.model;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;

/**
 * One Mission-level row of a status log, as recorded: a row that is no work-package lane transition, annotation or operational fact (an
 * envelope row with an {@code event_type}, such as {@code MissionCreated}, {@code SpecifyCompleted}, {@code WPCreated} or
 * {@code DecisionPointOpened}, and a retrospective row). Events does not interpret it. {@code eventId}, {@code eventType} and {@code at} are
 * read from the row for ordering and addressing, each null when the row has none as text: the row's {@code event_id}; its
 * {@code event_type}, else its {@code type}, else its {@code event_name}; its {@code timestamp}, else its {@code at}. {@code row} is the whole
 * row as decoded (maps, lists, text, {@code BigInteger}, {@code Double}, {@code Boolean}, null), read only.
 */
public record MissionEvent(String eventId, String eventType, String at, Map<String, Object> row) {

  public MissionEvent {
    row = Collections.unmodifiableMap(Objects.requireNonNull(row, "row"));
  }
}
