package org.speckitty.missionstatus.domain.model;

import java.util.Map;

/**
 * The one rule both services apply to a line of a Mission's own ledger, {@code <storage>/<mission_id>/mission.events.jsonl}
 * (spec-kitty-events#402, #436): which line is a row of the ledger (the position it holds is the one fold's, {@code LedgerFold.mission}). The
 * write service applies it to the
 * ledger it appends to and the read service to the ledger it serves, so a line one refuses the other refuses too, and a line one counts
 * the other serves.
 *
 * <p>A line is a {@link Verdict#ROW row} of the Mission's ledger when it is a stored Mission-level row (FR-006): a {@code StoredMissionRow}
 * {@code {event_id, idempotency_key?, sent_at, activation_id?, row}} ({@code LineDecoder.mission}, F0), whose {@code row} has an {@code event_type} of the Mission-level types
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
}
