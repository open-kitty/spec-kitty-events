package org.speckitty.missionstatus.conformance.port;

import org.speckitty.missionstatus.testsupport.Directories;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.speckitty.missionstatus.testsupport.Rows.id;

import java.util.List;
import java.util.function.Supplier;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.model.Diagnostic;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.domain.readmodel.overview.LedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.testsupport.Fixture;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.PortLevelTest;
import org.speckitty.missionstatus.testsupport.PortSourceSelector;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * The port legs of AC-4a for rows L1, L3a, L3b, L4 and L4b: the typed result, or the typed {@link MissionStatusUnavailable} carrying
 * the row's diagnostic code. Every refusal is asserted to be a refusal (never a 200), and its diagnostic to carry the Mission's
 * {@code mid8}, the line number where the row has one, and no path or line text.
 */
public class Ac4aPortLegsTest {

  private static final String ALPHA_MID8 = Rows.ALPHA_ID.substring(0, 8);
  private static final String MOVES_TEXT = Rows.status(id(1), "2026-09-01T10:00:00+00:00", "WP01", "planned", "claimed") + Rows.status(id(2), "2026-09-01T10:05:00+00:00", "WP01", "claimed", "in_progress");

  /** Alpha (older) holds {@code alphaLedger}; beta (newer, so first in contract order) holds a healthy ledger. */
  private static Fixture pair(String alphaLedger) {
    return PortSourceSelector.open(
        FixtureSpec.of(
            PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, alphaLedger),
            PortFixtures.mission("beta", Rows.BETA_ID, "2026-09-03T10:00:00+00:00", Rows.status(id(20), "2026-09-01T10:00:00+00:00", "WP01", "planned", "claimed"))));
  }

  private static void assertRefused(Supplier<Object> route, DiagnosticCode code) {
    assertThatThrownBy(route::get).isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(code));
  }

  private static final org.speckitty.missionstatus.application.query.port.in.dto.HistoryRequest ALL =
      new org.speckitty.missionstatus.application.query.port.in.dto.HistoryRequest(java.util.List.of(), false, null, null);

  /** A history page and a listing as plain values: their items' positions and ids, and each overview's ledger state and aggregates. */
  private static java.util.List<Object> fingerprint(org.speckitty.missionstatus.domain.readmodel.paging.HistoryPage page) {
    return java.util.List.of(page.items().stream().map(item -> item.seq() + ":" + item.eventId()).toList(), page.lastSeq(), page.anomalies(),
        String.valueOf(page.next()));
  }

  private static java.util.List<Object> fingerprint(org.speckitty.missionstatus.domain.readmodel.overview.MissionPage page) {
    return page.items().stream().<Object>map(item -> java.util.Arrays.asList(item.missionId(), item.ledger(), item.stateCounts(), item.wpTotal(),
        item.transitionCount(), item.lastTransitionEventId(), item.streamCursor())).toList();
  }

  @PortLevelTest("AC-4a/L1")
  public void l1AnEmptyLedgerIsReadAsNoRowAtOffsetZeroWithNoDiagnostic() {
    Fixture fixture = pair(null);

    MissionOverview alpha = fixture.query().missions(new PageRequest(null, null)).items().stream().filter(item -> item.missionId().value().equals(org.speckitty.missionstatus.testsupport.Rows.ALPHA_ID)).findFirst().orElseThrow();

    assertThat(alpha.wpTotal()).isZero();
    assertThat(alpha.transitionCount()).isZero();
    assertThat(alpha.ledger()).isEqualTo(LedgerState.READ);
    assertThat(alpha.workPackages()).isEmpty();
    assertThat(alpha.streamCursor()).isEqualTo(StreamCursor.start());
    assertThat(fixture.diagnostics()).as("a fresh Mission is a normal state").isEmpty();
  }

  @PortLevelTest("AC-4a/L3a")
  public void l3aABadTerminatedLineRefusesTheWorkPackageHistory() {
    String bad = MOVES_TEXT + "this is not json\n" + Rows.status(id(4), "2026-09-01T10:10:00+00:00", "WP01", "in_progress", "for_review");
    Fixture fixture = pair(bad);

    assertRefused(() -> fixture.query().workPackageHistory(Rows.ALPHA_ID, null, ALL), DiagnosticCode.LEDGER_UNPARSEABLE);

    assertThat(fixture.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, ALPHA_MID8, 3));
  }

  @PortLevelTest("AC-4a/L3b")
  public void l3bABadTerminatedLineIsListedUnparseableAndTheListingIsServed() {
    Fixture fixture = pair(MOVES_TEXT + "[1,2,3]\n");
    MissionStatusQuery query = fixture.query();

    // F0: the Mission is listed with ledger unparseable and nothing of its ledger; the other Mission is served
    assertThat(query.missions(new PageRequest(null, null)).items()).extracting(MissionOverview::ledger)
        .containsExactlyInAnyOrder(LedgerState.READ, LedgerState.UNPARSEABLE);
    assertThat(query.missions(new PageRequest(1, null)).items()).hasSize(1);

    assertThat(fixture.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, ALPHA_MID8, 3));
  }

  /**
   * L4 and L4b (#404): an unterminated last line is not yet written (the write service may be appending in another process). Both reads
   * serve the terminated rows, exactly as for the log without it. The first read that meets it writes no diagnostic; the second finds the
   * log unchanged, so the torn tail persists and is reported once, as {@code ledger_torn_tail} (Operator ruling of 25 December 2026).
   */
  @PortLevelTest("AC-4a/L4")
  public void l4AnUnparseableUnterminatedTailIsNotYetWrittenOnBothReads() {
    assertServedAsWithoutTheTail("{\"actor\":\"claude\",\"at\":\"2026-09-01T10:10:");
  }

  @PortLevelTest("AC-4a/L4b")
  public void l4bAParseableUnterminatedTailIsNotYetWrittenOnBothReads() {
    assertServedAsWithoutTheTail(Rows.status(id(3), "2026-09-01T10:10:00+00:00", "WP01", "in_progress", "for_review").stripTrailing());
  }

  private static void assertServedAsWithoutTheTail(String tail) {
    Fixture with = pair(MOVES_TEXT + tail);
    Fixture without = pair(MOVES_TEXT);

    assertThat(fingerprint(with.query().workPackageHistory(Rows.ALPHA_ID, null, ALL)))
        .isEqualTo(fingerprint(without.query().workPackageHistory(Rows.ALPHA_ID, null, ALL)));
    assertThat(with.diagnostics()).as("first sight: an append may be in flight").isEmpty();
    assertThat(fingerprint(with.query().missions(new PageRequest(null, null)))).isEqualTo(fingerprint(without.query().missions(new PageRequest(null, null))));
    assertThat(with.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_TORN_TAIL, ALPHA_MID8, null));
    assertThat(without.diagnostics()).isEmpty();
  }
}
