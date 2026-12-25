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
import org.speckitty.missionstatus.domain.readmodel.overview.WorkPackageState;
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
  void missionsAreServedInContractOrderCreatedAtDescendingThenMissionId() {
    Fx fx = new Fx(threeMissions());

    MissionPage page = fx.service.missions(new PageRequest(null, null));

    assertThat(page.items()).extracting(item -> item.slug()).containsExactly("beta", "gamma", "alpha");
    assertThat(page.missionCount()).isEqualTo(3);
    assertThat(page.pageSize()).isEqualTo(50);
    assertThat(page.nextPageCursor()).isNull();
  }

  @Test
  void anOverviewIsDerivedFromMetaAndTheReducedLedger() {
    Fx fx = new Fx(threeMissions());

    MissionOverview alpha = fx.service.missions(new PageRequest(null, null)).items().stream().filter(item -> item.slug().equals("alpha")).findFirst().orElseThrow();

    assertThat(alpha.wpTotal()).isEqualTo(1);
    assertThat(alpha.workPackages()).containsExactly(new WorkPackageState("WP01", "in_progress", new org.speckitty.missionstatus.domain.model.DefinitionRef("software-dev", "charter:software-dev", "1"), Rows.id(2), Fx.T1));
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

    MissionOverview gamma = fx.service.missions(new PageRequest(null, null)).items().stream().filter(item -> item.slug().equals("gamma")).findFirst().orElseThrow();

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
    assertThat(overview.workPackages()).containsExactly(new WorkPackageState("WP09", null, null, null, null));
    assertThat(overview.stateCounts()).isEmpty();
  }

  @Test
  void pagingWithPageSizeOneYieldsEveryMissionOnceInOrder() {
    Fx fx = new Fx(threeMissions());
    List<String> seen = new ArrayList<>();
    String cursor = null;

    do {
      MissionPage page = fx.service.missions(new PageRequest(1, cursor));
      page.items().forEach(item -> seen.add(item.slug()));
      assertThat(page.missionCount()).isEqualTo(3);
      cursor = page.nextPageCursor();
    } while (cursor != null);

    assertThat(seen).containsExactly("beta", "gamma", "alpha");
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

  @Test
  void aProjectionRefusalBecomesProjectionRefusedWithoutTheValue() {
    String leakyMeta = Rows.meta(Rows.ALPHA_ID, "/home/someone/secret", CREATED_OLD);
    Fx fx = new Fx(FixtureSpec.of(FixtureSpec.Mission.of("alpha", leakyMeta, null)));

    assertThatThrownBy(() -> fx.service.missions(new PageRequest(null, null)))
        .isInstanceOfSatisfying(
            MissionStatusUnavailable.class,
            refusal -> {
              assertThat(refusal.code()).isEqualTo(DiagnosticCode.PROJECTION_REFUSED);
              assertThat(refusal.getMessage()).doesNotContain("someone");
            });
    assertThat(fx.handles.diagnostics()).singleElement().satisfies(d -> assertThat(d.code()).isEqualTo(DiagnosticCode.PROJECTION_REFUSED));
  }

  @Test
  void anEventIdOfTheWrongShapeIsNulledNotServedAndADateCoreKeepsInMetaIsNotServedAtAll() {
    String meta =
        Rows.metaWith(
            Rows.ALPHA_ID,
            "alpha",
            CREATED_OLD,
            "\"accepted_at\":\"/home/alice/notes alice@corp.com\",\"merged_at\":\"/tmp/x\",\"discarded_at\":\"" + Fx.T2 + "\"");
    String ledger = Rows.status("/Users/alice/x", Fx.T0, "WP01", "planned", "claimed") + Rows.status(Rows.id(2) + "0".repeat(60), Fx.T1, "WP02", "planned", "claimed");
    Fx fx = new Fx(FixtureSpec.of(FixtureSpec.Mission.of("alpha", meta, ledger)));

    MissionOverview item = fx.service.missions(new PageRequest(null, null)).items().getFirst();

    assertThat(item.lastTransitionEventId()).isNull();
    // the work package's own id is served as null too, and one over the contract's 64 characters is not representable either
    assertThat(item.workPackages()).extracting(WorkPackageState::lastEventId).containsOnlyNulls();
    assertThat(item.workPackages()).extracting(WorkPackageState::state).containsExactly("claimed", "claimed");
    // the dates Core keeps only in meta.json are no record: nothing of them reaches the overview, a junk value included
    assertThat(item.toString()).doesNotContain("alice").doesNotContain("/tmp/x").doesNotContain(Fx.T2);
    assertThat(fx.handles.diagnostics()).isEmpty();
  }

  @Test
  void aStateOrAWorkPackageIdThatIsNotCleanRefusesTheRead() {
    for (String ledger :
        List.of(Rows.status(Rows.id(1), Fx.T0, "/home/someone/WP01", "planned", "claimed"), Rows.status(Rows.id(1), Fx.T0, "W".repeat(65), "planned", "claimed"))) {
      Fx fx = new Fx(FixtureSpec.of(FixtureSpec.Mission.of("alpha", Rows.meta(Rows.ALPHA_ID, "alpha", CREATED_OLD), ledger)));
      assertThatThrownBy(() -> fx.service.missions(new PageRequest(null, null)))
          .isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.PROJECTION_REFUSED));
    }
  }

  @Test
  void aHumanFieldIsRedactedNotRefused() {
    String meta = Rows.metaWith(Rows.ALPHA_ID, "alpha", CREATED_OLD, "\"friendly_name\":\"see /home/someone/x for mail a@b.example\"");
    Fx fx = new Fx(FixtureSpec.of(FixtureSpec.Mission.of("alpha", meta, null)));

    String friendly = fx.service.missions(new PageRequest(null, null)).items().getFirst().friendlyName();

    assertThat(friendly).contains("[path]").contains("[email]").doesNotContain("someone");
  }

  @Test
  void anEmptyProjectServesAnEmptyPage() {
    Fx fx = new Fx(new FixtureSpec(List.of()));

    MissionPage page = fx.service.missions(new PageRequest(null, null));
    assertThat(page.items()).isEmpty();
    assertThat(page.missionCount()).isZero();
  }
}
