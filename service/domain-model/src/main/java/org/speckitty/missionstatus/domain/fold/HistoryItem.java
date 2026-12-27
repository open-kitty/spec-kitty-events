package org.speckitty.missionstatus.domain.fold;

import java.util.Map;
import java.util.Objects;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * One line of a ledger as history serves it (FR-021, FR-022): its {@code seq} and the stored row as written ({@code event_id},
 * {@code idempotency_key} when present, {@code row}), unredacted. Every terminated non-blank line is one, duplicates included.
 */
public record HistoryItem(long seq, StoredLine.Stored stored) {

  public HistoryItem {
    Objects.requireNonNull(stored, "stored");
  }

  public String eventId() {
    return stored.eventId();
  }

  public Map<String, Object> row() {
    return stored.row();
  }

  /** The order history serves items in: {@code event_id}, then {@code seq} (FR-021). */
  public static int compare(HistoryItem left, HistoryItem right) {
    int byId = left.eventId().compareTo(right.eventId());
    return byId != 0 ? byId : Long.compare(left.seq(), right.seq());
  }
}
