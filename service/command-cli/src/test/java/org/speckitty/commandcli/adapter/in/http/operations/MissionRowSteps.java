package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The Cucumber-JVM steps of {@code tests/scenarios/mission-rows/} (#436, WP08; the {@code :command-cli} runner of
 * {@code tests/scenarios/jvm-runners.json}): the Mission route of a running write service, over HTTP, driven by the write contract's own
 * examples of each {@code MissionRow} variant ({@code contracts/mission-write/examples/<Type>Row.*.yaml}). Each scenario starts its own
 * service ({@link WriteRig}) and gives each row a Mission of its own. A selection that is empty fails, so no scenario passes on nothing.
 */
public class MissionRowSteps {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String KEY = "scenario.advance-1";

  /** One row a scenario writes: the example it came from, the Mission it is written to, and the row as sent. */
  private record Case(String example, String mission, String row) {}

  private WriteRig rig;
  private final List<Case> cases = new ArrayList<>();
  private final List<RawClient.Reply> replies = new ArrayList<>();
  private RawClient.Reply first;
  private byte[] ledgerBefore;
  private int nextMission;

  @After
  public void stopTheService() throws Exception {
    if (rig != null) rig.close();
  }

  @Given("every valid example of a Mission row variant")
  public void everyValidExample() throws IOException {
    examples(false);
  }

  @Given("every invalid example of a Mission row variant")
  public void everyInvalidExample() throws IOException {
    examples(true);
  }

  @Given("a valid Mission row whose event_type is {string}")
  public void aRowOfType(String type) {
    String mission = mission();
    cases.add(new Case(type, mission, MissionRows.runStarted().replace("MissionRunStarted", type).replace(WriteRig.MISSION, mission)));
  }

  @Given("a Mission write of two rows acknowledged under an Idempotency-Key")
  public void aKeyedWrite() throws Exception {
    first = rig().postKeyed("mission-rows", twoRows(), KEY);
    assertThat(first.status()).as(first.text()).isEqualTo(201);
    ledgerBefore = Files.readAllBytes(rig.missionLedger());
  }

  @When("each is written to its own new Mission through the Mission route")
  public void eachIsWritten() throws IOException {
    assertThat(cases).as("the rows selected").isNotEmpty();
    for (Case one : cases) {
      seedThePositionItMovesFrom(one);
      // sent as written: a row that carries an event_id must reach the service with it
      replies.add(rig().send(one.mission(), "mission-rows", MissionRows.body(one.row())));
    }
  }

  @When("the same rows are written again under the same key")
  public void theSameRowsAgain() {
    replies.add(rig.postKeyed("mission-rows", twoRows(), KEY));
  }

  @When("other rows are written under the same key")
  public void otherRowsUnderTheKey() {
    replies.add(rig.postKeyed("mission-rows", MissionRows.body(MissionRows.decisionAnswered()), KEY));
  }

  @Then("every write is acknowledged with one minted event_id")
  public void everyWriteIsAcknowledged() {
    for (int i = 0; i < cases.size(); i++) {
      RawClient.Reply reply = replies.get(i);
      assertThat(reply.status()).as(cases.get(i).example() + ": " + reply.text()).isEqualTo(201);
      assertThat(JSON.readTree(reply.body()).get("eventIds")).as(cases.get(i).example()).hasSize(1);
    }
  }

  @Then("every Mission ledger holds the row unchanged under row, beside that event_id")
  public void everyLedgerHoldsTheRow() throws IOException {
    for (int i = 0; i < cases.size(); i++) {
      Case one = cases.get(i);
      List<String> lines = Files.readAllLines(ledger(one.mission()));
      JsonNode stored = JSON.readTree(lines.getLast());
      assertThat(stored.get("event_id").asString()).as(one.example())
          .isEqualTo(JSON.readTree(replies.get(i).body()).get("eventIds").get(0).asString());
      assertThat(stored.has("idempotency_key")).as(one.example()).isFalse();
      assertThat(stored.get("row")).as(one.example()).isEqualTo(JSON.readTree(one.row()));
    }
  }

