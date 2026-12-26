package org.speckitty.missionstatus.domain.model;

import java.util.Map;

/**
 * The one rule both services apply to a line of a Mission's own ledger, {@code <storage>/<mission_id>/mission.events.jsonl}
 * (spec-kitty-events#402): which parsed line is a row of the ledger. The write service applies it to the ledger it appends to and the read
 * service to the ledger it serves, so a line one refuses the other refuses too, and a line one counts the other serves.
 *
 * <p>A line is a {@link Verdict#ROW row} of the Mission's ledger when it is a JSON object with a text {@code event_id}, whose
 * {@code event_type} is one of the seven Mission-level types ({@link MissionPosition#LEDGER_TYPES}), whose {@code payload} is an object
 * naming the Mission in a text {@code mission_id}, and, for a row that moves the position, whose move can be read
 * ({@link MissionPosition#of}). A row naming another Mission is {@link Verdict#OTHER_MISSION}: the ledger is not this Mission's. Anything
 * else, an empty object, a row of any other {@code event_type} and a value that is no object included, is {@link Verdict#NOT_A_ROW}. The
 * rule checks what both services need to read the ledger; the write service checks each row's whole persisted form before it appends it,
 * so a row it wrote is always a row here.
 */
public final class MissionLedgerLine {

  /** What a parsed line of a Mission's ledger is. */
  public enum Verdict {
    /** A Mission-level row of the Mission. */
    ROW,
    /** A Mission-level row naming another Mission. */
    OTHER_MISSION,
    /** No Mission-level row. */
    NOT_A_ROW
  }

  private MissionLedgerLine() {}

  /** The verdict on one parsed line {@code document} of the ledger of the Mission {@code missionId}. */
  public static Verdict of(Object document, String missionId) {
    if (!(document instanceof Map<?, ?> row)
        || !(row.get("event_id") instanceof String eventId)
        || eventId.isEmpty()
        || !(row.get("event_type") instanceof String type)
        || !MissionPosition.LEDGER_TYPES.contains(type)
        || !(row.get("payload") instanceof Map<?, ?> payload)
        || !(payload.get("mission_id") instanceof String recorded)) {
      return Verdict.NOT_A_ROW;
    }
    if (!recorded.equals(missionId)) {
      return Verdict.OTHER_MISSION;
    }
    @SuppressWarnings("unchecked")
    Map<String, Object> typed = (Map<String, Object>) row;
    try {
      MissionPosition.of(typed);
    } catch (IllegalArgumentException unreadable) {
      return Verdict.NOT_A_ROW;
    }
    return Verdict.ROW;
  }
}
