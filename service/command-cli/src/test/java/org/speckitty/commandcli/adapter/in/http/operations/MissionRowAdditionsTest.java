package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The members 13.0.0 adds to closed Mission rows by the Operator's rulings of 27 Dec (#436 WP09), as the write service's validator (the
 * contract's own schemas, {@link WriteSchemas}) takes them: each is optional, accepted on exactly the rows the ruling names and refused,
 * as any unknown member of a closed payload, on every other row. Each variant's valid example is the row probed.
 */
class MissionRowAdditionsTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private final WriteSchemas schemas = new WriteSchemas();

  /**
   * #261 (Q-8): {@code agent} and {@code model} sit beside the handle {@code actor} of the Mission lifecycle rows, every row whose payload
   * carries {@code actor} as text, and no other; each is text of at least one character, or null.
   */
  @Test
  void agentAndModelSitBesideTheActorHandleOfTheLifecycleRowsAndNowhereElse() throws IOException {
    Set<String> accepting = new TreeSet<>();
    for (String type : MissionPosition.LEDGER_TYPES) {
      JsonNode row = example(type);
      boolean handle = row.path("payload").has("actor") && !row.path("payload").get("actor").isObject();
      if (accepts(withPayload(row, "agent", "codex", "model", "example-model"))) accepting.add(type);
      if (!handle) continue;
      assertThat(accepts(withPayload(row, "agent", null, "model", null))).as(type + ": unknown is null").isTrue();
      assertThat(accepts(withPayload(row, "agent", "codex"))).as(type + ": each is optional").isTrue();
      assertThat(accepts(withPayload(row, "model", ""))).as(type + ": an empty model").isFalse();
      assertThat(accepts(withPayload(row, "agent", 7))).as(type + ": an agent that is no text").isFalse();
    }
    assertThat(accepting).containsExactlyInAnyOrder("MissionCreated", "MissionStarted", "MissionClosed", "MissionCompleted",
        "MissionCancelled", "PhaseEntered", "SpecifyStarted", "SpecifyCompleted", "PlanStarted", "PlanCompleted", "TasksStarted",
        "TasksCompleted", "WPCreated");
  }

  /**
   * #429 (Q-11): the optional {@code authority} record of a work-package transition goes on the step rows Core writes it on
   * (NextStepIssued, NextStepAutoCompleted, MissionRunCompleted) and on the refused step transition (StepTransitionRefused, Q-13), in its
   * two closed forms, and on no other row.
   */
  @Test
  void anAuthorityRecordGoesOnTheThreeStepRowsInItsTwoClosedForms() throws IOException {
    JsonNode asserted = JSON.readTree("{\"kind\":\"implementer\",\"basis\":\"asserted\"}");
    JsonNode verified = JSON.readTree("{\"kind\":\"operator\",\"basis\":\"verified\",\"source\":\"https://example.org/authority\"}");
    Set<String> accepting = new TreeSet<>();
    for (String type : MissionPosition.LEDGER_TYPES) {
      JsonNode row = example(type);
      if (!accepts(withPayload(row, "authority", asserted))) continue;
      accepting.add(type);
      assertThat(accepts(withPayload(row, "authority", verified))).as(type + ": verified, with its source").isTrue();
      assertThat(accepts(withPayload(row, "authority", JSON.readTree("{\"kind\":\"operator\",\"basis\":\"verified\"}"))))
          .as(type + ": verified without a source").isFalse();
      assertThat(accepts(withPayload(row, "authority", JSON.readTree("{\"kind\":\"operator\",\"basis\":\"asserted\",\"source\":\"https://x\"}"))))
          .as(type + ": asserted with a source").isFalse();
      assertThat(accepts(withPayload(row, "authority", JSON.readTree("{\"kind\":\"operator\",\"basis\":\"delegated\"}"))))
          .as(type + ": a basis of no closed form").isFalse();
      assertThat(accepts(withPayload(row, "authority", null))).as(type + ": null is no record").isFalse();
    }
    assertThat(accepting).containsExactlyInAnyOrder("NextStepIssued", "NextStepAutoCompleted", "MissionRunCompleted",
        "StepTransitionRefused");
  }

  /**
   * #393 (Q-9, Q-13): the guard outcomes of a step transition go on the two rows that record the transition taken (NextStepIssued, and
   * MissionRunCompleted for the final one) and on the row that records it refused (StepTransitionRefused), as the closed GuardOutcome a
   * progression's fact carries, and on no other row.
   */
  @Test
  void guardOutcomesGoOnTheTwoRowsThatRecordTheTransitionTaken() throws IOException {
    JsonNode outcomes = JSON.readTree("[{\"guard\":\"g\",\"result\":\"pass\"},"
        + "{\"guard\":\"h\",\"result\":\"fail\",\"blocking\":false,\"findings\":[{\"message\":\"m\",\"path\":\"p\",\"severity\":\"s\"}]}]");
    Set<String> accepting = new TreeSet<>();
    for (String type : MissionPosition.LEDGER_TYPES) {
      JsonNode row = example(type);
      if (!accepts(withPayload(row, "guard_outcomes", outcomes))) continue;
      accepting.add(type);
      assertThat(accepts(withPayload(row, "guard_outcomes", JSON.readTree("[{\"guard\":\"g\",\"result\":\"passed\"}]"))))
          .as(type + ": a result of no closed value").isFalse();
      assertThat(accepts(withPayload(row, "guard_outcomes", JSON.readTree("[{\"guard\":\"g\",\"result\":\"pass\",\"verdict\":\"ok\"}]"))))
          .as(type + ": an outcome is closed").isFalse();
      assertThat(accepts(withPayload(row, "guard_outcomes", JSON.readTree("[{\"guard\":\"g\",\"result\":\"fail\",\"findings\":[{\"path\":\"p\"}]}]"))))
          .as(type + ": a finding without its message").isFalse();
      assertThat(accepts(withPayload(row, "guard_outcomes", JSON.readTree("{\"guard\":\"g\",\"result\":\"pass\"}"))))
          .as(type + ": one outcome is no list").isFalse();
    }
    assertThat(accepting).containsExactlyInAnyOrder("NextStepIssued", "MissionRunCompleted", "StepTransitionRefused");
  }

  /**
   * #393 (Q-13): a refused step transition states why: its guard outcomes are required and never empty, where they are optional on the
   * rows of a transition taken. Its form is NextStepIssued's from_step, event and actor, with no step taken.
   */
  @Test
  void aRefusedStepTransitionCarriesAtLeastOneGuardOutcomeAndNoStep() throws IOException {
    JsonNode refused = example("StepTransitionRefused");
    assertThat(accepts(refused)).isTrue();
    ObjectNode none = (ObjectNode) refused.deepCopy();
    ((ObjectNode) none.get("payload")).remove("guard_outcomes");
    assertThat(accepts(none)).as("no guard outcomes").isFalse();
    assertThat(accepts(withPayload(refused, "guard_outcomes", JSON.createArrayNode()))).as("no outcome in the list").isFalse();
    assertThat(accepts(withPayload(refused, "from_step", null))).as("refused from no step held").isTrue();
    assertThat(accepts(withPayload(refused, "step_id", "plan"))).as("a step taken").isFalse();
    assertThat(accepts(withPayload(refused, "event", "next\n"))).as("an event with a trailing line break").isFalse();
    JsonNode issued = example("NextStepIssued");
    assertThat(accepts(withPayload(issued, "guard_outcomes", JSON.createArrayNode()))).as("NextStepIssued: an empty list").isTrue();
  }

  private boolean accepts(JsonNode row) {
    ObjectNode body = JSON.createObjectNode();
    body.putArray("rows").add(row);
    body.putObject("context").put("actor", "claude");
    return schemas.violations("MissionRowsRequest", body).isEmpty();
  }

  /** {@code row} with the payload members {@code pairs} (name, value, ...) set; a value is text, a number, a JSON node or null. */
  private static JsonNode withPayload(JsonNode row, Object... pairs) {
    ObjectNode copy = (ObjectNode) row.deepCopy();
    ObjectNode payload = (ObjectNode) copy.get("payload");
    for (int i = 0; i < pairs.length; i += 2) {
      String name = (String) pairs[i];
      Object value = pairs[i + 1];
      switch (value) {
        case null -> payload.putNull(name);
        case String text -> payload.put(name, text);
        case Integer number -> payload.put(name, number);
        case JsonNode node -> payload.set(name, node);
        default -> throw new IllegalArgumentException(value.toString());
      }
    }
    return copy;
  }

  /** The first valid example of the variant {@code type}. */
  private static JsonNode example(String type) throws IOException {
    try (Stream<Path> files = Files.list(ContractSchemas.root().resolve("examples"))) {
      Path file = files.filter(f -> f.getFileName().toString().startsWith(type + "Row.") && !f.getFileName().toString().contains(".invalid-"))
          .sorted().findFirst().orElseThrow();
      return ContractSchemas.yaml(file);
    }
  }
}
