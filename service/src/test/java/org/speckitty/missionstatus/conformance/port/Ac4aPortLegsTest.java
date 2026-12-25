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
  private static final String MOVES_TEXT = Rows.status(id(1), "2026-09-01T10:00:00Z", "WP01", "planned", "claimed") + Rows.status(id(2), "2026-09-01T10:05:00Z", "WP01", "claimed", "in_progress");

  /** Alpha (older) holds {@code alphaLedger}; beta (newer, so first in contract order) holds a healthy ledger. */
  private static Fixture pair(String alphaLedger) {
    return PortSourceSelector.open(
        FixtureSpec.of(
            PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, alphaLedger),
            PortFixtures.mission("beta", Rows.BETA_ID, "2026-09-03T10:00:00+00:00", Rows.status(id(20), "2026-09-01T10:00:00Z", "WP01", "planned", "claimed"))));
  }

  private static void assertRefused(Supplier<Object> route, DiagnosticCode code) {
    assertThatThrownBy(route::get).isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(code));
  }

  /** The two reads of alpha's whole log: the Mission listing and alpha's Mission history. */
  private static void assertRefusedFromBothReads(Fixture fixture, DiagnosticCode code) {
    MissionStatusQuery query = fixture.query();
    assertRefused(() -> query.missionHistory(Rows.ALPHA_ID, Directories.of(Rows.ALPHA_ID)), code);
    assertRefused(() -> query.missions(new PageRequest(null, null)), code);
  }

  @PortLevelTest("AC-4a/L1")
  public void l1AnAbsentLedgerIsReadAsNoRowAtOffsetZeroWithNoDiagnostic() {
    Fixture fixture = pair(null);

    MissionOverview alpha = fixture.query().missions(new PageRequest(null, null)).items().stream().filter(item -> item.slug().equals("alpha")).findFirst().orElseThrow();

    assertThat(alpha.wpTotal()).isZero();
    assertThat(alpha.transitionCount()).isZero();
    assertThat(alpha.ledger()).isEqualTo(LedgerState.READ);
    assertThat(alpha.workPackages()).isEmpty();
    assertThat(alpha.streamCursor()).isEqualTo(StreamCursor.start());
    assertThat(fixture.diagnostics()).as("a fresh Mission is a normal state").isEmpty();
  }

  @PortLevelTest("AC-4a/L1/no-mission-level-row")
  public void l1AnAbsentLedgerHasAnEmptyMissionHistoryAndAMetaDateIsNoRecord() {
    String meta = Rows.metaWith(Rows.ALPHA_ID, "alpha", PortFixtures.CREATED, "\"discarded_at\":\"2026-09-05T10:00:00+00:00\"");
    Fixture fixture = PortSourceSelector.open(FixtureSpec.of(FixtureSpec.Mission.of("alpha", meta, null)));

    assertThat(fixture.query().missionHistory(Rows.ALPHA_ID, Directories.of(Rows.ALPHA_ID))).isEmpty();
    assertThat(fixture.query().missions(new PageRequest(null, null)).items().getFirst().toString()).doesNotContain("2026-09-05");
    assertThat(fixture.diagnostics()).isEmpty();
  }

  @PortLevelTest("AC-4a/L3a")
  public void l3aABadTerminatedLineRefusesTheMissionHistory() {
    String bad = MOVES_TEXT + "this is not json\n" + Rows.status(id(4), "2026-09-01T10:10:00Z", "WP01", "in_progress", "for_review");
    Fixture fixture = pair(bad);

    assertRefused(() -> fixture.query().missionHistory(Rows.ALPHA_ID, Directories.of(Rows.ALPHA_ID)), DiagnosticCode.LEDGER_UNPARSEABLE);

    assertThat(fixture.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, ALPHA_MID8, 3));
  }

  @PortLevelTest("AC-4a/L3b")
  public void l3bABadTerminatedLineRefusesTheMissionListWhicheverPageIsRequested() {
    Fixture fixture = pair(MOVES_TEXT + "[1,2,3]\n");
    MissionStatusQuery query = fixture.query();

    // Alpha is older, so with page size 1 it is not on the first page; the whole read is refused all the same.
    assertRefused(() -> query.missions(new PageRequest(1, null)), DiagnosticCode.LEDGER_UNPARSEABLE);
    assertRefused(() -> query.missions(new PageRequest(null, null)), DiagnosticCode.LEDGER_UNPARSEABLE);

    assertThat(fixture.diagnostics()).isNotEmpty().allSatisfy(diagnostic -> assertThat(diagnostic).isEqualTo(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, ALPHA_MID8, 3)));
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
    assertServedAsWithoutTheTail(Rows.status(id(3), "2026-09-01T10:10:00Z", "WP01", "in_progress", "for_review").stripTrailing());
  }

  private static void assertServedAsWithoutTheTail(String tail) {
    Fixture with = pair(MOVES_TEXT + tail);
    Fixture without = pair(MOVES_TEXT);

    assertThat(with.query().missionHistory(Rows.ALPHA_ID, Directories.of(Rows.ALPHA_ID)))
        .isEqualTo(without.query().missionHistory(Rows.ALPHA_ID, Directories.of(Rows.ALPHA_ID)));
    assertThat(with.diagnostics()).as("first sight: an append may be in flight").isEmpty();
    assertThat(with.query().missions(new PageRequest(null, null))).isEqualTo(without.query().missions(new PageRequest(null, null)));
    assertThat(with.diagnostics()).containsExactly(new Diagnostic(DiagnosticCode.LEDGER_TORN_TAIL, ALPHA_MID8, null));
    assertThat(without.diagnostics()).isEmpty();
  }
}
