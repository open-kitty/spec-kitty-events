package org.speckitty.missionstatus.application.query;

import org.speckitty.missionstatus.testsupport.Directories;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.exceptions.WorkPackageHistoryNotFound;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.domain.model.HistoryAnomaly;
import org.speckitty.missionstatus.domain.model.HistoryRecord;
import org.speckitty.missionstatus.domain.model.WorkPackageHistory;
import org.speckitty.missionstatus.domain.readmodel.overview.WorkPackageState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.InMemoryMissionEventSource.Op;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * The read side of spec-kitty-events#380 at the inbound port: rows with a {@code definition} and operational facts are served, by the
 * package's row semantics (record-level continuity only, anomalies reported, never refused); the overview counts work packages by state
 * and never weighs them; the history route refuses what the overview refuses, and redacts as the overview does.
 */
class WorkPackageHistoryQueryTest {

  private static final String CREATED = "2026-12-24T09:00:00+00:00";
  private static final String DEFINITION = "{\"definition_ref\":\"kitty-specs/044/mission-type/\",\"lifecycle_id\":\"research-inquiry\",\"revision\":\"sha256:ab\"}";

  private static final String OTHER_DEFINITION = "{\"definition_ref\":\"charter:software-dev\",\"lifecycle_id\":\"software-dev\",\"revision\":\"1\"}";

  private static String referenced(String eventId, String at, String wp, String from, String to, String extra) {
    String fromText = from == null ? "null" : "\"" + from + "\"";
    return Rows.nest("{\"actor\":\"claude\",\"at\":\"" + at + "\",\"definition\":" + DEFINITION + ",\"event_id\":\"" + eventId + "\",\"evidence\":null,\"execution_mode\":\"worktree\","
        + "\"force\":false,\"from_lane\":" + fromText + ",\"reason\":null,\"review_ref\":null,\"to_lane\":\"" + to + "\",\"wp_id\":\"" + wp + "\"" + extra + "}\n");
  }

  private static String fact(String eventId, String at, String wp, String payload) {
    return Rows.nest("{\"actor\":\"claude\",\"at\":\"" + at + "\",\"event_id\":\"" + eventId + "\",\"fact_type\":\"contribution_boundary\",\"kind\":\"operational_fact\","
        + "\"mission_id\":\"" + Rows.ALPHA_ID + "\",\"mission_slug\":\"s\",\"payload\":" + payload + ",\"wp_id\":\"" + wp + "\"}\n");
  }

