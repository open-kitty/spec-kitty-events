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

  private static String golden(String key, String file) {
    var fixture = ConformanceTree.fixtures().stream().filter(f -> f.key().equals(key)).findFirst().orElseThrow();
    return new String(ConformanceTree.golden(fixture, file), java.nio.charset.StandardCharsets.UTF_8);
  }

  @Test
  void aGoldenPageIsValid() {
    assertThat(validator.validateMissions(golden("interleaved/two-missions", "missions.json"))).isEmpty();
    assertThat(validator.validateMissions(golden("referenced/mixed-log", "missions.json"))).isEmpty();
  }

  @Test
  void ac11bOneAddedUnknownPropertyFailsTheItemAndTheNestedWorkPackage() {
    ObjectNode page = (ObjectNode) JSON.readTree(golden("interleaved/two-missions", "missions.json"));
    ((ObjectNode) page.get("items").get(0)).put("surprise", 1);
    assertThat(validator.validateMissions(page.toString())).as("unknown member of an item").isNotEmpty();

    ObjectNode nested = (ObjectNode) JSON.readTree(golden("interleaved/two-missions", "missions.json"));
    ((ObjectNode) nested.get("items").get(0).get("workPackages").get(0)).put("surprise", 1);
    assertThat(validator.validateMissions(nested.toString())).as("unknown member nested in a work package").isNotEmpty();
  }

  @Test
  void aMissingRequiredMemberAndAWrongTypeFail() {
    ObjectNode page = (ObjectNode) JSON.readTree(golden("interleaved/two-missions", "missions.json"));
    ObjectNode missing = page.deepCopy();
    ((ObjectNode) missing.get("items").get(0)).remove("ledger");
    assertThat(validator.validateMissions(missing.toString())).isNotEmpty();
    ObjectNode wrong = page.deepCopy();
    ((ObjectNode) wrong.get("items").get(0)).put("wpTotal", "three");
    assertThat(validator.validateMissions(wrong.toString())).isNotEmpty();
    ObjectNode badLedger = page.deepCopy();
    ((ObjectNode) badLedger.get("items").get(0)).put("ledger", "draft");
    assertThat(validator.validateMissions(badLedger.toString())).as("ledger is a closed set").isNotEmpty();
    ObjectNode badDate = page.deepCopy();
    ((ObjectNode) badDate.get("items").get(0)).put("createdAt", "yesterday");
    assertThat(validator.validateMissions(badDate.toString())).as("format date-time is asserted").isNotEmpty();
  }

  @Test
  void aRequiredNullableMemberAcceptsNullButNotAbsence() {
    ObjectNode page = (ObjectNode) JSON.readTree(golden("interleaved/two-missions", "missions.json"));
    ObjectNode wp = (ObjectNode) page.get("items").get(0).get("workPackages").get(0);
    wp.putNull("state");
    wp.putNull("lastEventId");
    assertThat(validator.validateMissions(page.toString())).isEmpty();
    wp.remove("state");
    assertThat(validator.validateMissions(page.toString())).isNotEmpty();
  }

  @Test
  void theRetiredDerivedMembersAreRefused() {
    for (String retired : List.of("lifecycleStatus", "progress", "nextAction", "statusLaneCounts", "blockedCount", "acceptedAt", "lastActivityAt", "topology")) {
      ObjectNode page = (ObjectNode) JSON.readTree(golden("interleaved/two-missions", "missions.json"));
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
    assertThat(validator.validateStreamRefusal(409, "{\"status\":409,\"title\":\"x\",\"code\":\"out_of_range\",\"detail\":\"d\"}")).isEmpty();
    assertThat(validator.validateStreamRefusal(409, "{\"status\":400,\"title\":\"x\",\"code\":\"out_of_range\",\"detail\":\"d\"}")).isNotEmpty();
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
  void theFiveEventsAreTheOnesTheContractDefines() {
    JsonNode oneOf = validator.responseSchema("/events", "200", "text/event-stream").path("oneOf");
    assertThat(oneOf).hasSize(ContractValidator.EVENT_NAMES.size());
  }
}
