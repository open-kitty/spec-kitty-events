package org.speckitty.commandcli.domain.authority.batch;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.speckitty.commandcli.domain.authority.FoldView;
import org.speckitty.commandcli.domain.authority.Judgement;
import org.speckitty.commandcli.domain.authority.LogLine;
import org.speckitty.commandcli.domain.authority.Refusal;
import org.speckitty.commandcli.domain.authority.UnitInput;
import org.speckitty.commandcli.domain.authority.UnitJudge;
import org.speckitty.commandcli.domain.authority.WriteFold;

/**
 * Judges each new unit against the log plus all earlier accepted units of the same request (an atomic batch is judged as the sequence of
 * its units): the unit's form first, then the log folded with the unit appended (the read-back), then the record checks of {@link UnitJudge}.
 */
public final class BatchJudge {
  private final UnitJudge unitJudge;

  public BatchJudge(UnitJudge unitJudge) {
    this.unitJudge = unitJudge;
  }

  /** Tests of the judgement only: no write instant, so no clock bound on a row's {@code at} (see {@link UnitJudge}). */
  public Judgement judge(List<LogLine> log, List<UnitInput> newUnits, boolean batch) {
    return judge(log, newUnits, batch, UnitJudge.UNBOUNDED);
  }

  /** Judges the new units of a write made at {@code now}. */
  public Judgement judge(List<LogLine> log, List<UnitInput> newUnits, boolean batch, Instant now) {
    List<LogLine> accumulated = new ArrayList<>(log);
    FoldView state = WriteFold.fold(accumulated);
    for (int index = 0; index < newUnits.size(); index++) {
      UnitInput unit = newUnits.get(index);
      Optional<Refusal> refusal = unitJudge.form(unit, now);
      if (refusal.isPresent()) return new Judgement.Refused(indexed(refusal.orElseThrow(), batch ? index : null));
      for (Map<String, Object> row : unit.rows()) accumulated.add(new LogLine.Value(row));
      // the read-back: a unit the reader cannot fold with the log is unreducible here, and the application names it malformed
      FoldView after = WriteFold.fold(accumulated);
      refusal = unitJudge.recorded(unit, state);
      if (refusal.isPresent()) return new Judgement.Refused(indexed(refusal.orElseThrow(), batch ? index : null));
      state = after;
    }
    return new Judgement.Accepted();
  }

  private static Refusal indexed(Refusal refusal, Integer index) {
    return new Refusal(refusal.code(), refusal.reason(), refusal.message(), refusal.detail(), index);
  }
}
