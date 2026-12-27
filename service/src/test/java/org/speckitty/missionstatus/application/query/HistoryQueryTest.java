package org.speckitty.missionstatus.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.speckitty.missionstatus.application.query.port.in.dto.HistoryRequest;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionHistoryNotFound;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.exceptions.WorkPackageHistoryNotFound;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.InMemoryMissionEventSource.Op;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * The history routes at the inbound port (FR-021, FR-022): what is not found, and a ledger that cannot be read refused, never served as an
 * empty history. A page is folded from a fresh read of the ledger (the cache keeps projections, not every stored row), so a ledger that
 * cannot be read when the page is read is refused even when its overview was served from the cache.
 */
class HistoryQueryTest {

  private static final HistoryRequest ALL = new HistoryRequest(List.of(), false, null, null);

  private static Fx fx(String ledger) {
    return new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, Fx.T0, ledger)));
  }

  @Test
  void anUnknownMissionAWorkPackageWithoutRowsAndIllFormedIdsAreNotFound() {
    Fx fx = fx(Fx.twoMoves("WP01", 1));
    for (String id : new String[] {Rows.GAMMA_ID, "nope", null}) {
      assertThatThrownBy(() -> fx.service.workPackageHistory(id, null, ALL)).as(String.valueOf(id)).isInstanceOf(WorkPackageHistoryNotFound.class);
      assertThatThrownBy(() -> fx.service.workPackageHistory(id, "WP01", ALL)).as(String.valueOf(id)).isInstanceOf(WorkPackageHistoryNotFound.class);
      assertThatThrownBy(() -> fx.service.missionHistory(id, ALL)).as(String.valueOf(id)).isInstanceOf(MissionHistoryNotFound.class);
    }
    assertThatThrownBy(() -> fx.service.workPackageHistory(Rows.ALPHA_ID, "WP02", ALL)).isInstanceOf(WorkPackageHistoryNotFound.class);
    assertThat(fx.service.workPackageHistory(Rows.ALPHA_ID, null, new HistoryRequest(List.of("WP02"), false, null, null)).items())
        .as("the all-work-packages route filters; a name with no rows is an empty page, not a refusal").isEmpty();
    assertThat(fx.service.missionHistory(Rows.ALPHA_ID, ALL).items()).as("no Mission ledger: nothing recorded").isEmpty();
  }

  @ParameterizedTest
  @EnumSource(value = SourceFault.Kind.class, names = {"LEDGER_UNREADABLE", "PATH_REFUSED", "DIR_UNREADABLE", "VANISHED"})
  void aLedgerThatCannotBeReadIsRefusedNeverAnEmptyHistory(SourceFault.Kind kind) {
    Fx fx = fx(Fx.twoMoves("WP01", 1));
    fx.source.inject("alpha", Op.LEDGER, kind);

    assertThatThrownBy(() -> fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01", ALL))
        .isInstanceOfAny(MissionStatusUnavailable.class, WorkPackageHistoryNotFound.class);
  }

  @Test
  void aLedgerThatCannotBeReadWhenThePageIsReadIsRefusedEvenWithItsOverviewCached() {
    Fx fx = fx(Fx.twoMoves("WP01", 1));
    assertThat(fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01", ALL).items()).hasSize(2);
    fx.source.inject("alpha", Op.LEDGER, SourceFault.Kind.LEDGER_UNREADABLE);

    assertThatThrownBy(() -> fx.service.workPackageHistory(Rows.ALPHA_ID, "WP01", ALL)).isInstanceOfSatisfying(MissionStatusUnavailable.class,
        refused -> assertThat(refused.diagnostic().code()).isEqualTo(DiagnosticCode.LEDGER_UNREADABLE));
  }
}