  private static Fx fx(String ledger) {
    return new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, CREATED, ledger)));
  }

  private static MissionOverview overview(Fx fx) {
    return fx.service.missions(new PageRequest(null, null)).items().getFirst();
  }

  // ---- the fold and the overview ------------------------------------------------------------------------------------------

  /**
   * T080 (#436, FR-003): an annotation's policy_metadata and authority are recorded as written and project into no slot, also on a
   * terminal work package: the Mission reads the same with and without the annotation.
   */
  @Test
  void anAnnotationsPolicyMetadataAndAuthorityOnACanceledWorkPackageLeaveTheProjectionUnchanged() {
    String history = referenced(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", null, "proposed", "")
        + referenced(Rows.id(2), "2026-12-24T10:01:00Z", "WP01", "proposed", "canceled", "");
    String attestation = Rows.stored(Rows.id(3), "{\"actor\":\"claude\",\"at\":\"2026-12-24T10:02:00Z\",\"authority\":{\"basis\":\"verified\","
        + "\"kind\":\"operator\",\"source\":\"https://example.invalid/issues/429\"},\"delta\":{\"note\":\"Superseded by WP03.\"},"
        + "\"kind\":\"annotation\",\"mission_id\":\"" + Rows.ALPHA_ID + "\",\"policy_metadata\":{\"attestation\":\"canceled_superseded\"},"
        + "\"wp_id\":\"WP01\"}");

    MissionOverview without = overview(fx(history));
    MissionOverview with = overview(fx(history + attestation));

    assertThat(with.workPackages()).extracting(WorkPackageState::wpId, WorkPackageState::state).containsExactly(tuple("WP01", "canceled"));
    assertThat(with.workPackages()).isEqualTo(without.workPackages());
    assertThat(with.stateCounts()).isEqualTo(without.stateCounts());
    assertThat(with.transitionCount()).isEqualTo(without.transitionCount());
  }

  @Test
  void eachWorkPackageIsServedWithItsRecordedStateAndDefinitionAndCountedByName() {
    String ledger =
        referenced(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", null, "done", "").replace(DEFINITION, OTHER_DEFINITION)
            + referenced(Rows.id(2), "2026-12-24T10:01:00Z", "WP02", null, "done", "")
            + referenced(Rows.id(3), "2026-12-24T10:02:00Z", "WP03", null, "proposed", "");
    Fx fx = fx(ledger);

    MissionOverview overview = overview(fx);

    // a count of names as recorded: done under two definitions (WP01, WP02) shares a key; their definitions tell them apart
    assertThat(overview.stateCounts()).containsExactly(Map.entry("done", 2), Map.entry("proposed", 1));
    assertThat(overview.workPackages()).extracting(WorkPackageState::wpId, WorkPackageState::state, wp -> wp.definition().lifecycleId())
        .containsExactly(tuple("WP01", "done", "software-dev"), tuple("WP02", "done", "research-inquiry"), tuple("WP03", "proposed", "research-inquiry"));
    assertThat(overview.wpTotal()).isEqualTo(3);
    assertThat(overview.lastTransitionEventId()).isEqualTo(Rows.id(3));
    assertThat(overview.transitionCount()).isEqualTo(3);
  }

  @Test
  void aStateNamedLikeALaneUnderADefinitionIsServedAsWrittenWithItsDefinition() {
    Fx fx = fx(referenced(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", null, "done", "")
        + referenced(Rows.id(2), "2026-12-24T10:01:00Z", "WP02", null, "blocked", ""));

    MissionOverview overview = overview(fx);

    assertThat(overview.stateCounts()).containsExactly(Map.entry("blocked", 1), Map.entry("done", 1));
    assertThat(overview.wpTotal()).isEqualTo(2);
    assertThat(overview.workPackages()).allSatisfy(wp -> assertThat(wp.definition()).isNotNull());
    assertThat(overview.workPackages().get(1).lastTransitionAt()).isEqualTo("2026-12-24T10:01:00Z");
  }

  @Test
  void continuityAloneDecidesAndNoForceEscapesIt() {
    String ledger =
        referenced(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", null, "claimed", "")
            + referenced(Rows.id(2), "2026-12-24T10:01:00Z", "WP01", "claimed", "in_progress", "")
            // forced and discontinuous: not applied (no force exemption)
            + referenced(Rows.id(3), "2026-12-24T10:02:00Z", "WP01", "proposed", "accepted", "").replace("\"force\":false", "\"force\":true")
            // a row back to an earlier state applies when it continues: there is no transition legality
            + referenced(Rows.id(4), "2026-12-24T10:03:00Z", "WP01", "in_progress", "claimed", "");
    Fx fx = fx(ledger);

    WorkPackageHistory history = fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01");

    assertThat(overview(fx).stateCounts()).containsExactly(Map.entry("claimed", 1));
    assertThat(history.records()).extracting(HistoryRecord::eventId).containsExactly(Rows.id(1), Rows.id(2), Rows.id(3), Rows.id(4));
    assertThat(history.anomalies()).containsExactly(new HistoryAnomaly.Transition(HistoryAnomaly.Reason.DISCONTINUOUS, Rows.id(3), "WP01", "proposed", "accepted", "in_progress"));
    HistoryRecord.Transition first = (HistoryRecord.Transition) history.records().get(0);
    assertThat(first.definition().lifecycleId()).isEqualTo("research-inquiry");
    assertThat(first.fromState()).isNull();
  }

  /**
   * Operator ruling of 25 December 2026: Events records {@code force} and {@code reason} as written. A forced row with a null or blank
   * reason that continues the record applies, is served as written and is not reported.
   */
  @Test
  void aForcedRowWithoutAReasonAppliesAndIsNotReported() {
    String ledger =
        referenced(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", null, "proposed", "").replace("\"force\":false", "\"force\":true")
            + referenced(Rows.id(2), "2026-12-24T10:01:00Z", "WP01", "proposed", "investigating", "")
                .replace("\"force\":false", "\"force\":true").replace("\"reason\":null", "\"reason\":\"\"");
    Fx fx = fx(ledger);

    WorkPackageHistory history = fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01");

    assertThat(overview(fx).stateCounts()).containsExactly(Map.entry("investigating", 1));
    assertThat(history.anomalies()).isEmpty();
    assertThat(history.records()).extracting(HistoryRecord::eventId).containsExactly(Rows.id(1), Rows.id(2));
    HistoryRecord.Transition first = (HistoryRecord.Transition) history.records().get(0);
    HistoryRecord.Transition second = (HistoryRecord.Transition) history.records().get(1);
    assertThat(first.force()).isTrue();
    assertThat(first.reason()).isNull();
    assertThat(second.force()).isTrue();
    assertThat(second.reason()).isEmpty();
  }

  @Test
  void aFactAndALaneRowOfTheSameKeyAreInRecordOrderLaneRowFirstAndReported() {
    String id = "01JQPFT0000000000000000F01";
    String ledger = fact(id, "2026-12-24T10:00:00+00:00", "WP01", "{\"contribution_id\":\"c1\"}") + referenced(id, "2026-12-24T10:00:00+00:00", "WP01", null, "proposed", "");
    Fx fx = fx(ledger);

    WorkPackageHistory history = fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01");

    assertThat(history.records()).hasSize(2).first().isInstanceOf(HistoryRecord.Transition.class);
    assertThat(history.anomalies()).singleElement().extracting(HistoryAnomaly::reason).isEqualTo(HistoryAnomaly.Reason.EVENT_ID_SHARED_WITH_LANE_ROW);
  }

  @Test
  void aWorkPackageWithOnlyFactsHasAHistoryButNoState() {
    Fx fx = fx(Rows.status(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", "planned", "claimed") + fact("01JQPFT0000000000000000F02", "2026-12-24T10:00:00+00:00", "WP02", "{\"contribution_id\":\"c\"}"));

    assertThat(fx.service.workPackageHistory(Rows.ALPHA_ID, "WP02").records()).singleElement().isInstanceOf(HistoryRecord.Fact.class);
    assertThat(overview(fx).wpTotal()).isEqualTo(1);
  }

  @Test
  void aLaterProducersFactIsReadAndReportedOnceInThePackagesOrder() {
    String admission = Rows.nest("{\"actor\":\"claude\",\"at\":\"2026-12-24T10:03:00+00:00\",\"event_id\":\"01JQPFT0000000000000000F0A\",\"fact_type\":\"admission\","
        + "\"kind\":\"operational_fact\",\"mission_id\":\"" + Rows.ALPHA_ID + "\",\"mission_slug\":\"s\",\"payload\":{\"basis\":{\"kind\":\"none\"},\"content_revision\":\"r\","
        + "\"decision\":\"defer\",\"lane_event_id\":\"W99\"},\"wp_id\":\"WP01\"}\n");
    String override = Rows.nest("{\"actor\":\"claude\",\"at\":\"2026-12-24T10:04:00+00:00\",\"event_id\":\"01JQPFT0000000000000000F09\",\"fact_type\":\"override\","
        + "\"kind\":\"operational_fact\",\"mission_id\":\"" + Rows.ALPHA_ID + "\",\"mission_slug\":\"s\",\"payload\":{\"path\":\"/home/someone/x\"},\"wp_id\":\"WP01\"}\n");
    String ledger =
        Rows.status(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", "planned", "claimed")
            + fact("01JQPFT0000000000000000F01", "2026-12-24T10:01:00+00:00", "WP01", "{\"contribution_id\":\"c\",\"added_later\":1}")
            + admission
            + override
            // a row read twice reports once
            + admission
            + override;
    Fx fx = fx(ledger);

    WorkPackageHistory history = fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01");

    assertThat(history.records()).extracting(HistoryRecord::eventId).containsExactly(Rows.id(1), "01JQPFT0000000000000000F01", "01JQPFT0000000000000000F0A");
    HistoryRecord.Fact recorded = (HistoryRecord.Fact) history.records().get(2);
    assertThat(recorded.fact().payload()).containsEntry("decision", "defer");
    assertThat(((HistoryRecord.Fact) history.records().get(1)).fact().payload()).as("an unknown member is ignored").isEqualTo(Map.of("contribution_id", "c"));
    // the reading reports by (event_id, content), before the fold's: F09 sorts before F0A
    assertThat(history.anomalies()).extracting(HistoryAnomaly::reason)
        .containsExactly(HistoryAnomaly.Reason.FACT_TYPE_UNKNOWN, HistoryAnomaly.Reason.VALUE_UNKNOWN, HistoryAnomaly.Reason.LANE_EVENT_ID_UNKNOWN);
    HistoryAnomaly.FactReading unknownType = (HistoryAnomaly.FactReading) history.anomalies().getFirst();
    assertThat(unknownType.factType()).isEqualTo("override");
    assertThat(unknownType.row()).as("the row as written, its text human").containsEntry("payload", Map.of("path", "[path]"));
    HistoryAnomaly.FactReading unknownValue = (HistoryAnomaly.FactReading) history.anomalies().get(1);
    assertThat(unknownValue.path()).isEqualTo("payload.decision");
    assertThat(unknownValue.value()).isEqualTo("defer");
  }

  @Test
  void reportsOfOneFactAreOrderedByTheirContentAsThePackageOrdersThem() {
    // The package (diary.reduce) reports payload.guard_outcomes.0.result before payload.result: their canonical JSON
    // differs only in "path", and "payload.g" sorts before "payload.r". The row's own member order is the reverse.
    String outcome = Rows.nest("{\"actor\":\"claude\",\"at\":\"2026-12-24T10:05:00+00:00\",\"definition\":" + DEFINITION + ",\"event_id\":\"01JQPFT0000000000000000F0C\","
        + "\"fact_type\":\"progression_outcome\",\"kind\":\"operational_fact\",\"mission_id\":\"" + Rows.ALPHA_ID + "\",\"mission_slug\":\"s\",\"payload\":{\"occurrence\":\"requested\","
        + "\"from_state\":\"proposed\",\"transition\":{\"to\":\"investigating\",\"event\":\"start\"},\"result\":\"maybe\","
        + "\"guard_outcomes\":[{\"guard\":\"g\",\"result\":\"x\"}]},\"wp_id\":\"WP01\"}\n");
    Fx fx = fx(referenced(Rows.id(1), "2026-12-24T10:00:00+00:00", "WP01", null, "proposed", "") + outcome);

    WorkPackageHistory history = fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01");

    assertThat(history.anomalies()).allSatisfy(anomaly -> assertThat(anomaly.reason()).isEqualTo(HistoryAnomaly.Reason.VALUE_UNKNOWN))
        .extracting(anomaly -> ((HistoryAnomaly.FactReading) anomaly).path())
        .containsExactly("payload.guard_outcomes.0.result", "payload.result");
  }

  @Test
  void aWorkPackageWhoseOnlyRowIsAnUnknownFactTypeIsServedWithItsReport() {
    String override = Rows.nest("{\"actor\":\"claude\",\"at\":\"2026-12-24T10:04:00+00:00\",\"event_id\":\"01JQPFT0000000000000000F09\",\"fact_type\":\"override\","
        + "\"kind\":\"operational_fact\",\"mission_id\":\"" + Rows.ALPHA_ID + "\",\"mission_slug\":\"s\",\"payload\":{},\"wp_id\":\"WP02\"}\n");
    Fx fx = fx(Rows.status(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", "planned", "claimed") + override);

    WorkPackageHistory history = fx.service.workPackageHistory(Rows.ALPHA_ID, "WP02");

    assertThat(history.records()).isEmpty();
    assertThat(history.anomalies()).singleElement().extracting(HistoryAnomaly::reason).isEqualTo(HistoryAnomaly.Reason.FACT_TYPE_UNKNOWN);
    assertThat(overview(fx).wpTotal()).isEqualTo(1);
  }

  @Test
  void aClosedMemberThatIsNotTextRefusesTheLog() {
    Fx fx = fx(fact("01JQPFT0000000000000000F01", "2026-12-24T10:01:00+00:00", "WP01", "{\"contribution_id\":\"c\"}")
        .replace("\"contribution_boundary\"", "\"admission\"")
        .replace("{\"contribution_id\":\"c\"}", "{\"basis\":{\"kind\":\"none\"},\"content_revision\":\"r\",\"decision\":5}"));

    assertThatThrownBy(() -> fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01"))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNPARSEABLE));
  }

  @Test
  void theStreamForwardsEveryRecordedRowInLogOrder() {
    String ledger =
        referenced(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", null, "planned", "")
            + fact("01JQPFT0000000000000000F03", "2026-12-24T10:00:30+00:00", "WP01", "{\"contribution_id\":\"c\"}")
            + referenced(Rows.id(2), "2026-12-24T10:01:00Z", "WP01", "planned", "claimed", "");
    Fx fx = fx(ledger);

    var batch =
        fx.service.changesSince(
            Directories.scope(new org.speckitty.missionstatus.domain.model.MissionId(Rows.ALPHA_ID)),
            java.util.Optional.of(org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor.start()));

    assertThat(batch.changes())
        .extracting(change -> change.kind().getClass().getSimpleName())
        .containsExactly("Referenced", "Fact", "Referenced");
  }

  // ---- not found and refused ----------------------------------------------------------------------------------------------

  @Test
  void anUnknownMissionAWorkPackageWithoutRowsAndIllFormedIdsAreNotFound() {
    Fx fx = fx(Rows.status(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", "planned", "claimed") + Rows.annotation(Rows.id(2), "2026-12-24T10:00:00Z", "WP02"));

    for (String[] ids :
        List.of(
            new String[] {Rows.BETA_ID, "WP01"},
            new String[] {Rows.ALPHA_ID, "WP02"},
            new String[] {Rows.ALPHA_ID, "WP03"},
            new String[] {"nope", "WP01"},
            new String[] {null, "WP01"},
            new String[] {Rows.ALPHA_ID, null},
            new String[] {Rows.ALPHA_ID, "WP1"},
            new String[] {Rows.ALPHA_ID, "WP" + "0".repeat(63)})) {
      assertThatThrownBy(() -> fx.service.workPackageHistory(ids[0], ids[1])).as(String.join(",", java.util.Arrays.asList(ids))).isInstanceOf(WorkPackageHistoryNotFound.class);
    }
  }

  /** #404, "From the rows": a log holding a row of another Mission is not this Mission's; every per-Mission route answers it as unknown. */
  @Test
  void aLogWhoseRowsNameAnotherMissionIsAnUnknownMissionOnEveryPerMissionRoute() {
    String foreign = fact(Rows.id(1), "2026-12-24T10:00:00+00:00", "WP01", "{\"contribution_id\":\"c1\"}").replace(Rows.ALPHA_ID, Rows.BETA_ID);
    Fx fx = fx(Fx.twoMoves("WP01", 1) + foreign);

    assertThatThrownBy(() -> fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01")).isInstanceOf(WorkPackageHistoryNotFound.class);
    assertThatThrownBy(() -> fx.service.missionHistory(Rows.ALPHA_ID))
        .isInstanceOf(org.speckitty.missionstatus.application.query.port.in.exceptions.MissionHistoryNotFound.class);
    assertThatThrownBy(() -> fx.service.subscribe(Directories.scope(new org.speckitty.missionstatus.domain.model.MissionId(Rows.ALPHA_ID)), java.util.Optional.empty()))
        .isInstanceOfSatisfying(org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused.class,
            refused -> assertThat(refused.kind()).isEqualTo(org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused.Kind.UNKNOWN_MISSION));
  }

  @Test
  void aMissionWithoutALedgerHasNoHistory() {
    Fx fx = fx(null);

    assertThatThrownBy(() -> fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01")).isInstanceOf(WorkPackageHistoryNotFound.class);
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = SourceFault.Kind.class, names = {"LEDGER_UNREADABLE", "PATH_REFUSED", "DIR_UNREADABLE", "VANISHED"})
  void aLedgerThatCannotBeReadIsRefusedNeverAnEmptyHistory(SourceFault.Kind kind) {
    Fx fx = fx(Fx.twoMoves("WP01", 1));
    fx.source.inject("alpha", Op.LEDGER, kind);

    if (kind == SourceFault.Kind.VANISHED) {
      assertThatThrownBy(() -> fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01")).isInstanceOf(WorkPackageHistoryNotFound.class);
      return;
    }
    DiagnosticCode expected = kind == SourceFault.Kind.DIR_UNREADABLE ? DiagnosticCode.MISSION_DIR_UNREADABLE : DiagnosticCode.LEDGER_UNREADABLE;
    assertThatThrownBy(() -> fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01"))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(expected));
  }

  @Test
  void aMalformedRowIsRefusedWithTheOverviewsCodeAndAnUnterminatedTailIsNotYetWritten() {
    Fx malformed = fx(Fx.twoMoves("WP01", 1) + "{\"kind\":\"verdict\"}\n");
    assertThatThrownBy(() -> malformed.service.workPackageHistory(Rows.ALPHA_ID, "WP01"))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> {
          assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNPARSEABLE);
          assertThat(refusal.diagnostic().line()).isEqualTo(3);
        });

    // #404: an unterminated last line is not yet written, so the history is of the terminated rows, the same as without it
    Fx torn = fx(Fx.twoMoves("WP01", 1) + "{\"actor\"");
    assertThat(torn.service.workPackageHistory(Rows.ALPHA_ID, "WP01"))
        .isEqualTo(fx(Fx.twoMoves("WP01", 1)).service.workPackageHistory(Rows.ALPHA_ID, "WP01"));

    Fx tornAfterBad = fx("{\"kind\":\"verdict\"}\n" + "{\"actor\"");
    assertThatThrownBy(() -> tornAfterBad.service.workPackageHistory(Rows.ALPHA_ID, "WP01"))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNPARSEABLE));
  }

  /**
   * A torn tail is reported only when it persists (Operator ruling of 25 December 2026, "Add a diagnostic"). An append in flight changes
   * the log between reads, so its partial line is met once under each stamp and never reported: the history is of the terminated rows
   * while it grows, and of the completed row once its newline lands. A partial line left as it was (a writer that died mid-append) is met
   * again under the same stamp, and that read reports {@code ledger_torn_tail} while still serving the terminated rows.
   */
  @Test
  void anAppendInFlightIsNotReportedAndATornTailThatPersistsIs() {
    String completed = Rows.status(Rows.id(3), Fx.T2, "WP01", "in_progress", "for_review");
    int cut = completed.length() / 2;
    Fx fx = fx(Fx.twoMoves("WP01", 1) + completed.substring(0, cut / 2));
    var terminated = fx(Fx.twoMoves("WP01", 1)).service.workPackageHistory(Rows.ALPHA_ID, "WP01");

    // in flight: first sight, then more bytes of the same row, then its newline; each read sees a changed log
    assertThat(fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01")).isEqualTo(terminated);
    fx.source.appendLedger("alpha", completed.substring(cut / 2, cut));
    assertThat(fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01")).isEqualTo(terminated);
    fx.source.appendLedger("alpha", completed.substring(cut));
    assertThat(fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01").records()).hasSize(3);
    assertThat(fx.handles.diagnostics()).as("an append in flight is not reported").isEmpty();

    // persisting: the same partial line on a later read is reported, on the history routes and on the overview (from its cache too)
    Fx torn = fx(Fx.twoMoves("WP01", 1) + completed.substring(0, cut));
    assertThat(torn.service.workPackageHistory(Rows.ALPHA_ID, "WP01")).isEqualTo(terminated);
    assertThat(torn.handles.diagnostics()).isEmpty();
    assertThat(torn.service.workPackageHistory(Rows.ALPHA_ID, "WP01")).isEqualTo(terminated);
    assertThat(torn.service.missionHistory(Rows.ALPHA_ID)).isEmpty();
    assertThat(overview(torn).transitionCount()).isEqualTo(2);
    assertThat(overview(torn).transitionCount()).isEqualTo(2);
    assertThat(torn.handles.diagnostics())
        .extracting(d -> d.code(), d -> d.mid8())
        .containsExactly(
            tuple(DiagnosticCode.LEDGER_TORN_TAIL, Rows.ALPHA_ID.substring(0, 8)),
            tuple(DiagnosticCode.LEDGER_TORN_TAIL, Rows.ALPHA_ID.substring(0, 8)),
            tuple(DiagnosticCode.LEDGER_TORN_TAIL, Rows.ALPHA_ID.substring(0, 8)),
            tuple(DiagnosticCode.LEDGER_TORN_TAIL, Rows.ALPHA_ID.substring(0, 8)));
  }

  // ---- projection -----------------------------------------------------------------------------------------------------------

  @Test
  void humanTextIsRedactedAndTheRestServedAsWritten() {
    String extra = ",\"policy_metadata\":{\"note\":\"see /home/someone/x\",\"nested\":[\"mail someone@example.com\",1,null,{\"k\":\"v\"}],\"n\":2.5},"
        + "\"review_result\":{\"reviewer\":\"r\",\"verdict\":\"approved\",\"reference\":\"x\"}";
    Fx fx = fx(referenced(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", null, "proposed", extra).replace("\"reason\":null", "\"reason\":\"wrote /tmp/scratch\""));

    HistoryRecord.Transition record = (HistoryRecord.Transition) fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01").records().getFirst();

    assertThat(record.reason()).isEqualTo("wrote [path]");
    assertThat(record.reviewVerdict()).isEqualTo("approved");
    assertThat(record.policyMetadata()).containsEntry("note", "see [path]").containsEntry("n", 2.5);
    List<Object> nested = new java.util.ArrayList<>();
    nested.add("mail [email]");
    nested.add(new java.math.BigInteger("1"));
    nested.add(null);
    nested.add(Map.of("k", "v"));
    assertThat(record.policyMetadata().get("nested")).isEqualTo(nested);
    assertThat(record.definition().lifecycleId()).isEqualTo("research-inquiry");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "to_lane|\"/srv/data\"",
        "from_lane|\"/srv/data\""
      })
  void aValueThatCannotBeServedRefusesTheRead(String spec) {
    String[] parts = spec.split("\\|", 2);
    String row = referenced(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", null, "proposed", "");
    String member = "\"" + parts[0] + "\":";
    int start = row.indexOf(member) + member.length();
    int end = row.indexOf(",", start);
    Fx fx = fx(row.substring(0, start) + parts[1] + row.substring(end));

    assertThatThrownBy(() -> fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01"))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.PROJECTION_REFUSED));
  }

  /** A stored line whose event_id is not of the contract's form is no stored row (#436): the ledger is unparseable, not a served row. */
  @Test
  void aStoredLineWhoseEventIdIsNotOfItsFormMakesTheLedgerUnparseable() {
    Fx fx = fx(Rows.stored("E" + "1234567890123456789012345678901234567890123456789012345678901234", "{\"kind\":\"transition\"}"));

    assertThatThrownBy(() -> fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01"))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNPARSEABLE));
  }

  @Test
  void aStateNameThatCannotBeServedRefusesTheOverviewToo() {
    Fx fx = fx(referenced(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", null, "/srv/data", ""));

    assertThatThrownBy(() -> overview(fx)).isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.PROJECTION_REFUSED));
  }

  @Test
  void anActorHandleThatIsNotCleanIsNulledNotRefused() {
    Fx fx = fx(referenced(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", null, "proposed", "").replace("\"actor\":\"claude\"", "\"actor\":\"AKIAAAAAAAAAAAAAAAAA\""));

    assertThat(((HistoryRecord.Transition) fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01").records().getFirst()).actor().tool()).isNull();
  }

  @Test
  void aSecretShapedReasonIsNulledAndTheRestServed() {
    Fx fx = fx(referenced(Rows.id(1), "2026-12-24T10:00:00Z", "WP01", null, "proposed", "").replace("\"reason\":null", "\"reason\":\"ghp_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\""));

    HistoryRecord.Transition record = (HistoryRecord.Transition) fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01").records().getFirst();

    assertThat(record.reason()).isNull();
    assertThat(record.toState()).isEqualTo("proposed");
  }
}
