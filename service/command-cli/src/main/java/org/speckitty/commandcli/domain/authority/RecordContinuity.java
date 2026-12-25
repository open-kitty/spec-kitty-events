package org.speckitty.commandcli.domain.authority;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.speckitty.commandcli.domain.service.RefusalReason;

/**
 * Record-level continuity of a new transition row against what the record holds for its work package (wayfinder ADR-0008 section 3;
 * Operator ruling "Ledger checks only", 25 December 2026). The row's {@code from_lane} must name the state held, exactly as written
 * ({@code null}: none held), and the row must take its place after every transition row of the work package in the record's
 * {@code (at, event_id)} order. The package's reader folds a work package's rows in that order and applies a row exactly when its
 * {@code from_lane} names the state held, so a row that passes both is read as the work package's latest and nothing held before moves.
 * No rule keyed on a state name runs, and neither {@code force} nor any actor is exempt: Events records, it does not adjudicate. Names are
 * compared exactly as written; no alias is resolved.
 */
final class RecordContinuity {
  static final String STALE_MESSAGE = "The unit's from_lane is not the state the record holds for the work package.";
  static final String ORDER_MESSAGE = "The unit would not come after the work package's last recorded row.";

  private RecordContinuity() {}

  static Optional<Refusal> check(WpWriteState current, Map<String, Object> row) {
    if (!Objects.equals(current.heldState(), row.get("from_lane"))) {
      return Optional.of(Refusal.of(RefusalReason.STALE_FROM_LANE, STALE_MESSAGE));
    }
    boolean inOrder = current.lastRow() == null || RecordKey.of(row).compareTo(current.lastRow()) > 0;
    return inOrder ? Optional.empty() : Optional.of(Refusal.of(RefusalReason.STALE_FROM_LANE, ORDER_MESSAGE));
  }
}
