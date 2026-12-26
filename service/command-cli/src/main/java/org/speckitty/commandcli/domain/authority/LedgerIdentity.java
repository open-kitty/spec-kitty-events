package org.speckitty.commandcli.domain.authority;

import java.util.List;
import org.speckitty.missionstatus.domain.model.MissionLedgerLine;

/**
 * Whether a ledger is the named Mission's, from its own rows (spec-kitty-events#404, Operator ruling of 25 December 2026, "From the
 * rows"). The ledger is found by the Mission's id (spec-kitty-events#418) and every row the service writes names that id, so a ledger
 * holding a row of another Mission was not written through this service: the check stays as a guard of the record's integrity. A row
 * without a {@code mission_id} (a blank or unreadable line) has nothing to contradict, and so has an empty or absent ledger. Nothing
 * outside the ledger ({@code meta.json}, a directory name) is consulted.
 */
public final class LedgerIdentity {

  /** The refusal detail; it names no host path and echoes no value. */
  public static final String DETAIL = "The Mission's status event log holds rows of another Mission.";

  /** The refusal detail for the Mission's own ledger of Mission-level rows (spec-kitty-events#402). */
  public static final String MISSION_LEDGER_DETAIL = "The Mission's ledger holds rows of another Mission.";

  private LedgerIdentity() {}

  /** True when a stored work-package row of {@code lines} carries a {@code mission_id} other than {@code missionId}. */
  public static boolean holdsAnotherMission(List<LogLine> lines, String missionId) {
    for (LogLine line : lines) {
      if (line instanceof LogLine.Stored stored
          && stored.row().get("mission_id") instanceof String recorded
          && !recorded.equals(missionId)) {
        return true;
      }
    }
    return false;
  }

  /**
   * As {@link #holdsAnotherMission}, for a Mission's own ledger (spec-kitty-events#402): a Mission-level row names its Mission in its
   * {@code payload}'s {@code mission_id}, by the rule both services apply to the ledger ({@link MissionLedgerLine}).
   */
  public static boolean holdsAnotherMissionLevel(List<LogLine> lines, String missionId) {
    for (LogLine line : lines) {
      if (line instanceof LogLine.Value value && MissionLedgerLine.of(value.row(), missionId) == MissionLedgerLine.Verdict.OTHER_MISSION) {
        return true;
      }
    }
    return false;
  }
}
