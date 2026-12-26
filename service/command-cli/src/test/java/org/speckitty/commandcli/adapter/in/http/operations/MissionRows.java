package org.speckitty.commandcli.adapter.in.http.operations;

import java.nio.file.Path;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Mission-level request rows of the rig's Mission (#436, FR-004): each the write contract's own example of its {@code MissionRow} variant
 * ({@code contracts/mission-write/examples/<Type>Row.row.yaml}, the commit form for {@code FollowUpRecorded}), with the rig's Mission in
 * its {@code mission_id} and the rig's time in its {@code at}. The contract's examples are the one source of a valid row; a helper changes
 * only the members a test is about.
 */
final class MissionRows {

  static final String MISSION = WriteRig.MISSION;
  static final String AT = "2026-11-07T10:00:00+00:00";
  static final String DEFINITION =
      "{\"definition_ref\":\"evidence-review\",\"revision\":\"sha256:870206ac00f45ab28a6770c2e6551a4fdbfdf28f7472ba0d826d9f57086fc5be\"}";
  static final String UNGOVERNED = "{\"marker\":\"ungoverned\",\"label\":\"field notes\"}";

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private MissionRows() {}

  /** The contract's example row of {@code type}, of the rig's Mission and time. */
  static String row(String type) {
    return text(example(type));
  }

  /** {@link #row} with {@code definition} in its envelope. */
  static String row(String type, String definition) {
    ObjectNode row = example(type);
    row.set("definition", JSON.readTree(definition));
    return text(row);
  }

  /** {@link #row} with its stored {@code event_id} beside it, as a test seeds a ledger line ({@link WriteRig#encodedRow}). */
  static String withId(String eventId, String row) {
    return "{\"event_id\":\"" + eventId + "\"," + row.substring(1);
  }

  static String created() {
    return row("MissionCreated");
  }

  static String runStarted() {
    return row("MissionRunStarted");
  }

  /** A move from {@code from} (null: none) to {@code to}, triggered by {@code next}. */
  static String issued(String from, String to) {
    ObjectNode row = example("NextStepIssued");
    payload(row).put("from_step", from).put("step_id", to).put("event", "next");
    return text(row);
  }

  static String autocompleted(String step) {
    ObjectNode row = example("NextStepAutoCompleted");
    payload(row).put("step_id", step);
    return text(row);
  }

  static String decisionRequested(String step) {
    ObjectNode row = example("DecisionInputRequested");
    payload(row).put("step_id", step);
    row.set("definition", JSON.readTree(UNGOVERNED));
    return text(row);
  }

  static String decisionAnswered() {
    return row("DecisionInputAnswered");
  }

  /** The end of the Mission, from {@code from}. */
  static String completed(String from) {
    ObjectNode row = example("MissionRunCompleted");
    payload(row).put("from_step", from).put("event", "next");
    return text(row);
  }

  /** The ten further lifecycle rows of a Mission's history (#427). */
  static final List<String> LIFECYCLE_TYPES = List.of("SpecifyStarted", "SpecifyCompleted", "PlanStarted", "PlanCompleted",
      "TasksStarted", "TasksCompleted", "WPCreated", "ReviewerSelfApproval", "MissionReopened", "FollowUpRecorded");

  /** The four decision rows of a Mission's history (#427, #428). */
  static final List<String> DECISION_TYPES = List.of("DecisionPointOpened", "DecisionPointResolved", "DecisionPointDeferred",
      "DecisionPointCanceled");

  /** The eight further Mission-scope rows of #428. */
  static final List<String> FURTHER_TYPES = List.of("SignificanceEvaluated", "DecisionTimeoutExpired", "DecisionAuthorityDenied",
      "MissionStarted", "PhaseEntered", "MissionClosed", "MissionCompleted", "MissionCancelled");

  /** The three Retrospective rows (#436), new to the Mission's ledger. */
  static final List<String> RETROSPECTIVE_TYPES = List.of("RetrospectiveCaptured", "RetrospectiveCaptureFailed", "RetrospectiveSkipped");

  static String body(String... rows) {
    return "{\"rows\":[" + String.join(",", rows) + "],\"context\":" + WriteRig.context() + "}";
  }

  static String bodyExpecting(String previous, String... rows) {
    return "{\"rows\":[" + String.join(",", rows) + "],\"context\":" + WriteRig.context() + ",\"expectedPreviousEventId\":\"" + previous + "\"}";
  }

  /** The example file of {@code type}'s variant. */
  static Path exampleFile(String type) {
    return ContractSchemas.root().resolve("examples").resolve(type + "Row." + ("FollowUpRecorded".equals(type) ? "commit" : "row") + ".yaml");
  }

  private static ObjectNode example(String type) {
    ObjectNode row = (ObjectNode) ContractSchemas.yaml(exampleFile(type)).deepCopy();
    row.put("mission_id", MISSION);
    row.put("at", AT);
    return row;
  }

  private static ObjectNode payload(ObjectNode row) {
    return (ObjectNode) row.get("payload");
  }

  private static String text(JsonNode node) {
    return JSON.writeValueAsString(node);
  }
}
