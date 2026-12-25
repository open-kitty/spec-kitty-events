package org.speckitty.commandcli.domain.authority;

import java.util.List;

/**
 * Whether a ledger is the named Mission's, from its own rows (spec-kitty-events#404, Operator ruling of 25 December 2026, "From the
 * rows"): a row that carries a {@code mission_id} names its Mission, and a ledger holding a row of another Mission is not this one's. A
 * row without a {@code mission_id} (a Mission-level envelope row, a blank or unreadable line) has nothing to contradict, and so has an
 * empty or absent ledger. Nothing outside the ledger ({@code meta.json}, a directory name) is consulted.
 */
public final class LedgerIdentity {

  /** The refusal detail; it names no host path and echoes no value. */
  public static final String DETAIL = "The status event log at the Mission directory holds rows of another Mission.";

  private LedgerIdentity() {}

  /** True when a row of {@code lines} carries a {@code mission_id} other than {@code missionId}. */
  public static boolean holdsAnotherMission(List<LogLine> lines, String missionId) {
    for (LogLine line : lines) {
      if (line instanceof LogLine.Value value
          && value.row().get("mission_id") instanceof String recorded
          && !recorded.equals(missionId)) {
        return true;
      }
    }
    return false;
  }
}
