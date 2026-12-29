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
 * The Mission-level route over real HTTP (spec-kitty-events#402, #436): typed Mission-level rows (FR-004) land in the Mission's own ledger,
 * {@code <storage>/<missionId>/mission.events.jsonl}, as stored rows {@code {event_id, idempotency_key?, sent_at, activation_id?, row}} (FR-006), under Mission
 * continuity folded in event_id order, never in the work packages' status ledger. Every refusal asserts its code, reason and detail and that
 * nothing was appended, so it fails when its check is removed.
 */
class MissionRowsIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String OTHER = "01J6XW9KQT7M0YB3N4R5CQZ2Z9";
  private static final String STALE_FROM_STEP = "stale_from_step";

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
        JsonNode stored = JSON.readTree(line);
        assertThat(stored.has("idempotency_key")).as("an unkeyed write stores no key").isFalse();
        types.add(stored.get("row").get("event_type").asString());
        recordedIds.add(stored.get("event_id").asString());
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

  /**
   * FR-037, SC-012 on the Mission route: a keyed write whose acknowledgement is lost is retried with the same key and request; the retry is
   * answered with the first acknowledgement, byte for byte, the same event_ids, and appends nothing. The same key with other rows is
   * {@code 422 IDEMPOTENCY_KEY_REUSED}. Without a key the same rows are a new write, which the state check still guards.
   */
  @Test
  void aRetryUnderTheSameKeyReplaysAndOtherRowsUnderItAreRefused() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String body = MissionRows.body(MissionRows.runStarted(), MissionRows.issued(null, "assess"));
      RawClient.Reply first = rig.postKeyed("mission-rows", body, "advance-1");
      acked(first, 2);
      for (String line : Files.readAllLines(rig.missionLedger())) {
        assertThat(JSON.readTree(line).get("idempotency_key").asString()).isEqualTo("advance-1");
      }
      byte[] before = Files.readAllBytes(rig.missionLedger());
      RawClient.Reply replay = rig.postKeyed("mission-rows", body, "advance-1");
      assertThat(replay.status()).as(replay.text()).isEqualTo(201);
      assertThat(replay.body()).as("FR-037: the replay's acknowledgement is the first one, byte for byte").isEqualTo(first.body());
      assertThat(ContractSchemas.violations("DurabilityAck", replay.body())).isEmpty();
      assertRefusal(rig.postKeyed("mission-rows", MissionRows.body(MissionRows.decisionAnswered()), "advance-1"), 422,
          "IDEMPOTENCY_KEY_REUSED", null);
      assertRefusal(rig.postKeyed("mission-rows", MissionRows.body(MissionRows.issued(null, "assess"), MissionRows.runStarted()), "advance-1"),
          422, "IDEMPOTENCY_KEY_REUSED", null);
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(before);
      // without a key the same rows are a new write, and the state check still guards the move
      assertRefusal(rig.post("mission-rows", body), 409, "TRANSITION_REJECTED", STALE_FROM_STEP);
    }
  }

  /**
   * FR-037: a keyed write cut short (the service stopped after its first row was durable) is completed by its retry: only the missing row is
   * appended, once, with an id minted for it alone, and the answer carries all the ids; a further retry replays that answer byte for byte.
   * The completing row is judged against the position the stored first row left.
   */
  @Test
  void aKeyedWriteCutShortIsCompletedOnceByItsRetry() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      rig.replaceMission(WriteRig.MISSION, null);
      String firstRow = MissionRows.issued(null, "assess");
      String secondRow = MissionRows.issued("assess", "report");
      Files.writeString(rig.missionLedger(), WriteRig.storedLine(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2F0", firstRow), "advance-2"));
      RawClient.Reply completing = rig.postKeyed("mission-rows", MissionRows.body(firstRow, secondRow), "advance-2");
      List<String> ids = acked(completing, 2);
      assertThat(ids.getFirst()).isEqualTo("01J6XW9KQT7M0YB3N4R5CQZ2F0");
      List<String> lines = Files.readAllLines(rig.missionLedger());
      assertThat(lines).hasSize(2);
      assertThat(JSON.readTree(lines.get(1)).get("event_id").asString()).isEqualTo(ids.get(1));
      assertThat(JSON.readTree(lines.get(1)).get("row")).isEqualTo(JSON.readTree(secondRow));
      byte[] after = Files.readAllBytes(rig.missionLedger());
      RawClient.Reply replay = rig.postKeyed("mission-rows", MissionRows.body(firstRow, secondRow), "advance-2");
      assertThat(replay.body()).as("one consistent acknowledgement").isEqualTo(completing.body());
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(after);
    }
  }

  /**
   * FR-020: the position is the last move in event_id order, not in line order. A ledger whose two moves were written in the reverse order
   * of their ids (a hand edit, or a git rewrite) holds the move with the greater id.
   */
  @Test
  void thePositionIsFoldedInEventIdOrder() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      rig.replaceMission(WriteRig.MISSION, null);
      Files.writeString(rig.missionLedger(), WriteRig.encodedRow(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2F2", MissionRows.issued("assess",
          "report"))) + WriteRig.encodedRow(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2F1", MissionRows.issued(null, "assess"))));
      assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "close"))), 409, "TRANSITION_REJECTED",
          STALE_FROM_STEP);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued("report", "close"))), 1);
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
          "stale_previous_event");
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
      // FR-047 and FR-045: MissionNextInvoked (retired) and ProjectInitialized (a project-level row) are unknown types here
      for (String unknown : List.of("MissionNextInvoked", "ProjectInitialized")) {
        String row = MissionRows.runStarted().replace("MissionRunStarted", unknown);
        JsonNode refused = assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.runStarted(), row)), 400, "REQUEST_MALFORMED", null);
        assertThat(refused.get("detail").asString()).as(unknown).isEqualTo(WriteBodies.NOT_MISSION_LEVEL);
        assertThat(refused.get("instance").asString()).as(unknown).isEqualTo("#/rows/1");
      }
      assertRefusal(rig.post("unit", "{\"transition\":" + MissionRows.issued(null, "assess") + "}"), 400, "REQUEST_MALFORMED", null);
      assertThat(rig.missionLedger()).doesNotExist();
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(status);
    }
  }

  /**
   * Identity and form: a row naming another Mission, one not of its form (no definition, a step with a space, a null event, an envelope member
   * the earlier forms had), one carrying an id or a key, one whose at the calendar does not have, are malformed, and the instance names the
   * row.
   */
  @Test
  void aRowOfAnotherMissionOrNotOfItsFormIsMalformed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String other = "01J6XW9KQT7M0YB3N4R5CQZ2Z9";
      String issued = MissionRows.issued(null, "assess");
      assertThat(detail(rig.post("mission-rows", MissionRows.body(issued.replace(WriteRig.MISSION, other)))))
          .isEqualTo(RowSubject.OTHER_MISSION);
      for (String notOfForm : List.of(issued.replace(",\"definition\":" + MissionRows.DEFINITION, ""), MissionRows.issued(null, "two words"),
          issued.replace("\"event\":\"next\"", "\"event\":null"), "{\"row_version\":1," + issued.substring(1),
          issued.replace("\"at\":", "\"timestamp\":"), issued.replace(MissionRows.AT, MissionRows.AT.replace("+00:00", "Z")),
          issued.replace("\"payload\":{", "\"payload\":{\"mission_id\":\"" + WriteRig.MISSION + "\","))) {
        JsonNode body = assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.runStarted(), notOfForm)), 400, "REQUEST_MALFORMED",
            null);
        assertThat(body.get("detail").asString()).as(notOfForm).isEqualTo(WriteBodies.NOT_OF_FORM);
        assertThat(body.get("instance").asString()).as(notOfForm).isEqualTo("#/rows/1");
      }
      assertThat(detail(rig.post("mission-rows", MissionRows.body(issued.replace(MissionRows.AT, "2026-02-30T10:00:00+00:00")))))
          .isEqualTo(WriteBodies.AT_NOT_A_DATE);
      // sent as written: the rig's post would strip the event_id
      assertRefusal(rig.send(WriteRig.MISSION, "mission-rows", MissionRows.body(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2EY",
          MissionRows.runStarted()))), 400, "REQUEST_MALFORMED", null);
      assertRefusal(rig.post("mission-rows", MissionRows.body("{\"idempotency_key\":\"k\"," + MissionRows.runStarted().substring(1))), 400,
          "REQUEST_MALFORMED", null);
      assertRefusal(rig.post("mission-rows", "{\"rows\":[],\"context\":" + WriteRig.context() + "}"), 400, "REQUEST_MALFORMED", null);
      assertRefusal(rig.post("mission-rows", MissionRows.bodyExpecting("not-a-ulid", MissionRows.runStarted())), 400, "REQUEST_MALFORMED", null);
      assertThat(rig.missionLedger()).doesNotExist();
    }
  }

  /**
   * Every further row of a Mission's history (the ten lifecycle rows of #427, the four decision rows, the eight Mission-scope rows of #428
   * and the three Retrospective rows of #436), each the contract's own example, is recorded in the Mission's own ledger as sent, nested under
   * row with a minted event_id, and none moves the position: a move from the step held before them is still the next move, and one from
   * elsewhere is still stale. No decision rule is applied (a decision canceled and then resolved, or resolved before it is opened, is
   * recorded).
   */
  @Test
  void everyFurtherRowIsRecordedAsSentAndMovesNothing() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] status = Files.readAllBytes(rig.log());
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.created(), MissionRows.issued(null, "assess"))), 2);
      List<String> further = new ArrayList<>();
      further.addAll(MissionRows.LIFECYCLE_TYPES);
      further.addAll(List.of("DecisionPointResolved", "DecisionPointOpened", "DecisionPointCanceled", "DecisionPointResolved",
          "DecisionPointDeferred"));
      further.addAll(MissionRows.FURTHER_TYPES);
      further.addAll(MissionRows.RETROSPECTIVE_TYPES);
      List<String> sent = further.stream().map(MissionRows::row).toList();
      acked(rig.post("mission-rows", MissionRows.body(sent.toArray(String[]::new))), further.size());
      assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued("implement", "report"))), 409, "TRANSITION_REJECTED",
          STALE_FROM_STEP);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 1);
      List<String> lines = Files.readAllLines(rig.missionLedger());
      List<String> types = new ArrayList<>();
      for (String line : lines) {
        types.add(JSON.readTree(line).get("row").get("event_type").asString());
      }
      List<String> expected = new ArrayList<>(List.of("MissionCreated", "NextStepIssued"));
      expected.addAll(further);
      expected.add("NextStepIssued");
      assertThat(types).containsExactlyElementsOf(expected);
      for (int i = 0; i < sent.size(); i++) {
        assertThat(JSON.readTree(lines.get(i + 2)).get("row")).as(further.get(i)).isEqualTo(JSON.readTree(sent.get(i)));
      }
      assertThat(Files.readAllBytes(rig.log())).as("the work packages' ledger is not written").isEqualTo(status);
    }
  }

  /**
   * Each of the 32 variants is refused, and appends nothing, without its definition, with an undeclared definition marker, with a null or a
   * non-ULID mission_id, naming another Mission, or with an undeclared payload member; a work-package route refuses each of them.
   */
  @Test
  void eachVariantNotOfItsFormOrOfAnotherMissionIsMalformed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] status = Files.readAllBytes(rig.log());
      String mission = "\"mission_id\":\"" + WriteRig.MISSION + "\"";
      for (String type : org.speckitty.missionstatus.domain.model.MissionPosition.LEDGER_TYPES) {
        String row = MissionRows.row(type);
        for (String notOfForm : List.of(row.replace(",\"definition\":" + MissionRows.DEFINITION, ""),
            row.replace("\"definition\":" + MissionRows.DEFINITION, "\"definition\":{\"marker\":\"governed\"}"),
            row.replace(mission, "\"mission_id\":null"), row.replace(mission, "\"mission_id\":\"field-survey\""),
            row.replace("\"payload\":{", "\"payload\":{\"zz\":1,"))) {
          assertThat(notOfForm).as(type).isNotEqualTo(row);
          assertThat(detail(rig.post("mission-rows", MissionRows.body(notOfForm)))).as(type).isEqualTo(WriteBodies.NOT_OF_FORM);
        }
        assertThat(detail(rig.post("mission-rows", MissionRows.body(row.replace(mission, "\"mission_id\":\"" + OTHER + "\"")))))
            .as(type).isEqualTo(RowSubject.OTHER_MISSION);
        assertRefusal(rig.post("unit", "{\"transition\":" + row + "}"), 400, "REQUEST_MALFORMED", null);
      }
      assertThat(rig.missionLedger()).doesNotExist();
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(status);
    }
  }

  /**
   * The forms that state a rule of their own: a DecisionPointResolved is resolved only (#428), and a FollowUpRecorded is a commit with its
   * commit_sha or a pull request with its pr_number, never both or neither (#432, FR-005).
   */
  @Test
  void aResolvedRowIsResolvedOnlyAndAFollowUpCarriesItsOwnMember() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String resolved = MissionRows.row("DecisionPointResolved");
      for (String outcome : List.of("deferred", "canceled")) {
        assertThat(detail(rig.post("mission-rows", MissionRows.body(resolved.replace("\"terminal_outcome\":\"resolved\"",
            "\"terminal_outcome\":\"" + outcome + "\""))))).as(outcome).isEqualTo(WriteBodies.NOT_OF_FORM);
      }
      String commit = MissionRows.row("FollowUpRecorded");
      assertThat(commit).contains("\"follow_up_type\":\"commit\"");
      String noSha = commit.replaceAll(",?\"commit_sha\":\"[^\"]*\"", "");
      String pr = commit.replace("\"follow_up_type\":\"commit\"", "\"follow_up_type\":\"pr\"").replaceAll("\"commit_sha\":\"[^\"]*\"",
          "\"pr_number\":441");
      String prWithSha = pr.replace("\"pr_number\":441", "\"pr_number\":441,\"commit_sha\":\"0123abc\"");
      String prWithoutNumber = pr.replaceAll(",?\"pr_number\":441", "");
      for (String notOfForm : List.of(noSha, prWithSha, prWithoutNumber)) {
        assertThat(detail(rig.post("mission-rows", MissionRows.body(notOfForm)))).as(notOfForm).isEqualTo(WriteBodies.NOT_OF_FORM);
      }
      assertThat(rig.missionLedger()).doesNotExist();
      acked(rig.post("mission-rows", MissionRows.body(commit, pr)), 2);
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
      assertThat(Files.readString(rig.log())).contains("\"idempotency_key\":\"shared-key-1\"");
      assertThat(Files.readString(rig.missionLedger())).contains("\"idempotency_key\":\"shared-key-1\"");
      byte[] status = Files.readAllBytes(rig.log());
      byte[] mission = Files.readAllBytes(rig.missionLedger());

      RawClient.Reply missionReplay = rig.postKeyed("mission-rows", rows, "shared-key-1");
      assertThat(missionReplay.status()).as(missionReplay.text()).isEqualTo(201);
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
      String foreign = WriteRig.encodedRow(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2EY", MissionRows.runStarted().replace(WriteRig.MISSION,
          OTHER)));
      String own = WriteRig.encodedRow(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2EZ", MissionRows.runStarted()));
      Files.writeString(rig.missionLedger(), own + "{\"payload\":\"text\"}\n" + foreign);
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
      Files.writeString(rig.missionLedger(), WriteRig.encodedRow(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2EZ", MissionRows.issued(null,
          "assess"))) + fragment);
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
   * touch nothing, also for a Mission whose status ledger is not there yet. The control: with the row not yet terminated (an append in
   * flight) the same writes are taken.
   */
  @Test
  void aRowOfAnotherMissionInTheMissionLedgerRefusesWorkPackageWritesAndTheStatusRepair() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String own = WriteRig.encodedRow(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2EZ", MissionRows.runStarted()));
      String foreign = WriteRig.encodedRow(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2EY", MissionRows.runStarted().replace(WriteRig.MISSION,
          OTHER)));
      Files.writeString(rig.missionLedger(), own + foreign);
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
      // an unterminated last line is not yet written: the row of another Mission it begins is not judged
      Files.writeString(rig.missionLedger(), own + foreign.strip());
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
    String own = WriteRig.encodedRow(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2EZ", MissionRows.issued(null, "assess")));
    String foo = WriteRig.encodedRow(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2F0", MissionRows.runStarted().replace("MissionRunStarted", "Foo")))
        .strip();
    // a flat row of the earlier form: no stored row, though every member of it is a Mission-level row's
    String flat = WriteRig.flatLine(MissionRows.withId("01J6XW9KQT7M0YB3N4R5CQZ2F1", MissionRows.runStarted())).strip();
    String workPackage = WriteRig.encodedRow(WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2F3")).strip();
    for (String bad : List.of("{\"event_id\": \"01J6", "{}", foo, flat, workPackage, "[1]")) {
      try (WriteRig rig = WriteRig.start()) {
        Files.writeString(rig.missionLedger(), own + bad + "\n");
        byte[] before = Files.readAllBytes(rig.missionLedger());
        JsonNode body = assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.issued("assess", "report"))), 409,
            "LEDGER_UNPARSEABLE", null);
        assertThat(body.get("detail").asString()).as(bad).doesNotContain("01J6").doesNotContain("Foo").doesNotContain("assess");
        assertThat(Files.readAllBytes(rig.missionLedger())).as(bad).isEqualTo(before);
        Files.writeString(rig.missionLedger(), own);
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
   * Q-23: a number in an open member whose JCS form is an integer outside ±(2^53−1) (here {@code 1e16} in an {@code actual_participants}
   * item, which is open) is refused at the write edge with 400 and appends nothing. Accepted, it would be stored as {@code
   * 10000000000000000}, which the ledger reader refuses, and every later read and write of the Mission would answer 409. The next write
   * still lands; {@code 1e21}, which JCS writes as {@code 1e+21}, is accepted and stays readable.
   */
  @Test
  void aNumberTheLedgerCouldNotReadBackIsRefusedAtTheEdge() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      rig.replaceMission(WriteRig.MISSION, null);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.created())), 1);
      byte[] before = Files.readAllBytes(rig.missionLedger());
      String resolved = MissionRows.row("DecisionPointResolved");
      assertThat(resolved).contains("\"participant_id\":\"claude\"");

      JsonNode refused = assertRefusal(rig.post("mission-rows",
          MissionRows.body(resolved.replace("\"participant_id\":\"claude\"", "\"participant_id\":\"claude\",\"weight\":1e16"))), 400,
          "REQUEST_MALFORMED", null);
      assertThat(refused.get("detail").asString()).isEqualTo(WriteBodies.NOT_I_JSON);
      assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(before);

      acked(rig.post("mission-rows",
          MissionRows.body(resolved.replace("\"participant_id\":\"claude\"", "\"participant_id\":\"claude\",\"weight\":1e21"))), 1);
      assertThat(Files.readString(rig.missionLedger())).contains("\"weight\":1e+21");
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.runStarted())), 1);
    }
  }

  /**
   * A number whose exponent lies outside int range ({@code 1e2147483648}) is no number the exact reader holds: on a request it is a
   * malformed body (400), never a fault (500), and a ledger line holding one is unparseable (409 LEDGER_UNPARSEABLE), never a fault.
   */
  @Test
  void aNumberOutsideTheReadersRangeIsMalformedOnWriteAndUnparseableOnTheLedger() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      rig.replaceMission(WriteRig.MISSION, null);
      acked(rig.post("mission-rows", MissionRows.body(MissionRows.created())), 1);
      byte[] before = Files.readAllBytes(rig.missionLedger());
      String resolved = MissionRows.row("DecisionPointResolved");
      for (String number : List.of("1e2147483648", "0.1e-99999999999")) {
        assertRefusal(rig.post("mission-rows",
            MissionRows.body(resolved.replace("\"participant_id\":\"claude\"", "\"participant_id\":\"claude\",\"weight\":" + number))),
            400, "REQUEST_MALFORMED", null);
        assertThat(Files.readAllBytes(rig.missionLedger())).isEqualTo(before);
      }
      Files.writeString(rig.missionLedger(), Files.readString(rig.missionLedger())
          + "{\"event_id\":\"01MZZZZZZZZZZZZZZZZZZZZZZZ\",\"row\":{\"n\":1e2147483648},\"sent_at\":\"2026-12-27T10:00:00+00:00\"}\n");
      assertRefusal(rig.post("mission-rows", MissionRows.body(MissionRows.runStarted())), 409, "LEDGER_UNPARSEABLE", null);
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
    assertThat(ack.get("eventIds")).hasSize(rows);
    assertThat(ContractSchemas.violations("DurabilityAck", reply.body())).isEmpty();
    return WriteRig.ackedIds(reply);
  }

  private static JsonNode assertRefusal(RawClient.Reply reply, int status, String code, String reason) throws Exception {
    assertThat(reply.status()).as(reply.text()).isEqualTo(status);
    JsonNode body = JSON.readTree(reply.body());
    assertThat(body.get("code").asString()).isEqualTo(code);
    assertThat(body.path("reason").asString(null)).isEqualTo(reason);
    assertThat(ContractSchemas.violations("WriteRefusal", reply.body())).isEmpty();
    return body;
  }

  private static String detail(RawClient.Reply reply) throws Exception {
    assertThat(reply.status()).as(reply.text()).isEqualTo(400);
    return JSON.readTree(reply.body()).get("detail").asString();
  }
}
