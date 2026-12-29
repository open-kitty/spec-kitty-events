package org.speckitty.missionstatus.adapter.in.http.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.MissionRows;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;
import tools.jackson.databind.JsonNode;

/**
 * The Mission's own ledger on the read routes (spec-kitty-events#402, #436): {@code <storage>/<missionId>/mission.events.jsonl}, one stored
 * Mission-level row {@code {event_id, idempotency_key?, sent_at, activation_id?, row}} per line. A Mission that holds only it is listed and served; its history
 * serves each record (one per event_id) as stored, in record order (event_id); {@code missionPosition} is the last position-moving row in event_id
 * order, as written, and nothing of the work packages moves it.
 */
class MissionLedgerRoutesTest {

  private static final ContractValidator CONTRACT = ContractValidator.fromClasspath();
  private static final String GAMMA = Rows.GAMMA_ID;
  private static final String DEFINITION = "{\"definition_ref\": \"field-survey\", \"revision\": \"sha256:0f1e\"}";

  /** US1: a Mission without work packages, recorded only through its own ledger, from its creation to its end. */
  @Test
  void aMissionWithoutWorkPackagesIsListedWithItsHistoryAndItsPosition() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    Path ledger = missionLedger(built, GAMMA);
    write(ledger, created("01J0000000000000000000G001") + started("01J0000000000000000000G002") + issued("01J0000000000000000000G003", null,
        "assess") + answered("01J0000000000000000000G004") + issued("01J0000000000000000000G005", "assess", "report"));
    try (HttpHarness server = HttpHarness.start(built)) {
      JsonNode one = overview(server, GAMMA);
      assertThat(one.get("ledger").asString()).isEqualTo("read");
      assertThat(one.get("wpTotal").asInt()).isZero();
      assertThat(one.get("workPackages")).isEmpty();
      assertPosition(one.get("missionPosition"), "at", "report", "01J0000000000000000000G005");
      JsonNode listed = null;
      for (JsonNode item : RouteSupport.tree(server.get("/api/v1/missions")).get("items")) {
        if (item.get("missionId").asString().equals(GAMMA)) listed = item;
      }
      tools.jackson.databind.node.ObjectNode withoutWorkPackages = (tools.jackson.databind.node.ObjectNode) one.deepCopy();
      withoutWorkPackages.putNull("workPackages");
      assertThat(listed).as("the listing holds the Mission that has only its own ledger").isEqualTo(withoutWorkPackages);

      HttpHarness.Response history = server.get("/api/v1/missions/" + GAMMA + "/history");
      assertThat(history.status()).isEqualTo(200);
      assertConforms("/missions/{missionId}/history", history);
      assertThat(eventIds(RouteSupport.tree(history))).containsExactly("01J0000000000000000000G001", "01J0000000000000000000G002",
          "01J0000000000000000000G003", "01J0000000000000000000G004", "01J0000000000000000000G005");

      // the end: ended, from the step it ended from; the position follows the ledger, not a cache of the status log
      append(ledger, completed("01J0000000000000000000G006", "report"));
      assertPosition(overview(server, GAMMA).get("missionPosition"), "ended", "report", "01J0000000000000000000G006");
      // a move after the end (Events applies no graph) is the position again
      append(ledger, issued("01J0000000000000000000G007", "report", "assess"));
      assertPosition(overview(server, GAMMA).get("missionPosition"), "at", "assess", "01J0000000000000000000G007");
    }
  }

  /**
   * The ten lifecycle-envelope rows of a Mission's history (#427) are rows of its own ledger: served in the history as recorded, in ledger
   * order, and none of them moves the position.
   */
  @Test
  void theTenLifecycleEnvelopeRowsAreServedInTheHistoryAndMoveNothing() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    List<String> types = List.of("SpecifyStarted", "SpecifyCompleted", "PlanStarted", "PlanCompleted", "TasksStarted", "TasksCompleted",
        "WPCreated", "ReviewerSelfApproval", "MissionReopened", "FollowUpRecorded");
    StringBuilder ledger = new StringBuilder(issued("01J0000000000000000000G003", null, "assess"));
    List<String> ids = new ArrayList<>(List.of("01J0000000000000000000G003"));
    for (int i = 0; i < types.size(); i++) {
      String id = "01J0000000000000000000H0" + (10 + i);
      ledger.append(stored(id, types.get(i), AT));
      ids.add(id);
    }
    write(missionLedger(built, GAMMA), ledger.toString());
    try (HttpHarness server = HttpHarness.start(built)) {
      assertPosition(overview(server, GAMMA).get("missionPosition"), "at", "assess", "01J0000000000000000000G003");
      HttpHarness.Response history = server.get("/api/v1/missions/" + GAMMA + "/history");
      assertThat(history.status()).isEqualTo(200);
      assertConforms("/missions/{missionId}/history", history);
      JsonNode records = RouteSupport.tree(history).get("rows");
      assertThat(eventIds(RouteSupport.tree(history))).containsExactlyElementsOf(ids);
      List<String> served = new ArrayList<>();
      records.forEach(item -> served.add(item.get("row").get("event_type").asString()));
      assertThat(served.subList(1, served.size())).containsExactlyElementsOf(types);
    }
  }

  /**
   * The four decision-envelope rows of a Mission's history (#427, #428) are rows of its own ledger: served in the history as recorded, in
   * record order, their {@code at} as the row's time, and none moves the position.
   */
  @Test
  void theFourDecisionEnvelopeRowsAreServedInTheHistoryAndMoveNothing() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    StringBuilder ledger = new StringBuilder(issued("01J0000000000000000000G003", null, "assess"));
    List<String> types = List.of("DecisionPointOpened", "DecisionPointResolved", "DecisionPointDeferred", "DecisionPointCanceled");
    List<String> ids = new ArrayList<>(List.of("01J0000000000000000000G003"));
    for (int i = 0; i < types.size(); i++) {
      String id = "01J0000000000000000000H0" + (30 + i);
      ledger.append(stored(id, types.get(i), "2026-09-02T11:0" + i + ":00+00:00"));
      ids.add(id);
    }
    write(missionLedger(built, GAMMA), ledger.toString());
    try (HttpHarness server = HttpHarness.start(built)) {
      assertPosition(overview(server, GAMMA).get("missionPosition"), "at", "assess", "01J0000000000000000000G003");
      HttpHarness.Response history = server.get("/api/v1/missions/" + GAMMA + "/history");
      assertThat(history.status()).isEqualTo(200);
      assertConforms("/missions/{missionId}/history", history);
      JsonNode records = RouteSupport.tree(history).get("rows");
      assertThat(eventIds(RouteSupport.tree(history))).containsExactlyElementsOf(ids);
      assertThat(records.get(1).get("row").get("event_type").asString()).isEqualTo("DecisionPointOpened");
      assertThat(records.get(1).get("row").get("at").asString()).isEqualTo("2026-09-02T11:00:00+00:00");
      assertThat(records.get(2).get("row").get("event_type").asString()).isEqualTo("DecisionPointResolved");
      assertThat(records.get(2).get("row").get("at").asString()).isEqualTo("2026-09-02T11:01:00+00:00");
      assertThat(records.get(3).get("row").get("event_type").asString()).isEqualTo("DecisionPointDeferred");
      assertThat(records.get(4).get("row").get("event_type").asString()).isEqualTo("DecisionPointCanceled");
      assertThat(records.get(4).get("row").get("at").asString()).isEqualTo("2026-09-02T11:03:00+00:00");
    }
  }

  /** US4: the position is the Mission ledger's alone; a Mission with work packages and no Mission ledger has none. */
  @Test
  void thePositionIsNeverDerivedFromTheWorkPackages() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 2)
        + Rows.status(Rows.id(9), "2026-09-01T11:00:00+00:00", "WP01", "claimed", "done"));
    try (HttpHarness server = HttpHarness.start(built)) {
      assertThat(overview(server, Rows.ALPHA_ID).get("missionPosition").isNull()).isTrue();
      write(missionLedger(built, Rows.ALPHA_ID), issued("01J0000000000000000000G003", null, "assess").replace(GAMMA, Rows.ALPHA_ID));
      JsonNode alpha = overview(server, Rows.ALPHA_ID);
      assertPosition(alpha.get("missionPosition"), "at", "assess", "01J0000000000000000000G003");
      assertThat(alpha.get("wpTotal").asInt()).isEqualTo(2);
      // its history is the Mission ledger's alone (FR-022): no row of the work-package ledger is merged in
      assertThat(eventIds(RouteSupport.tree(server.get("/api/v1/missions/" + Rows.ALPHA_ID + "/history"))))
          .containsExactly("01J0000000000000000000G003");
    }
  }

  /** A partial last line is not yet written: neither served in the history nor taken as the position. */
  @Test
  void anUnterminatedLastLineIsNotYetWritten() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    String torn = issued("01J0000000000000000000G004", "assess", "report");
    write(missionLedger(built, GAMMA), issued("01J0000000000000000000G003", null, "assess") + torn.substring(0, torn.length() - 1));
    try (HttpHarness server = HttpHarness.start(built)) {
      assertPosition(overview(server, GAMMA).get("missionPosition"), "at", "assess", "01J0000000000000000000G003");
      assertThat(eventIds(RouteSupport.tree(server.get("/api/v1/missions/" + GAMMA + "/history"))))
          .containsExactly("01J0000000000000000000G003");
    }
  }

  /** A line of the Mission ledger that is no Mission-level row: the history is refused, and no position is served from part of it. */
  @Test
  void aMalformedMissionLedgerIsRefusedNotServedInPart() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    write(missionLedger(built, GAMMA), issued("01J0000000000000000000G003", null, "assess") + "not json\n");
    try (HttpHarness server = HttpHarness.start(built)) {
      JsonNode one = overview(server, GAMMA);
      assertThat(one.get("missionPosition").isNull()).isTrue();
      assertThat(one.get("missionLedger").asString()).as("no position because nothing was read, not because none is recorded")
          .isEqualTo("unparseable");
      assertThat(built.handles().diagnostics()).anyMatch(diagnostic -> diagnostic.code() == DiagnosticCode.LEDGER_UNPARSEABLE);
      RouteSupport.assertProblem(server.get("/api/v1/missions/" + GAMMA + "/history"), 409, "ledger_unparseable", built);
    }
  }

  /**
   * One rule with the write service (MissionLedgerLine): a complete line that is no Mission-level row of the Mission, an empty object or a
   * row of any other event_type included, refuses the history and serves no position, as the write service refuses to append to it
   * (LEDGER_UNPARSEABLE).
   */
  @Test
  void aLineOfNoMissionLevelTypeIsNoRowOfTheLedger() throws IOException {
    String flat = "{\"event_id\": \"01J0000000000000000000G009\", \"event_type\": \"MissionRunStarted\", \"mission_id\": \"" + GAMMA
        + "\", \"at\": \"" + AT + "\", \"payload\": {}}\n";
    String workPackage = "{\"event_id\": \"01J0000000000000000000G009\", \"sent_at\": \"" + AT + "\", \"row\": {\"kind\": \"annotation\", \"mission_id\": \"" + GAMMA
        + "\", \"wp_id\": \"WP01\", \"at\": \"" + AT + "\", \"actor\": \"x\", \"delta\": {}}}\n";
    for (String bad : List.of("{}\n", raw("01J0000000000000000000G009", "Foo", ""), "[1]\n",
        raw("01J0000000000000000000G009", "MissionNextInvoked", ""), flat, workPackage,
        raw("01J0000000000000000000G009", "NextStepIssued", "\"step_id\": \"report\""))) {
      FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
      write(missionLedger(built, GAMMA), issued("01J0000000000000000000G003", null, "assess") + bad);
      try (HttpHarness server = HttpHarness.start(built)) {
        JsonNode one = overview(server, GAMMA);
        assertThat(one.get("missionPosition").isNull()).as(bad).isTrue();
        assertThat(one.get("missionLedger").asString()).as(bad).isEqualTo("unparseable");
        assertThat(built.handles().diagnostics()).as(bad).anyMatch(diagnostic -> diagnostic.code() == DiagnosticCode.LEDGER_UNPARSEABLE);
        RouteSupport.assertProblem(server.get("/api/v1/missions/" + GAMMA + "/history"), 409, "ledger_unparseable", built);
      }
    }
  }

  /**
   * A row of another Mission in the Mission's own ledger makes the Mission unknown on every route (Operator ruling of 26 December 2026, 4b),
   * as one in its status log does (#418): its overview, its history, its work packages and their history are not found, the listing leaves
   * it out, and neither stream watches it. Alpha has a work package, so its work-package routes would otherwise answer.
   */
  @Test
  void aRowOfAnotherMissionInTheMissionLedgerMakesTheMissionUnknownOnEveryRoute() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    write(missionLedger(built, Rows.ALPHA_ID), issued("01J0000000000000000000G003", null, "assess").replace(GAMMA, Rows.ALPHA_ID)
        + answered("01J0000000000000000000G004").replace(GAMMA, Rows.BETA_ID));
    try (HttpHarness server = HttpHarness.start(built)) {
      for (String route : List.of("", "/history", "/work-packages/WP01", "/work-packages/WP01/history")) {
        assertThat(server.get("/api/v1/missions/" + Rows.ALPHA_ID + route).status()).as(route).isEqualTo(404);
      }
      List<String> listed = new ArrayList<>();
      RouteSupport.tree(server.get("/api/v1/missions")).get("items").forEach(item -> listed.add(item.get("missionId").asString()));
      assertThat(listed).containsExactly(Rows.BETA_ID);
      assertThat(built.handles().diagnostics()).anyMatch(diagnostic -> diagnostic.code() == DiagnosticCode.MISSION_ID_MISMATCH);
    }
    MissionId alpha = new MissionId(Rows.ALPHA_ID);
    assertThatThrownBy(() -> built.query().subscribe(StreamScope.mission(alpha), Optional.empty()).close())
        .isInstanceOf(StreamRefused.class).extracting(refused -> ((StreamRefused) refused).kind()).isEqualTo(StreamRefused.Kind.UNKNOWN_MISSION);
    assertThatThrownBy(() -> built.query().changesSince(StreamScope.mission(alpha), Optional.empty()))
        .isInstanceOf(StreamRefused.class);
    long mismatches = mismatches(built);
    built.query().subscribe(StreamScope.all(), Optional.empty()).close();
    assertThat(mismatches(built)).as("the unscoped stream leaves the Mission out, with its diagnostic").isGreaterThan(mismatches);
  }

  /**
   * A row of another Mission in the Mission ledger outranks an unreadable status log (review of #428): the Mission is unknown on every route,
   * its history and its streams included, as its overview already found it, rather than a 500 on the routes that read the status log first.
   * The control: without the row, the same unreadable status log is the work-package history's 500.
   */
  @Test
  void aRowOfAnotherMissionOutranksAnUnreadableStatusLogOnEveryRoute() throws IOException {
    for (boolean foreign : List.of(true, false)) {
      FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
      Path ledger = missionLedger(built, Rows.ALPHA_ID);
      Path status = ledger.resolveSibling("status.events.jsonl");
      Files.delete(status);
      Files.createDirectory(status);
      write(ledger, issued("01J0000000000000000000G003", null, "assess").replace(GAMMA, Rows.ALPHA_ID)
          + (foreign ? answered("01J0000000000000000000G004").replace(GAMMA, Rows.BETA_ID) : ""));
      try (HttpHarness server = HttpHarness.start(built)) {
        if (!foreign) {
          // the Mission's history reads its own ledger alone (FR-022); the work-package history reads the unreadable status log
          assertThat(server.get("/api/v1/missions/" + Rows.ALPHA_ID + "/history").status()).isEqualTo(200);
          RouteSupport.assertProblem(server.get("/api/v1/missions/" + Rows.ALPHA_ID + "/work-packages/WP01/history"), 500, "ledger_unreadable", built);
          continue;
        }
        for (String route : List.of("", "/history", "/work-packages/WP01", "/work-packages/WP01/history")) {
          assertThat(server.get("/api/v1/missions/" + Rows.ALPHA_ID + route).status()).as(route).isEqualTo(404);
        }
      }
      MissionId alpha = new MissionId(Rows.ALPHA_ID);
      for (StreamScope scope : List.of(StreamScope.mission(alpha))) {
        assertThatThrownBy(() -> built.query().changesSince(scope, Optional.empty())).isInstanceOf(StreamRefused.class)
            .extracting(refused -> ((StreamRefused) refused).kind()).isEqualTo(StreamRefused.Kind.UNKNOWN_MISSION);
        assertThatThrownBy(() -> built.query().subscribe(scope, Optional.empty()).close()).isInstanceOf(StreamRefused.class)
            .extracting(refused -> ((StreamRefused) refused).kind()).isEqualTo(StreamRefused.Kind.UNKNOWN_MISSION);
      }
    }
  }

  /**
   * A fault of the Mission's own ledger is its own (review MAJOR of #428): with a directory, or a link, in place of mission.events.jsonl the
   * work packages are served as before (the overview, a work package, its history, both streams), the overview says the Mission ledger was
   * not read (missionLedger unreadable: its null position is no "nothing recorded"), and the Mission's history refuses with the fault.
   */
  @Test
  void aFaultOfTheMissionLedgerIsReportedByItsOwnRoutesOnly() throws IOException {
    for (String fault : List.of("directory", "link")) {
      FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
      Path ledger = missionLedger(built, Rows.ALPHA_ID);
      if (fault.equals("directory")) {
        Files.createDirectory(ledger);
      } else {
        Path target = Files.writeString(ledger.resolveSibling("elsewhere.jsonl"), issued("01J0000000000000000000G003", null, "assess")
            .replace(GAMMA, Rows.ALPHA_ID));
        Files.createSymbolicLink(ledger, target);
      }
      try (HttpHarness server = HttpHarness.start(built)) {
        JsonNode one = overview(server, Rows.ALPHA_ID);
        assertThat(one.get("ledger").asString()).as(fault).isEqualTo("read");
        assertThat(one.get("wpTotal").asInt()).as(fault).isEqualTo(1);
        assertThat(one.get("missionLedger").asString()).as(fault).isEqualTo("unreadable");
        assertThat(one.get("missionPosition").isNull()).as(fault).isTrue();
        assertThat(server.get("/api/v1/missions/" + Rows.ALPHA_ID + "/work-packages/WP01").status()).as(fault).isEqualTo(200);
        assertThat(server.get("/api/v1/missions/" + Rows.ALPHA_ID + "/work-packages/WP01/history").status()).as(fault).isEqualTo(200);
        List<String> listed = new ArrayList<>();
        RouteSupport.tree(server.get("/api/v1/missions")).get("items").forEach(item -> listed.add(item.get("missionId").asString()));
        assertThat(listed).as(fault).containsExactlyInAnyOrder(Rows.ALPHA_ID, Rows.BETA_ID);
        RouteSupport.assertProblem(server.get("/api/v1/missions/" + Rows.ALPHA_ID + "/history"), 500, "ledger_unreadable", built);
        assertThat(built.handles().diagnostics()).as(fault).anyMatch(diagnostic -> diagnostic.code() == DiagnosticCode.LEDGER_UNREADABLE);
      }
      MissionId alpha = new MissionId(Rows.ALPHA_ID);
      assertThat(built.query().changesSince(StreamScope.mission(alpha), Optional.empty()).cursor().offset()).as(fault).isPositive();
      built.query().subscribe(StreamScope.mission(alpha), Optional.empty()).close();
      int before = built.handles().diagnostics().size();
      built.query().subscribe(StreamScope.all(), Optional.empty()).close();
      assertThat(built.handles().diagnostics().subList(before, built.handles().diagnostics().size())).as(fault + ": nobody skipped")
          .noneMatch(diagnostic -> diagnostic.code() == DiagnosticCode.MISSION_DIR_UNREADABLE || diagnostic.code() == DiagnosticCode.MISSION_ID_MISMATCH);
    }
  }

  /**
   * The eight further Mission-scope rows (#428) are rows of the Mission's own ledger: served in the history as recorded, in record order, and
   * none moves the position (PhaseEntered records a phase, not a step; MissionStarted and MissionCompleted are no moves either).
   */
  @Test
  void theEightFurtherMissionScopeRowsAreServedInTheHistoryAndMoveNothing() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    StringBuilder ledger = new StringBuilder(issued("01J0000000000000000000G003", null, "assess"));
    List<String> ids = new ArrayList<>(List.of("01J0000000000000000000G003"));
    List<String> journal = List.of("SignificanceEvaluated", "DecisionTimeoutExpired", "DecisionAuthorityDenied");
    List<String> lifecycle = List.of("MissionStarted", "PhaseEntered", "MissionClosed", "MissionCompleted", "MissionCancelled");
    for (int i = 0; i < journal.size(); i++) {
      String id = "01J0000000000000000000H0" + (40 + i);
      ledger.append(stored(id, journal.get(i), AT));
      ids.add(id);
    }
    for (int i = 0; i < lifecycle.size(); i++) {
      String id = "01J0000000000000000000H0" + (50 + i);
      ledger.append(stored(id, lifecycle.get(i), AT));
      ids.add(id);
    }
    write(missionLedger(built, GAMMA), ledger.toString());
    try (HttpHarness server = HttpHarness.start(built)) {
      JsonNode one = overview(server, GAMMA);
      assertThat(one.get("missionLedger").asString()).isEqualTo("read");
      assertPosition(one.get("missionPosition"), "at", "assess", "01J0000000000000000000G003");
      HttpHarness.Response history = server.get("/api/v1/missions/" + GAMMA + "/history");
      assertThat(history.status()).isEqualTo(200);
      assertConforms("/missions/{missionId}/history", history);
      assertThat(eventIds(RouteSupport.tree(history))).containsExactlyElementsOf(ids);
      List<String> served = new ArrayList<>();
      RouteSupport.tree(history).get("rows").forEach(item -> served.add(item.get("row").get("event_type").asString()));
      List<String> expected = new ArrayList<>(journal);
      expected.addAll(lifecycle);
      assertThat(served.subList(1, served.size())).containsExactlyElementsOf(expected);
    }
  }

  /**
   * History is served unredacted, as sent (ADR-0010 D-8 as amended by #436: no redaction; do not publish ledgers): an open object Core
   * populates (MissionReopened's cleared_merge) keeps every member, credential-named ones and host paths included, at any depth.
   */
  @Test
  void theOpenObjectsOfAMissionLevelRowAreServedAsWritten() throws IOException {
    String path = "/" + String.join("/", "ho" + "me", "canary-user", "CANARY-PATH-402");
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    Map<String, Object> merge = new HashMap<>();
    merge.put("merge_commit", "0123abc");
    merge.put("api_token", "plain-value-1");
    merge.put("worktree", path);
    merge.put("nested", Map.of("clientSecret", "plain-value-2", "kept", 1));
    String reopened = MissionRows.stored("01J0000000000000000000H060", "MissionReopened", GAMMA, AT, Map.of("reason", "see " + path, "cleared_merge", merge));
    write(missionLedger(built, GAMMA), reopened);
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response history = server.get("/api/v1/missions/" + GAMMA + "/history");
      assertThat(history.status()).isEqualTo(200);
      assertConforms("/missions/{missionId}/history", history);
      JsonNode item = RouteSupport.tree(history).get("rows").get(0);
      assertThat(item.get("sent_at").asString()).as("the writer's send time, as sent").isEqualTo(org.speckitty.missionstatus.testsupport.Rows.SENT_AT);
      assertThat(item.get("event_id").asString()).isEqualTo("01J0000000000000000000H060");
      JsonNode payload = item.get("row").get("payload");
      assertThat(payload.get("reason").asString()).isEqualTo("see " + path);
      assertThat(payload.get("cleared_merge").get("api_token").asString()).isEqualTo("plain-value-1");
      assertThat(payload.get("cleared_merge").get("worktree").asString()).isEqualTo(path);
      assertThat(payload.get("cleared_merge").get("nested").get("clientSecret").asString()).isEqualTo("plain-value-2");
      assertThat(item.get("row")).as("the row exactly as stored").isEqualTo(tools.jackson.databind.json.JsonMapper.builder().build().readTree(reopened).get("row"));
    }
  }

  /**
   * FR-020: the position is the last move in event_id order, as the write service holds it, whatever the order of the lines; the history
   * serves the records in record order (event_id).
   */
  @Test
  void thePositionIsTheLastMoveInEventIdOrder() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    write(missionLedger(built, GAMMA), issued("01J0000000000000000000G005", "assess", "report") + issued("01J0000000000000000000G003", null,
        "assess"));
    try (HttpHarness server = HttpHarness.start(built)) {
      assertPosition(overview(server, GAMMA).get("missionPosition"), "at", "report", "01J0000000000000000000G005");
      assertThat(eventIds(RouteSupport.tree(server.get("/api/v1/missions/" + GAMMA + "/history"))))
          .containsExactly("01J0000000000000000000G003", "01J0000000000000000000G005");
    }
  }

  /**
   * #393 (Q-13): a refused step transition names the from_step and event of a move, and is served in the history as written, but it moves
   * nothing: the position read after it is the last move's, at or ended.
   */
  @Test
  void aRefusedStepTransitionIsServedInTheHistoryAndMovesNothing() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    Path ledger = missionLedger(built, GAMMA);
    write(ledger, issued("01J0000000000000000000G003", null, "assess") + refused("01J0000000000000000000G004", "assess"));
    try (HttpHarness server = HttpHarness.start(built)) {
      assertPosition(overview(server, GAMMA).get("missionPosition"), "at", "assess", "01J0000000000000000000G003");
      HttpHarness.Response history = server.get("/api/v1/missions/" + GAMMA + "/history");
      assertConforms("/missions/{missionId}/history", history);
      JsonNode last = RouteSupport.tree(history).get("rows").get(1);
      assertThat(last.get("row").get("event_type").asString()).isEqualTo("StepTransitionRefused");
      assertThat(last.get("row").get("payload").get("guard_outcomes")).isNotEmpty();

      append(ledger, completed("01J0000000000000000000G005", "assess") + refused("01J0000000000000000000G006", "assess"));
      assertPosition(overview(server, GAMMA).get("missionPosition"), "ended", "assess", "01J0000000000000000000G005");
    }
  }

  private static long mismatches(FilesystemFixtureFactory.Built built) {
    return built.handles().diagnostics().stream().filter(diagnostic -> diagnostic.code() == DiagnosticCode.MISSION_ID_MISMATCH).count();
  }

  private static JsonNode overview(HttpHarness server, String missionId) {
    HttpHarness.Response response = server.get("/api/v1/missions/" + missionId);
    assertThat(response.status()).as(new String(response.body(), StandardCharsets.UTF_8)).isEqualTo(200);
    assertConforms("/missions/{missionId}", response);
    return RouteSupport.tree(response);
  }

  private static void assertPosition(JsonNode position, String state, String step, String eventId) {
    assertThat(position.get("state").asString()).isEqualTo(state);
    assertThat(position.get("step").asString()).isEqualTo(step);
    assertThat(position.get("event").asString()).isEqualTo("next");
    assertThat(position.get("eventId").asString()).isEqualTo(eventId);
    assertThat(position.get("at").asString()).isEqualTo("2026-09-02T10:00:00+00:00");
  }

  private static List<String> eventIds(JsonNode history) {
    List<String> ids = new ArrayList<>();
    history.get("rows").forEach(item -> ids.add(item.get("event_id").asString()));
    return ids;
  }

  private static void assertConforms(String path, HttpHarness.Response response) {
    String text = new String(response.body(), StandardCharsets.UTF_8);
    assertThat(CONTRACT.validate(CONTRACT.responseSchema(path, "200", "application/json"), text)).as(path).isEmpty();
  }

  private static Path missionLedger(FilesystemFixtureFactory.Built built, String missionId) throws IOException {
    Path folder = Files.createDirectories(FilesystemFixtureFactory.storage(built.root()).resolve(missionId));
    return folder.resolve("mission.events.jsonl");
  }

  private static void write(Path ledger, String text) throws IOException {
    Files.writeString(ledger, text);
  }

  private static void append(Path ledger, String text) throws IOException {
    Files.writeString(ledger, text, StandardOpenOption.APPEND);
  }

  private static final String AT = "2026-09-02T10:00:00+00:00";

  private static String created(String id) {
    return stored(id, "MissionCreated", AT);
  }

  private static String started(String id) {
    return stored(id, "MissionRunStarted", AT);
  }

  private static String answered(String id) {
    return stored(id, "DecisionInputAnswered", AT);
  }

  private static String issued(String id, String from, String to) {
    Map<String, Object> payload = new HashMap<>();
    payload.put("event", "next");
    payload.put("from_step", from);
    payload.put("step_id", to);
    return MissionRows.stored(id, "NextStepIssued", GAMMA, AT, payload);
  }

  private static String completed(String id, String from) {
    Map<String, Object> payload = new HashMap<>();
    payload.put("event", "next");
    payload.put("from_step", from);
    return MissionRows.stored(id, "MissionRunCompleted", GAMMA, AT, payload);
  }

  private static String refused(String id, String from) {
    Map<String, Object> payload = new HashMap<>();
    payload.put("event", "next");
    payload.put("from_step", from);
    return MissionRows.stored(id, "StepTransitionRefused", GAMMA, AT, payload);
  }

  /** A stored Mission-level row of GAMMA (#436): the contract's example row of {@code type}, at {@code at}. */
  private static String stored(String id, String type, String at) {
    return MissionRows.stored(id, type, GAMMA, at, Map.of());
  }

  /** A stored line written by hand (not in JCS form: the reader reads it all the same), with the members a test is about. */
  private static String raw(String id, String type, String payload) {
    return "{\"event_id\": \"" + id + "\", \"sent_at\": \"" + AT + "\", \"row\": {\"event_type\": \"" + type + "\", \"mission_id\": \"" + GAMMA + "\", \"at\": \"" + AT
        + "\", \"definition\": " + DEFINITION + ", \"payload\": {" + payload + "}}}\n";
  }
}
