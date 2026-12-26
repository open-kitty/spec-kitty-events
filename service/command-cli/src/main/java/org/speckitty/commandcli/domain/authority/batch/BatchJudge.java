package org.speckitty.commandcli.domain.authority.batch;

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
 * Judges each new unit against the ledger plus the earlier units of the same request (an atomic batch is judged as the sequence of its
 * units): the ledger is folded once, and each accepted unit's transition then holds its work package in the state it moves it to, since its
 * row receives a greater {@code event_id} than every row before it.
 */
public final class BatchJudge {
  private final UnitJudge unitJudge;

  public BatchJudge(UnitJudge unitJudge) {
    this.unitJudge = unitJudge;
  }

  public Judgement judge(List<LogLine> log, List<UnitInput> newUnits, boolean batch) {
    FoldView state = WriteFold.fold(log);
    for (int index = 0; index < newUnits.size(); index++) {
      UnitInput unit = newUnits.get(index);
      Optional<Refusal> refusal = unitJudge.recorded(unit, state);
      if (refusal.isPresent()) return new Judgement.Refused(indexed(refusal.orElseThrow(), batch ? index : null));
      Map<String, Object> row = unit.transitionRow();
      if (UnitJudge.movesState(row)) state = state.after(unit.wpId(), (String) row.get("to_lane"));
    }
    return new Judgement.Accepted();
  }

  private static Refusal indexed(Refusal refusal, Integer index) {
    return new Refusal(refusal.code(), refusal.reason(), refusal.message(), refusal.detail(), index);
  }
}
