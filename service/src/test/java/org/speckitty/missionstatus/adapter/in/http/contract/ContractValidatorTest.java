package org.speckitty.missionstatus.adapter.in.http.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.testsupport.ConformanceTree;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * AC-11b (and the reusable helper's own tests): the validator really honours {@code unevaluatedProperties}, required members, the
 * nullable type form and the format keywords, against hand-written valid and invalid documents and the contract's own examples.
 */
class ContractValidatorTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private final ContractValidator validator = ContractValidator.fromClasspath();

  private static final String TWO_MISSIONS = "interleaved/two-missions";
  private static final String OVERVIEW = "/missions/01J01000000000000000000001";

  /** The body a golden ledger's route answers, as {@code golden/routes.json} holds it. */
  private static ObjectNode golden(String key, String route) {
    var fixture = ConformanceTree.fixtures().stream().filter(f -> f.key().equals(key)).findFirst().orElseThrow();
    return (ObjectNode) JSON.readTree(ConformanceTree.golden(fixture, "routes.json")).get(route).get("body").deepCopy();
  }

  private List<String> validateOverview(ObjectNode overview) {
    return validator.validate(validator.responseSchema("/missions/{missionId}", "200", "application/json"), overview.toString());
  }

  @Test
  void aGoldenPageIsValid() {
    assertThat(validator.validateMissions(golden(TWO_MISSIONS, "/missions").toString())).isEmpty();
    assertThat(validator.validateMissions(golden("refusal/unparseable-line", "/missions").toString())).isEmpty();
    assertThat(validateOverview(golden(TWO_MISSIONS, OVERVIEW))).isEmpty();
  }

  @Test
  void ac11bOneAddedUnknownPropertyFailsTheItemAndTheNestedWorkPackage() {
    ObjectNode page = golden(TWO_MISSIONS, "/missions");
    ((ObjectNode) page.get("items").get(0)).put("surprise", 1);
    assertThat(validator.validateMissions(page.toString())).as("unknown member of an item").isNotEmpty();

    ObjectNode nested = golden(TWO_MISSIONS, OVERVIEW);
    ((ObjectNode) nested.get("workPackages").get(0)).put("surprise", 1);
    assertThat(validateOverview(nested)).as("unknown member nested in a work package").isNotEmpty();
  }

  @Test
  void aMissingRequiredMemberAndAWrongTypeFail() {
    ObjectNode page = golden(TWO_MISSIONS, "/missions");
    ObjectNode missing = page.deepCopy();
    ((ObjectNode) missing.get("items").get(0)).remove("ledger");
    assertThat(validator.validateMissions(missing.toString())).isNotEmpty();
    ObjectNode wrong = page.deepCopy();
    ((ObjectNode) wrong.get("items").get(0)).put("wpTotal", "three");
    assertThat(validator.validateMissions(wrong.toString())).isNotEmpty();
    ObjectNode badLedger = page.deepCopy();
    ((ObjectNode) badLedger.get("items").get(0)).put("ledger", "events_12");
    assertThat(validator.validateMissions(badLedger.toString())).as("ledger is a closed set, events_12 retired").isNotEmpty();
    ObjectNode badDate = golden(TWO_MISSIONS, OVERVIEW);
    ((ObjectNode) badDate.get("lastTransition")).put("at", "yesterday");
    assertThat(validateOverview(badDate)).as("the Instant form is asserted").isNotEmpty();
  }

  @Test
  void aRequiredNullableMemberAcceptsNullButNotAbsence() {
    ObjectNode overview = golden(TWO_MISSIONS, OVERVIEW);
    overview.putNull("lastTransition");
    assertThat(validateOverview(overview)).isEmpty();
    overview.remove("lastTransition");
    assertThat(validateOverview(overview)).isNotEmpty();
  }

  @Test
  void theRetiredMembersAreRefused() {
    for (String retired : List.of("lifecycleStatus", "progress", "nextAction", "createdAt", "head", "missionSlug", "reviewVerdict")) {
      ObjectNode page = golden(TWO_MISSIONS, "/missions");
      ((ObjectNode) page.get("items").get(0)).putNull(retired);
      assertThat(validator.validateMissions(page.toString())).as(retired).isNotEmpty();
    }
  }

  @Test
  void theProblemSchemasAcceptTheirShapesAndRefuseOthers() {
    assertThat(validator.validateProblem("{\"status\":500,\"title\":\"x\",\"code\":\"ledger_unparseable\"}")).isEmpty();
    assertThat(validator.validateProblem("{\"status\":200,\"title\":\"x\"}")).isNotEmpty();
    assertThat(validator.validateProblem("{\"status\":500,\"title\":\"x\",\"nope\":1}")).isNotEmpty();
    assertThat(validator.validatePageCursorRefusal("{\"status\":400,\"title\":\"x\",\"code\":\"invalid_page_cursor\"}")).isEmpty();
    assertThat(validator.validatePageCursorRefusal("{\"status\":400,\"title\":\"x\",\"code\":\"other\"}")).isNotEmpty();
    assertThat(validator.validateStreamRefusal(400, "{\"status\":400,\"title\":\"x\",\"code\":\"invalid_stream_cursor\",\"detail\":\"d\"}")).isEmpty();
    assertThat(validator.validateStreamRefusal(400, "{\"status\":409,\"title\":\"x\",\"code\":\"invalid_stream_cursor\",\"detail\":\"d\"}")).isNotEmpty();
    assertThat(validator.validateStreamRefusal(400, "{\"status\":400,\"title\":\"x\",\"code\":\"out_of_range\",\"detail\":\"d\"}")).as("a retired byte-cursor code").isNotEmpty();
  }

  @Test
  void everyEventSchemaAcceptsItsOwnExamplesAndRefusesAnAddedMember() {
    for (var entry : validator.eventSchemas().entrySet()) {
      List<String> examples = validator.examples(entry.getValue());
      assertThat(examples).as(entry.getKey() + " examples").isNotEmpty();
      for (String example : examples) {
        assertThat(validator.validateEventData(entry.getKey(), example)).as(entry.getKey() + " example").isEmpty();
        ObjectNode extra = (ObjectNode) JSON.readTree(example);
        extra.put("surprise", 1);
        assertThat(validator.validateEventData(entry.getKey(), extra.toString())).as(entry.getKey() + " with an unknown member").isNotEmpty();
      }
    }
  }

  @Test
  void anUnknownEventNameIsRefused() {
    assertThatThrownBy(() -> validator.validateEventData("heartbeat", "{}")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theEventsAreTheOnesTheContractDefines() {
    JsonNode oneOf = validator.responseSchema("/events", "200", "text/event-stream").path("oneOf");
    assertThat(oneOf).hasSize(ContractValidator.EVENT_NAMES.size());
  }
}
