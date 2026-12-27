package org.speckitty.commandcli.domain.authority;

import java.util.List;
import java.util.Map;
import org.speckitty.commandcli.domain.authority.batch.BatchJudge;
import org.speckitty.missionstatus.domain.fold.LedgerFold;

/** The pure write authority: the ledger's checks of the new units of one write against the ledger. It reads no clock. */
public final class Authority {
  private final BatchJudge batchJudge = new BatchJudge(new UnitJudge());

  /** Judges the new units of a work-package write against its ledger, as the one fold read it. */
  public Judgement judge(FoldView ledger, List<UnitInput> newUnits, boolean batch) {
    return batchJudge.judge(ledger, newUnits, batch);
  }

  /**
   * Judges the new rows of a write to the own ledger of a Mission (spec-kitty-events#402), as the one fold read it: the Mission is the
   * subject, held by {@link MissionContinuity}; {@code expectedPreviousEventId} is the optional expected tail (null: not checked).
   */
  public Judgement judgeMission(LedgerFold.MissionLedger ledger, List<Map<String, Object>> rows, String expectedPreviousEventId) {
    return MissionContinuity.judge(ledger, rows, expectedPreviousEventId);
  }
}
