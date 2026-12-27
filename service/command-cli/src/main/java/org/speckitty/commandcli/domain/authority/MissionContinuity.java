package org.speckitty.commandcli.domain.authority;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.speckitty.commandcli.domain.service.RefusalReason;
import org.speckitty.missionstatus.domain.fold.LedgerFold;
import org.speckitty.missionstatus.domain.model.MissionPosition;

/**
 * The ledger checks of the rows of one write to a Mission's own ledger (spec-kitty-events#402; Operator rulings of 25 December 2026): the
 * Mission is the subject, beside the work packages {@link RecordContinuity} holds. Continuity is by state and per Mission, not per run: the
 * ledger holds the Mission's last recorded position ({@link MissionPosition}, the last position-moving row in record order, ascending
 * {@code event_id}, conflicting identities moving nothing: {@code LedgerFold.mission}), and a new position-moving row ({@code NextStepIssued}, {@code MissionRunCompleted})
 * must name it as its {@code from_step}: a {@code NextStepIssued} names null only when nothing is held, and a {@code MissionRunCompleted}
 * always names a step (Operator ruling of 26 December 2026, "from_step required on end"; its form refuses a null one, and so does this
 * check). An ended position still counts as the step it ended from, so it always names one. Within one write each move is checked against
 * the position the write's earlier moves leave. Every other Mission-level row has no continuity, a {@code StepTransitionRefused} (#393,
 * Q-13) included: it names a {@code from_step}, but records a transition not taken, so its {@code from_step} is recorded as written.
 *
 * <p>The ledger is read by the one fold the read service reads it by ({@code LedgerFold.mission}, F0 and F2): every complete line must be a
 * stored Mission-level row, else the ledger is unparseable and nothing is appended. A stale refusal's
 * detail is fixed text: it never echoes the position (a value of the ledger's rows); the caller re-reads {@code missionPosition}.
 *
 * <p>Ledger checks only: no step graph, terminal set or legal move is known here, a back-edge and a move after the end are recorded like any
 * other move that names the held position, no row's {@code at} is compared with another's or with a clock (FR-026), and nothing reads the
 * work packages' ledger. A write may also name the {@code event_id} it expects the ledger's last row, in record order, to have (optional;
 * Core does not send it): another one is refused. The last row is the last history record, so lines that share an {@code event_id} and
 * differ (a conflicting identity, F2, which is no record) are never the tail, even when their id is the ledger's greatest.
 */
public final class MissionContinuity {

  static final String STALE_PREVIOUS_MESSAGE = "The expectedPreviousEventId is not the event_id of the last row of the Mission's ledger.";
  static final String STALE_FROM_STEP_MESSAGE =
      "The row's from_step is not the Mission's recorded position; re-read the Mission's missionPosition and decide again.";
  static final String UNREADABLE_MOVE_MESSAGE = "A Mission-level move must name the step it moves from and its event.";

  private MissionContinuity() {}

  /**
   * Judges the new rows of one write to a Mission's own ledger, read by the one fold ({@code LedgerFold.mission}), in order: the expected
   * tail when one is named, then each move's {@code from_step} against the position held before it. A refusal names the row by its index.
   * The edge has checked each row's form and its {@code at} (FR-026); no clock is consulted here.
   */
  public static Judgement judge(LedgerFold.MissionLedger ledger, List<Map<String, Object>> rows, String expectedPreviousEventId) {
    Optional<MissionPosition> held = Optional.ofNullable(ledger.position());
    String last = ledger.items().isEmpty() ? null : ledger.items().getLast().eventId();
    if (expectedPreviousEventId != null && !expectedPreviousEventId.equals(last)) {
      return new Judgement.Refused(Refusal.of(RefusalReason.STALE_PREVIOUS_EVENT, STALE_PREVIOUS_MESSAGE));
    }
    for (int index = 0; index < rows.size(); index++) {
      Map<String, Object> row = rows.get(index);
      Optional<MissionPosition> moved;
      try {
        moved = MissionPosition.of(null, row);
      } catch (IllegalArgumentException unreadable) {
        // the edge's form check refuses such a row first (a MissionRunCompleted from no step included); this keeps the rule here too
        return refused(new Refusal(RefusalCode.REQUEST_MALFORMED, null, UNREADABLE_MOVE_MESSAGE, UNREADABLE_MOVE_MESSAGE, null), index);
      }
      if (moved.isEmpty()) continue;
      String heldStep = held.map(MissionPosition::step).orElse(null);
      if (!Objects.equals(heldStep, MissionPosition.fromStep(row))) {
        return refused(Refusal.of(RefusalReason.STALE_FROM_STEP, STALE_FROM_STEP_MESSAGE), index);
      }
      held = moved;
    }
    return new Judgement.Accepted();
  }

  private static Judgement refused(Refusal refusal, int index) {
    return new Judgement.Refused(new Refusal(refusal.code(), refusal.reason(), refusal.message(), refusal.detail(), index));
  }
}
