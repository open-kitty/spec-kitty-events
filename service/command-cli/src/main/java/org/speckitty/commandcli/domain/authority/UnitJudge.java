package org.speckitty.commandcli.domain.authority;

import java.util.Map;
import java.util.Optional;

/**
 * Judges one unit with the ledger's checks only (Operator ruling "Ledger checks only", 25 December 2026; wayfinder ADR-0008 section 3): a
 * unit that moves its work package is checked for continuity against what the record held ({@link RecordContinuity}). Its form was checked
 * at the edge against the contract's schema. Which state may follow which, who may move a work package, its dependencies and its evidence
 * are the writer's to decide. A standalone annotation and an operational fact move no state.
 */
public final class UnitJudge {

  /** The unit against the record: {@code before} is the ledger folded without it. */
  public Optional<Refusal> recorded(UnitInput unit, FoldView before) {
    Map<String, Object> row = unit.transitionRow();
    return movesState(row) ? RecordContinuity.check(before.of(unit.wpId()), row) : Optional.empty();
  }

  /** Whether the row is a transition row. */
  public static boolean movesState(Map<String, Object> row) {
    return "transition".equals(row.get("kind"));
  }
}
