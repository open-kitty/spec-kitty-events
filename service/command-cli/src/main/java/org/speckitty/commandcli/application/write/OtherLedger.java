package org.speckitty.commandcli.application.write;

import java.util.Arrays;
import java.util.List;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.application.write.port.RowCodec;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.commandcli.domain.authority.LedgerIdentity;
import org.speckitty.commandcli.domain.authority.LogLine;

/**
 * The identity check of a Mission's other ledger (spec-kitty-events#402, Operator ruling of 26 December 2026, "Write routes too"): before a
 * write or a repair of either ledger, a row of another Mission in the Mission's other ledger makes the Mission unknown
 * ({@code MISSION_NOT_FOUND}), as the read service answers for a foreign row in either ledger. The ledger's own rows are checked under its
 * lock by the caller, and the other ledger before that ledger is locked or read, so a torn tail of it does not hide the row.
 *
 * <p>The other ledger is read without its lock: the service never writes a row of another Mission, so such a row can only be there from a
 * writer outside it, and the check guards the record's integrity rather than a race. Its complete lines are judged (an unterminated last
 * line is not yet written), each by the rule of its ledger: a status-ledger row names its Mission in its {@code mission_id}
 * ({@link LedgerIdentity#holdsAnotherMission}), a Mission-level row in its {@code payload}'s ({@link LedgerIdentity#holdsAnotherMissionLevel}).
 * An absent other ledger, and one that cannot be read or decoded, has no row to contradict: its fault is its own, reported by its own
 * routes, and does not refuse a write of the other ledger.
 */
public final class OtherLedger {

  private OtherLedger() {}

  /**
   * The refusal detail when the other ledger of {@code mission}'s Mission holds a row of another Mission, naming that ledger as its own
   * identity refusal does ({@link LedgerIdentity#DETAIL}, {@link LedgerIdentity#MISSION_LEDGER_DETAIL}); null when it holds none.
   */
  public static String anotherMissionDetail(StatusLog statusLog, RowCodec codec, MissionRef mission) {
    MissionRef.Ledger other = mission.ledger() == MissionRef.Ledger.STATUS ? MissionRef.Ledger.MISSION : MissionRef.Ledger.STATUS;
    List<LogLine> lines;
    try {
      lines = codec.decode(completeLines(statusLog.storedBytesOf(new MissionRef(mission.missionId(), other)))).values();
    } catch (RuntimeException unreadable) {
      return null;
    }
    if (other == MissionRef.Ledger.STATUS) {
      return LedgerIdentity.holdsAnotherMission(lines, mission.missionId()) ? LedgerIdentity.DETAIL : null;
    }
    return LedgerIdentity.holdsAnotherMissionLevel(lines, mission.missionId()) ? LedgerIdentity.MISSION_LEDGER_DETAIL : null;
  }

  /** The bytes up to and including the last LF: an unterminated last line is not yet written. */
  private static byte[] completeLines(byte[] stored) {
    int end = stored.length;
    while (end > 0 && stored[end - 1] != '\n') {
      end--;
    }
    return Arrays.copyOf(stored, end);
  }
}
