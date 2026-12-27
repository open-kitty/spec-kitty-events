package org.speckitty.missionstatus.domain.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The one rule both services apply to a line of a Mission's own ledger, {@code <storage>/<mission_id>/mission.events.jsonl}
 * (spec-kitty-events#402, #436): which line is a row of the ledger, and the position the ledger holds. The write service applies it to the
 * ledger it appends to and the read service to the ledger it serves, so a line one refuses the other refuses too, and a line one counts
 * the other serves.
 *
 * <p>A line is a {@link Verdict#ROW row} of the Mission's ledger when it is a stored Mission-level row (FR-006): a {@code StoredMissionRow}
 * {@code {event_id, idempotency_key?, row}}, whose {@code row} has an {@code event_type} of the Mission-level types
 * ({@link MissionPosition#LEDGER_TYPES}), names the Mission in a text {@code mission_id} and, for a row that moves the position, has a move
 * that can be read ({@link MissionPosition#of}). A row naming another Mission is {@link Verdict#OTHER_MISSION}: the ledger is not this
 * Mission's. Anything else, a flat row of an earlier release, a work-package row and a row of any other {@code event_type} included, is
 * {@link Verdict#NOT_A_ROW}. The rule checks what both services need to read the ledger; the write service validates each row against
 * the contract's {@code MissionRow} before it stores it, so a row it wrote is always a row here.
 */
public final class MissionLedgerLine {

  /** What a line of a Mission's ledger is. */
  public enum Verdict {
    /** A Mission-level row of the Mission. */
    ROW,
    /** A Mission-level row naming another Mission. */
    OTHER_MISSION,
    /** No Mission-level row. */
    NOT_A_ROW
  }

  /**
   * One stored row of the ledger: its {@code event_id}, its {@code row} and the JCS form of the whole stored line, by which two lines that
   * share an {@code event_id} are the same row or a conflicting identity (FR-016, FR-025).
   */
  public record Stored(String eventId, Map<String, Object> row, byte[] canonical) {
    public Stored {
      Objects.requireNonNull(eventId, "eventId");
      row = Collections.unmodifiableMap(Objects.requireNonNull(row, "row"));
      canonical = canonical.clone();
    }

    @Override
    public byte[] canonical() {
      return canonical.clone();
    }
  }

  private MissionLedgerLine() {}

  /**
   * The verdict on the stored row {@code row} (the {@code row} member of a stored line whose {@code event_id} the line reader has read) of
   * the ledger of the Mission {@code missionId}.
   */
  public static Verdict of(Map<String, Object> row, String missionId) {
    if (row == null
        || !(row.get("event_type") instanceof String type)
        || !MissionPosition.LEDGER_TYPES.contains(type)
        || !(row.get("mission_id") instanceof String recorded)) {
      return Verdict.NOT_A_ROW;
    }
    if (!recorded.equals(missionId)) {
      return Verdict.OTHER_MISSION;
    }
    try {
      MissionPosition.of(null, row);
    } catch (IllegalArgumentException unreadable) {
      return Verdict.NOT_A_ROW;
    }
    return Verdict.ROW;
  }

  /**
   * The verdict on a stored line given as its plain document {@code {event_id, idempotency_key?, row}}: a document without a text
   * {@code event_id} and an object {@code row}, a flat row included, is {@link Verdict#NOT_A_ROW}.
   */
  public static Verdict ofDocument(Object document, String missionId) {
    if (!(document instanceof Map<?, ?> stored) || !(stored.get("event_id") instanceof String eventId) || eventId.isEmpty()
        || !(stored.get("row") instanceof Map<?, ?> row)) {
      return Verdict.NOT_A_ROW;
    }
    @SuppressWarnings("unchecked")
    Map<String, Object> typed = (Map<String, Object>) row;
    return of(typed, missionId);
  }

  /**
   * The position the ledger holds: the position the last moving row records, in record order, ascending {@code event_id} (FR-020), never by
   * line position. Lines that share an {@code event_id} and are JCS-equal are one row; lines that share one and differ are a conflicting
   * identity, and none of them moves the position (FR-016). Every row must be a {@link Verdict#ROW row} of the Mission; the result is the
   * same for every order of the same lines.
   */
  public static Optional<MissionPosition> held(Iterable<Stored> rows) {
    TreeMap<String, List<Stored>> byId = new TreeMap<>();
    for (Stored stored : rows) {
      byId.computeIfAbsent(stored.eventId(), id -> new ArrayList<>()).add(stored);
    }
    Optional<MissionPosition> held = Optional.empty();
    for (Map.Entry<String, List<Stored>> group : byId.entrySet()) {
      Stored first = group.getValue().getFirst();
      if (!group.getValue().stream().allMatch(other -> Arrays.equals(first.canonical(), other.canonical()))) continue;
      Optional<MissionPosition> moved = MissionPosition.of(first.eventId(), first.row());
      if (moved.isPresent()) held = moved;
    }
    return held;
  }
}
