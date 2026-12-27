package org.speckitty.missionstatus.application.query;

import org.speckitty.missionstatus.domain.wire.EventIds;
import org.speckitty.missionstatus.testsupport.Directories;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.domain.model.Diagnostic;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.domain.readmodel.overview.LedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionLedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.InMemoryMissionEventSource.Op;
import org.speckitty.missionstatus.testsupport.Rows;

/** One test per row L1 to L11 at the port leg (AC-4a), plus the projection refusal. */
class FailLoudMappingTest {

  private static final String CREATED = "2026-09-02T10:00:00+00:00";
  private static final String MID8_ALPHA = Rows.ALPHA_ID.substring(0, 8);
  private static final byte[] NEWLINE = "\n".getBytes(StandardCharsets.UTF_8);

  private static FixtureSpec twoMissions(String alphaLedger) {
    return FixtureSpec.of(
        Fx.mission("alpha", Rows.ALPHA_ID, CREATED, alphaLedger),
        Fx.mission("beta", Rows.BETA_ID, "2026-09-03T10:00:00+00:00", Fx.twoMoves("WP01", 20)));
  }

  private static byte[] join(byte[]... parts) {
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    for (byte[] part : parts) {
      out.writeBytes(part);
    }
    return out.toByteArray();
  }

  private static void assertListingRefused(Fx fx, DiagnosticCode code) {
    for (java.util.function.Supplier<Object> route : List.<java.util.function.Supplier<Object>>of(() -> fx.service.missions(new PageRequest(null, null)), () -> fx.service.missions(new PageRequest(1, null)))) {
      assertThatThrownBy(route::get).isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(code));
    }
  }

  /**
   * F0 (FR-030): a work-package ledger holding a line the one fold cannot read is listed with {@code ledger: unparseable} and nothing of it
   * served, and every route that reads it refuses it with {@code ledger_unparseable} (409); the other Missions are served.
   */
  private static void assertListedUnparseableAndRefused(Fx fx) {
    MissionOverview alpha = find(fx, "alpha");
    assertThat(alpha.ledger()).isEqualTo(LedgerState.UNPARSEABLE);
    assertThat(alpha.ledgerFold()).isNull();
    assertThat(alpha.streamCursor()).isNull();
    assertThat(find(fx, "beta").ledger()).isEqualTo(LedgerState.READ);
    for (java.util.function.Supplier<Object> route : List.<java.util.function.Supplier<Object>>of(() -> fx.service.workPackage(Rows.ALPHA_ID, "WP01"),
        () -> fx.service.workPackageHistory(Rows.ALPHA_ID, null, new org.speckitty.missionstatus.application.query.port.in.dto.HistoryRequest(List.of(), false, null, null)))) {
      assertThatThrownBy(route::get).isInstanceOfSatisfying(MissionStatusUnavailable.class,
          refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNPARSEABLE));
    }
  }

  // ---- L1 and L2 -------------------------------------------------------------------------------------------------------------

  @Test
  void l1AnAbsentLedgerIsReadAsOneWithNoRowAtTheZeroUlidWithNoDiagnostic() {
    Fx fx = new Fx(twoMissions(null));

    MissionOverview alpha = find(fx, "alpha");

    assertThat(alpha.wpTotal()).isZero();
    assertThat(alpha.workPackages()).isEmpty();
    assertThat(alpha.ledger()).isEqualTo(LedgerState.READ);
    assertThat(alpha.streamCursor()).as("no row: the point before every row (Q-7)").isEqualTo(EventIds.ZERO);
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @ParameterizedTest(name = "L2 via {0} {1}")
  @EnumSource(value = SourceFault.Kind.class, names = {"LEDGER_UNREADABLE"})
  void l2AnUnreadableLedgerIsAnItemThatSaysSoPlusOneDiagnostic(SourceFault.Kind kind) {
    Fx fx = new Fx(twoMissions(Fx.twoMoves("WP01", 1)));
    fx.source.inject("alpha", Op.STAMP, kind);

    List<MissionOverview> items = fx.service.missions(new PageRequest(null, null)).items();
    MissionOverview alpha = items.stream().filter(item -> item.missionId().value().equals(org.speckitty.missionstatus.testsupport.Rows.ALPHA_ID)).findFirst().orElseThrow();

    // nothing was read: the record members are null, not a zero, an empty map or a cursor at the start of an empty log
    assertThat(alpha.wpTotal()).isNull();
    assertThat(alpha.ledger()).isEqualTo(LedgerState.UNREADABLE);
    assertThat(alpha.stateCounts()).isNull();
    assertThat(alpha.streamCursor()).isNull();
    assertThat(items).filteredOn(item -> item.missionId().value().equals(org.speckitty.missionstatus.testsupport.Rows.BETA_ID)).singleElement().satisfies(beta -> assertThat(beta.ledger()).isEqualTo(LedgerState.READ));
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNREADABLE, MID8_ALPHA, null));
  }

  @Test
  void l2AReadFailureAfterAGoodStampIsTheSameRow() {
    Fx fx = new Fx(twoMissions(Fx.twoMoves("WP01", 1)));
    fx.source.inject("alpha", Op.LEDGER, SourceFault.Kind.LEDGER_UNREADABLE);

    assertThat(find(fx, "alpha").wpTotal()).isNull();
    assertThat(find(fx, "alpha").ledger()).isEqualTo(LedgerState.UNREADABLE);
    assertThat(fx.handles.diagnostics()).contains(new Diagnostic(DiagnosticCode.LEDGER_UNREADABLE, MID8_ALPHA, null));
  }

  @Test
  void anUnreadableLedgerIsNotCachedSoARepairIsSeenAtOnce() {
    Fx fx = new Fx(twoMissions(Fx.twoMoves("WP01", 1)));
    fx.source.inject("alpha", Op.STAMP, SourceFault.Kind.LEDGER_UNREADABLE);
    find(fx, "alpha");
    fx.source.clear("alpha", Op.STAMP);

    assertThat(find(fx, "alpha").wpTotal()).isEqualTo(1);
  }

  // ---- L3a and L3b -----------------------------------------------------------------------------------------------------------

  @Test
  void l3aAndL3bABadTerminatedLineIsListedUnparseableWithItsLineNumberAndRefusedByTheRoutesThatReadIt() {
    String bad = Rows.status(Rows.id(1), Fx.T0, "WP01", "planned", "claimed") + "this is not json\n" + Rows.status(Rows.id(3), Fx.T1, "WP01", "claimed", "in_progress");
    Fx fx = new Fx(twoMissions(bad));

    assertListedUnparseableAndRefused(fx);

    // judged once per state of the ledger: one diagnostic naming the line, however many routes read it
    assertThat(fx.handles.diagnostics()).filteredOn(d -> d.line() != null)
        .containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, MID8_ALPHA, 2));
  }

  @ParameterizedTest(name = "bad line {0}")
  @ValueSource(strings = {"[1,2,3]\n", "\"text\"\n", "{\"event_id\":\"x\",\"kind\":\"future_kind\"}\n", "{\"actor\":\"c\",\"at\":\"t\",\"definition\":{\"definition_ref\":\"d\",\"lifecycle_id\":\"l\",\"revision\":\"r\"},\"event_id\":\"e\",\"force\":false,\"from_lane\":\"in review\",\"to_lane\":\"claimed\",\"wp_id\":\"WP01\",\"execution_mode\":\"worktree\"}\n"})
  void everyMalformedReasonMapsToTheOneCodeAndNeverServesTheEnumName(String line) {
    Fx fx = new Fx(twoMissions(line));

    assertThat(find(fx, "alpha").ledger()).isEqualTo(LedgerState.UNPARSEABLE);
    assertThatThrownBy(() -> fx.service.workPackage(Rows.ALPHA_ID, "WP01"))
        .isInstanceOfSatisfying(
            MissionStatusUnavailable.class,
            refusal -> {
              assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNPARSEABLE);
              assertThat(refusal.getMessage()).doesNotContain("NOT_").doesNotContain("not_");
            });
    assertThat(fx.handles.diagnostics()).contains(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, MID8_ALPHA, 1));
  }

  /**
   * A lane row without a definition (written for Events 12) is a line the one fold cannot read (F0): the ledger is unparseable like any
   * other, with no code of its own (FR-029: {@code EVENTS_12_LOG} is retired).
   */
  @Test
  void aRowWithoutADefinitionIsUnparseableLikeAnyOtherLine() {
    String mixed = Rows.status(Rows.id(1), Fx.T0, "WP01", null, "claimed") + Rows.events12(Rows.id(2), Fx.T1, "WP01", "claimed", "in_progress");
    Fx fx = new Fx(twoMissions(mixed));

    assertListedUnparseableAndRefused(fx);
    assertThat(fx.handles.diagnostics()).contains(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, MID8_ALPHA, 2));
  }

  @Test
  void aNonUtf8LineIsUnparseableAndNamedByItsSeq() {
    byte[] ledger = join(Rows.status(Rows.id(1), Fx.T0, "WP01", "planned", "claimed").getBytes(StandardCharsets.UTF_8), new byte[] {(byte) 0xFF, (byte) 0xFE}, NEWLINE);
    Fx fx = new Fx(FixtureSpec.of(FixtureSpec.Mission.ofBytes("alpha", Rows.ALPHA_ID, ledger)));

    assertThat(find(fx, "alpha").ledger()).isEqualTo(LedgerState.UNPARSEABLE);
    // the line is numbered: the diagnostic names the line number it cannot read (internal, never served), a line of bytes that are no UTF-8 included
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, MID8_ALPHA, 2));
  }

  @Test
  void aTransitionWhoseTimestampIsNoInstantIsUnparseable() {
    // F0: a transition's at is the contract's Instant (the fold serves it as lastTransition.at); a row that is no TransitionRow is no row
    Fx fx = new Fx(twoMissions(Rows.status(Rows.id(1), "not a time", "WP01", "planned", "claimed")));

    assertListedUnparseableAndRefused(fx);
  }

  // ---- L4 and L4b ------------------------------------------------------------------------------------------------------------

  /** #404: an unterminated last line is not yet written (an append may be in flight): the read serves the terminated prefix and notes nothing. */
  @ParameterizedTest(name = "unterminated tail {0}")
  @ValueSource(strings = {"{\"half\":", "{\"actor\":\"claude\"}", "x"})
  void l4AndL4bAnyUnterminatedNonWhitespaceTailIsNotYetWritten(String tail) {
    String terminated = Fx.twoMoves("WP01", 1);
    Fx fx = new Fx(twoMissions(terminated + tail));

    MissionOverview alpha = find(fx, "alpha");

    assertThat(alpha.wpTotal()).isEqualTo(1);
    assertThat(alpha.streamCursor()).as("the cursor is the last terminated line's event_id, not the unterminated one's").isEqualTo(Rows.id(2));
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @Test
  void aBadTerminatedLineIsReportedBeforeALaterTornTail() {
    Fx fx = new Fx(twoMissions("garbage line\n{\"half\":"));

    assertThat(find(fx, "alpha").ledger()).isEqualTo(LedgerState.UNPARSEABLE);
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, MID8_ALPHA, 1));
  }

  @Test
  void aWhitespaceOnlyTailIsNotATornTailAndTheCursorIsTheLastTerminatedLine() {
    String terminated = Fx.twoMoves("WP01", 1);
    Fx fx = new Fx(twoMissions(terminated + "   "));

    MissionOverview alpha = find(fx, "alpha");

    assertThat(alpha.wpTotal()).isEqualTo(1);
    assertThat(alpha.streamCursor()).isEqualTo(Rows.id(2));
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  // ---- L6 and L9 -------------------------------------------------------------------------------------------------------------

  @Test
  void l6AMissionThatVanishesBetweenEnumerationAndReadIsOmittedAndTheCountAgrees() {
    Fx fx = new Fx(twoMissions(Fx.twoMoves("WP01", 1)));
    fx.source.inject("alpha", Op.STAMP, SourceFault.Kind.VANISHED);

    var page = fx.service.missions(new PageRequest(null, null));

    assertThat(page.items()).extracting(item -> org.speckitty.missionstatus.testsupport.Rows.nameOf(item.missionId().value())).containsExactly("beta");
    assertThat(page.missionCount()).isEqualTo(1);
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.MISSION_VANISHED, MID8_ALPHA, null));
  }

  @Test
  void l9ASymbolicLinkRefusalOmitsTheMissionWithPathRefusedAndItsMid8() {
    Fx fx = new Fx(twoMissions(Fx.twoMoves("WP01", 1)));
    fx.source.inject("alpha", Op.STAMP, SourceFault.Kind.PATH_REFUSED);

    var page = fx.service.missions(new PageRequest(null, null));

    assertThat(page.items()).extracting(item -> org.speckitty.missionstatus.testsupport.Rows.nameOf(item.missionId().value())).containsExactly("beta");
    assertThat(page.missionCount()).isEqualTo(1);
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.PATH_REFUSED, MID8_ALPHA, null));
  }

  // ---- L11 -------------------------------------------------------------------------------------------------------------------

  @Test
  void l11AnUnlistableSpecsDirectoryRefusesBothRoutes() {
    Fx fx = new Fx(twoMissions(null));
    fx.source.failListing(SourceFault.Kind.DIR_UNREADABLE);

    assertListingRefused(fx, DiagnosticCode.MISSION_DIR_UNREADABLE);

    assertThat(fx.handles.diagnostics()).allSatisfy(d -> assertThat(d).isEqualTo(new Diagnostic(DiagnosticCode.MISSION_DIR_UNREADABLE, Diagnostic.NONE, null)));
  }

  /**
   * L11 for one Mission folder (#384, the Operator's ruling Q-19): a folder that cannot be read is listed with both ledgers unreadable and
   * nothing of them served, with one {@code mission_dir_unreadable} diagnostic naming its mid8; the other Missions are served, on the first
   * page and on a one-item page alike.
   */
  @Test
  void l11AnUnreadableMissionDirectoryIsListedAsUnreadableAndTheOthersAreServed() {
    Fx fx = new Fx(twoMissions(null));
    fx.source.inject("alpha", Op.STAMP, SourceFault.Kind.DIR_UNREADABLE);

    assertListedUnreadable(fx);
    assertThat(fx.handles.diagnostics()).isNotEmpty().allSatisfy(d -> assertThat(d).isEqualTo(new Diagnostic(DiagnosticCode.MISSION_DIR_UNREADABLE, MID8_ALPHA, null)));
  }

  @Test
  void l11AnUnreadableDirectoryFoundWhileStampingListsTheMissionAsUnreadable() {
    Fx fx = new Fx(twoMissions(Fx.twoMoves("WP01", 1)));
    fx.source.inject("alpha", Op.STAMP, SourceFault.Kind.DIR_UNREADABLE);

    assertListedUnreadable(fx);
    assertThat(fx.service.missions(new PageRequest(1, null)).missionCount()).isEqualTo(2);
  }

  private static void assertListedUnreadable(Fx fx) {
    MissionOverview alpha = find(fx, "alpha");
    assertThat(alpha.ledger()).isEqualTo(LedgerState.UNREADABLE);
    assertThat(alpha.missionLedger()).isEqualTo(MissionLedgerState.UNREADABLE);
    assertThat(alpha.ledgerFold()).isNull();
    assertThat(alpha.streamCursor()).isNull();
    assertThat(alpha.missionPosition()).isNull();
    MissionOverview beta = find(fx, "beta");
    assertThat(beta.ledger()).isEqualTo(LedgerState.READ);
    assertThat(beta.ledgerFold()).isNotNull();
  }

  private static MissionOverview find(Fx fx, String slug) {
    MissionStatusQuery query = fx.service;
    return query.missions(new PageRequest(null, null)).items().stream().filter(item -> org.speckitty.missionstatus.testsupport.Rows.nameOf(item.missionId().value()).equals(slug)).findFirst().orElseThrow();
  }

  /**
   * #387: the verdict on a ledger the fold cannot read is kept per state of the ledger like a fold: a second listing reads no ledger and
   * writes no second diagnostic.
   */
  @Test
  void anUnparseableVerdictIsKeptSoTheLedgerIsReadOnce() {
    String mixed = Rows.status(Rows.id(1), Fx.T0, "WP01", null, "claimed") + "not json\n";
    Fx fx = new Fx(twoMissions(mixed));

    fx.service.missions(new PageRequest(null, null));
    int reads = fx.source.calls("readLedger");
    fx.service.missions(new PageRequest(null, null));

    assertThat(fx.source.calls("readLedger") - reads).as("no ledger read again by the listing").isZero();
    assertThat(fx.handles.diagnostics()).filteredOn(d -> d.code() == DiagnosticCode.LEDGER_UNPARSEABLE).hasSize(1);
  }
}
