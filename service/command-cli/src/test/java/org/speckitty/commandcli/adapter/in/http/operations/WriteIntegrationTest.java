package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import org.speckitty.missionstatus.adapter.out.ledger.LedgerLocks;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** US1-US5 acceptance scenarios and first/empty-log edges over real HTTP with byte checks. */
class WriteIntegrationTest {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String ID1 = "01J6XW9KQT7M0YB3N4R5CQZ2EY";
  private static final String ID2 = "01J6XW9KQT7M0YB3N4R5CQZ2EZ";
  /** A Mission other than the rig's, with no ledger. */
  private static final String OTHER = "01J6XW9KQT7M0YB3N4R5CQZ2Z9";
  private static final String ID3 = "01J6XW9KQT7M0YB3N4R5CQZ2F0";
  private static final String ID4 = "01J6XW9KQT7M0YB3N4R5CQZ2F1";

  @Test
  void us1ScenarioOneALegalClaimIsDurablyWrittenByteExactWithTheIdTheServiceMinted() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      RawClient.Reply reply = rig.post("unit", WriteRig.unit(WriteRig.claimRow(ID1)));
      assertThat(reply.status()).as(reply.text()).isEqualTo(201);
      JsonNode ack = JSON.readTree(reply.body());
      assertThat(ack.get("appendedLines").asInt()).isEqualTo(1);
      String minted = ack.get("eventIds").get(0).asString();
      assertThat(minted).matches("[0-9A-HJKMNP-TV-Z]{26}").isGreaterThan(WriteRig.PRIOR_ID);
      assertThat(ack.get("fsynced").asBoolean()).isTrue();
      assertThat(ack.get("replayed").asBoolean()).isFalse();
      assertThat(ack.has("statusCommit")).isFalse();
      assertThat(Files.readString(rig.log())).isEqualTo(WriteRig.priorPlannedLine() + WriteRig.expectedClaimLine(minted));
      assertThat(ContractSchemas.violations("DurabilityAck", reply.body())).isEmpty();
    }
  }

  /** #418: a retry under the same Idempotency-Key answers the first acknowledgement and appends nothing; without a key it is new. */
  @Test
  void us1ScenarioTwoARetryUnderTheSameKeyReplaysWithoutChangingBytes() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String body = WriteRig.unit(WriteRig.claimRow(ID1));
      RawClient.Reply first = rig.postKeyed("unit", body, "claim-1");
      assertThat(first.status()).as(first.text()).isEqualTo(201);
      assertThat(Files.readString(rig.log())).contains("\"idempotency_key\": \"claim-1\"");
      byte[] before = Files.readAllBytes(rig.log());
      RawClient.Reply replay = rig.postKeyed("unit", body, "claim-1");
      assertThat(replay.status()).isEqualTo(201);
      JsonNode ack = JSON.readTree(replay.body());
      assertThat(ack.get("replayed").asBoolean()).isTrue();
      assertThat(ack.get("appendedLines").asInt()).isZero();
      assertThat(ack.get("fsynced").asBoolean()).isTrue();
      assertThat(WriteRig.ackedIds(replay)).isEqualTo(WriteRig.ackedIds(first));
      assertThat(ContractSchemas.violations("DurabilityAck", replay.body())).isEmpty();
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
      // a retry without a key is a new write: the record moved on, so the same claim no longer continues it
      assertRefusal(rig.post("unit", body), 409, "TRANSITION_REJECTED", "urn:spec-kitty:write-refusal:stale_from_lane");
    }
  }

  /** #418: a key names one write; a request with other rows under it is refused 422 and writes nothing. */
  @Test
  void us1ScenarioThreeOtherRowsUnderAKeyAreRefusedAndWriteNothing() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String row = WriteRig.claimRow(ID1);
      assertThat(rig.postKeyed("unit", WriteRig.unit(row), "claim-1").status()).isEqualTo(201);
      byte[] before = Files.readAllBytes(rig.log());
      String changed = row.replace("\"reason\":null", "\"reason\":\"changed\"");
      RawClient.Reply changedReply = rig.postKeyed("unit", WriteRig.unit(changed), "claim-1");
      assertRefusal(changedReply, 422, "IDEMPOTENCY_KEY_REUSED", null);
      assertThat(ContractSchemas.violations("WriteRefusal", changedReply.body())).isEmpty();
      String longerUnit = "{\"wpId\":\"WP01\",\"rows\":[" + row + "," + WriteRig.annotationRow(ID2, "WP01", "new")
          + "],\"context\":" + WriteRig.context() + "}";
      assertRefusal(rig.postKeyed("unit", longerUnit, "claim-1"), 422, "IDEMPOTENCY_KEY_REUSED", null);
      assertRefusal(rig.postKeyed("annotation", WriteRig.annotation("WP01", WriteRig.annotationRow(ID2, "WP01", "n")), "claim-1"), 422,
          "IDEMPOTENCY_KEY_REUSED", null);
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
    }
  }

  /** #418: the service mints the ids and stores the key, so a row carrying either, or a key not of its form, is malformed. */
  @Test
  void us1ScenarioFourARowCarryingAnIdOrAKeyAndAMalformedKeyAreRefused() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] before = Files.readAllBytes(rig.log());
      assertRefusal(rig.send(WriteRig.MISSION, "unit", WriteRig.unit(WriteRig.claimRow(ID1))), 400, "REQUEST_MALFORMED", null);
      String keyed = WriteRig.unit(WriteRig.claimRow(ID1).replace("\"wp_id\"", "\"idempotency_key\":\"k\",\"wp_id\""));
      assertRefusal(rig.post("unit", keyed), 400, "REQUEST_MALFORMED", null);
      for (String key : List.of("two words", "k".repeat(129), "a,b")) {
        assertRefusal(rig.postKeyed("unit", WriteRig.unit(WriteRig.claimRow(ID1)), key), 400, "REQUEST_MALFORMED", null);
      }
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
    }
  }

  @Test
  void us1ScenarioFiveAWriteWaitsForThePeerMissionLock() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      Path lock = rig.missionDirectory.resolve("status.events.jsonl.lock");
      Files.createDirectories(lock.getParent());
      CountDownLatch held = new CountDownLatch(1);
      Thread peer = Thread.ofPlatform().start(() -> {
        try (var ignored = LedgerLocks.forThisOs().acquire(lock, Duration.ofSeconds(2))) {
          held.countDown();
          Thread.sleep(200);
        } catch (Exception exception) {
          throw new RuntimeException(exception);
        }
      });
      assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();
      RawClient.Reply reply = rig.post("unit", WriteRig.unit(WriteRig.claimRow(ID1)));
      peer.join();
      assertThat(reply.status()).as(reply.text()).isEqualTo(201);
    }
  }

  @Test
  void us1ScenarioSixATornTailIsRefusedUnchanged() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      Files.writeString(rig.log(), WriteRig.priorPlannedLine() + "{\"event_id\":");
      byte[] before = Files.readAllBytes(rig.log());
      assertRefusal(rig.post("unit", WriteRig.unit(WriteRig.claimRow(ID1))), 500,
          "STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED", null);
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
    }
  }

  /**
   * spec-kitty-events#431: a complete line of the status log that the reader refuses (not JSON, no object, an object of no known kind) is
   * the Mission route's defined refusal, 409 LEDGER_UNPARSEABLE, on every work-package route, never a 500, and nothing is appended; the
   * detail echoes no line. The repair leaves such a line where it is and reports the log unreadable: it is corrected by hand. The control:
   * the same log without the line takes the write. An unterminated last line stays a torn tail (the test above).
   */
  @Test
  void aCompleteUnparseableLineOfTheStatusLogIsRefusedAsUnparseableOnEveryWorkPackageRoute() throws Exception {
    String unknownKind = "{\"event_id\":\"00000000000000000000000002\",\"kind\":\"unknown\"}";
    List<String[]> writes = List.of(
        new String[] {"unit", WriteRig.unit(WriteRig.claimRow(ID1))},
        new String[] {"batch", WriteRig.batch(WriteRig.unit(WriteRig.claimRow(ID1)))},
        new String[] {"annotation", WriteRig.annotation("WP01", WriteRig.annotationRow(ID1, "WP01", "note"))},
        new String[] {"fact", WriteRig.fact("WP01", WriteRig.factRow(ID1, "WP01", "contribution_boundary", "{\"contribution_id\":\"WP01-c2\"}", null))});
    for (String bad : List.of("{\"event_id\": \"01J6", "[1]", unknownKind)) {
      try (WriteRig rig = WriteRig.start()) {
        String damaged = WriteRig.priorPlannedLine() + bad + "\n";
        Files.writeString(rig.log(), damaged);
        byte[] before = Files.readAllBytes(rig.log());
        for (String[] write : writes) {
          RawClient.Reply reply = rig.post(write[0], write[1]);
          assertRefusal(reply, 409, "LEDGER_UNPARSEABLE", null);
          assertThat(JSON.readTree(reply.body()).get("detail").asString()).as(bad).doesNotContain("01J6").doesNotContain("unknown");
          assertThat(Files.readAllBytes(rig.log())).as(write[0] + ": " + bad).isEqualTo(before);
        }
        RawClient.Reply repair = rig.repair();
        assertThat(repair.status()).as(repair.text()).isEqualTo(200);
        assertThat(JSON.readTree(repair.body()).get("action").asString()).isEqualTo("none");
        assertThat(JSON.readTree(repair.body()).get("readableAfterRepair").asBoolean()).isFalse();
        assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);

        Files.writeString(rig.log(), WriteRig.priorPlannedLine());
        RawClient.Reply control = rig.post("unit", WriteRig.unit(WriteRig.claimRow(ID1)));
        assertThat(control.status()).as(control.text()).isEqualTo(201);
      }
    }
  }

  @Test
  void us2ScenarioOneAStaleUnitCarriesItsReasonUrnAndAnyEdgeThatContinuesTheRecordIsWritten() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      RawClient.Reply stale = rig.post("unit", WriteRig.unit(WriteRig.transitionRow(ID1, "WP01", "claimed", "done", "java-jenny")));
      assertRefusal(stale, 409, "TRANSITION_REJECTED", "urn:spec-kitty:write-refusal:stale_from_lane");
      assertThat(rig.logText()).isEqualTo(WriteRig.priorPlannedLine());
      // Core decides legality (#380): planned -> done continues the record, so it is written
      RawClient.Reply recorded = rig.post("unit", WriteRig.unit(WriteRig.transitionRow(ID1, "WP01", "planned", "done", "java-jenny")));
      assertThat(recorded.status()).as(recorded.text()).isEqualTo(201);
    }
  }

  /** #418: the Mission is the path's, and every row names it; a row naming another Mission is malformed, and nothing is created. */
  @Test
  void us2ScenarioFiveARowOfAnotherMissionThanThePathIsMalformedAndAWorkPackageIsKnownByItsIdAlone() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String before = treeHash(rig.repository);
      RawClient.Reply misdirected = rig.postMission(OTHER, "unit", WriteRig.unit(WriteRig.claimRow(ID1)));
      assertRefusal(misdirected, 400, "REQUEST_MALFORMED", null);
      assertThat(treeHash(rig.repository)).as("no folder, ledger or lock file of either Mission is created").isEqualTo(before);
      // #380: Events reads no tasks/ folder; a well-formed wp_id is the work package's identity
      assertThat(rig.missionDirectory.resolve("tasks")).doesNotExist();
      RawClient.Reply wp = rig.post("unit", WriteRig.unit("WP99",
          WriteRig.transitionRow(ID1, "WP99", null, "planned", "java-jenny")));
      assertThat(wp.status()).as(wp.text()).isEqualTo(201);
    }
  }

  /**
   * #418 continuity (Operator decision of 25 December 2026, "No migration, Core seeds"; since 26 December Core does not seed and seeding
   * is consumer guidance, LAUNCHER.md): a work package with no row in the storage takes a
   * seed row from {@code null} to the state it is in, and the next transition continues from it; a seed for a work package that already
   * has rows is stale.
   */
  @Test
  void us2ScenarioSixASeedRowFromNullStartsTheRecordOfAWorkPackageWithNoRows() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      RawClient.Reply seed = rig.post("unit", WriteRig.unit("WP02", WriteRig.transitionRow(ID1, "WP02", null, "in_review", "java-jenny")));
      assertThat(seed.status()).as(seed.text()).isEqualTo(201);
      RawClient.Reply next = rig.post("unit", WriteRig.unit("WP02", WriteRig.transitionRow(ID2, "WP02", "in_review", "done", "java-jenny")));
      assertThat(next.status()).as(next.text()).isEqualTo(201);
      RawClient.Reply reseeded = rig.post("unit", WriteRig.unit(WriteRig.transitionRow(ID3, "WP01", null, "in_progress", "java-jenny")));
      assertRefusal(reseeded, 409, "TRANSITION_REJECTED", "urn:spec-kitty:write-refusal:stale_from_lane");
    }
  }

  /** A keyed batch cut short by a crash (its last row lost with the torn tail) is refused on retry, and the refusal says so. */
  @Test
  void us3ScenarioOneBARetryOfAKeyedBatchCutShortIsRefusedAsPartlyWritten() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String batch = WriteRig.batch(WriteRig.unit(WriteRig.claimRow(ID1)),
          WriteRig.unit(WriteRig.transitionRow(ID2, "WP01", "claimed", "in_progress", "java-jenny")));
      assertThat(rig.postKeyed("batch", batch, "batch-1").status()).isEqualTo(201);
      String written = rig.logText();
      String cutShort = written.substring(0, written.lastIndexOf('\n', written.length() - 2) + 1);
      Files.writeString(rig.log(), cutShort);

      RawClient.Reply retry = rig.postKeyed("batch", batch, "batch-1");

      assertRefusal(retry, 422, "IDEMPOTENCY_KEY_REUSED", null);
      assertThat(JSON.readTree(retry.body()).get("detail").asString()).contains("Only the first rows of this request");
      assertThat(rig.logText()).isEqualTo(cutShort);
    }
  }

  @Test
  void us3ScenarioOneASequentialBatchHasOneFsyncAndItsReplayHasZero() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String first = WriteRig.unit(WriteRig.claimRow(ID1));
      String second = WriteRig.unit(WriteRig.transitionRow(ID2, "WP01", "claimed", "in_progress", "java-jenny"));
      String batch = WriteRig.batch(first, second);
      RawClient.Reply reply = rig.postKeyed("batch", batch, "batch-1");
      assertThat(reply.status()).as(reply.text()).isEqualTo(201);
      JsonNode ack = JSON.readTree(reply.body());
      assertThat(ack.get("fsyncs").asInt()).isOne();
      assertThat(ack.get("units")).hasSize(2);
      assertThat(ContractSchemas.violations("BatchDurabilityAck", reply.body())).isEmpty();
      assertThat(rig.logText()).endsWith(WriteRig.keyed(WriteRig.expectedClaimLine(ID1), "batch-1")
          + WriteRig.keyed(WriteRig.encodedRow(WriteRig.transitionRow(ID2, "WP01", "claimed", "in_progress", "java-jenny")), "batch-1"));
      byte[] before = Files.readAllBytes(rig.log());
      RawClient.Reply replay = rig.postKeyed("batch", batch, "batch-1");
      assertThat(JSON.readTree(replay.body()).get("fsyncs").asInt()).isZero();
      assertThat(WriteRig.ackedIds(replay)).isEqualTo(WriteRig.ackedIds(reply));
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
    }
  }

  @Test
  void us3ScenarioTwoAStaleFourthUnitNamesUnitsThreeAndWritesNothing() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String batch = WriteRig.batch(
          WriteRig.unit(WriteRig.claimRow(ID1)),
          WriteRig.unit(WriteRig.transitionRow(ID2, "WP01", "claimed", "in_progress", "java-jenny")),
          WriteRig.unit(WriteRig.transitionRow(ID3, "WP01", "in_progress", "blocked", "java-jenny")),
          WriteRig.unit(WriteRig.transitionRow(ID4, "WP01", "in_progress", "done", "java-jenny")));
      byte[] before = Files.readAllBytes(rig.log());
      RawClient.Reply reply = rig.post("batch", batch);
      assertRefusal(reply, 409, "TRANSITION_REJECTED", "urn:spec-kitty:write-refusal:stale_from_lane");
      assertThat(JSON.readTree(reply.body()).get("instance").asString()).isEqualTo("#/units/3");
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
    }
  }

  @Test
  void us3ScenarioThreeABatchUnitWhoseRowsNameAnotherMissionIsMalformed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String other = WriteRig.unit(WriteRig.claimRow(ID2)).replace(WriteRig.MISSION, OTHER);
      byte[] before = Files.readAllBytes(rig.log());
      RawClient.Reply reply = rig.post("batch", WriteRig.batch(WriteRig.unit(WriteRig.claimRow(ID1)), other));
      assertRefusal(reply, 400, "REQUEST_MALFORMED", null);
      assertThat(JSON.readTree(reply.body()).get("instance").asString()).isEqualTo("#/units/1");
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
    }
  }

  @Test
  void batchLimit64IsAcceptedAnd65IsMalformed() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      List<String> units = new ArrayList<>();
      StringBuilder prior = new StringBuilder(WriteRig.priorPlannedLine());
      for (int index = 0; index < 65; index++) {
        String wp = String.format("WP%02d", index + 1);
        String id = String.format("%026d", index + 100);
        String previousId = String.format("%026d", index + 20);
        if (index >= 1) prior.append(WriteRig.encodedRow(WriteRig.transitionRow(previousId, wp, null, "planned", "java-jenny")));
        units.add(WriteRig.unit(wp, WriteRig.transitionRow(id, wp, "planned", "claimed", "java-jenny")));
      }
      Files.writeString(rig.log(), prior.toString());
      RawClient.Reply accepted = rig.post("batch", WriteRig.batch(units.subList(0, 64).toArray(String[]::new)));
      assertThat(accepted.status()).as(accepted.text()).isEqualTo(201);
      assertThat(JSON.readTree(accepted.body()).get("units")).hasSize(64);
      assertRefusal(rig.post("batch", WriteRig.batch(units.toArray(String[]::new))), 400, "REQUEST_MALFORMED", null);
    }
  }

  /**
   * #418: the ledger is the service's to place, {@code <storage>/<missionId>/status.events.jsonl}; the first write of a Mission creates its
   * folder, its ledger and the ledger's lock, and a first write that is refused creates nothing at all.
   */
  @Test
  void us4AFirstWriteCreatesTheMissionsLedgerAndARefusedFirstWriteCreatesNothing() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String before = treeHash(rig.repository);
      String stale = WriteRig.unit(WriteRig.claimRow(ID1).replace(WriteRig.MISSION, OTHER));
      assertRefusal(rig.postMission(OTHER, "unit", stale), 409, "TRANSITION_REJECTED", "urn:spec-kitty:write-refusal:stale_from_lane");
      assertThat(treeHash(rig.repository)).isEqualTo(before);
      assertThat(rig.storage.resolve(OTHER)).as("no folder is created for a refused first write").doesNotExist();

      String genesis = WriteRig.transitionRow(ID1, "WP01", null, "planned", "java-jenny").replace(WriteRig.MISSION, OTHER);
      RawClient.Reply reply = rig.postMission(OTHER, "unit", WriteRig.unit(genesis));
      assertThat(reply.status()).as(reply.text()).isEqualTo(201);
      assertThat(rig.asWritten(Files.readString(rig.storage.resolve(OTHER).resolve("status.events.jsonl")))).isEqualTo(WriteRig.encodedRow(genesis));
      assertThat(rig.storage.resolve(OTHER).resolve("status.events.jsonl.lock")).exists();
      try (Stream<Path> files = Files.list(rig.storage.resolve(OTHER))) {
        assertThat(files.map(path -> path.getFileName().toString()).sorted().toList())
            .containsExactly("status.events.jsonl", "status.events.jsonl.lock");
      }
    }
  }

  /** #404: identity comes from the ledger's rows; a ledger holding a row of another Mission is refused and nothing is written. */
  @Test
  void us4ALedgerHoldingRowsOfAnotherMissionIsRefusedAndWritesNothing() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      rig.seedLog(WriteRig.encodedRow(WriteRig.factRow("00000000000000000000000009", "WP01", "admission", "{}", null))
          .replace(WriteRig.MISSION, OTHER));
      // a ledger the service wrote has its lock file from its first write
      Files.createFile(rig.missionDirectory.resolve("status.events.jsonl.lock"));
      String before = treeHash(rig.repository);
      RawClient.Reply reply = rig.post("unit", WriteRig.unit(WriteRig.transitionRow(ID1, "WP01", null, "claimed", "java-jenny")));
      assertRefusal(reply, 404, "MISSION_NOT_FOUND", null);
      assertThat(treeHash(rig.repository)).isEqualTo(before);
    }
  }

  @Test
  void us5AnnotationsAreByteExactReplayAndNeedNoTaskFile() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String body = WriteRig.annotation("WP01", WriteRig.annotationRow(ID1, "WP01", "note"));
      RawClient.Reply reply = rig.postKeyed("annotation", body, "note-1");
      assertThat(reply.status()).as(reply.text()).isEqualTo(201);
      assertThat(JSON.readTree(reply.body()).get("appendedLines").asInt()).isOne();
      assertThat(rig.logText()).endsWith(WriteRig.keyed(WriteRig.encodedRow(WriteRig.annotationRow(ID1, "WP01", "note")), "note-1"));
      byte[] before = Files.readAllBytes(rig.log());
      assertThat(JSON.readTree(rig.postKeyed("annotation", body, "note-1").body()).get("replayed").asBoolean()).isTrue();
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
      RawClient.Reply unknownToCore = rig.post("annotation", WriteRig.annotation("WP99", WriteRig.annotationRow(ID2, "WP99", "note")));
      assertThat(unknownToCore.status()).as(unknownToCore.text()).isEqualTo(201);
    }
  }

  @Test
  void escapingSessionTimesNumbersAndNestedIdentityFieldsAreByteExact() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String extras = ",\"text\":\"é—😀\\n\\u0001\",\"session_started_at\":\"2026-01-01T00:00:00.250000+00:00\","
          + "\"session_ended_at\":\"2026-01-01T00:00:02.750000+00:00\",\"machine_name\":\"top\","
          + "\"hostname\":\"top\",\"workspace_path\":\"/secret\",\"developer_name\":\"top\","
          + "\"developer_email\":\"top@example.invalid\",\"nested\":{\"hostname\":\"nested\",\"keep\":1},"
          + "\"objects\":[{\"workspace_path\":\"/secret\",\"keep\":2}],\"number\":1.0,\"integer\":9007199254740993,"
          + "\"nothing\":null,\"enabled\":true}";
      String row = WriteRig.claimRow(ID1).substring(0, WriteRig.claimRow(ID1).length() - 1) + extras;

      RawClient.Reply reply = rig.post("unit", WriteRig.unit(row));

      assertThat(reply.status()).as(reply.text()).isEqualTo(201);
      String encoded = WriteRig.encodedRow(row);
      assertThat(rig.logText()).isEqualTo(WriteRig.priorPlannedLine() + encoded);
      assertThat(encoded).contains("\"session_duration_s\": 2").contains("\\ud83d\\ude00")
          .doesNotContain("/secret").doesNotContain("developer_email").doesNotContain("session_started_at");
    }
  }

  @Test
  void aCrLfLogReplaysWithoutChangingItsBytes() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String body = WriteRig.unit(WriteRig.claimRow(ID1));
      String crlf = (WriteRig.priorPlannedLine() + WriteRig.keyed(WriteRig.expectedClaimLine(ID1), "claim-1")).replace("\n", "\r\n");
      Files.writeString(rig.log(), crlf);
      byte[] before = Files.readAllBytes(rig.log());

      RawClient.Reply reply = rig.postKeyed("unit", body, "claim-1");

      assertThat(reply.status()).as(reply.text()).isEqualTo(201);
      assertThat(JSON.readTree(reply.body()).get("replayed").asBoolean()).isTrue();
      assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
    }
  }

  @Test
  void interiorLogLinesFollowTheFoldAndUnreducibleLinesStayUntouched() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String skippable = WriteRig.priorPlannedLine() + "\n"
          + "{\"event_id\":\"00000000000000000000000002\",\"event_type\":\"non_lane\"}\n";
      Files.writeString(rig.log(), skippable);
      RawClient.Reply accepted = rig.post("unit", WriteRig.unit(WriteRig.claimRow(ID1)));
      assertThat(accepted.status()).as(accepted.text()).isEqualTo(201);
      assertThat(rig.logText()).isEqualTo(skippable + WriteRig.expectedClaimLine(ID1));

      for (String malformed : List.of("{bad\n", "{\"event_id\":\"00000000000000000000000002\",\"kind\":\"unknown\"}\n")) {
        Files.writeString(rig.log(), WriteRig.priorPlannedLine() + malformed);
        byte[] before = Files.readAllBytes(rig.log());
        assertRefusal(rig.post("unit", WriteRig.unit(WriteRig.claimRow(ID1))), 409, "LEDGER_UNPARSEABLE", null);
        assertThat(Files.readAllBytes(rig.log())).isEqualTo(before);
      }
    }
  }

  @Test
  void aWriteStillWaitingForTheMissionLockAtDrainAndLaterWritesBothSeeServiceDraining() throws Exception {
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try (WriteRig rig = WriteRig.start()) {
      Path lock = rig.missionDirectory.resolve("status.events.jsonl.lock");
      Files.createDirectories(lock.getParent());
      var peer = LedgerLocks.forThisOs().acquire(lock, Duration.ofSeconds(2));
      try {
        Future<RawClient.Reply> started = executor.submit(() -> rig.post("unit", WriteRig.unit(WriteRig.claimRow(ID1))));
        awaitInFlight(rig, 1);
        Thread.sleep(100); // let the started request pass the drain check and reach the held Mission lock
        rig.beginDrain();
        RawClient.Reply later = rig.post("unit", WriteRig.unit(WriteRig.claimRow(ID2)));
        assertRefusal(later, 503, "SERVICE_DRAINING", null);
        // D10: a write still waiting for the Mission lock when the drain begins stops waiting and writes nothing. The peer keeps
        // the lock until the waiter has answered, so the outcome never depends on a race with the release. A write that already
        // holds the lock finishes: DrainTest.aWriteHoldingTheLockWhenTheShutdownArrivesFinishesAndItsBytesAreInTheLog.
        RawClient.Reply waiting = started.get(5, TimeUnit.SECONDS);
        assertRefusal(waiting, 503, "SERVICE_DRAINING", null);
        peer.close();
        assertThat(rig.logText()).isEqualTo(WriteRig.priorPlannedLine());
      } finally {
        peer.close();
        executor.shutdownNow();
      }
    }
  }

  @Test
  void concurrentHttpWritesAreSerializedAndTheSecondSeesTheFirstResult() throws Exception {
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try (WriteRig rig = WriteRig.start()) {
      Path lock = rig.missionDirectory.resolve("status.events.jsonl.lock");
      Files.createDirectories(lock.getParent());
      var peer = LedgerLocks.forThisOs().acquire(lock, Duration.ofSeconds(2));
      try {
        Future<RawClient.Reply> first = executor.submit(() -> rig.post("unit", WriteRig.unit(WriteRig.claimRow(ID1))));
        awaitInFlight(rig, 1);
        Thread.sleep(100); // let the first request acquire the service turn before the second joins the fair queue
        String secondRow = WriteRig.transitionRow(ID2, "WP01", "claimed", "in_progress", "java-jenny");
        Future<RawClient.Reply> second = executor.submit(() -> rig.post("unit", WriteRig.unit(secondRow)));
        awaitInFlight(rig, 2);
        peer.close();

        assertThat(first.get(5, TimeUnit.SECONDS).status()).isEqualTo(201);
        assertThat(second.get(5, TimeUnit.SECONDS).status()).isEqualTo(201);
        assertThat(rig.logText()).isEqualTo(WriteRig.priorPlannedLine()
            + WriteRig.expectedClaimLine(ID1) + WriteRig.encodedRow(secondRow));
      } finally {
        peer.close();
        executor.shutdownNow();
      }
    }
  }

  @Test
  void firstAndEmptyLogsAcceptAGenesisTransition() throws Exception {
    for (boolean empty : new boolean[] {false, true}) {
      try (WriteRig rig = WriteRig.start()) {
        if (empty) Files.writeString(rig.log(), "");
        else Files.delete(rig.log());
        String row = WriteRig.transitionRow(ID1, "WP01", null, "planned", "java-jenny");
        RawClient.Reply reply = rig.post("unit", WriteRig.unit(row));
        assertThat(reply.status()).as(reply.text()).isEqualTo(201);
        assertThat(rig.logText()).isEqualTo(WriteRig.encodedRow(row));
      }
    }
  }

  private static void awaitInFlight(WriteRig rig, int count) throws InterruptedException {
    long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
    while (rig.inFlight() < count && System.nanoTime() < deadline) Thread.sleep(10);
    assertThat(rig.inFlight()).isGreaterThanOrEqualTo(count);
  }

  private static void assertRefusal(RawClient.Reply reply, int status, String code, String type) throws Exception {
    assertThat(reply.status()).as(reply.text()).isEqualTo(status);
    JsonNode body = JSON.readTree(reply.body());
    assertThat(body.get("code").asString()).isEqualTo(code);
    assertThat(body.path("type").asString(null)).isEqualTo(type);
    assertThat(ContractSchemas.violations("WriteRefusal", reply.body())).isEmpty();
  }

  /**
   * Hashes every regular file under the root: its relative path and its bytes. The one exception is a ledger lock file
   * ({@code <ledger>.lock}, #404), which the service creates empty when it first takes the lock, holds byte-range locked (mandatory on
   * Windows, so reading it throws) and never writes: it is left out. The service's state directory is outside the root in this rig.
   */
  private static String treeHash(Path repository) throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    try (Stream<Path> paths = Files.walk(repository)) {
      // every file and directory counts, lock files included (#418: a refused write leaves none behind)
      for (Path path : paths.sorted().toList()) {
        digest.update(repository.relativize(path).toString().getBytes(StandardCharsets.UTF_8));
        if (Files.isRegularFile(path)) {
          digest.update(Files.readAllBytes(path));
        }
      }
    }
    return HexFormat.of().formatHex(digest.digest());
  }
}
