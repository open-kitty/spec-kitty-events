package org.speckitty.missionstatus.adapter.in.http.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.adapter.in.http.contract.ContractValidator;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.Rows;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;
import tools.jackson.databind.JsonNode;

/**
 * The Mission's own ledger on the read routes (spec-kitty-events#402, #436): {@code <storage>/<missionId>/mission.events.jsonl}, one stored
 * Mission-level row {@code {event_id, idempotency_key?, row}} per line. A Mission that holds only it is listed and served; its history is
 * served as recorded, in ledger order, each record's row the stored line; {@code missionPosition} is the last position-moving row in event_id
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
      assertThat(listed).as("the listing holds the Mission that has only its own ledger").isEqualTo(one);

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
      ledger.append(stored(id, types.get(i), AT, "\"from_step\": \"report\", \"step_id\": \"close\", \"event\": \"next\""));
      ids.add(id);
    }
    write(missionLedger(built, GAMMA), ledger.toString());
    try (HttpHarness server = HttpHarness.start(built)) {
      assertPosition(overview(server, GAMMA).get("missionPosition"), "at", "assess", "01J0000000000000000000G003");
      HttpHarness.Response history = server.get("/api/v1/missions/" + GAMMA + "/history");
      assertThat(history.status()).isEqualTo(200);
      assertConforms("/missions/{missionId}/history", history);
      JsonNode records = RouteSupport.tree(history).get("records");
      assertThat(eventIds(RouteSupport.tree(history))).containsExactlyElementsOf(ids);
      List<String> served = new ArrayList<>();
      records.forEach(record -> served.add(record.get("eventType").asString()));
      assertThat(served.subList(1, served.size())).containsExactlyElementsOf(types);
    }
  }

  /**
   * The four decision-envelope rows of a Mission's history (#427, #428) are rows of its own ledger: served in the history as recorded, in
   * ledger order, their {@code at} as the record's time, and none moves the position.
   */
  @Test
  void theFourDecisionEnvelopeRowsAreServedInTheHistoryAndMoveNothing() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    StringBuilder ledger = new StringBuilder(issued("01J0000000000000000000G003", null, "assess"));
    List<String> types = List.of("DecisionPointOpened", "DecisionPointResolved", "DecisionPointDeferred", "DecisionPointCanceled");
    List<String> ids = new ArrayList<>(List.of("01J0000000000000000000G003"));
    for (int i = 0; i < types.size(); i++) {
      String id = "01J0000000000000000000H0" + (30 + i);
      ledger.append(stored(id, types.get(i), "2026-09-02T11:0" + i + ":00+00:00", "\"origin_surface\": \"planning_interview\", \"step_id\": \"close\""));
      ids.add(id);
    }
    write(missionLedger(built, GAMMA), ledger.toString());
    try (HttpHarness server = HttpHarness.start(built)) {
      assertPosition(overview(server, GAMMA).get("missionPosition"), "at", "assess", "01J0000000000000000000G003");
      HttpHarness.Response history = server.get("/api/v1/missions/" + GAMMA + "/history");
      assertThat(history.status()).isEqualTo(200);
      assertConforms("/missions/{missionId}/history", history);
      JsonNode records = RouteSupport.tree(history).get("records");
      assertThat(eventIds(RouteSupport.tree(history))).containsExactlyElementsOf(ids);
      assertThat(records.get(1).get("eventType").asString()).isEqualTo("DecisionPointOpened");
      assertThat(records.get(1).get("at").asString()).isEqualTo("2026-09-02T11:00:00+00:00");
      assertThat(records.get(2).get("eventType").asString()).isEqualTo("DecisionPointResolved");
      assertThat(records.get(2).get("at").asString()).isEqualTo("2026-09-02T11:01:00+00:00");
      assertThat(records.get(3).get("eventType").asString()).isEqualTo("DecisionPointDeferred");
      assertThat(records.get(4).get("eventType").asString()).isEqualTo("DecisionPointCanceled");
      assertThat(records.get(4).get("at").asString()).isEqualTo("2026-09-02T11:03:00+00:00");
    }
  }

  /** US4: the position is the Mission ledger's alone; a Mission with work packages and no Mission ledger has none. */
  @Test
  void thePositionIsNeverDerivedFromTheWorkPackages() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 2)
        + Rows.status(Rows.id(9), "2026-09-01T11:00:00Z", "WP01", "claimed", "done"));
    try (HttpHarness server = HttpHarness.start(built)) {
      assertThat(overview(server, Rows.ALPHA_ID).get("missionPosition").isNull()).isTrue();
      write(missionLedger(built, Rows.ALPHA_ID), issued("01J0000000000000000000G003", null, "assess").replace(GAMMA, Rows.ALPHA_ID));
      JsonNode alpha = overview(server, Rows.ALPHA_ID);
      assertPosition(alpha.get("missionPosition"), "at", "assess", "01J0000000000000000000G003");
      assertThat(alpha.get("wpTotal").asInt()).isEqualTo(2);
      // its history: the status log's Mission-level rows (none here), then the Mission ledger's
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
      RouteSupport.assertProblem(server.get("/api/v1/missions/" + GAMMA + "/history"), 500, "ledger_unparseable", built);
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
    String workPackage = "{\"event_id\": \"01J0000000000000000000G009\", \"row\": {\"kind\": \"annotation\", \"mission_id\": \"" + GAMMA
        + "\", \"wp_id\": \"WP01\", \"at\": \"" + AT + "\", \"actor\": \"x\", \"delta\": {}}}\n";
    for (String bad : List.of("{}\n", stored("01J0000000000000000000G009", "Foo", AT, ""), "[1]\n",
        stored("01J0000000000000000000G009", "MissionNextInvoked", AT, ""), flat, workPackage,
        stored("01J0000000000000000000G009", "NextStepIssued", AT, "\"step_id\": \"report\""))) {
      FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
      write(missionLedger(built, GAMMA), issued("01J0000000000000000000G003", null, "assess") + bad);
      try (HttpHarness server = HttpHarness.start(built)) {
        JsonNode one = overview(server, GAMMA);
        assertThat(one.get("missionPosition").isNull()).as(bad).isTrue();
        assertThat(one.get("missionLedger").asString()).as(bad).isEqualTo("unparseable");
        assertThat(built.handles().diagnostics()).as(bad).anyMatch(diagnostic -> diagnostic.code() == DiagnosticCode.LEDGER_UNPARSEABLE);
        RouteSupport.assertProblem(server.get("/api/v1/missions/" + GAMMA + "/history"), 500, "ledger_unparseable", built);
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
   * The control: without the row, the same unreadable status log is the history's 500.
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
          RouteSupport.assertProblem(server.get("/api/v1/missions/" + Rows.ALPHA_ID + "/history"), 500, "ledger_unreadable", built);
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
   * The eight further Mission-scope rows (#428) are rows of the Mission's own ledger: served in the history as recorded, in ledger order, and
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
      ledger.append(stored(id, journal.get(i), AT, "\"decision_id\": \"d1\", \"step_id\": \"report\""));
      ids.add(id);
    }
    for (int i = 0; i < lifecycle.size(); i++) {
      String id = "01J0000000000000000000H0" + (50 + i);
      ledger.append(stored(id, lifecycle.get(i), AT, "\"phase_name\": \"implement\", \"step_id\": \"close\""));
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
      RouteSupport.tree(history).get("records").forEach(record -> served.add(record.get("eventType").asString()));
      List<String> expected = new ArrayList<>(journal);
      expected.addAll(lifecycle);
      assertThat(served.subList(1, served.size())).containsExactlyElementsOf(expected);
    }
  }

  /**
   * The open object Core populates in a Mission-level row (MissionReopened's cleared_merge, a significance_score, the items of a
   * DecisionPointResolved's actual_participants) is served with the
   * credential-named members left out, at any depth, as a lane row's evidence is (#411); every value in the row is redacted as before: a
   * secret-shaped value is served as null and a host path as [path]. A member the form declares keeps its name.
   */
  @Test
  void theOpenObjectsOfAMissionLevelRowAreServedWithoutCredentialNamedMembers() throws IOException {
    String secret = "ghp_" + "a".repeat(36);
    String path = "/" + String.join("/", "ho" + "me", "canary-user", "CANARY-PATH-402");
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    String reopened = stored("01J0000000000000000000H060", "MissionReopened", AT, "\"reason\": \"see " + path + "\", "
        + "\"cleared_merge\": {\"merge_commit\": \"0123abc\", \"api_token\": \"plain-value-1\", \"worktree\": \"" + path + "\", "
        + "\"note\": \"" + secret + "\", \"nested\": {\"clientSecret\": \"plain-value-2\", \"kept\": 1}}");
    String scored = stored("01J0000000000000000000H061", "SignificanceEvaluated", AT, "\"significance_score\": {\"band\": \"medium\", "
        + "\"password\": \"plain-value-3\"}");
    String resolved = stored("01J0000000000000000000H062", "DecisionPointResolved", "2026-09-02T11:00:00+00:00",
        "\"actual_participants\": [{\"participant_id\": \"p1\", \"participant_type\": \"human\", \"display_name\": \"Ada\", "
        + "\"session_token\": \"plain-value-4\", \"extra\": {\"privateKey\": \"plain-value-5\", \"kept\": 2}}]");
    write(missionLedger(built, GAMMA), reopened + scored + resolved);
    try (HttpHarness server = HttpHarness.start(built)) {
      HttpHarness.Response history = server.get("/api/v1/missions/" + GAMMA + "/history");
      assertThat(history.status()).isEqualTo(200);
      assertConforms("/missions/{missionId}/history", history);
      String text = new String(history.body(), StandardCharsets.UTF_8);
      assertThat(text).doesNotContain("plain-value").doesNotContain("api_token").doesNotContain("clientSecret").doesNotContain("password")
          .doesNotContain(secret).doesNotContain("canary-user").doesNotContain("CANARY-PATH-402");
      JsonNode records = RouteSupport.tree(history).get("records");
      JsonNode merge = records.get(0).get("row").get("row").get("payload").get("cleared_merge");
      assertThat(merge.get("merge_commit").asString()).isEqualTo("0123abc");
      assertThat(merge.get("worktree").asString()).isEqualTo("[path]");
      assertThat(merge.get("note").isNull()).as("a secret-shaped value is served as null").isTrue();
      assertThat(merge.get("nested").get("kept").asInt()).isEqualTo(1);
      assertThat(records.get(0).get("row").get("row").get("payload").get("reason").asString()).isEqualTo("see [path]");
      assertThat(records.get(1).get("row").get("row").get("payload").get("significance_score").get("band").asString()).isEqualTo("medium");
      assertThat(records.get(1).get("row").get("row").get("mission_id").asString()).as("declared members keep their names").isEqualTo(GAMMA);
      assertThat(records.get(1).get("row").get("event_id").asString()).isEqualTo("01J0000000000000000000H061");
      JsonNode participant = records.get(2).get("row").get("row").get("payload").get("actual_participants").get(0);
      assertThat(participant.has("session_token")).as("an item of actual_participants drops a credential-named member").isFalse();
      assertThat(participant.get("extra").has("privateKey")).isFalse();
      assertThat(participant.get("extra").get("kept").asInt()).isEqualTo(2);
      assertThat(participant.get("participant_id").asString()).as("its declared members keep their names").isEqualTo("p1");
      assertThat(participant.get("display_name").asString()).isEqualTo("Ada");
    }
  }

  /**
   * FR-020: the position is the last move in event_id order, as the write service holds it (MissionLedgerLine.held), whatever the order of
   * the lines; the history serves the lines as recorded.
   */
  @Test
  void thePositionIsTheLastMoveInEventIdOrder() throws IOException {
    FilesystemFixtureFactory.Built built = RouteSupport.pair(RouteSupport.moves(1, 1));
    write(missionLedger(built, GAMMA), issued("01J0000000000000000000G005", "assess", "report") + issued("01J0000000000000000000G003", null,
        "assess"));
    try (HttpHarness server = HttpHarness.start(built)) {
      assertPosition(overview(server, GAMMA).get("missionPosition"), "at", "report", "01J0000000000000000000G005");
      assertThat(eventIds(RouteSupport.tree(server.get("/api/v1/missions/" + GAMMA + "/history"))))
          .containsExactly("01J0000000000000000000G005", "01J0000000000000000000G003");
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
    history.get("records").forEach(record -> ids.add(record.get("eventId").asString()));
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
    return stored(id, "MissionCreated", AT, "");
  }

  private static String started(String id) {
    return stored(id, "MissionRunStarted", AT, "");
  }

  private static String answered(String id) {
    return stored(id, "DecisionInputAnswered", AT, "\"answer\": \"yes\"");
  }

  private static String issued(String id, String from, String to) {
    return stored(id, "NextStepIssued", AT, "\"event\": \"next\", \"from_step\": " + text(from) + ", \"step_id\": \"" + to + "\"");
  }

  private static String completed(String id, String from) {
    return stored(id, "MissionRunCompleted", AT, "\"event\": \"next\", \"from_step\": " + text(from));
  }

  /**
   * A stored Mission-level row of GAMMA (#436), as a hand edit would write it (not in JCS form: the reader reads it all the same), with the
   * envelope members the read rule reads and the payload members a test is about.
   */
  private static String stored(String id, String type, String at, String payload) {
    return "{\"event_id\": \"" + id + "\", \"row\": {\"event_type\": \"" + type + "\", \"mission_id\": \"" + GAMMA + "\", \"at\": \"" + at
        + "\", \"definition\": " + DEFINITION + ", \"payload\": {" + payload + "}}}\n";
  }

  private static String text(String value) {
    return value == null ? "null" : "\"" + value + "\"";
  }
}
