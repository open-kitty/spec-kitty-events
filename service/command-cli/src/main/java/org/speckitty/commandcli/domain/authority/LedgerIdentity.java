package org.speckitty.commandcli.domain.authority;

import java.util.List;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * Whether a ledger is the named Mission's, from its own rows (spec-kitty-events#404, Operator ruling of 25 December 2026, "From the
 * rows"). The ledger is found by the Mission's id (spec-kitty-events#418) and every row the service writes names that id, so a ledger
 * holding a row of another Mission was not written through this service: the check stays as a guard of the record's integrity. Both ledgers
 * hold stored rows ({@code {event_id, idempotency_key?, sent_at, activation_id?, row}}, FR-006) whose {@code row} names its Mission in {@code mission_id}; the rule is
 * the one the read service's fold applies ({@code LedgerFold.mission}). A line that is no stored row has nothing to contradict, and so has an
 * empty or absent ledger. Nothing outside the ledger ({@code meta.json}, a directory name) is consulted.
 */
public final class LedgerIdentity {

  /** The refusal detail; it names no host path and echoes no value. */
  public static final String DETAIL = "The Mission's status event log holds rows of another Mission.";

  /** The refusal detail for the Mission's own ledger of Mission-level rows (spec-kitty-events#402). */
  public static final String MISSION_LEDGER_DETAIL = "The Mission's ledger holds rows of another Mission.";

  private LedgerIdentity() {}

  /** True when a stored row of {@code lines} carries a text {@code mission_id} other than {@code missionId}. */
  public static boolean holdsAnotherMission(List<StoredLine> lines, String missionId) {
    for (StoredLine line : lines) {
      if (line instanceof StoredLine.Stored stored
          && stored.row().get("mission_id") instanceof String recorded
          && !recorded.equals(missionId)) {
        return true;
      }
    }
    return false;
  }

  /** As {@link #holdsAnotherMission}, for a Mission's own ledger (spec-kitty-events#402): the same rule, one per ledger for its detail. */
  public static boolean holdsAnotherMissionLevel(List<StoredLine> lines, String missionId) {
    return holdsAnotherMission(lines, missionId);
  }
}
