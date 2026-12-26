package org.speckitty.commandcli.adapter.in.http.operations;

import java.util.List;

/**
 * Mission-level request rows of the rig's Mission (spec-kitty-events#402), in the package's persisted-row forms without their
 * {@code event_id}: the six step-progression rows of the journal envelope, {@code MissionCreated} and the ten further rows of a
 * Mission's history (#427) of the lifecycle envelope, the four decision rows (#427, #428) of the decision envelope, and the eight further
 * Mission-scope rows of #428.
 */
final class MissionRows {

  static final String MISSION = WriteRig.MISSION;
  static final String AT = "2026-11-07T10:00:00+00:00";
  static final String DEFINITION =
      "{\"definition_ref\":\"evidence-review\",\"revision\":\"sha256:870206ac00f45ab28a6770c2e6551a4fdbfdf28f7472ba0d826d9f57086fc5be\"}";
  static final String UNGOVERNED = "{\"marker\":\"ungoverned\",\"label\":\"field notes\"}";
  private static final String ACTOR =
      "{\"actor_id\":\"agent-1\",\"actor_type\":\"llm\",\"display_name\":\"Agent 1\",\"provider\":null,\"model\":null,\"tool\":null}";

  private MissionRows() {}

  static String created() {
    return created(MISSION);
  }

  static String created(String mission) {
    return "{\"event_type\":\"MissionCreated\",\"aggregate_id\":\"" + mission + "\",\"aggregate_type\":\"Mission\",\"schema_version\":\"5.0.0\","
        + "\"timestamp\":\"" + AT + "\",\"payload\":{\"mission_id\":\"" + mission + "\",\"mission_slug\":\"field-survey\",\"mission_number\":null,"
        + "\"mission_type\":\"field-survey\",\"target_branch\":\"main\",\"wp_count\":0,\"actor\":\"java-jenny\",\"friendly_name\":\"Field survey\","
        + "\"purpose_tldr\":\"Survey the field.\",\"purpose_context\":\"No work packages.\",\"created_at\":\"" + AT + "\",\"definition\":" + DEFINITION
        + "},\"project_uuid\":null,\"project_slug\":null}";
  }

  static String runStarted() {
    return journal("MissionRunStarted", "\"mission_type\":\"field-survey\",\"actor\":" + ACTOR + ",\"mission_id\":\"" + MISSION
        + "\",\"mission_slug\":null,\"definition\":" + DEFINITION);
  }

  /** A move from {@code from} (null: none) to {@code to}, triggered by {@code next}. */
  static String issued(String from, String to) {
    return journal("NextStepIssued", "\"step_id\":\"" + to + "\",\"agent_id\":\"agent-1\",\"actor\":" + ACTOR + ",\"mission_id\":\"" + MISSION
        + "\",\"mission_slug\":null,\"definition\":" + DEFINITION + ",\"from_step\":" + text(from) + ",\"event\":\"next\"");
  }

  static String autocompleted(String step) {
    return journal("NextStepAutoCompleted", "\"step_id\":\"" + step + "\",\"agent_id\":\"agent-1\",\"result\":\"success\",\"actor\":" + ACTOR
        + ",\"mission_id\":\"" + MISSION + "\",\"mission_slug\":null,\"definition\":" + DEFINITION);
  }

  static String decisionRequested(String step) {
    return journal("DecisionInputRequested", "\"decision_id\":\"d1\",\"step_id\":\"" + step + "\",\"question\":\"Proceed?\","
        + "\"options\":[\"yes\",\"no\"],\"input_key\":\"proceed\",\"actor\":" + ACTOR + ",\"mission_id\":\"" + MISSION
        + "\",\"mission_slug\":null,\"definition\":" + UNGOVERNED);
  }

  static String decisionAnswered() {
    return journal("DecisionInputAnswered", "\"decision_id\":\"d1\",\"answer\":\"yes\",\"actor\":" + ACTOR + ",\"mission_id\":\"" + MISSION
        + "\",\"mission_slug\":null,\"definition\":" + DEFINITION);
  }

  /** The end of the Mission, from {@code from}. */
  static String completed(String from) {
    return journal("MissionRunCompleted", "\"mission_type\":\"field-survey\",\"actor\":" + ACTOR + ",\"mission_id\":\"" + MISSION
        + "\",\"mission_slug\":null,\"definition\":" + DEFINITION + ",\"from_step\":" + text(from) + ",\"event\":\"next\"");
  }

  /** The {@code event_type}s of the ten lifecycle-envelope rows of a Mission's history (#427), in the order {@link #lifecycle} builds them. */
  static final List<String> LIFECYCLE_TYPES = List.of("SpecifyStarted", "SpecifyCompleted", "PlanStarted", "PlanCompleted",
      "TasksStarted", "TasksCompleted", "WPCreated", "ReviewerSelfApproval", "MissionReopened", "FollowUpRecorded");

