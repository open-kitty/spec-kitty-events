package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Mission-level route over real HTTP (spec-kitty-events#402): Mission-level rows land in the Mission's own ledger,
 * {@code <storage>/<missionId>/mission.events.jsonl}, under Mission continuity, never in the work packages' status ledger. Every refusal
 * asserts its code, reason and detail and that nothing was appended, so it fails when its check is removed.
 */
class MissionRowsIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String OTHER = "01J6XW9KQT7M0YB3N4R5CQZ2Z9";
  private static final String STALE_FROM_STEP = "urn:spec-kitty:write-refusal:stale_from_step";

  /** US1: a Mission without work packages, from its creation to its end, each write acknowledged with the ids the service minted. */
  @Test
  void aMissionWithoutWorkPackagesIsRecordedFromCreationToItsEnd() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      rig.replaceMission(WriteRig.MISSION, null);
      List<String> ids = new ArrayList<>();
      ids.addAll(acked(rig.post("mission-rows", MissionRows.body(MissionRows.created())), 1));
      ids.addAll(acked(rig.post("mission-rows", MissionRows.body(MissionRows.runStarted(), MissionRows.issued(null, "assess"))), 2));
      ids.addAll(acked(rig.post("mission-rows", MissionRows.body(MissionRows.decisionRequested("assess"))), 1));
      ids.addAll(acked(rig.post("mission-rows", MissionRows.body(MissionRows.decisionAnswered(), MissionRows.autocompleted("assess"),
          MissionRows.issued("assess", "report"))), 3));
      ids.addAll(acked(rig.post("mission-rows", MissionRows.body(MissionRows.completed("report"))), 1));

      List<String> lines = Files.readAllLines(rig.missionLedger());
      assertThat(lines).hasSize(8);
      List<String> types = new ArrayList<>();
      List<String> recordedIds = new ArrayList<>();
      for (String line : lines) {
        JsonNode row = JSON.readTree(line);
        types.add(row.get("event_type").asString());
        recordedIds.add(row.get("event_id").asString());
      }
      assertThat(types).containsExactly("MissionCreated", "MissionRunStarted", "NextStepIssued", "DecisionInputRequested",
          "DecisionInputAnswered", "NextStepAutoCompleted", "NextStepIssued", "MissionRunCompleted");
      assertThat(recordedIds).isEqualTo(ids).isSorted().doesNotHaveDuplicates();
      assertThat(rig.missionDirectory.resolve("mission.events.jsonl.lock")).exists();
      assertThat(rig.log()).as("no work-package ledger is created for a Mission-level write").doesNotExist();
    }
  }

  /**
   * US2: a second move from the same step is refused with 409 stale_from_step, and nothing is appended. The detail is fixed text: it
   * deliberately names neither the recorded position nor the row's from_step (WriteRefusal: the body never echoes row content); the caller
   * re-reads missionPosition.
   */
  @Test
  void aStaleMoveIsRefusedWithoutNamingAnyStepAndAppendsNothing() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess"), MissionRows.issued("assess", "report"))), 2);
      byte[] before = Files.readAllBytes(rig.missionLedger());
      RawClient.Reply stale = rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "close")));
      JsonNode body = assertRefusal(stale, 409, "TRANSITION_REJECTED", STALE_FROM_STEP);
      assertThat(body.get("detail").asString()).doesNotContain("report").doesNotContain("assess").contains("missionPosition");
      assertThat(body.get("instance").asString()).isEqualTo("#/rows/0");
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(before);
    }
  }

  /** US2: a back-edge the definition allows is recorded: Events applies no graph. */
  @Test
  void aBackEdgeIsRecorded() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess"), MissionRows.issued("assess", "report"))), 2);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued("report", "assess"))), 1);
    }
  }

  /** After the end the position is "ended, from X": a move from X is recorded, one from elsewhere is stale. */
  @Test
  void aMoveAfterTheEndNamesTheStepTheMissionEndedFrom() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "report"), MissionRows.completed("report"))), 2);
      assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued("close", "assess"))), 409, "TRANSITION_REJECTED",
          STALE_FROM_STEP);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued("report", "assess"))), 1);
    }
  }

  /** The first move ever names no step; a named first move, and a null one once a step is held, are stale. */
  @Test
  void theFirstMoveNamesNoStep() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      rig.replaceMission(WriteRig.MISSION, null);
      JsonNode named = assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 409,
          "TRANSITION_REJECTED", STALE_FROM_STEP);
      assertThat(named.get("detail").asString()).doesNotContain("assess").doesNotContain("report");
      assertThat(rig.missionLedger()).as("a refused first write creates no ledger").doesNotExist();
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess"))), 1);
      assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "report"))), 409, "TRANSITION_REJECTED", STALE_FROM_STEP);
    }
  }

  /**
   * The final move always leaves a step (Operator ruling of 26 December 2026, "from_step required on end"): a MissionRunCompleted with a
   * null from_step is refused by its form, even as a Mission's first move, and nothing is created.
   */
  @Test
  void anEndFromNoStepIsRefusedByItsForm() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      rig.replaceMission(WriteRig.MISSION, null);
      JsonNode body = assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.completed(null))), 400, "REQUEST_MALFORMED", null);
      assertThat(body.get("instance").asString()).isEqualTo("#/rows/0");
      assertThat(rig.missionLedger()).as("a refused first write creates no ledger").doesNotExist();
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess"), MissionRows.completed("assess"))), 2);
    }
  }

  /** A write is all or nothing: a stale second move refuses the first row too, and the instance names the row. */
  @Test
  void aWriteLandsWholeOrNotAtAll() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess"))), 1);
      byte[] before = Files.readAllBytes(rig.missionLedger());
      RawClient.Reply refused = rig.post("mission-rows", MissionRows.body(MissionRows.decisionAnswered(), MissionRows.issued("assess", "report"),
          MissionRows.issued("assess", "close")));
      JsonNode body = assertRefusal(refused, 409, "TRANSITION_REJECTED", STALE_FROM_STEP);
      assertThat(body.get("instance").asString()).isEqualTo("#/rows/2");
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(before);
    }
  }

  /** US5: a retry under the same key replays the first acknowledgement and appends nothing; other rows under it are 422. */
  @Test
  void aRetryUnderTheSameKeyReplaysAndOtherRowsUnderItAreRefused() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String body = MissionRows.body(MissionRows.runStarted(), MissionRows.issued(null, "assess"));
      RawClient.Reply first = rig.postKeyed("mission-rows", body, "advance-1");
      acked(first, 2);
      assertThat(Files.readString(rig.missionLedger())).contains("\"idempotency_key\": \"advance-1\"");
      byte[] before = Files.readAllBytes(rig.missionLedger());
      RawClient.Reply replay = rig.postKeyed("mission-rows", body, "advance-1");
      assertThat(replay.status()).as(replay.text()).isEqualTo(201);
      JsonNode ack = JSON.readTree(replay.body());
      assertThat(ack.get("replayed").asBoolean()).isTrue();
      assertThat(ack.get("appendedLines").asInt()).isZero();
      assertThat(WriteRig.ackedIds(replay)).isEqualTo(WriteRig.ackedIds(first));
      assertThat(ContractSchemas.violations("DurabilityAck", replay.body())).isEmpty();
      assertRefusal(rig.postKeyed("mission-rows", MissionRows.body(MissionRows.runStarted()), "advance-1"), 422, "IDEMPOTENCY_KEY_REUSED", null);
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(before);
      // without a key the same rows are a new write, and the state check still guards the move
      assertRefusal(rig.post("mission-rows", body), 409, "TRANSITION_REJECTED", STALE_FROM_STEP);
    }
  }

  /** US2: a named expected tail is checked; without one the tail is not. */
  @Test
  void theExpectedTailIsCheckedWhenNamed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String last = acked(rig.post("mission-rows", MissionRows.body(MissionRows.runStarted(), MissionRows.issued(null, "assess"))), 2).get(1);
      byte[] before = Files.readAllBytes(rig.missionLedger());
      String stale = last.substring(0, 25) + (last.endsWith("0") ? "1" : "0");
      assertRefusal(rig.post("mission-rows", MissionRows.bodyExpecting(stale, MissionRows.decisionAnswered())), 409, "TRANSITION_REJECTED",
          "urn:spec-kitty:write-refusal:stale_previous_event");
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(before);
      acked(rig.post("mission-rows", MissionRows.bodyExpecting(last, MissionRows.decisionAnswered())), 1);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.decisionAnswered())), 1);
    }
  }

  /** Kinds: a work-package row on the Mission route, and a Mission-level row on a work-package route, are malformed. */
  @Test
  void aWorkPackageRowOnTheMissionRouteAndAMissionRowOnAWorkPackageRouteAreMalformed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] status = Files.readAllBytes(rig.log());
      String wpRow = WriteRig.sent(WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2EY"));
      JsonNode body = assertRefusal(rig.post("mission-rows", MissionRows.body(wpRow)), 400, "REQUEST_MALFORMED", null);
      assertThat(body.get("detail").asString()).isEqualTo(WriteBodies.NOT_MISSION_LEVEL);
      assertThat(body.get("instance").asString()).isEqualTo("#/rows/0");
      String nextInvoked = MissionRows.runStarted().replace("MissionRunStarted", "MissionNextInvoked");
      assertThat(JSON.readTree(rig.post("mission-rows", MissionRows.body(nextInvoked)).body()).get("detail").asString())
          .isEqualTo(WriteBodies.NOT_MISSION_LEVEL);
      assertRefusal(rig.post("unit", "{\"wpId\":\"WP01\",\"rows\":[" + MissionRows.issued(null, "assess") + "],\"context\":"
          + WriteRig.context() + "}"), 400, "REQUEST_MALFORMED", null);
      assertThat(rig.missionLedger()).doesNotExist();
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(status);
    }
  }

  /** Identity and form: a row naming another Mission, one not of its persisted-row form, one carrying an id or a key, are malformed. */
  @Test
  void aRowOfAnotherMissionOrNotOfItsFormIsMalformed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String other = "01J6XW9KQT7M0YB3N4R5CQZ2Z9";
      assertThat(detail(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess").replace(WriteRig.MISSION, other)))))
          .isEqualTo("A row names another Mission than the request path.");
      assertThat(detail(rig.post("mission-rows", MissionRows.body(MissionRows.created().replace("\"aggregate_id\":\"" + WriteRig.MISSION,
          "\"aggregate_id\":\"" + other))))).isEqualTo(RowSubject.OTHER_AGGREGATE);
      assertThat(detail(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess").replace(",\"definition\":"
          + MissionRows.DEFINITION, ""))))).contains("payload.definition");
      assertThat(detail(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "two words")))))
          .contains("payload.step_id");
      assertThat(detail(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess").replace("\"event\":\"next\"",
          "\"event\":null"))))).contains("payload.event");
      // sent as written: the rig's post would strip the event_id
      assertRefusal(rig.send(WriteRig.MISSION, "mission-rows", MissionRows.body("{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2EY\","
          + MissionRows.runStarted().substring(1))), 400, "REQUEST_MALFORMED", null);
      assertRefusal(rig.post("mission-rows", MissionRows.body("{\"idempotency_key\":\"k\"," + MissionRows.runStarted().substring(1))), 400,
          "REQUEST_MALFORMED", null);
      assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.runStarted().replace("2026-11-07T10:00:00+00:00",
          "2026-11-07T10:00:00Z"))), 400, "REQUEST_MALFORMED", null);
      assertRefusal(rig.post("mission-rows", "{\"rows\":[],\"context\":" + WriteRig.context() + "}"), 400, "REQUEST_MALFORMED", null);
      assertRefusal(rig.post("mission-rows", MissionRows.bodyExpecting("not-a-ulid", MissionRows.runStarted())), 400, "REQUEST_MALFORMED", null);
      assertThat(rig.missionLedger()).doesNotExist();
    }
  }

  /**
   * The ten lifecycle-envelope rows of a Mission's history (#427): each is recorded in the Mission's own ledger, in order, and none moves
   * the position (form checks only): a move from the step held before them is still the next move.
   */
  @Test
  void theTenLifecycleEnvelopeRowsAreRecordedAndMoveNothing() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] status = Files.readAllBytes(rig.log());
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.created(), MissionRows.issued(null, "assess"))), 2);
      String[] rows = MissionRows.LIFECYCLE_TYPES.stream().map(MissionRows::lifecycle).toArray(String[]::new);
      acked(rig.post("mission-rows", MissionRows.body(rows)), 10);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 1);
      List<String> types = new ArrayList<>();
      for (String line : Files.readAllLines(rig.missionLedger())) {
        types.add(JSON.readTree(line).get("event_type").asString());
      }
      List<String> expected = new ArrayList<>(List.of("MissionCreated", "NextStepIssued"));
      expected.addAll(MissionRows.LIFECYCLE_TYPES);
      expected.add("NextStepIssued");
      assertThat(types).containsExactlyElementsOf(expected);
      assertThat(Files.readAllBytes(rig.log())).as("the work packages' ledger is not written").isEqualTo(status);
    }
  }

  /**
   * Each of the ten lifecycle-envelope rows is refused, and appends nothing, without its definition, with a null or a non-ULID mission_id,
   * naming another Mission, or (a Mission-subject row) with another Mission's aggregate_id; the two work-package rows keep the work package
   * as their aggregate. A work-package route refuses each of them.
   */
  @Test
  void eachLifecycleEnvelopeRowNotOfItsFormOrOfAnotherMissionIsMalformed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] status = Files.readAllBytes(rig.log());
      String other = "01J6XW9KQT7M0YB3N4R5CQZ2Z9";
      String mission = "\"mission_id\":\"" + WriteRig.MISSION + "\"";
      for (String type : MissionRows.LIFECYCLE_TYPES) {
        String row = MissionRows.lifecycle(type);
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(",\"definition\":" + MissionRows.DEFINITION, "")))))
            .as(type).contains("payload.definition");
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(",\"definition\":" + MissionRows.DEFINITION,
            ",\"definition\":{\"marker\":\"governed\"}"))))).as(type).contains("payload.definition");
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(mission, "\"mission_id\":null")))))
            .as(type).isEqualTo(RowSubject.MISSING_MISSION_LEVEL);
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(mission, "\"mission_id\":\"field-survey\"")))))
            .as(type).isEqualTo(RowSubject.OTHER_MISSION);
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(mission, "\"mission_id\":\"" + other + "\"")))))
            .as(type).isEqualTo(RowSubject.OTHER_MISSION);
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace("\"payload\":{", "\"payload\":{\"zz\":1,")))))
            .as(type).contains("payload.zz");
        if (RowSubject.WORK_PACKAGE_AGGREGATE.contains(type)) {
          assertThat(row).contains("\"aggregate_id\":\"WP01\"");
        } else {
          assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace("\"aggregate_id\":\"" + WriteRig.MISSION,
              "\"aggregate_id\":\"" + other))))).as(type).isEqualTo(RowSubject.OTHER_AGGREGATE);
          assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace("\"aggregate_id\":\"" + WriteRig.MISSION,
              "\"aggregate_id\":\"field-survey"))))).as(type).isEqualTo(RowSubject.OTHER_AGGREGATE);
        }
        assertRefusal(rig.post("unit", "{\"wpId\":\"WP01\",\"rows\":[" + row + "],\"context\":" + WriteRig.context() + "}"), 400,
            "REQUEST_MALFORMED", null);
      }
      assertThat(rig.missionLedger()).doesNotExist();
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(status);
    }
  }

  /**
   * The four decision-envelope rows of a Mission's history (#427, #428), under a reference and under a marker: each is recorded in the
   * Mission's own ledger as sent, with its {@code at} and a minted {@code event_id}, and none moves the position: a move from the step held
   * before them is still the next move. No decision rule is applied (Core enforces "deferred may be followed by resolved; canceled is
   * final"): a decision canceled and then resolved, deferred after its cancellation, or resolved before it is opened, is recorded.
   */
  @Test
  void theFourDecisionEnvelopeRowsAreRecordedAndMoveNothing() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] status = Files.readAllBytes(rig.log());
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.created(), MissionRows.issued(null, "assess"))), 2);
      String resolved = MissionRows.decision("DecisionPointResolved", MissionRows.DEFINITION);
      acked(rig.post("mission-rows", MissionRows.body(resolved, MissionRows.decision("DecisionPointOpened", MissionRows.UNGOVERNED),
          MissionRows.decision("DecisionPointCanceled", MissionRows.DEFINITION), resolved,
          MissionRows.decision("DecisionPointDeferred", MissionRows.UNGOVERNED))), 5);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 1);
      List<String> lines = Files.readAllLines(rig.missionLedger());
      List<String> types = new ArrayList<>();
      for (String line : lines) {
        types.add(JSON.readTree(line).get("event_type").asString());
      }
      assertThat(types).containsExactly("MissionCreated", "NextStepIssued", "DecisionPointResolved", "DecisionPointOpened",
          "DecisionPointCanceled", "DecisionPointResolved", "DecisionPointDeferred", "NextStepIssued");
      JsonNode opened = JSON.readTree(lines.get(3));
      assertThat(opened.get("at").asString()).isEqualTo(MissionRows.AT);
      assertThat(opened.has("timestamp")).isFalse();
      assertThat(opened.get("event_id").asString()).hasSize(26);
      assertThat(opened.get("payload").get("definition")).isEqualTo(JSON.readTree(MissionRows.UNGOVERNED));
      assertThat(Files.readAllBytes(rig.log())).as("the work packages' ledger is not written").isEqualTo(status);
    }
  }

  /**
   * Each of the four decision-envelope rows is refused, and appends nothing, without its definition or with an undeclared marker, with a null or a
   * non-ULID mission_id, naming another Mission, with an unknown payload member, with its time named timestamp instead of at, or with an
   * at ahead of the service clock. A work-package route refuses each of them.
   */
  @Test
  void eachDecisionEnvelopeRowNotOfItsFormOrOfAnotherMissionIsMalformed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] status = Files.readAllBytes(rig.log());
      String other = "01J6XW9KQT7M0YB3N4R5CQZ2Z9";
      String mission = "\"mission_id\":\"" + WriteRig.MISSION + "\"";
      for (String type : MissionRows.DECISION_TYPES) {
        String row = MissionRows.decision(type, MissionRows.DEFINITION);
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(",\"definition\":" + MissionRows.DEFINITION, "")))))
            .as(type).contains("payload.definition");
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(",\"definition\":" + MissionRows.DEFINITION,
            ",\"definition\":{\"marker\":\"governed\"}"))))).as(type).contains("payload.definition");
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(mission, "\"mission_id\":null")))))
            .as(type).isEqualTo(RowSubject.MISSING_MISSION_LEVEL);
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(mission, "\"mission_id\":\"field-survey\"")))))
            .as(type).isEqualTo(RowSubject.OTHER_MISSION);
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(mission, "\"mission_id\":\"" + other + "\"")))))
            .as(type).isEqualTo(RowSubject.OTHER_MISSION);
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace("\"payload\":{", "\"payload\":{\"zz\":1,")))))
            .as(type).contains("payload.zz");
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace("{\"at\":", "{\"timestamp\":"))))).as(type)
            .contains("member at does not");
        JsonNode ahead = assertRefusal(rig.post("mission-rows", MissionRows.body(row.replace("{\"at\":\"" + MissionRows.AT,
            "{\"at\":\"2999-01-01T00:00:00+00:00"))), 400, "REQUEST_MALFORMED", null);
        assertThat(ahead.get("detail").asString()).as("names the member the row records its time in").startsWith("The row's at ")
            .doesNotContain("timestamp");
        assertRefusal(rig.post("unit", "{\"wpId\":\"WP01\",\"rows\":[" + row + "],\"context\":" + WriteRig.context() + "}"), 400,
            "REQUEST_MALFORMED", null);
      }
      // #428: a resolved row means resolved only; a deferral or a cancellation is its own row
      String resolved = MissionRows.decision("DecisionPointResolved", MissionRows.DEFINITION);
      for (String outcome : List.of("deferred", "canceled")) {
        assertThat(detail(rig.post("mission-rows", MissionRows.body(resolved.replace("\"terminal_outcome\":\"resolved\",\"final_answer\":\"survey\"",
            "\"terminal_outcome\":\"" + outcome + "\",\"final_answer\":null"))))).as(outcome).contains("payload.terminal_outcome");
      }
      assertThat(detail(rig.post("mission-rows", MissionRows.body(MissionRows.decision("DecisionPointDeferred", MissionRows.DEFINITION)
          .replace("\"payload\":{", "\"payload\":{\"deferred_until\":\"" + MissionRows.AT + "\","))))).contains("payload.deferred_until");
      assertThat(rig.missionLedger()).doesNotExist();
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(status);
    }
  }

  /**
   * The eight further Mission-scope rows brought into #428 (three in the journal envelope, five in the lifecycle envelope) are recorded in
   * the Mission's own ledger as sent, each with a minted event_id, and none moves the position: a move from the step held before them is
   * still the next move, and one from elsewhere is still stale (PhaseEntered records a phase, MissionStarted and MissionCompleted no step).
   */
  @Test
  void theEightFurtherMissionScopeRowsAreRecordedAndMoveNothing() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] status = Files.readAllBytes(rig.log());
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.created(), MissionRows.issued(null, "assess"))), 2);
      String[] rows = MissionRows.FURTHER_TYPES.stream().map(MissionRows::further).toArray(String[]::new);
      acked(rig.post("mission-rows", MissionRows.body(rows)), 8);
      assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued("implement", "report"))), 409, "TRANSITION_REJECTED",
          STALE_FROM_STEP);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 1);
      List<String> types = new ArrayList<>();
      for (String line : Files.readAllLines(rig.missionLedger())) {
        JsonNode row = JSON.readTree(line);
        types.add(row.get("event_type").asString());
        assertThat(row.get("event_id").asString()).hasSize(26);
      }
      List<String> expected = new ArrayList<>(List.of("MissionCreated", "NextStepIssued"));
      expected.addAll(MissionRows.FURTHER_TYPES);
      expected.add("NextStepIssued");
      assertThat(types).containsExactlyElementsOf(expected);
      assertThat(Files.readAllBytes(rig.log())).as("the work packages' ledger is not written").isEqualTo(status);
    }
  }

  /**
   * Each of the eight further rows is refused, and appends nothing, without its definition, naming another Mission, or with an unknown
   * payload member; a work-package route refuses each of them.
   */
  @Test
  void eachFurtherMissionScopeRowNotOfItsFormOrOfAnotherMissionIsMalformed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] status = Files.readAllBytes(rig.log());
      String mission = "\"mission_id\":\"" + WriteRig.MISSION + "\"";
      for (String type : MissionRows.FURTHER_TYPES) {
        String row = MissionRows.further(type);
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(",\"definition\":" + MissionRows.DEFINITION, "")))))
            .as(type).contains("payload.definition");
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(mission, "\"mission_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2Z9\"")))))
            .as(type).isEqualTo(RowSubject.OTHER_MISSION);
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace("\"payload\":{", "\"payload\":{\"zz\":1,")))))
            .as(type).contains("payload.zz");
        assertRefusal(rig.post("unit", "{\"wpId\":\"WP01\",\"rows\":[" + row + "],\"context\":" + WriteRig.context() + "}"), 400,
            "REQUEST_MALFORMED", null);
      }
      assertThat(rig.missionLedger()).doesNotExist();
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(status);
    }
  }

  /**
   * An Idempotency-Key is scoped to one ledger (the mission-rows path: "this route and the work-package routes never replay each other's
   * writes"): the same key on a work-package write and on a Mission-level write is two writes, each appended to its own ledger, and each
   * replays on its own route with its own acknowledgement, appending nothing.
   */
  @Test
  void theSameKeyOnTheWorkPackageAndTheMissionRoutesIsTwoWritesEachReplayingOnItsOwn() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String unit = WriteRig.unit(WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2EY"));
      String rows = MissionRows.body(MissionRows.issued(null, "assess"));
      RawClient.Reply workPackage = rig.postKeyed("unit", unit, "shared-key-1");
      assertThat(workPackage.status()).as(workPackage.text()).isEqualTo(201);
      List<String> missionIds = acked(rig.postKeyed("mission-rows", rows, "shared-key-1"), 1);
      assertThat(WriteRig.ackedIds(workPackage)).doesNotContainAnyElementsOf(missionIds);
      assertThat(Files.readString(rig.log())).contains("\"idempotency_key\": \"shared-key-1\"");
      assertThat(Files.readString(rig.missionLedger())).contains("\"idempotency_key\": \"shared-key-1\"");
      byte[] status = Files.readAllBytes(rig.log());
      byte[] mission = Files.readAllBytes(rig.missionLedger());

      RawClient.Reply missionReplay = rig.postKeyed("mission-rows", rows, "shared-key-1");
      assertThat(missionReplay.status()).as(missionReplay.text()).isEqualTo(201);
      assertThat(JSON.readTree(missionReplay.body()).get("replayed").asBoolean()).isTrue();
      assertThat(WriteRig.ackedIds(missionReplay)).isEqualTo(missionIds);
      RawClient.Reply workPackageReplay = rig.postKeyed("unit", unit, "shared-key-1");
      assertThat(workPackageReplay.status()).as(workPackageReplay.text()).isEqualTo(201);
      assertThat(WriteRig.ackedIds(workPackageReplay)).isEqualTo(WriteRig.ackedIds(workPackage));
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(status);
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(mission);
    }
  }

  /**
   * Concurrent writers of one Mission (S1b: two performers advancing it at once): parallel first moves of a Mission with no ledger are
   * serialized by the Mission ledger's turn and lock, so exactly one is recorded (201) and every other is refused as stale (409
   * stale_from_step: the position it named, none, is no longer the recorded one), and the ledger holds one line. Each request is sent on its
   * own thread, released together.
   */
  @Test
  void parallelFirstMovesRecordExactlyOne() throws Exception {
    int writers = 6;
    try (WriteRig rig = WriteRig.start()) {
      rig.replaceMission(WriteRig.MISSION, null);
      java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
      java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(writers);
      List<java.util.concurrent.Future<RawClient.Reply>> replies = new ArrayList<>();
      try {
        for (int i = 0; i < writers; i++) {
          String to = "step-" + i;
          replies.add(pool.submit(() -> {
            start.await();
            return rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, to)));
          }));
        }
        start.countDown();
        int recorded = 0;
        for (java.util.concurrent.Future<RawClient.Reply> future : replies) {
          RawClient.Reply reply = future.get(60, java.util.concurrent.TimeUnit.SECONDS);
          if (reply.status() == 201) {
            recorded++;
          } else {
            assertRefusal(reply, 409, "TRANSITION_REJECTED", STALE_FROM_STEP);
          }
        }
        assertThat(recorded).isEqualTo(1);
      } finally {
        pool.shutdownNow();
      }
      assertThat(Files.readAllLines(rig.missionLedger())).hasSize(1);
    }
  }

  /** US4: the two ledgers are independent: a Mission-level write neither reads nor changes the work packages' ledger, and vice versa. */
  @Test
  void theMissionLedgerAndTheWorkPackageLedgerAreIndependent() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] status = Files.readAllBytes(rig.log());
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess"))), 1);
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(status);
      byte[] mission = Files.readAllBytes(rig.missionLedger());
      assertThat(rig.post("unit", WriteRig.unit(WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2EY"))).status()).isEqualTo(201);
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(mission);
    }
  }

  /** A Mission ledger holding a row of another Mission was not written through this service: the write is refused and appends nothing. */
  @Test
  void aMissionLedgerHoldingAnotherMissionsRowIsNotThisMissions() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String foreign = WriteRig.encodedRow(MissionRows.runStarted().replace(WriteRig.MISSION, OTHER).replace("{\"row_version\"",
          "{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2EY\",\"row_version\""));
      String own = WriteRig.encodedRow(MissionRows.runStarted().replace("{\"row_version\"",
          "{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2EZ\",\"row_version\""));
      Files.writeString(rig.missionLedger(), own + "\n" + "{\"payload\":\"text\"}\n" + foreign);
      byte[] before = Files.readAllBytes(rig.missionLedger());
      JsonNode body = assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.decisionAnswered())), 404, "MISSION_NOT_FOUND", null);
      assertThat(body.get("detail").asString()).isEqualTo("The Mission's ledger holds rows of another Mission.");
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(before);
    }
  }

  /**
   * A row of another Mission in the status ledger makes the Mission unknown for its own ledger too (Operator ruling of 26 December 2026,
   * "Write routes too"): a mission-rows write and a repair of the Mission ledger are refused 404 MISSION_NOT_FOUND and touch nothing. The
   * control: the same Mission with its status ledger's own rows only takes the write.
   */
  @Test
  void aRowOfAnotherMissionInTheStatusLedgerRefusesTheMissionLedgersWriteAndRepair() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String own = Files.readString(rig.log());
      rig.seedLog(own + WriteRig.encodedRow(WriteRig.factRow("00000000000000000000000009", "WP01", "admission", "{}", null))
          .replace(WriteRig.MISSION, OTHER) + "\n");
      JsonNode body = assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess"))), 404, "MISSION_NOT_FOUND",
          null);
      assertThat(body.get("detail").asString()).isEqualTo("The Mission's status event log holds rows of another Mission.");
      assertThat(rig.missionLedger()).as("a refused first write creates no ledger").doesNotExist();

      String fragment = "{\"event_id\": \"01J6XW9KQT7M0YB3";
      Files.writeString(rig.missionLedger(), WriteRig.encodedRow(MissionRows.issued(null, "assess").replace("{\"row_version\"",
          "{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2EZ\",\"row_version\"")) + "\n" + fragment);
      byte[] before = Files.readAllBytes(rig.missionLedger());
      assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 404, "MISSION_NOT_FOUND", null);
      assertRefusal(rig.postRepair(WriteRig.MISSION, repairOf("mission")), 404, "MISSION_NOT_FOUND", null);
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(before);
      assertThat(rig.missionDirectory.resolve("mission.events.jsonl.torn")).doesNotExist();

      rig.seedLog(own);
      assertThat(repairAck(rig.postRepair(WriteRig.MISSION, repairOf("mission"))).get("action").asString()).isEqualTo("quarantined");
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 1);
    }
  }

  /**
   * A row of another Mission in the Mission's own ledger makes the Mission unknown for its status ledger too (Operator ruling of 26 December
   * 2026, "Write routes too"): a work-package write, unit or batch, and a repair of the status ledger are refused 404 MISSION_NOT_FOUND and
   * touch nothing, also for a Mission whose status ledger is not there yet. The control: without the row the same writes are taken.
   */
  @Test
  void aRowOfAnotherMissionInTheMissionLedgerRefusesWorkPackageWritesAndTheStatusRepair() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String own = WriteRig.encodedRow(MissionRows.runStarted().replace("{\"row_version\"",
          "{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2EZ\",\"row_version\""));
      String foreign = WriteRig.encodedRow(MissionRows.runStarted().replace(WriteRig.MISSION, OTHER).replace("{\"row_version\"",
          "{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2EY\",\"row_version\""));
      Files.writeString(rig.missionLedger(), own + "\n" + foreign + "\n");
      Files.writeString(rig.log(), Files.readString(rig.log()) + "{\"event_id\": \"01J6XW9KQT7M0YB3");
      byte[] status = Files.readAllBytes(rig.log());

      String unit = WriteRig.unit(WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2F1"));
      JsonNode body = assertRefusal(rig.post("unit", unit), 404, "MISSION_NOT_FOUND", null);
      assertThat(body.get("detail").asString()).isEqualTo("The Mission's ledger holds rows of another Mission.");
      assertRefusal(rig.post("batch", WriteRig.batch(unit)), 404, "MISSION_NOT_FOUND", null);
      assertRefusal(rig.repair(), 404, "MISSION_NOT_FOUND", null);
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(status);
      assertThat(rig.quarantine()).doesNotExist();
      Files.delete(rig.log());
      assertRefusal(rig.post("unit", unit), 404, "MISSION_NOT_FOUND", null);
      assertThat(rig.log()).as("a refused first write creates no ledger").doesNotExist();

      Files.write(rig.log(), status);
      Files.writeString(rig.missionLedger(), own + "\n");
      assertThat(rig.repair().status()).isEqualTo(200);
      assertThat(rig.post("unit", unit).status()).isEqualTo(201);
    }
  }

  /**
   * A complete line of the Mission's ledger that is no Mission-level row of the Mission (one rule with the read service's ledger_unparseable:
   * not JSON, an empty object, a row of another event_type, a row without its Mission) is a defined refusal, 409 LEDGER_UNPARSEABLE, never
   * a 500, and nothing is appended. The control: the same ledger without the line takes the write.
   */
  @Test
  void aCompleteLineThatIsNoRowOfTheMissionIsRefusedAsUnparseable() throws Exception {
    String own = WriteRig.encodedRow(MissionRows.issued(null, "assess").replace("{\"row_version\"",
        "{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2EZ\",\"row_version\""));
    String foo = WriteRig.encodedRow(MissionRows.runStarted().replace("MissionRunStarted", "Foo").replace("{\"row_version\"",
        "{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2F0\",\"row_version\""));
    for (String bad : List.of("{\"event_id\": \"01J6", "{}", foo, "[1]")) {
      try (WriteRig rig = WriteRig.start()) {
        Files.writeString(rig.missionLedger(), own + "\n" + bad + "\n");
        byte[] before = Files.readAllBytes(rig.missionLedger());
        JsonNode body = assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 409,
            "LEDGER_UNPARSEABLE", null);
        assertThat(body.get("detail").asString()).as(bad).doesNotContain("01J6").doesNotContain("Foo").doesNotContain("assess");
        assertThat(Files.readAllBytes(rig.missionLedger())).as(bad).isEqualTo(before);
        Files.writeString(rig.missionLedger(), own + "\n");
        acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 1);
      }
    }
  }

  /**
   * A torn last line of the Mission's ledger (review must-fix 2): a write is refused and changes nothing, as on the status log; the repair
   * with ledger mission (the default still repairs the status log) quarantines the fragment beside the Mission's ledger, and the next write
   * succeeds. Before the fix the repair reached only the status log, so the Mission was blocked for good.
   */
  @Test
  void aTornTailOfTheMissionLedgerIsRepairedAndTheNextWriteSucceeds() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      rig.replaceMission(WriteRig.MISSION, null);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess"))), 1);
      String whole = Files.readString(rig.missionLedger());
      String fragment = "{\"event_id\": \"01J6XW9KQT7M0YB3";
      Files.writeString(rig.missionLedger(), whole + fragment);
      byte[] before = Files.readAllBytes(rig.missionLedger());

      assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 500,
          "STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED", null);
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(before);
      // the status log is not the Mission's ledger: the default repair does not reach it (this Mission has no status log)
      assertRefusal(rig.repair(), 404, "MISSION_NOT_FOUND", null);

      RawClient.Reply repair = rig.postRepair(WriteRig.MISSION, repairOf("mission"));
      JsonNode ack = repairAck(repair);
      assertThat(ack.get("action").asString()).isEqualTo("quarantined");
      assertThat(ack.get("movedBytes").asLong()).isEqualTo(fragment.length());
      assertThat(ack.get("quarantinedFile").asString()).isEqualTo("mission.events.jsonl.torn");
      assertThat(ack.get("readableAfterRepair").asBoolean()).isTrue();
      assertThat(Files.readString(rig.missionLedger())).isEqualTo(whole);
      assertThat(Files.readString(rig.missionDirectory.resolve("mission.events.jsonl.torn"))).isEqualTo(fragment + "\n");

      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 1);
      assertThat(repairAck(rig.postRepair(WriteRig.MISSION, repairOf("mission"))).get("action").asString()).isEqualTo("none");
    }
  }

  /** A whole Mission-level row without its LF is completed, not quarantined: it is a row of the Mission the ledger reads with. */
  @Test
  void aWholeRowWithoutItsLineFeedIsCompleted() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      rig.replaceMission(WriteRig.MISSION, null);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess"), MissionRows.issued("assess", "report"))), 2);
      String whole = Files.readString(rig.missionLedger());
      Files.writeString(rig.missionLedger(), whole.substring(0, whole.length() - 1));
      JsonNode ack = repairAck(rig.postRepair(WriteRig.MISSION, repairOf("mission")));
      assertThat(ack.get("action").asString()).isEqualTo("completed");
      assertThat(ack.get("quarantinedFile").isNull()).isTrue();
      assertThat(Files.readString(rig.missionLedger())).isEqualTo(whole);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued("report", "close"))), 1);
    }
  }

  /**
   * A complete line that is no row of the Mission is no torn tail: the write is the defined refusal LEDGER_UNPARSEABLE, and the repair
   * leaves the ledger as it is and reports it unreadable, the documented path being a correction by hand.
   */
  @Test
  void aCompleteUnreadableLineIsReportedByTheRepairNotRepaired() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      rig.replaceMission(WriteRig.MISSION, null);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued(null, "assess"))), 1);
      Files.writeString(rig.missionLedger(), Files.readString(rig.missionLedger()) + "{}\n");
      byte[] before = Files.readAllBytes(rig.missionLedger());
      assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 409, "LEDGER_UNPARSEABLE", null);
      JsonNode ack = repairAck(rig.postRepair(WriteRig.MISSION, repairOf("mission")));
      assertThat(ack.get("action").asString()).isEqualTo("none");
      assertThat(ack.get("readableAfterRepair").asBoolean()).isFalse();
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(before);
    }
  }

  /** The repair's ledger is status or mission: any other value is malformed, and nothing is touched. */
  @Test
  void aRepairOfAnUnknownLedgerIsMalformed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      for (String ledger : List.of("\"events\"", "\"MISSION\"", "1", "null")) {
        assertRefusal(rig.postRepair(WriteRig.MISSION, "{\"context\":" + WriteRig.context() + ",\"ledger\":" + ledger + "}"), 400,
            "REQUEST_MALFORMED", null);
      }
      assertThat(rig.missionLedger()).doesNotExist();
      // a Mission with no own ledger has none to repair, and the repair creates none
      assertRefusal(rig.postRepair(WriteRig.MISSION, repairOf("mission")), 404, "MISSION_NOT_FOUND", null);
      assertThat(rig.missionLedger()).doesNotExist();
    }
  }

  private static String repairOf(String ledger) {
    return "{\"context\":" + WriteRig.context() + ",\"ledger\":\"" + ledger + "\"}";
  }

  /** A repair of the Mission's own ledger, acknowledged as one: the ack echoes the ledger the request named (Operator ruling, 4c). */
  private static JsonNode repairAck(RawClient.Reply reply) throws Exception {
    assertThat(reply.status()).as(reply.text()).isEqualTo(200);
    assertThat(ContractSchemas.violations("StatusLogRepairAck", reply.body())).isEmpty();
    JsonNode ack = JSON.readTree(reply.body());
    assertThat(ack.get("ledger").asString()).isEqualTo("mission");
    return ack;
  }

  private static List<String> acked(RawClient.Reply reply, int rows) throws Exception {
    assertThat(reply.status()).as(reply.text()).isEqualTo(201);
    JsonNode ack = JSON.readTree(reply.body());
    assertThat(ack.has("units")).as("a Mission-level write is acknowledged as one unit").isFalse();
    assertThat(ack.get("appendedLines").asInt()).isEqualTo(rows);
    assertThat(ack.get("replayed").asBoolean()).isFalse();
    assertThat(ContractSchemas.violations("DurabilityAck", reply.body())).isEmpty();
    return WriteRig.ackedIds(reply);
  }

  private static JsonNode assertRefusal(RawClient.Reply reply, int status, String code, String type) throws Exception {
    assertThat(reply.status()).as(reply.text()).isEqualTo(status);
    JsonNode body = JSON.readTree(reply.body());
    assertThat(body.get("code").asString()).isEqualTo(code);
    assertThat(body.path("type").asString(null)).isEqualTo(type);
    assertThat(ContractSchemas.violations("WriteRefusal", reply.body())).isEmpty();
    return body;
  }

  private static String detail(RawClient.Reply reply) throws Exception {
    assertThat(reply.status()).as(reply.text()).isEqualTo(400);
    return JSON.readTree(reply.body()).get("detail").asString();
  }
}
