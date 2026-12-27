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
 * the Mission {@link State#ENDED ended} from its {@code from_step}. Every other Mission-level row moves nothing,
 * {@code StepTransitionRefused} included: it names a {@code from_step} and an {@code event} as a move does, but records a transition that
 * was not taken (#393, Q-13).
 *
 * <p>A row is the {@code MissionRow} of the write contract (FR-004, #436): the envelope {@code event_type}, {@code mission_id}, {@code at},
 * {@code definition} and its typed {@code payload}, stored under {@code row} beside its {@code event_id}. The write service holds the last
 * position of the Mission's ledger, in {@code event_id} order ({@link MissionLedgerLine#held}), and checks a new move's {@code from_step}
 * against {@link #step()} (an ended position still counts as its step, with no reserved value); the read service serves it as
 * {@code missionPosition}. Both read it here, so the rule of which row moves the position, and where it moves it to, is stated once.
 * Nothing here knows a step graph, a terminal set or a legal move.
 *
 * @param state {@link State#AT} or {@link State#ENDED}
 * @param step the step the Mission is at, or the step it ended from; never null for a position read from a row: a
 *     {@code MissionRunCompleted} always names the step it left (Operator ruling of 26 December 2026, "from_step required on end")
 * @param event the row's {@code event}, as written
 * @param eventId the stored row's {@code event_id}
 * @param at the row's {@code at}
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
   * The {@code event_type} of the row that records a step transition refused because no guard set passes (#393, Operator ruling Q-13 of
   * 27 December 2026). It names the {@code from_step} and {@code event} of the transition, as a move does, yet moves nothing: the Mission
   * stays where its last move put it, and the row has no continuity check.
   */
  public static final String STEP_TRANSITION_REFUSED = "StepTransitionRefused";

  /**
   * The {@code event_type}s of the Mission-level rows a Mission's ledger records: the 33 variants of the write contract's
   * {@code MissionRow} (FR-004, #436), the eleven lifecycle rows, the four decision rows, the seven run-journal rows ({@link #STEP_TRANSITION_REFUSED} among
   * them), the eight further Mission-scope rows and the three Retrospective rows. A contract set: it encodes no lifecycle and no decision
   * rule, none but {@link #NEXT_STEP_ISSUED} and {@link #MISSION_RUN_COMPLETED} moves the position ({@code PhaseEntered} records a phase,
   * not a step; {@link #STEP_TRANSITION_REFUSED} a transition not taken), and adding a type is a contract
   * change. {@code MissionNextInvoked} (retired, FR-047) and {@code ProjectInitialized} (a project-level row, FR-045) are none of them.
   */
  public static final List<String> LEDGER_TYPES = List.of("MissionCreated", "SpecifyStarted", "SpecifyCompleted", "PlanStarted",
      "PlanCompleted", "TasksStarted", "TasksCompleted", "WPCreated", "ReviewerSelfApproval", "MissionReopened", "FollowUpRecorded",
      "DecisionPointOpened", "DecisionPointResolved", "DecisionPointDeferred", "DecisionPointCanceled", "MissionRunStarted", NEXT_STEP_ISSUED,
      "NextStepAutoCompleted", "DecisionInputRequested", "DecisionInputAnswered", MISSION_RUN_COMPLETED, STEP_TRANSITION_REFUSED,
      "SignificanceEvaluated", "DecisionTimeoutExpired", "DecisionAuthorityDenied", "MissionStarted", "MissionClosed", "MissionCompleted",
      "MissionCancelled", "PhaseEntered", "RetrospectiveCaptured", "RetrospectiveCaptureFailed", "RetrospectiveSkipped");

  private static final Set<String> MOVES = Set.of(NEXT_STEP_ISSUED, MISSION_RUN_COMPLETED);

  public MissionPosition {
    Objects.requireNonNull(state, "state");
  }

  /** Whether {@code row} moves its Mission's position: its {@code event_type} is {@code NextStepIssued} or {@code MissionRunCompleted}. */
  public static boolean moves(Map<String, Object> row) {
    return row.get("event_type") instanceof String type && MOVES.contains(type);
  }

  /**
   * The position {@code row}, stored as {@code eventId}, records, or empty for a row that moves nothing.
   *
   * @throws IllegalArgumentException a moving row whose payload does not name its move in the form the contract states: a {@code step_id}
   *     (on {@code NextStepIssued}) that is no text, a {@code from_step} that is neither text nor null (on {@code NextStepIssued}) or no
   *     text (on {@code MissionRunCompleted}, which always leaves a step), an {@code event} that is no text
   */
  public static Optional<MissionPosition> of(String eventId, Map<String, Object> row) {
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
    String at = row.get("at") instanceof String text ? text : null;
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

  /** The {@code from_step} a moving row names (null: none), as written. Call only for a row that {@link #moves}. */
  public static String fromStep(Map<String, Object> row) {
    return row.get("payload") instanceof Map<?, ?> payload && payload.get("from_step") instanceof String from ? from : null;
  }
}
