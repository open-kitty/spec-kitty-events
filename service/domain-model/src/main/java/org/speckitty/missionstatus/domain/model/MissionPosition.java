package org.speckitty.missionstatus.domain.model;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The position a Mission-level row records for its Mission, as written (spec-kitty-events#402, Operator rulings of 25 December 2026):
 * a fact of the row, never a state computed from a lifecycle. Exactly two row types move the position, each as its {@code event_type}
 * names it: {@code NextStepIssued} puts the Mission {@link State#AT at} its {@code step_id}, and {@code MissionRunCompleted} records that
 * the Mission {@link State#ENDED ended} from its {@code from_step}. Every other Mission-level row moves nothing.
 *
 * <p>The write service holds the last position of the Mission's ledger and checks a new move's {@code from_step} against {@link #step()}
 * (an ended position still counts as its step, with no reserved value); the read service serves it as {@code missionPosition}. Both read it
 * here, so the rule of which row moves the position, and where it moves it to, is stated once. Nothing here knows a step graph, a terminal
 * set or a legal move.
 *
 * @param state {@link State#AT} or {@link State#ENDED}
 * @param step the step the Mission is at, or the step it ended from; never null for a position read from a row: a
 *     {@code MissionRunCompleted} always names the step it left (Operator ruling of 26 December 2026, "from_step required on end")
 * @param event the row's {@code event}, as written
 * @param eventId the row's {@code event_id}
 * @param at the row's {@code timestamp}
 */
public record MissionPosition(State state, String step, String event, String eventId, String at) {

  /** Where the Mission stands after a move: at a step, or ended from one. */
  public enum State {
    AT("at"),
    ENDED("ended");

    private final String wire;

    State(String wire) {
      this.wire = wire;
    }

    /** The served value. */
    public String wire() {
      return wire;
    }
  }

  /** The {@code event_type} of the row that moves the Mission to a step. */
  public static final String NEXT_STEP_ISSUED = "NextStepIssued";

  /** The {@code event_type} of the row that ends the Mission from a step. */
  public static final String MISSION_RUN_COMPLETED = "MissionRunCompleted";

  /**
   * The {@code event_type}s of the Mission-level rows a Mission's ledger records (spec-kitty-events#402, 13.0.0): the six step-progression
   * rows of the journal envelope and {@code MissionCreated} of the lifecycle envelope, and the further rows of a Mission's history: ten in
   * the lifecycle envelope and four in the decision envelope (the scope widening of 26 December 2026, #427), and eight more brought into #428
   * (Operator ruling of 26 December 2026): three in the journal envelope and five in the lifecycle envelope; 29 in all, in the package's
   * {@code .v2} forms. A contract set: it encodes no lifecycle and no decision rule, none of the twenty-two further rows moves the position
   * ({@code PhaseEntered} records a phase, not a step), and adding a type is a contract change.
   */
  public static final List<String> LEDGER_TYPES = List.of("MissionCreated", "MissionRunStarted", NEXT_STEP_ISSUED, "NextStepAutoCompleted",
      "DecisionInputRequested", "DecisionInputAnswered", MISSION_RUN_COMPLETED, "SpecifyStarted", "SpecifyCompleted", "PlanStarted",
      "PlanCompleted", "TasksStarted", "TasksCompleted", "WPCreated", "ReviewerSelfApproval", "MissionReopened", "FollowUpRecorded",
      "DecisionPointOpened", "DecisionPointResolved", "DecisionPointDeferred", "DecisionPointCanceled", "SignificanceEvaluated",
      "DecisionTimeoutExpired", "DecisionAuthorityDenied", "MissionStarted", "MissionClosed", "MissionCompleted", "MissionCancelled",
      "PhaseEntered");

  /**
   * The Mission-level row types written in the decision envelope ({@code event_id}, {@code at}, {@code event_type}, {@code payload}): their
   * time is {@code at}; every other Mission-level row's is {@code timestamp}.
   */
  public static final Set<String> DECISION_ENVELOPE_TYPES =
      Set.of("DecisionPointOpened", "DecisionPointResolved", "DecisionPointDeferred", "DecisionPointCanceled");

  private static final Set<String> MOVES = Set.of(NEXT_STEP_ISSUED, MISSION_RUN_COMPLETED);

  public MissionPosition {
    Objects.requireNonNull(state, "state");
  }

  /** Whether {@code row} moves its Mission's position: its {@code event_type} is {@code NextStepIssued} or {@code MissionRunCompleted}. */
  public static boolean moves(Map<String, Object> row) {
    return row.get("event_type") instanceof String type && MOVES.contains(type);
  }

  /**
   * The position {@code row} records, or empty for a row that moves nothing.
   *
   * @throws IllegalArgumentException a moving row whose payload does not name its move in the form the package writes: a {@code step_id}
   *     (on {@code NextStepIssued}) that is no text, a {@code from_step} that is neither text nor null (on {@code NextStepIssued}) or no
   *     text (on {@code MissionRunCompleted}, which always leaves a step), an {@code event} that is no text
   */
  public static Optional<MissionPosition> of(Map<String, Object> row) {
    if (!moves(row)) {
      return Optional.empty();
    }
    if (!(row.get("payload") instanceof Map<?, ?> payload)) {
      throw new IllegalArgumentException("a moving Mission-level row has no payload object");
    }
    Object from = payload.get("from_step");
    if (!payload.containsKey("from_step") || from != null && !(from instanceof String)) {
      throw new IllegalArgumentException("a moving Mission-level row has no from_step");
    }
    if (!(payload.get("event") instanceof String event)) {
      throw new IllegalArgumentException("a moving Mission-level row has no event");
    }
    String eventId = row.get("event_id") instanceof String id ? id : null;
    String at = row.get("timestamp") instanceof String text ? text : null;
    if (MISSION_RUN_COMPLETED.equals(row.get("event_type"))) {
      if (from == null) {
        throw new IllegalArgumentException("a MissionRunCompleted row names no step it left");
      }
      return Optional.of(new MissionPosition(State.ENDED, (String) from, event, eventId, at));
    }
    if (!(payload.get("step_id") instanceof String step)) {
      throw new IllegalArgumentException("a NextStepIssued row has no step_id");
    }
    return Optional.of(new MissionPosition(State.AT, step, event, eventId, at));
  }

  /** The time a Mission-level row records, as written: its {@code at} in the decision envelope, its {@code timestamp} otherwise. */
  public static Object recordedTime(Map<String, Object> row) {
    return row.get("event_type") instanceof String type && DECISION_ENVELOPE_TYPES.contains(type) ? row.get("at") : row.get("timestamp");
  }

  /** The {@code from_step} a moving row names (null: none), as written. Call only for a row that {@link #moves}. */
  public static String fromStep(Map<String, Object> row) {
    return row.get("payload") instanceof Map<?, ?> payload && payload.get("from_step") instanceof String from ? from : null;
  }
}
