package org.speckitty.commandcli.domain.authority;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.speckitty.commandcli.domain.service.RefusalReason;
import org.speckitty.missionstatus.domain.model.MissionLedgerLine;
import org.speckitty.missionstatus.domain.model.MissionPosition;

/**
 * The ledger checks of the rows of one write to a Mission's own ledger (spec-kitty-events#402; Operator rulings of 25 December 2026): the
 * Mission is the subject, beside the work packages {@link RecordContinuity} holds. Continuity is by state and per Mission, not per run: the
 * ledger holds the Mission's last recorded position ({@link MissionPosition}, the last position-moving row in ledger order), and a new
 * position-moving row ({@code NextStepIssued}, {@code MissionRunCompleted}) must name it as its {@code from_step}: a {@code NextStepIssued}
 * names null only when nothing is held, and a {@code MissionRunCompleted} always names a step (Operator ruling of 26 December 2026, "from_step
 * required on end"; its form refuses a null one, and so does this check). An ended position still counts as the step it ended from, so it
 * always names one. Within one write each move is checked against the position the write's earlier moves leave. Every other Mission-level
 * row has no continuity.
 *
 * <p>The ledger is read by the rule the read service applies to it ({@link MissionLedgerLine}): every complete line must be a Mission-level
 * row of the Mission, else the ledger is {@link UnreadableMissionLedger unreadable} and nothing is appended. A stale refusal's detail is
 * fixed text: it never echoes the position (a value of the ledger's rows); the caller re-reads {@code missionPosition}.
 *
 * <p>Ledger checks only: no step graph, terminal set or legal move is known here, a back-edge and a move after the end are recorded like any
 * other move that names the held position, and nothing reads the work packages' ledger. A write may also name the {@code event_id} it
 * expects the ledger's last row to have (optional; Core does not send it): another one is refused.
 */
public final class MissionContinuity {

  static final String STALE_PREVIOUS_MESSAGE = "The expectedPreviousEventId is not the event_id of the last row of the Mission's ledger.";
  static final String STALE_FROM_STEP_MESSAGE =
      "The row's from_step is not the Mission's recorded position; re-read the Mission's missionPosition and decide again.";
  static final String UNREADABLE_MOVE_MESSAGE = "A Mission-level move must name the step it moves from and its event.";

  private MissionContinuity() {}

  /**
   * The last recorded position of the Mission {@code missionId} in its ledger {@code log}, read in ledger order; empty when no row of it
   * moves the position. {@code log} holds complete lines only: a torn last line is refused before the ledger is read.
   *
   * @throws UnreadableMissionLedger a line that is no Mission-level row of the Mission ({@link MissionLedgerLine})
   */
  public static Optional<MissionPosition> held(Iterable<LogLine> log, String missionId) {
    Optional<MissionPosition> held = Optional.empty();
    for (LogLine line : log) {
      switch (line) {
        case LogLine.Blank ignored -> { }
        case LogLine.Unparseable ignored -> throw new UnreadableMissionLedger("Invalid JSON in the Mission ledger");
        case LogLine.Stored ignored -> throw new UnreadableMissionLedger("A line of the Mission ledger is a work-package row");
        case LogLine.Value value -> {
          if (MissionLedgerLine.of(value.row(), missionId) != MissionLedgerLine.Verdict.ROW) {
            throw new UnreadableMissionLedger("A line of the Mission ledger is no Mission-level row of the Mission");
          }
          Optional<MissionPosition> moved = MissionPosition.of(value.row());
          if (moved.isPresent()) held = moved;
        }
      }
    }
    return held;
  }

  /**
   * Judges the new rows of one write to the ledger {@code log} of the Mission {@code missionId}, in order: each row's time ({@code
   * timestamp}, or {@code at} in the decision envelope: {@link MissionPosition#recordedTime}) for its form (no clock is consulted, FR-026), then the ledger (it must be readable), then the expected tail when one is named, then each
   * move's {@code from_step} against the position held before it. A refusal names the row by its index.
   *
   * @throws UnreadableMissionLedger when the ledger holds a line that is no Mission-level row of the Mission
   */
  public static Judgement judge(List<LogLine> log, List<Map<String, Object>> rows, String expectedPreviousEventId, String missionId) {
    for (int index = 0; index < rows.size(); index++) {
      Map<String, Object> row = rows.get(index);
      boolean decision = row.get("event_type") instanceof String type && MissionPosition.DECISION_ENVELOPE_TYPES.contains(type);
      Optional<Refusal> late = RecordedAt.checkTimestamp(MissionPosition.recordedTime(row), decision);
      if (late.isPresent()) return refused(late.orElseThrow(), index);
    }
    Optional<MissionPosition> held = held(log, missionId);
    if (expectedPreviousEventId != null && !expectedPreviousEventId.equals(lastEventId(log))) {
      return new Judgement.Refused(Refusal.of(RefusalReason.STALE_PREVIOUS_EVENT, STALE_PREVIOUS_MESSAGE));
    }
    for (int index = 0; index < rows.size(); index++) {
      Map<String, Object> row = rows.get(index);
      Optional<MissionPosition> moved;
      try {
        moved = MissionPosition.of(row);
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

  /** The {@code event_id} of the ledger's last row, in ledger order; null when it holds none. */
  private static String lastEventId(List<LogLine> log) {
    String last = null;
    for (LogLine line : log) {
      if (line instanceof LogLine.Value value) last = value.row().get("event_id") instanceof String id ? id : null;
    }
    return last;
  }

  private static Judgement refused(Refusal refusal, int index) {
    return new Judgement.Refused(new Refusal(refusal.code(), refusal.reason(), refusal.message(), refusal.detail(), index));
  }
}
