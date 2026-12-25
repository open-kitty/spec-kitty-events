package org.speckitty.commandcli.domain.authority;

import java.time.Instant;
import java.util.List;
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
}
