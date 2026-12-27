package org.speckitty.missionstatus.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.domain.readmodel.cursor.InvalidPageCursor;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.domain.readmodel.overview.LedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionPage;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.Rows;

class MissionStatusQueryServiceTest {

  private static final String CREATED_OLD = "2026-09-02T10:00:00+00:00";
  private static final String CREATED_NEW = "2026-09-03T10:00:00+00:00";

  private static FixtureSpec threeMissions() {
    return FixtureSpec.of(
        Fx.mission("alpha", Rows.ALPHA_ID, CREATED_OLD, Fx.twoMoves("WP01", 1)),
        Fx.mission("beta", Rows.BETA_ID, CREATED_NEW, Rows.status(Rows.id(3), Fx.T2, "WP01", "planned", "claimed")),
        Fx.mission("gamma", Rows.GAMMA_ID, CREATED_NEW, null));
  }

  @Test
  void missionsAreServedInContractOrderMissionIdDescending() {
    Fx fx = new Fx(threeMissions());

    MissionPage page = fx.service.missions(new PageRequest(null, null));

    assertThat(page.items()).extracting(item -> org.speckitty.missionstatus.testsupport.Rows.nameOf(item.missionId().value())).containsExactly("gamma", "beta", "alpha");
    assertThat(page.missionCount()).isEqualTo(3);
    assertThat(page.pageSize()).isEqualTo(50);
    assertThat(page.nextPageCursor()).isNull();
  }

  @Test
  void anOverviewIsDerivedFromMetaAndTheReducedLedger() {
    Fx fx = new Fx(threeMissions());

    MissionOverview alpha = fx.service.missions(new PageRequest(null, null)).items().stream().filter(item -> item.missionId().value().equals(org.speckitty.missionstatus.testsupport.Rows.ALPHA_ID)).findFirst().orElseThrow();

    assertThat(alpha.wpTotal()).isEqualTo(1);
    assertThat(alpha.workPackages()).singleElement().satisfies(wp -> {
      assertThat(wp.wpId()).isEqualTo("WP01");
      assertThat(wp.state()).isEqualTo("in_progress");
      assertThat(wp.definition()).isEqualTo(java.util.Map.of("definition_ref", "charter:software-dev", "lifecycle_id", "software-dev", "revision", "1"));
      assertThat(wp.lastTransition().eventId()).isEqualTo(Rows.id(2));
      assertThat(wp.lastTransition().at()).isEqualTo(Fx.T1);
    });
    assertThat(alpha.stateCounts()).containsExactly(java.util.Map.entry("in_progress", 1));
    assertThat(alpha.ledger()).isEqualTo(LedgerState.READ);
    assertThat(alpha.transitionCount()).isEqualTo(2);
    assertThat(alpha.lastTransitionEventId()).isEqualTo(Rows.id(2));
  }

  @Test
  void theStreamCursorOfAnOverviewDescribesTheTerminatedPrefix() {
    String ledger = Fx.twoMoves("WP01", 1);
    Fx fx = new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, CREATED_OLD, ledger)));

    StreamCursor cursor = fx.service.missions(new PageRequest(null, null)).items().getFirst().streamCursor();

    byte[] bytes = ledger.getBytes(StandardCharsets.UTF_8);
    String lastLine = ledger.substring(ledger.indexOf('\n') + 1);
    assertThat(cursor.offset()).isEqualTo(bytes.length);
    assertThat(cursor.invariant()).isEqualTo(StreamCursor.digestOf(lastLine.getBytes(StandardCharsets.UTF_8)));
  }

  @Test
  void aMissionWithoutALedgerHasNoRowAtOffsetZero() {
    Fx fx = new Fx(threeMissions());

    MissionOverview gamma = fx.service.missions(new PageRequest(null, null)).items().stream().filter(item -> org.speckitty.missionstatus.testsupport.Rows.nameOf(item.missionId().value()).equals("gamma")).findFirst().orElseThrow();

    assertThat(gamma.workPackages()).isEmpty();
    assertThat(gamma.ledger()).isEqualTo(LedgerState.READ);
    assertThat(gamma.streamCursor()).isEqualTo(StreamCursor.start());
    assertThat(gamma.transitionCount()).isZero();
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @Test
  void anAnnotationOnlyWorkPackageIsListedWithNoStateAndCountedInNoState() {
    String ledger = Rows.annotation(Rows.id(1), Fx.T0, "WP09");
    Fx fx = new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, CREATED_OLD, ledger)));

    MissionOverview overview = fx.service.missions(new PageRequest(null, null)).items().getFirst();

    assertThat(overview.wpTotal()).isEqualTo(1);
    assertThat(overview.workPackages()).singleElement().satisfies(wp -> {
      assertThat(wp.wpId()).isEqualTo("WP09");
      assertThat(wp.state()).isNull();
      assertThat(wp.lastTransition()).isNull();
    });
    assertThat(overview.stateCounts()).isEmpty();
  }

  @Test
  void pagingWithPageSizeOneYieldsEveryMissionOnceInOrder() {
    Fx fx = new Fx(threeMissions());
    List<String> seen = new ArrayList<>();
    String cursor = null;

    do {
      MissionPage page = fx.service.missions(new PageRequest(1, cursor));
      page.items().forEach(item -> seen.add(org.speckitty.missionstatus.testsupport.Rows.nameOf(item.missionId().value())));
      assertThat(page.missionCount()).isEqualTo(3);
      cursor = page.nextPageCursor();
    } while (cursor != null);

    assertThat(seen).containsExactly("gamma", "beta", "alpha");
  }

  @ParameterizedTest(name = "requested {0} is served as {1}")
  @CsvSource({"500,200", "201,200", "200,200", "50,50", "1,1", "0,1", "-7,1"})
  void thePageSizeIsClampedAtBothEndsAndNeverRefused(int requested, int served) {
    Fx fx = new Fx(threeMissions());

    assertThat(fx.service.missions(new PageRequest(requested, null)).pageSize()).isEqualTo(served);
  }

  @Test
  void aForgedPageCursorIsRefusedWithTheDomainException() {
    Fx fx = new Fx(threeMissions());

    assertThatThrownBy(() -> fx.service.missions(new PageRequest(null, "abc"))).isInstanceOf(InvalidPageCursor.class);
  }

  /** FR-027: nothing is redacted; a value shaped like a host path is served as the writer wrote it. */
  @Test
  void aHostPathShapedValueIsServedAsWritten() {
    Fx fx = new Fx(FixtureSpec.of(FixtureSpec.Mission.of("alpha", Rows.ALPHA_ID, Rows.status(Rows.id(1), Fx.T0, "WP01", "planned", "/home/someone/state"))));
    assertThat(fx.service.missions(new PageRequest(null, null)).items().getFirst().stateCounts()).containsOnlyKeys("/home/someone/state");
  }

  @Test
  void anEmptyProjectServesAnEmptyPage() {
    Fx fx = new Fx(new FixtureSpec(List.of()));

    MissionPage page = fx.service.missions(new PageRequest(null, null));
    assertThat(page.items()).isEmpty();
    assertThat(page.missionCount()).isZero();
  }
}