  /** One of the ten lifecycle-envelope rows of a Mission's history (#427), of {@code type}, with the members Core writes and its Mission's. */
  static String lifecycle(String type) {
    String mission = "\"mission_id\":\"" + MISSION + "\",\"mission_slug\":\"field-survey\",\"definition\":" + DEFINITION;
    String phase = mission + ",\"mission_number\":null,\"actor\":\"java-jenny\",\"at\":\"" + AT + "\"";
    return switch (type) {
      case "SpecifyStarted", "PlanStarted", "TasksStarted" -> lifecycleRow(type, MISSION, "Mission",
          phase + ",\"artifact_path\":\"kitty-specs/field-survey/spec.md\"");
      case "SpecifyCompleted", "PlanCompleted" -> lifecycleRow(type, MISSION, "Mission",
          phase + ",\"artifact_path\":\"kitty-specs/field-survey/spec.md\",\"summary\":null");
      case "TasksCompleted" -> lifecycleRow(type, MISSION, "Mission",
          phase + ",\"artifact_path\":\"kitty-specs/field-survey/tasks.md\",\"wp_count\":0,\"summary\":null");
      case "WPCreated" -> lifecycleRow(type, "WP01", "WorkPackage", mission + ",\"mission_number\":null,\"wp_id\":\"WP01\","
          + "\"wp_title\":\"Survey\",\"wp_path\":null,\"depends_on\":[],\"actor\":\"java-jenny\",\"created_at\":\"" + AT + "\"");
      case "ReviewerSelfApproval" -> lifecycleRow(type, "WP01", "WorkPackage", mission + ",\"wp_id\":\"WP01\","
          + "\"implementing_actor\":\"java-jenny\",\"intended_reviewer\":\"renata\",\"failure_reason\":\"reviewer unavailable\","
          + "\"fallback_approved\":true,\"timestamp\":\"" + AT + "\"");
      case "MissionReopened" -> lifecycleRow(type, MISSION, "Mission", mission + ",\"reason\":\"regression found\","
          + "\"reopened_by\":\"java-jenny\",\"reopened_at\":\"" + AT + "\",\"cleared_merge\":null");
      case "FollowUpRecorded" -> lifecycleRow(type, MISSION, "Mission", mission + ",\"follow_up_type\":\"commit\","
          + "\"commit_sha\":\"0123abc\",\"pr_number\":null,\"recorded_by\":\"java-jenny\",\"recorded_at\":\"" + AT + "\"");
      default -> throw new IllegalArgumentException(type);
    };
  }

  /** The {@code event_type}s of the four decision-envelope rows of a Mission's history (#427, #428). */
  static final List<String> DECISION_TYPES = List.of("DecisionPointOpened", "DecisionPointResolved", "DecisionPointDeferred",
      "DecisionPointCanceled");

  /**
   * One of the four decision-envelope rows of a Mission's history (#427, #428), of {@code type}, as Core writes the interview decision
   * (a deferral and a cancellation in Core S1b's shape), with its Mission's id and {@code definition}: {@code at}, {@code event_type} and
   * {@code payload}, no aggregate.
   */
  static String decision(String type, String definition) {
    String common = "\"origin_surface\":\"planning_interview\",\"decision_point_id\":\"01J0000000000000000000DP01\",\"mission_id\":\"" + MISSION
        + "\",\"definition\":" + definition + ",\"run_id\":\"01J0000000000000000000RUN1\",\"mission_slug\":\"field-survey\","
        + "\"mission_type\":\"field-survey\"";
    String times = ",\"state_entered_at\":\"" + AT + "\",\"recorded_at\":\"" + AT + "\"";
    String payload = switch (type) {
      case "DecisionPointOpened" -> common + ",\"phase\":\"assess\",\"origin_flow\":\"specify\",\"question\":\"Which source?\","
          + "\"options\":[\"survey\",\"archive\"],\"input_key\":\"source\",\"step_id\":\"assess\",\"actor_id\":\"java-jenny\","
          + "\"actor_type\":\"human\"" + times;
      case "DecisionPointResolved" -> common + ",\"terminal_outcome\":\"resolved\",\"final_answer\":\"survey\",\"other_answer\":false,"
          + "\"rationale\":null,\"summary\":null,\"actual_participants\":[],\"resolved_by\":\"java-jenny\","
          + "\"closed_locally_while_widened\":false,\"closure_message\":null" + times;
      case "DecisionPointDeferred" -> common + ",\"rationale\":\"Waits for the Events 13.0.0 release\",\"deferred_by\":\"java-jenny\"" + times;
      case "DecisionPointCanceled" -> common + ",\"rationale\":\"Superseded\",\"canceled_by\":\"java-jenny\"" + times;
      default -> throw new IllegalArgumentException(type);
    };
    return "{\"at\":\"" + AT + "\",\"event_type\":\"" + type + "\",\"payload\":{" + payload + "}}";
  }

