package org.speckitty.missionstatus.domain.model;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;

/**
 * One Mission-level row as recorded, which Events does not interpret: a stored row of a Mission's own ledger ({@code StoredMissionRow},
 * {@code {event_id, idempotency_key?, row}}, FR-006, #436), or a flat Mission-level row of a status log (an envelope row with an
 * {@code event_type}, such as {@code MissionCreated} or {@code DecisionPointOpened}, and a retrospective row), served until WP04 stops
 * merging them. {@code eventId}, {@code eventType} and {@code at} are read for ordering and addressing, each null when the row has none as
 * text: the stored {@code event_id} and the stored row's {@code event_type} and {@code at}; of a flat row its {@code event_id}, its
 * {@code event_type}, else its {@code type}, else its {@code event_name}, and its {@code timestamp}, else its {@code at}. {@code row} is the
 * whole line as decoded (maps, lists, text, {@code BigInteger}, {@code Double}, {@code Boolean}, null), read only: the stored document of a
 * stored row. {@code canonical} is the JCS form of a stored line, by which lines that share an {@code event_id} are compared (FR-025), and
 * null for a flat row.
 */
public record MissionEvent(String eventId, String eventType, String at, Map<String, Object> row, String canonical) {

  public MissionEvent {
    row = Collections.unmodifiableMap(Objects.requireNonNull(row, "row"));
  }

  /** A row with no stored form: a flat row, or a row as served. */
  public MissionEvent(String eventId, String eventType, String at, Map<String, Object> row) {
    this(eventId, eventType, at, row, null);
  }
}
