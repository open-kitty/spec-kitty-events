package org.speckitty.commandcli.domain.authority;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * Judges one decoded unit with the ledger's checks only (Operator ruling "Ledger checks only", 25 December 2026; wayfinder ADR-0008
 * section 3): the {@code at} gate ({@link RecordedAt}); the read-back, by which the caller folds the log with the unit appended, so a row
 * the reader cannot read is malformed; then record continuity against what the record held ({@link RecordContinuity}). Which state may
 * follow which, who may move a work package, its dependencies and its evidence are Core's to decide; nothing here reads them. A standalone
 * annotation and an operational fact move no state and are checked at the edge and by the read-back only.
 */
public final class UnitJudge {
  /** The write instant of a judgement made without one (tests of the judgement only): the {@code at} gate checks the form only. */
  public static final Instant UNBOUNDED = RecordedAt.UNBOUNDED;

  /** The form of the unit's transition row: its {@code at}, against {@code now}, the write's instant (the authority reads no clock). */
  public Optional<Refusal> form(UnitInput unit, Instant now) {
    Map<String, Object> row = unit.transitionRow();
    return movesState(row) ? RecordedAt.check(row.get("at"), now) : Optional.empty();
  }

  /** The unit against the record: {@code before} is the log folded without it. */
  public Optional<Refusal> recorded(UnitInput unit, FoldView before) {
    Map<String, Object> row = unit.transitionRow();
    return movesState(row) ? RecordContinuity.check(before.of(unit.wpId()), row) : Optional.empty();
  }

  /** Whether the row is a transition row: neither an annotation nor an operational fact. */
  static boolean movesState(Map<String, Object> row) {
    return !"annotation".equals(row.get("kind")) && !OperationalFactShape.isFact(row);
  }
}