  /** The {@code event_type}s of the eight further Mission-scope rows of #428, in the order {@link #further} builds them. */
  static final List<String> FURTHER_TYPES = List.of("SignificanceEvaluated", "DecisionTimeoutExpired", "DecisionAuthorityDenied",
      "MissionStarted", "PhaseEntered", "MissionClosed", "MissionCompleted", "MissionCancelled");

  /**
   * One of the eight further Mission-scope rows brought into #428 (Operator ruling of 26 December 2026), of {@code type}: three in the
   * journal envelope and five in the lifecycle envelope, with the members of the package's valid fixture of its type
   * ({@code producer_contract/fixtures/rows/valid}) and its Mission's id and {@code definition}.
   */
  static String further(String type) {
    String mission = "\"mission_id\":\"" + MISSION + "\",\"definition\":" + DEFINITION;
    String service = "\"actor\":{\"actor_type\":\"service\",\"actor_id\":\"runtime\"}";
    return switch (type) {
      case "SignificanceEvaluated" -> journal(type, mission + ",\"decision_id\":\"d1\",\"step_id\":\"assess\",\"significance_score\":"
          + "{\"composite\":9,\"band\":\"medium\",\"effective_band\":\"medium\",\"hard_trigger_classes\":[]},\"hard_trigger_classes\":[],"
          + "\"effective_band\":\"medium\"," + service);
      case "DecisionTimeoutExpired" -> journal(type, mission + ",\"decision_id\":\"d1\",\"step_id\":\"assess\",\"significance_score\":"
          + "{\"total\":11,\"band\":\"high\"},\"effective_band\":\"high\",\"timeout_configured_seconds\":900,\"escalation_targets\":"
          + "[{\"actor_type\":\"human\",\"actor_id\":\"operator-1\"}],\"raci_snapshot\":{\"step_id\":\"assess\",\"responsible\":"
          + "{\"actor_type\":\"llm\",\"actor_id\":\"claude\"},\"accountable\":{\"actor_type\":\"human\",\"actor_id\":\"operator-1\"},"
          + "\"consulted\":[],\"informed\":[],\"source\":\"inferred\",\"inferred_rule\":\"default\",\"override_reason\":null}," + service);
      case "DecisionAuthorityDenied" -> journal(type, mission + ",\"decision_id\":\"d1\",\"actor_type\":\"llm\",\"actor_id\":\"agent-1\","
          + "\"authority_role\":\"mission_owner\",\"rationale_linkage\":null,\"reason\":\"audit decisions need a human owner\","
          + "\"raci_source\":null,\"override_reason\":null");
      case "MissionStarted" -> lifecycleRow(type, MISSION, "Mission", mission + ",\"mission_type\":\"field-survey\",\"initial_phase\":"
          + "\"specify\",\"actor\":\"java-jenny\",\"mission_slug\":\"field-survey\"");
      case "PhaseEntered" -> lifecycleRow(type, MISSION, "Mission", mission + ",\"phase_name\":\"implement\",\"previous_phase\":\"tasks\","
          + "\"actor\":\"java-jenny\",\"mission_slug\":\"field-survey\"");
      case "MissionClosed" -> lifecycleRow(type, MISSION, "Mission", mission + ",\"mission_slug\":\"field-survey\",\"mission_number\":41,"
          + "\"mission_type\":\"field-survey\",\"actor\":\"java-jenny\"");
      case "MissionCompleted" -> lifecycleRow(type, MISSION, "Mission", mission + ",\"mission_type\":\"field-survey\",\"final_phase\":"
          + "\"accept\",\"actor\":\"java-jenny\",\"mission_slug\":\"field-survey\"");
      case "MissionCancelled" -> lifecycleRow(type, MISSION, "Mission", mission + ",\"reason\":\"superseded\",\"actor\":\"java-jenny\","
          + "\"cancelled_wp_ids\":[]");
      default -> throw new IllegalArgumentException(type);
    };
  }

  static String body(String... rows) {
    return "{\"rows\":[" + String.join(",", rows) + "],\"context\":" + WriteRig.context() + "}";
  }

  static String bodyExpecting(String previous, String... rows) {
    return "{\"rows\":[" + String.join(",", rows) + "],\"context\":" + WriteRig.context() + ",\"expectedPreviousEventId\":\"" + previous + "\"}";
  }

  private static String journal(String type, String payload) {
    return "{\"row_version\":1,\"event_type\":\"" + type + "\",\"timestamp\":\"" + AT + "\",\"payload\":{\"run_id\":\"01J0000000000000000000RUN1\","
        + payload + "}}";
  }

  private static String lifecycleRow(String type, String aggregate, String aggregateType, String payload) {
    return "{\"event_type\":\"" + type + "\",\"aggregate_id\":\"" + aggregate + "\",\"aggregate_type\":\"" + aggregateType
        + "\",\"schema_version\":\"5.0.0\",\"timestamp\":\"" + AT + "\",\"payload\":{" + payload + "},\"project_uuid\":null,"
        + "\"project_slug\":null}";
  }

  private static String text(String value) {
    return value == null ? "null" : "\"" + value + "\"";
  }
}
