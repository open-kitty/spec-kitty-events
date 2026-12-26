package org.speckitty.commandcli.domain.authority;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.speckitty.commandcli.domain.service.RefusalReason;

/**
 * Record continuity of a new transition row against what the record holds for its work package, folded in {@code event_id} order (FR-008;
 * wayfinder ADR-0008 section 3). The row's {@code from_lane} must name the state held, exactly as written ({@code null}: none held). A new
 * row receives the greatest {@code event_id}, so it folds last. Its {@code at} is the occurrence time the writer asserts and takes no part
 * (FR-026): a delayed observation is recorded. No rule keyed on a state name runs, and neither {@code force} nor any actor is exempt.
 */
final class RecordContinuity {
  static final String STALE_MESSAGE = "The transition's from_lane is not the state the record holds for the work package.";

  private RecordContinuity() {}

  static Optional<Refusal> check(WpWriteState current, Map<String, Object> row) {
    return Objects.equals(current.heldState(), row.get("from_lane"))
        ? Optional.empty()
        : Optional.of(Refusal.of(RefusalReason.STALE_FROM_LANE, STALE_MESSAGE));
  }
}
