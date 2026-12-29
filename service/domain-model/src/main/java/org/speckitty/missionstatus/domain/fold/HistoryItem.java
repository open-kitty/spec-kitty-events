package org.speckitty.missionstatus.domain.fold;

import java.util.Map;
import java.util.Objects;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * One record of a ledger as history serves it (FR-021, FR-022): the stored row as written ({@code event_id}, {@code idempotency_key}
 * and {@code activation_id} when present, {@code sent_at}, {@code row}), unredacted. Lines sharing an {@code event_id} that are JCS-equal are one record; lines
 * sharing one that differ are a conflicting identity, served as no record and reported by its {@code event_id} (Q-4).
 */
public record HistoryItem(StoredLine.Stored stored) {

  public HistoryItem {
    Objects.requireNonNull(stored, "stored");
  }

  public String eventId() {
    return stored.eventId();
  }

  public Map<String, Object> row() {
    return stored.row();
  }

  /** Record order: {@code event_id} (FR-020); the ids of served records are unique. */
  public static int compare(HistoryItem left, HistoryItem right) {
    return left.eventId().compareTo(right.eventId());
  }
}
