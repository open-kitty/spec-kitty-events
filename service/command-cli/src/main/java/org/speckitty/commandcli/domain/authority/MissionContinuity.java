package org.speckitty.commandcli.domain.authority;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.speckitty.commandcli.domain.service.RefusalReason;
import org.speckitty.missionstatus.domain.model.MissionPosition;

/**
 * The ledger checks of the rows of one write to a Mission's own ledger (spec-kitty-events#402; Operator rulings of 25 December 2026): the
 * Mission is the subject, beside the work packages {@link RecordContinuity} holds. Continuity is by state and per Mission, not per run: the
 * ledger holds the Mission's last recorded position ({@link MissionPosition}, the last position-moving row in ledger order), and a new
 * position-moving row ({@code NextStepIssued}, {@code MissionRunCompleted}) must name it as its {@code from_step}, null only when nothing is
 * held. An ended position still counts as the step it ended from. Within one write each move is checked against the position the write's
 * earlier moves leave. Every other Mission-level row has no continuity.
 *
 * <p>Ledger checks only: no step graph, terminal set or legal move is known here, a back-edge and a move after the end are recorded like any
 * other move that names the held position, and nothing reads the work packages' ledger. A write may also name the {@code event_id} it
 * expects the ledger's last row to have (optional; Core does not send it): another one is refused.
 */
public final class MissionContinuity {

  static final String STALE_PREVIOUS_MESSAGE = "The expectedPreviousEventId is not the event_id of the last row of the Mission's ledger.";
  private static final String STALE_PREFIX = "The row's from_step is not the Mission's recorded position. Recorded position: ";

  private MissionContinuity() {}

  /**
   * The Mission's last recorded position in {@code log}, read in ledger order; empty when no row of it moves the position.
   *
   * @throws UnreducibleLog a line that is no JSON object, or a moving row whose move cannot be read
   */
  public static Optional<MissionPosition> held(Iterable<LogLine> log) {
    Optional<MissionPosition> held = Optional.empty();
    for (LogLine line : log) {
      switch (line) {
        case LogLine.Blank ignored -> { }
        case LogLine.Unparseable ignored -> throw new UnreducibleLog("Invalid JSON in the Mission ledger");
        case LogLine.Value value -> held = next(held, value.row());
      }
    }
    return held;
  }

  /**
   * Judges the new rows of one write, in order, against the ledger {@code log}: each row's {@code timestamp} against {@code now} (the
   * write's instant), then the expected tail when one is named, then each move's {@code from_step} against the position held before it.
   * A refusal names the row by its index.
   *
   * @throws UnreducibleLog when the ledger cannot be read
   */
  public static Judgement judge(List<LogLine> log, List<Map<String, Object>> rows, String expectedPreviousEventId, Instant now) {
    for (int index = 0; index < rows.size(); index++) {
      Optional<Refusal> late = RecordedAt.checkTimestamp(rows.get(index).get("timestamp"), now);
      if (late.isPresent()) return refused(late.orElseThrow(), index);
    }
    Optional<MissionPosition> held = held(log);
    if (expectedPreviousEventId != null && !expectedPreviousEventId.equals(lastEventId(log))) {
      return new Judgement.Refused(Refusal.of(RefusalReason.STALE_PREVIOUS_EVENT, STALE_PREVIOUS_MESSAGE));
    }
    for (int index = 0; index < rows.size(); index++) {
      Map<String, Object> row = rows.get(index);
      if (MissionPosition.moves(row)) {
        String heldStep = held.map(MissionPosition::step).orElse(null);
        if (!Objects.equals(heldStep, MissionPosition.fromStep(row))) {
          return refused(Refusal.of(RefusalReason.STALE_FROM_STEP, STALE_PREFIX + describe(held)), index);
        }
      }
      held = next(held, row);
    }
    return new Judgement.Accepted();
  }

  /** The position as a refusal names it: none, at a step, or ended from one. */
  static String describe(Optional<MissionPosition> held) {
    if (held.isEmpty()) return "none.";
    MissionPosition position = held.orElseThrow();
    String step = position.step() == null ? "no step" : "\"" + position.step() + "\"";
    return (position.state() == MissionPosition.State.AT ? "at " : "ended from ") + step + ".";
  }

  private static Optional<MissionPosition> next(Optional<MissionPosition> held, Map<String, Object> row) {
    try {
      Optional<MissionPosition> moved = MissionPosition.of(row);
      return moved.isPresent() ? moved : held;
    } catch (IllegalArgumentException unreadable) {
      throw new UnreducibleLog("Invalid Mission-level row: " + unreadable.getMessage());
    }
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
