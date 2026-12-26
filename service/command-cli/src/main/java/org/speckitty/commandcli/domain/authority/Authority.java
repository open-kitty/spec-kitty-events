package org.speckitty.commandcli.domain.authority;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.speckitty.commandcli.domain.authority.batch.BatchJudge;

/** The pure write authority: the ledger's checks of the new units of one write against the log. */
public final class Authority {
  private final BatchJudge batchJudge = new BatchJudge(new UnitJudge());

  /** Tests of the judgement only: no write instant, so no clock bound on a row's {@code at} (see {@link UnitJudge}). */
  public Judgement judge(List<LogLine> log, List<UnitInput> newUnits, boolean batch) {
    return batchJudge.judge(log, newUnits, batch);
  }

  /** Judges the new units of a write made at {@code now}, the instant the application reads from its clock (the authority reads none). */
  public Judgement judge(List<LogLine> log, List<UnitInput> newUnits, boolean batch, Instant now) {
    return batchJudge.judge(log, newUnits, batch, now);
  }

  /**
   * Judges the new rows of a write to the own ledger of the Mission {@code missionId} (spec-kitty-events#402), made at {@code now}: the
   * Mission is the subject, held by {@link MissionContinuity}; {@code expectedPreviousEventId} is the optional expected tail (null: not
   * checked).
   *
   * @throws UnreadableMissionLedger when the ledger holds a line that is no Mission-level row of the Mission
   */
  public Judgement judgeMission(List<LogLine> log, List<Map<String, Object>> rows, String expectedPreviousEventId, String missionId,
      Instant now) {
    return MissionContinuity.judge(log, rows, expectedPreviousEventId, missionId, now);
  }
}