  @Then("every write is refused as malformed, naming its row")
  public void everyWriteIsRefusedAsMalformed() {
    for (int i = 0; i < cases.size(); i++) {
      RawClient.Reply reply = replies.get(i);
      assertThat(reply.status()).as(cases.get(i).example() + ": " + reply.text()).isEqualTo(400);
      JsonNode refusal = JSON.readTree(reply.body());
      assertThat(refusal.get("code").asString()).as(cases.get(i).example()).isEqualTo("REQUEST_MALFORMED");
      assertThat(refusal.get("instance").asString()).as(cases.get(i).example()).isEqualTo("#/rows/0");
    }
  }

  @Then("no Mission ledger is created")
  public void noLedgerIsCreated() {
    for (Case one : cases) {
      assertThat(ledger(one.mission())).as(one.example()).doesNotExist();
    }
  }

  @Then("the answer is the first acknowledgement, byte for byte")
  public void theFirstAcknowledgement() {
    RawClient.Reply retry = replies.getLast();
    assertThat(retry.status()).as(retry.text()).isEqualTo(201);
    assertThat(retry.body()).isEqualTo(first.body());
  }

  @Then("the write is refused with IDEMPOTENCY_KEY_REUSED")
  public void theKeyIsReused() {
    RawClient.Reply refused = replies.getLast();
    assertThat(refused.status()).as(refused.text()).isEqualTo(422);
    assertThat(JSON.readTree(refused.body()).get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
  }

  @Then("nothing is appended to the Mission's ledger")
  public void nothingIsAppended() throws IOException {
    assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(ledgerBefore);
  }

  /** The valid (or the invalid) examples of every variant, each for a Mission of its own. */
  private void examples(boolean invalid) throws IOException {
    for (String type : MissionPosition.LEDGER_TYPES) {
      List<Path> files;
      try (Stream<Path> listed = Files.list(ContractSchemas.root().resolve("examples"))) {
        files = listed.filter(file -> file.getFileName().toString().startsWith(type + "Row.")
            && file.getFileName().toString().contains(".invalid-") == invalid).sorted().toList();
      }
      assertThat(files).as("the examples of %s", type).isNotEmpty();
      for (Path file : files) {
        String mission = mission();
        ObjectNode row = (ObjectNode) ContractSchemas.yaml(file).deepCopy();
        if (row.has("mission_id")) row.put("mission_id", mission);
        cases.add(new Case(file.getFileName().toString(), mission, JSON.writeValueAsString(row)));
      }
    }
  }

  /** A row that moves the Mission from a step needs the Mission at that step: one NextStepIssued puts it there first. */
  private void seedThePositionItMovesFrom(Case one) {
    JsonNode row = JSON.readTree(one.row());
    if (!row.path("event_type").asString("").equals(MissionPosition.MISSION_RUN_COMPLETED) && !row.path("event_type").asString("")
        .equals(MissionPosition.NEXT_STEP_ISSUED)) return;
    JsonNode from = row.path("payload").path("from_step");
    if (!from.isString()) return;
    RawClient.Reply seeded = rig().postMission(one.mission(), "mission-rows",
        MissionRows.body(MissionRows.issued(null, from.asString()).replace(WriteRig.MISSION, one.mission())));
    assertThat(seeded.status()).as(seeded.text()).isEqualTo(201);
  }

  private String twoRows() {
    return MissionRows.body(MissionRows.runStarted(), MissionRows.issued(null, "assess"));
  }

  /** A Mission of its own for each row: a ULID no other row of the scenario names. */
  private String mission() {
    return String.format("01J6XW9KQT7M0YB3N4R5C%05d", nextMission++);
  }

  private Path ledger(String mission) {
    return rig().storage.resolve(mission).resolve("mission.events.jsonl");
  }

  private WriteRig rig() {
    if (rig == null) rig = WriteRig.start();
    return rig;
  }
}
