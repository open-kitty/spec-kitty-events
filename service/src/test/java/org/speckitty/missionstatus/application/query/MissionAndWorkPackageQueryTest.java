package org.speckitty.missionstatus.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionHistoryNotFound;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.exceptions.WorkPackageHistoryNotFound;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.domain.model.Diagnostic;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.domain.readmodel.overview.LedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.InMemoryMissionEventSource.Op;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * {@code getMission} and {@code getWorkPackage} at the inbound port (served since spec-kitty-events#418): the overview of one Mission is its
 * item of the listing, found by its id alone; one work package is its entry in that overview. A Mission the storage holds no ledger of, or
 * whose ledger names another Mission, is unknown; the overview serves a log it could not read as the listing does, and the work package
 * route, which has no entry to serve in its place, refuses it.
 */
class MissionAndWorkPackageQueryTest {

  private static final String MID8_ALPHA = Rows.ALPHA_ID.substring(0, 8);

  private static Fx twoMissions(String alphaLedger) {
    return new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, null, alphaLedger), Fx.mission("beta", Rows.BETA_ID, null, Fx.twoMoves("WP01", 40))));
  }

  private static MissionOverview listed(Fx fx, String missionId) {
    return fx.service.missions(new PageRequest(null, null)).items().stream().filter(item -> item.missionId().value().equals(missionId)).findFirst().orElseThrow();
  }

  @Test
  void theOverviewOfOneMissionIsItsItemOfTheListingAndAWorkPackageItsEntry() {
    Fx fx = twoMissions(Fx.twoMoves("WP01", 1) + Rows.status(Rows.id(3), Fx.T2, "WP02", "planned", "claimed") + Rows.annotation(Rows.id(4), Fx.T2, "WP03"));

    MissionOverview one = fx.service.mission(Rows.ALPHA_ID);

    assertThat(one).isEqualTo(listed(fx, Rows.ALPHA_ID));
    assertThat(one.workPackages()).hasSize(3);
    for (var entry : one.workPackages()) {
      assertThat(fx.service.workPackage(Rows.ALPHA_ID, entry.wpId())).isEqualTo(entry);
    }
    assertThat(fx.service.workPackage(Rows.ALPHA_ID, "WP03").state()).as("annotations only: listed with no state").isNull();
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @Test
  void anUnknownMissionAnIllFormedIdAndAWorkPackageWithoutRowsAreNotFound() {
    Fx fx = twoMissions(Fx.twoMoves("WP01", 1));

    for (String id : new String[] {Rows.GAMMA_ID, "nope", Rows.ALPHA_ID.toLowerCase(java.util.Locale.ROOT), null}) {
      assertThatThrownBy(() -> fx.service.mission(id)).as(String.valueOf(id)).isInstanceOf(MissionHistoryNotFound.class);
      assertThatThrownBy(() -> fx.service.workPackage(id, "WP01")).as(String.valueOf(id)).isInstanceOf(WorkPackageHistoryNotFound.class);
    }
    for (String wp : new String[] {"WP02", "WP1", null, "WP" + "0".repeat(63)}) {
      assertThatThrownBy(() -> fx.service.workPackage(Rows.ALPHA_ID, wp)).as(String.valueOf(wp)).isInstanceOf(WorkPackageHistoryNotFound.class);
    }
  }

  @Test
  void aLedgerNamingAnotherMissionIsUnknownOnBothRoutesAndLeftOutOfTheListing() {
    Fx fx = twoMissions(Fx.twoMoves("WP01", 1).replace("\"mission_id\":\"" + Rows.ALPHA_ID + "\"", "\"mission_id\":\"" + Rows.BETA_ID + "\""));

    assertThatThrownBy(() -> fx.service.mission(Rows.ALPHA_ID)).isInstanceOf(MissionHistoryNotFound.class);
    assertThatThrownBy(() -> fx.service.workPackage(Rows.ALPHA_ID, "WP01")).isInstanceOf(WorkPackageHistoryNotFound.class);
    assertThat(fx.service.missions(new PageRequest(null, null)).items()).extracting(item -> item.missionId().value()).containsExactly(Rows.BETA_ID);
    assertThat(fx.handles.diagnostics()).isNotEmpty().allSatisfy(d -> assertThat(d).isEqualTo(new Diagnostic(DiagnosticCode.MISSION_ID_MISMATCH, MID8_ALPHA, null)));
  }

  @Test
  void anUnparseableLedgerIsServedAsTheListingServesItAndRefusedOnTheWorkPackageRoute() {
    Fx fx = twoMissions(Rows.events12(Rows.id(1), Fx.T0, "WP01", "planned", "claimed"));

    MissionOverview one = fx.service.mission(Rows.ALPHA_ID);

    assertThat(one.ledger()).isEqualTo(LedgerState.UNPARSEABLE);
    assertThat(one.workPackages()).isNull();
    assertThatThrownBy(() -> fx.service.workPackage(Rows.ALPHA_ID, "WP01"))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNPARSEABLE));
  }

  @Test
  void anUnreadableLedgerIsServedAsUnreadableAndRefusedOnTheWorkPackageRoute() {
    Fx fx = twoMissions(Fx.twoMoves("WP01", 1));
    fx.source.inject("alpha", Op.LEDGER, SourceFault.Kind.LEDGER_UNREADABLE);

    assertThat(fx.service.mission(Rows.ALPHA_ID).ledger()).isEqualTo(LedgerState.UNREADABLE);
    assertThatThrownBy(() -> fx.service.workPackage(Rows.ALPHA_ID, "WP01"))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_UNREADABLE));
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = SourceFault.Kind.class, names = {"VANISHED", "PATH_REFUSED"})
  void aMissionFolderThatIsGoneOrRefusedIsUnknown(SourceFault.Kind kind) {
    Fx fx = twoMissions(Fx.twoMoves("WP01", 1));
    fx.source.inject("alpha", Op.STAMP, kind);

    assertThatThrownBy(() -> fx.service.mission(Rows.ALPHA_ID)).isInstanceOf(MissionHistoryNotFound.class);
    assertThatThrownBy(() -> fx.service.workPackage(Rows.ALPHA_ID, "WP01")).isInstanceOf(WorkPackageHistoryNotFound.class);
  }

  @Test
  void aMissionFolderThatVanishesAfterItWasLocatedIsUnknown() {
    Fx fx = twoMissions(Fx.twoMoves("WP01", 1));
    fx.source.inject("alpha", Op.LEDGER, SourceFault.Kind.VANISHED);

    assertThatThrownBy(() -> fx.service.mission(Rows.ALPHA_ID)).isInstanceOf(MissionHistoryNotFound.class);
  }

  @Test
  void anUnreadableMissionFolderIsRefused() {
    Fx fx = twoMissions(Fx.twoMoves("WP01", 1));
    fx.source.inject("alpha", Op.STAMP, SourceFault.Kind.DIR_UNREADABLE);

    assertThatThrownBy(() -> fx.service.mission(Rows.ALPHA_ID))
        .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.MISSION_DIR_UNREADABLE));
    assertThat(List.copyOf(fx.handles.diagnostics())).extracting(Diagnostic::code).containsOnly(DiagnosticCode.MISSION_DIR_UNREADABLE);
  }
}
