package org.speckitty.missionstatus.application.query;

import org.speckitty.missionstatus.testsupport.Directories;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.speckitty.missionstatus.application.query.StreamFx.ALPHA;
import static org.speckitty.missionstatus.application.query.StreamFx.BETA;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.speckitty.missionstatus.application.query.port.in.dto.ChangeBatch;
import org.speckitty.missionstatus.application.query.port.in.dto.Closure;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamSignal;
import org.speckitty.missionstatus.application.query.port.in.Subscription;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.model.Diagnostic;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.wire.EventIds;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.InMemoryMissionEventSource.Op;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * Every connect-time outcome is decided in the service, before a subscription exists (rows S1, S2, the cursor refusals, AC-3g, AC-3i);
 * a cursor is an {@code event_id} (Q-6).
 */
class SubscribeConnectTest {

  private static final String MID8_ALPHA = Rows.ALPHA_ID.substring(0, 8);
  private static final String MID8_BETA = Rows.BETA_ID.substring(0, 8);
  private static final MissionId UNKNOWN = new MissionId("01JZZZZZZZZZZZZZZZZZZZZZZZ".replace('Z', '9'));

  private static StreamRefused refusal(Fx fx, StreamScope scope, Optional<String> cursor) {
    Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> fx.service.subscribe(scope, cursor));
    assertThat(thrown).isInstanceOf(StreamRefused.class);
    return (StreamRefused) thrown;
  }

  // ---- S1 and S2, Mission-scoped ---------------------------------------------------------------------------------------------

  @Test
  void s1APlainlyUnknownMissionIs404WithNoDiagnostic() {
    Fx fx = new Fx(StreamFx.twoMissions());

    StreamRefused refused = refusal(fx, Directories.scope(UNKNOWN), Optional.empty());

    assertThat(refused.kind()).isEqualTo(StreamRefused.Kind.UNKNOWN_MISSION);
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @Test
  void s1ASymbolicLinkRefusalIs404AndWritesPathRefused() {
    Fx fx = new Fx(StreamFx.twoMissions());
    fx.source.inject("alpha", Op.STAMP, SourceFault.Kind.PATH_REFUSED);

    StreamRefused refused = refusal(fx, Directories.scope(ALPHA), Optional.empty());

    assertThat(refused.kind()).isEqualTo(StreamRefused.Kind.UNKNOWN_MISSION);
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.PATH_REFUSED, MID8_ALPHA, null));
  }

  @Test
  void s1AMissionThatVanishedDuringTheScanIsPlainlyUnknown() {
    Fx fx = new Fx(StreamFx.twoMissions());
    fx.source.inject("beta", Op.STAMP, SourceFault.Kind.VANISHED);

    assertThat(refusal(fx, Directories.scope(BETA), Optional.empty()).kind()).isEqualTo(StreamRefused.Kind.UNKNOWN_MISSION);
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @Test
  void s2AnUnreadableMissionDirectoryIs500MissionDirUnreadable() {
    Fx fx = new Fx(StreamFx.twoMissions());
    fx.source.inject("alpha", Op.STAMP, SourceFault.Kind.DIR_UNREADABLE);

    assertThatThrownBy(() -> fx.service.subscribe(Directories.scope(ALPHA), Optional.empty()))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.MISSION_DIR_UNREADABLE));
    assertThat(fx.handles.diagnostics()).hasSize(1);
  }

  @Test
  void s2AScopedConnectListsNothingSoAnUnlistableSpecsDirectoryDoesNotStopIt() {
    // the caller names the Mission directory (#387): a Mission-scoped connect reads that directory and lists no other
    Fx fx = new Fx(StreamFx.twoMissions());
    fx.source.failListing(SourceFault.Kind.DIR_UNREADABLE);

    try (var subscription = fx.service.subscribe(Directories.scope(ALPHA), Optional.empty())) {
      assertThat(subscription).isNotNull();
    }
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @ParameterizedTest(name = "ledger probe fault {0}")
  @EnumSource(value = SourceFault.Kind.class, names = {"LEDGER_UNREADABLE"})
  void s2AnUnreadableLedgerIs500LedgerUnreadableWithTheMid8(SourceFault.Kind kind) {
    Fx fx = new Fx(StreamFx.twoMissions());
    fx.source.inject("alpha", Op.STAMP, kind);

    assertThatThrownBy(() -> fx.service.subscribe(Directories.scope(ALPHA), Optional.empty()))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNREADABLE));
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNREADABLE, MID8_ALPHA, null));
  }

  @Test
  void aLedgerProbeThatFindsTheDirectoryGoneIsPlainlyUnknownAndOneThatCannotStatItIsUnreadable() {
    Fx gone = new Fx(StreamFx.twoMissions());
    gone.source.inject("alpha", Op.STAMP, SourceFault.Kind.VANISHED);
    assertThat(refusal(gone, Directories.scope(ALPHA), Optional.empty()).kind()).isEqualTo(StreamRefused.Kind.UNKNOWN_MISSION);

    Fx dir = new Fx(StreamFx.twoMissions());
    dir.source.inject("alpha", Op.STAMP, SourceFault.Kind.DIR_UNREADABLE);
    assertThatThrownBy(() -> dir.service.subscribe(Directories.scope(ALPHA), Optional.empty()))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.MISSION_DIR_UNREADABLE));
  }

  @Test
  void aMissionWithNoLedgerOpensNormally() throws Exception {
    Fx fx = new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, StreamFx.CREATED, null)));

    try (Subscription subscription = fx.service.subscribe(Directories.scope(ALPHA), Optional.empty())) {
      StreamFx.assertIdle(subscription);
      fx.source.appendLedger("alpha", Rows.status(Rows.id(1), Fx.T0, "WP01", "planned", "claimed"));
      fx.executor.tick();
      assertThat(StreamFx.eventIds(StreamFx.changes(StreamFx.drain(subscription)))).containsExactly(Rows.id(1));
    }
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  // ---- the cursor refusals ---------------------------------------------------------------------------------------------------

  @Test
  void aCursorWithoutAMissionIsRefused400() {
    Fx fx = new Fx(StreamFx.twoMissions());

    StreamRefused refused = refusal(fx, StreamScope.all(), Optional.of(Rows.id(1)));

    assertThat(refused.kind()).isEqualTo(StreamRefused.Kind.CURSOR_WITHOUT_MISSION);
    assertThatThrownBy(() -> fx.service.changesSince(StreamScope.all(), Optional.of(Rows.id(1)))).isInstanceOf(StreamRefused.class);
  }

  @Test
  void aCursorThatIsNoEventIdIsRefusedBeforeAnyMissionIsLookedAt() {
    Fx fx = new Fx(StreamFx.twoMissions());
    for (String text : List.of("0:" + "a".repeat(64), "nonsense", "", "01j01000000000000000000001", Rows.id(1) + "0", "0000000000000000000000000U")) {
      assertThat(refusal(fx, Directories.scope(UNKNOWN), Optional.of(text)).kind()).as(text).isEqualTo(StreamRefused.Kind.INVALID_STREAM_CURSOR);
      assertThat(refusal(fx, StreamScope.all(), Optional.of(text)).kind()).as(text).isEqualTo(StreamRefused.Kind.INVALID_STREAM_CURSOR);
      assertThatThrownBy(() -> fx.service.changesSince(Directories.scope(ALPHA), Optional.of(text))).isInstanceOf(StreamRefused.class);
    }
    assertThat(refusal(fx, Directories.scope(UNKNOWN), Optional.of("x")).code()).isEqualTo("invalid_stream_cursor");
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @Test
  void anEventIdTheLedgerDoesNotHoldOpensTheStreamWithALogTruncatedReset() {
    // Q-6: not a refusal; the client's position is gone, and the stream goes on live from the end of the ledger
    Fx fx = new Fx(StreamFx.twoMissions());

    try (Subscription subscription = fx.service.subscribe(Directories.scope(ALPHA), Optional.of(Rows.id(50)))) {
      assertThat(StreamFx.drain(subscription)).as("an id of another Mission's ledger is not held by this one")
          .containsExactly(new StreamSignal.Truncated(ALPHA, StreamSignal.Truncated.Reason.UNKNOWN_EVENT_ID));

      fx.source.appendLedger("alpha", Rows.status(Rows.id(4), Fx.T2, "WP01", "in_progress", "for_review"));
      fx.executor.tick();
      assertThat(StreamFx.eventIds(StreamFx.changes(StreamFx.drain(subscription)))).containsExactly(Rows.id(4));
    }
    ChangeBatch batch = fx.service.changesSince(Directories.scope(ALPHA), Optional.of(Rows.id(50)));
    assertThat(batch.reset()).isTrue();
    assertThat(batch.changes()).isEmpty();
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @Test
  void aResumeFromAnIdTheServiceServedReadsFromItsPositionWithoutAScanAndAStalePositionFallsBackToTheScan() {
    Fx fx = new Fx(StreamFx.twoMissions());
    // the overview keeps where its streamCursor ends
    assertThat(fx.service.mission(Rows.ALPHA_ID).streamCursor()).isEqualTo(Rows.id(3));
    fx.source.appendLedger("alpha", Rows.status(Rows.id(4), Fx.T2, "WP01", "in_progress", "for_review"));
    List<Long> reads = new java.util.ArrayList<>();
    fx.source.onWindowRead(reads::add);

    assertThat(StreamFx.eventIds(fx.service.changesSince(Directories.scope(ALPHA), Optional.of(Rows.id(3))).changes())).containsExactly(Rows.id(4));
    assertThat(reads).as("one read, from the position after the line holding the id").containsExactly(StreamFx.cursorAfter(StreamFx.alphaHistory(), 3).offset());

    // the ledger is rewritten so that the kept position no longer holds: the scan finds the id where it is now
    reads.clear();
    String rewritten = Rows.status(Rows.id(3), Fx.T1, "WP01", "claimed", "in_progress") + Rows.status(Rows.id(4), Fx.T2, "WP01", "in_progress", "for_review");
    fx.source.replaceLedger("alpha", rewritten.getBytes(StandardCharsets.UTF_8));
    assertThat(StreamFx.eventIds(fx.service.changesSince(Directories.scope(ALPHA), Optional.of(Rows.id(3))).changes())).containsExactly(Rows.id(4));
    assertThat(reads).as("the kept position, then the scan from the start").containsExactly(StreamFx.cursorAfter(StreamFx.alphaHistory(), 3).offset(), 0L);
  }

  // ---- Q-7, the all-zero ULID: the point before every row ------------------------------------------------------------------

  @Test
  void anEmptyLedgersOverviewServesTheZeroUlidAndAResumeFromItDeliversTheRowsAppendedLater() throws Exception {
    // a Mission with no ledger file and one with an empty ledger alike: both are read ledgers with no row
    Fx fx = new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, StreamFx.CREATED, null), Fx.mission("beta", Rows.BETA_ID, StreamFx.CREATED, "")));
    assertThat(fx.service.mission(Rows.ALPHA_ID).streamCursor()).isEqualTo(EventIds.ZERO);
    assertThat(fx.service.mission(Rows.BETA_ID).streamCursor()).isEqualTo(EventIds.ZERO);

    try (Subscription subscription = fx.service.subscribe(Directories.scope(ALPHA), Optional.of(EventIds.ZERO))) {
      StreamFx.assertIdle(subscription);
      fx.source.appendLedger("alpha", Rows.status(Rows.id(1), Fx.T0, "WP01", "planned", "claimed"));
      fx.executor.tick();
      assertThat(StreamFx.eventIds(StreamFx.changes(StreamFx.drain(subscription)))).containsExactly(Rows.id(1));
    }
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @Test
  void aRowAppendedBetweenReadingAnEmptyOverviewAndConnectingIsDeliveredOnce() throws Exception {
    // the gap Q-7 closes: the overview is read, a row lands, then the client connects with the overview's streamCursor
    Fx fx = new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, StreamFx.CREATED, null)));
    String cursor = fx.service.mission(Rows.ALPHA_ID).streamCursor();
    fx.source.appendLedger("alpha", Rows.status(Rows.id(1), Fx.T0, "WP01", "planned", "claimed"));

    try (Subscription resumed = fx.service.subscribe(Directories.scope(ALPHA), Optional.of(cursor));
        Subscription live = fx.service.subscribe(Directories.scope(ALPHA), Optional.empty())) {
      assertThat(StreamFx.eventIds(StreamFx.changes(StreamFx.drain(resumed)))).as("the catch-up delivers the row").containsExactly(Rows.id(1));
      StreamFx.assertIdle(live);
      fx.executor.tick();
      StreamFx.assertIdle(resumed);

      fx.source.appendLedger("alpha", Rows.status(Rows.id(2), Fx.T1, "WP01", "claimed", "in_progress"));
      fx.executor.tick();
      assertThat(StreamFx.eventIds(StreamFx.changes(StreamFx.drain(resumed)))).as("then live, nothing twice").containsExactly(Rows.id(2));
    }
  }

  @Test
  void theZeroUlidOnALedgerWithRowsReplaysEveryRowFromTheStartAndIsNoReset() throws Exception {
    // "after nothing" whatever the ledger holds: every row, in ledger order, and never log-truncated
    Fx fx = new Fx(StreamFx.twoMissions());

    try (Subscription subscription = fx.service.subscribe(Directories.scope(ALPHA), Optional.of(EventIds.ZERO))) {
      List<StreamSignal> signals = StreamFx.drain(subscription);
      assertThat(signals).noneMatch(StreamSignal.Truncated.class::isInstance);
      assertThat(StreamFx.eventIds(StreamFx.changes(signals))).containsExactly(Rows.id(1), Rows.id(2), Rows.id(3));
    }
    ChangeBatch batch = fx.service.changesSince(Directories.scope(ALPHA), Optional.of(EventIds.ZERO));
    assertThat(batch.reset()).isFalse();
    assertThat(StreamFx.eventIds(batch.changes())).containsExactly(Rows.id(1), Rows.id(2), Rows.id(3));
    assertThat(batch.cursor()).isEqualTo(StreamFx.cursorAfter(StreamFx.alphaHistory(), 3));
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  // ---- AC-3g and AC-3i, the port leg ----------------------------------------------------------------------------------------

  @Test
  void ac3gAValidCursorDeliversTheForwardedRowsAfterItInOrderWithTheirCursors() throws Exception {
    Fx fx = new Fx(StreamFx.twoMissions());
    String history = StreamFx.alphaHistory();

    try (Subscription subscription = fx.service.subscribe(Directories.scope(ALPHA), Optional.of(Rows.id(1)))) {
      List<StreamSignal> signals = StreamFx.drain(subscription);

      var changes = StreamFx.changes(signals);
      assertThat(StreamFx.eventIds(changes)).containsExactly(Rows.id(2), Rows.id(3));
      assertThat(changes.get(0).cursor()).isEqualTo(StreamFx.cursorAfter(history, 2));
      assertThat(changes.get(1).cursor()).isEqualTo(StreamFx.cursorAfter(history, 3));

      fx.source.appendLedger("alpha", Rows.status(Rows.id(4), Fx.T2, "WP01", "in_progress", "for_review"));
      fx.executor.tick();
      assertThat(StreamFx.eventIds(StreamFx.changes(StreamFx.drain(subscription)))).containsExactly(Rows.id(4));
    }
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @Test
  void aCursorAtTheEndDeliversNothingAndAConnectionWithoutACursorReceivesNoHistory() throws Exception {
    Fx fx = new Fx(StreamFx.twoMissions());
    String history = StreamFx.alphaHistory();

    try (Subscription atEnd = fx.service.subscribe(Directories.scope(ALPHA), Optional.of(Rows.id(3)));
        Subscription live = fx.service.subscribe(Directories.scope(ALPHA), Optional.empty())) {
      StreamFx.assertIdle(atEnd);
      StreamFx.assertIdle(live);
    }
  }

  @Test
  void aResumeFromTheFirstRowReplaysTheRestOfTheLogAnnotationAndMissionLevelRowsIncluded() throws Exception {
    String ledger = StreamFx.alphaHistory() + Rows.annotation(Rows.id(4), Fx.T2, "WP01") + Rows.unknownType(Rows.id(5));
    Fx fx = new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, StreamFx.CREATED, ledger)));

    try (Subscription subscription = fx.service.subscribe(Directories.scope(ALPHA), Optional.of(Rows.id(1)))) {
      assertThat(StreamFx.eventIds(StreamFx.changes(StreamFx.drain(subscription)))).containsExactly(Rows.id(2), Rows.id(3), Rows.id(4), Rows.id(5));
    }
  }

  /**
   * F0: a scoped stream whose resume runs into a line the one fold cannot read (a row without a definition among them) stops carrying the
   * Mission; nothing past the line is forwarded.
   */
  @Test
  void aScopedResumeIntoALineTheFoldCannotReadEndsTheMission() {
    String ledger = StreamFx.alphaHistory() + Rows.events12(Rows.id(4), Fx.T2, "WP01", "in_progress", "for_review");
    Fx fx = new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, StreamFx.CREATED, ledger)));

    try (org.speckitty.missionstatus.application.query.port.in.Subscription subscription =
        fx.service.subscribe(Directories.scope(ALPHA), Optional.of(Rows.id(1)))) {
      assertThat(fx.handles.diagnostics()).anySatisfy(d -> assertThat(d.code()).isEqualTo(DiagnosticCode.LEDGER_UNPARSEABLE));
    }
  }

  @Test
  void ac3iRowsAppendedInOneWriteArriveInLogOrderEachWithItsOwnCursor() throws Exception {
    Fx fx = new Fx(StreamFx.twoMissions());
    String history = StreamFx.alphaHistory();
    String burst = Rows.status(Rows.id(4), Fx.T2, "WP01", "in_progress", "for_review") + Rows.status(Rows.id(5), Fx.T2, "WP02", "planned", "claimed") + Rows.lifecycle(Rows.id(6), "PlanStarted", Fx.T2);

    try (Subscription subscription = fx.service.subscribe(Directories.scope(ALPHA), Optional.empty())) {
      fx.source.appendLedger("alpha", burst);
      fx.executor.tick();

      var changes = StreamFx.changes(StreamFx.drain(subscription));
      assertThat(StreamFx.eventIds(changes)).containsExactly(Rows.id(4), Rows.id(5), Rows.id(6));
      assertThat(changes).extracting(c -> c.cursor()).containsExactly(StreamFx.cursorAfter(history + burst, 4), StreamFx.cursorAfter(history + burst, 5), StreamFx.cursorAfter(history + burst, 6));
    }
  }

  @Test
  void changesSinceReturnsTheRowsAfterTheCursorAndTheCursorToResumeFrom() {
    Fx fx = new Fx(StreamFx.twoMissions());
    String history = StreamFx.alphaHistory();

    ChangeBatch batch = fx.service.changesSince(Directories.scope(ALPHA), Optional.of(Rows.id(1)));

    assertThat(StreamFx.eventIds(batch.changes())).containsExactly(Rows.id(2), Rows.id(3));
    assertThat(batch.cursor()).isEqualTo(StreamFx.cursorAfter(history, 3));
  }

  @Test
  void changesSinceWithoutACursorIsEmptyAtTheCurrentTip() {
    Fx fx = new Fx(StreamFx.twoMissions());

    ChangeBatch scoped = fx.service.changesSince(Directories.scope(ALPHA), Optional.empty());
    ChangeBatch unscoped = fx.service.changesSince(StreamScope.all(), Optional.empty());

    assertThat(scoped.changes()).isEmpty();
    assertThat(scoped.cursor()).isEqualTo(StreamFx.cursorAfter(StreamFx.alphaHistory(), 3));
    assertThat(unscoped.changes()).isEmpty();
    assertThat(unscoped.cursor()).isEqualTo(StreamCursor.start());
  }

  @Test
  void changesSinceRefusesABadLineAfterTheCursorAsAnUnparseableLedger() {
    String ledger = StreamFx.alphaHistory() + "not json\n";
    Fx fx = new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, StreamFx.CREATED, ledger)));

    assertThatThrownBy(() -> fx.service.changesSince(Directories.scope(ALPHA), Optional.of(Rows.id(2))))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNPARSEABLE));
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, MID8_ALPHA, null));
  }

  @Test
  void changesSinceReportsAFaultOfTheLedgerWhileReading() {
    Fx fx = new Fx(StreamFx.twoMissions());
    fx.source.inject("alpha", Op.WINDOW, SourceFault.Kind.LEDGER_UNREADABLE);

    assertThatThrownBy(() -> fx.service.changesSince(Directories.scope(ALPHA), Optional.of(Rows.id(1))))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNREADABLE));
    assertThatThrownBy(() -> fx.service.changesSince(Directories.scope(ALPHA), Optional.empty()))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNREADABLE));
  }

  // ---- S4 at connect with a resume, and diagnostics once ---------------------------------------------------------------------

  @Test
  void s4AResumeDeliversTheValidRowsThenClosesAndWritesOneDiagnostic() throws Exception {
    String ledger = StreamFx.alphaHistory() + Rows.status(Rows.id(4), Fx.T2, "WP01", "in_progress", "for_review") + "garbage\n" + Rows.status(Rows.id(6), Fx.T2, "WP01", "for_review", "approved");
    Fx fx = new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, StreamFx.CREATED, ledger)));

    try (Subscription subscription = fx.service.subscribe(Directories.scope(ALPHA), Optional.of(Rows.id(2)))) {
      List<StreamSignal> signals = StreamFx.drain(subscription);

      assertThat(StreamFx.eventIds(StreamFx.changes(signals))).containsExactly(Rows.id(3), Rows.id(4));
      assertThat(signals.getLast()).isEqualTo(new StreamSignal.Closed(Closure.LEDGER_UNPARSEABLE));
      assertThat(StreamFx.next(subscription)).as("a closed subscription stays closed").isEqualTo(new StreamSignal.Closed(Closure.LEDGER_UNPARSEABLE));
    }
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, MID8_ALPHA, null));
    assertThat(fx.service.feed().subscriberCount()).isZero();
  }

  @Test
  void aBlankLineAfterTheCursorIsNoRowAndNoFaultOnAStream() throws Exception {
    // F0: a blank line is skipped (and counted in the line numbers); a resume past it forwards nothing and does not close
    String ledger = StreamFx.alphaHistory() + "\n";
    Fx fx = new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, StreamFx.CREATED, ledger)));

    try (Subscription subscription = fx.service.subscribe(Directories.scope(ALPHA), Optional.of(Rows.id(3)))) {
      assertThat(StreamFx.drain(subscription)).isEmpty();
    }
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @Test
  void connectTimeDiagnosticsAreWrittenOnceByTheServiceAndNotAgainByTheFeed() {
    Fx fx = new Fx(StreamFx.twoMissions());
    fx.source.inject("beta", Op.STAMP, SourceFault.Kind.LEDGER_UNREADABLE);
    fx.source.inject("beta", Op.WINDOW, SourceFault.Kind.LEDGER_UNREADABLE);

    try (Subscription subscription = fx.service.subscribe(StreamScope.all(), Optional.empty())) {
      fx.executor.tick();
      fx.executor.tick();
      assertThat(StreamFx.drain(subscription)).isEmpty();
    }
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNREADABLE, MID8_BETA, null));
  }

  // ---- unscoped connect ------------------------------------------------------------------------------------------------------

  @Test
  void anUnscopedConnectLeavesOutAMissionThatCannotBeReadWritesOneDiagnosticAndStillReturns() throws Exception {
    Fx fx = new Fx(StreamFx.twoMissions());
    fx.source.inject("alpha", Op.STAMP, SourceFault.Kind.LEDGER_UNREADABLE);

    try (Subscription subscription = fx.service.subscribe(StreamScope.all(), Optional.empty())) {
      fx.source.appendLedger("alpha", Rows.status(Rows.id(7), Fx.T2, "WP01", "in_progress", "for_review"));
      fx.source.appendLedger("beta", Rows.status(Rows.id(51), Fx.T2, "WP01", "claimed", "in_progress"));
      fx.executor.tick();

      assertThat(StreamFx.eventIds(StreamFx.changes(StreamFx.drain(subscription)))).as("only the readable Mission is watched").containsExactly(Rows.id(51));
    }
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNREADABLE, Rows.ALPHA_ID.substring(0, 8), null));
  }

  @Test
  void anUnscopedConnectReportsTheRowOfEachKindOfFaultOnce() {
    Fx fx = new Fx(StreamFx.twoMissions());
    fx.source.inject("alpha", Op.STAMP, SourceFault.Kind.PATH_REFUSED);
    fx.source.inject("beta", Op.STAMP, SourceFault.Kind.VANISHED);

    fx.service.subscribe(StreamScope.all(), Optional.empty()).close();

    assertThat(fx.handles.diagnostics())
        .containsExactly(new Diagnostic(DiagnosticCode.PATH_REFUSED, MID8_ALPHA, null), new Diagnostic(DiagnosticCode.MISSION_VANISHED, MID8_BETA, null));
  }

  @Test
  void anUnscopedConnectReportsADirectoryFaultAndALedgerThatVanished() {
    Fx fx = new Fx(StreamFx.twoMissions());
    fx.source.inject("alpha", Op.STAMP, SourceFault.Kind.DIR_UNREADABLE);
    fx.source.inject("beta", Op.STAMP, SourceFault.Kind.VANISHED);

    fx.service.subscribe(StreamScope.all(), Optional.empty()).close();

    assertThat(fx.handles.diagnostics())
        .containsExactly(new Diagnostic(DiagnosticCode.MISSION_DIR_UNREADABLE, MID8_ALPHA, null), new Diagnostic(DiagnosticCode.MISSION_VANISHED, MID8_BETA, null));
  }

  @Test
  void anUnscopedConnectWithAnUnlistableSpecsDirectoryIs500AndWritesOneDiagnostic() {
    Fx fx = new Fx(StreamFx.twoMissions());
    fx.source.failListing(SourceFault.Kind.DIR_UNREADABLE);

    assertThatThrownBy(() -> fx.service.subscribe(StreamScope.all(), Optional.empty()))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.MISSION_DIR_UNREADABLE));
    assertThat(fx.handles.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.MISSION_DIR_UNREADABLE, Diagnostic.NONE, null));
    assertThat(fx.service.feed().subscriberCount()).isZero();
  }

  @Test
  void anUnscopedStreamDeliversNoHistoryOfAMissionPresentAtConnect() throws Exception {
    Fx fx = new Fx(StreamFx.twoMissions());

    try (Subscription subscription = fx.service.subscribe(StreamScope.all(), Optional.empty())) {
      StreamFx.assertIdle(subscription);
      fx.executor.tick();
      StreamFx.assertIdle(subscription);
    }
  }

  @Test
  void aRowAppendedBeforeConnectButNotYetPolledIsStillHistory() throws Exception {
    Fx fx = new Fx(StreamFx.twoMissions());
    try (Subscription first = fx.service.subscribe(StreamScope.all(), Optional.empty())) {
      fx.source.appendLedger("alpha", Rows.status(Rows.id(4), Fx.T2, "WP01", "in_progress", "for_review"));

      try (Subscription second = fx.service.subscribe(StreamScope.all(), Optional.empty())) {
        fx.executor.tick();
        assertThat(StreamFx.eventIds(StreamFx.changes(StreamFx.drain(first)))).as("the older subscriber still gets it").containsExactly(Rows.id(4));
        assertThat(StreamFx.drain(second)).as("the new one saw it as history").isEmpty();
      }
    }
  }
}
