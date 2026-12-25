package org.speckitty.missionstatus.domain.readmodel.overview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.speckitty.missionstatus.domain.readmodel.overview.Fixtures.meta;
import static org.speckitty.missionstatus.domain.readmodel.overview.Fixtures.snapshot;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.model.Actor;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.LedgerLine;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MissionMeta;
import org.speckitty.missionstatus.domain.model.ReferencedEvent;
import org.speckitty.missionstatus.domain.model.StatusSnapshot;
import org.speckitty.missionstatus.domain.model.TransitionDetail;
import org.speckitty.missionstatus.domain.model.WpState;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.readmodel.reducer.AtThenEventId;
import org.speckitty.missionstatus.domain.readmodel.reducer.StatusReducer;

/**
 * The overview serves the Mission's identity, the recorded state of each work package and a count of those states, and derives nothing
 * else (Operator ruling of 25 December 2026, "Records + factual views").
 */
class OverviewDeriverTest {

  private static final MissionMeta PLAIN = meta("alpha", "Alpha");
  private static final DefinitionRef DEFINITION = Fixtures.DEFINITION;

  private static MissionOverview derive(StatusSnapshot snapshot) {
    return OverviewDeriver.derive(PLAIN, snapshot, StreamCursor.start());
  }

  // ------------------------------------------------------------------ identity

  @Test
  void theIdentityIsServedAsCreatedAndABlankFriendlyNameFallsBackToTheSlug() {
    MissionOverview overview = derive(snapshot());
    assertThat(overview.missionId().value()).isEqualTo(Fixtures.ulid(1));
    assertThat(overview.mid8()).isEqualTo(Fixtures.ulid(1).substring(0, 8));
    assertThat(overview.slug()).isEqualTo("alpha");
    assertThat(overview.friendlyName()).isEqualTo("Alpha");
    assertThat(overview.displayNumber()).isEqualTo(12);
    assertThat(overview.missionType()).isEqualTo("software-dev");
    assertThat(overview.targetBranch()).isEqualTo("main");
    assertThat(overview.createdAt()).isEqualTo("2026-09-01T10:00:00Z");
    assertThat(OverviewDeriver.derive(meta("beta", "  "), snapshot(), StreamCursor.start()).friendlyName()).isEqualTo("beta");
    assertThat(OverviewDeriver.derive(meta("beta", null), snapshot(), StreamCursor.start()).friendlyName()).isEqualTo("beta");
    assertThat(OverviewDeriver.derive(meta("beta", "  Beta  "), snapshot(), StreamCursor.start()).friendlyName()).isEqualTo("Beta");
  }

  // ------------------------------------------------------------------ the recorded state of each work package

  @Test
  void eachWorkPackageIsServedWithItsRecordedStateInWpIdOrderAndCountedByName() {
    DefinitionRef other = new DefinitionRef("software-dev", "charter:software-dev", "3");
    Map<String, WpState> wps = new LinkedHashMap<>();
    wps.put("WP03", WpState.of("done", other, "2026-09-01T12:00:00Z", "E3"));
    wps.put("WP01", WpState.of("done", DEFINITION, "2026-09-01T11:00:00Z", "E1"));
    wps.put("WP02", WpState.of("investigating", DEFINITION, "2026-09-01T10:00:00Z", "E2"));
    wps.put("WP10", WpState.annotationsOnly());
    MissionOverview overview = derive(new StatusSnapshot(wps, 3, "E3", "2026-09-01T12:00:00Z"));

    assertThat(overview.workPackages())
        .containsExactly(
            new WorkPackageState("WP01", "done", DEFINITION, "E1", "2026-09-01T11:00:00Z"),
            new WorkPackageState("WP02", "investigating", DEFINITION, "E2", "2026-09-01T10:00:00Z"),
            new WorkPackageState("WP03", "done", other, "E3", "2026-09-01T12:00:00Z"),
            // annotations only: no applied lane row, so no recorded state
            new WorkPackageState("WP10", null, null, null, null));
    // a count of names, never a classification: done under two definitions shares a key
    assertThat(overview.stateCounts()).containsExactly(Map.entry("done", 2), Map.entry("investigating", 1));
    assertThat(overview.wpTotal()).isEqualTo(4);
    assertThat(overview.lastTransitionEventId()).isEqualTo("E3");
    assertThat(overview.transitionCount()).isEqualTo(3);
  }

  @Test
  void aMissionWithNoWorkPackageSaysSoAndWhyThroughItsLedgerState() {
    StreamCursor cursor = new StreamCursor(12, "a".repeat(64));
    MissionOverview read = OverviewDeriver.derive(PLAIN, snapshot(), cursor);
    assertThat(read.workPackages()).isEmpty();
    assertThat(read.stateCounts()).isEmpty();
    assertThat(read.wpTotal()).isZero();
    assertThat(read.ledger()).isEqualTo(LedgerState.READ);
    assertThat(read.streamCursor()).isEqualTo(cursor);
    for (LedgerState notRead : List.of(LedgerState.UNREADABLE, LedgerState.EVENTS_12)) {
      MissionOverview overview = OverviewDeriver.derive(PLAIN, notRead, null);
      assertThat(overview.ledger()).isEqualTo(notRead);
      // nothing was read: no empty list, zero or start-of-log cursor stands in for the record
      assertThat(overview.workPackages()).isNull();
      assertThat(overview.stateCounts()).isNull();
      assertThat(overview.wpTotal()).isNull();
      assertThat(overview.transitionCount()).isNull();
      assertThat(overview.lastTransitionEventId()).isNull();
      assertThat(overview.streamCursor()).isNull();
      assertThatThrownBy(() -> OverviewDeriver.derive(PLAIN, notRead, OverviewDeriver.view(snapshot(), StreamCursor.start()))).isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> OverviewDeriver.derive(PLAIN, LedgerState.READ, null)).isInstanceOf(IllegalArgumentException.class);
    assertThat(LedgerState.READ.wire()).isEqualTo("read");
    assertThat(LedgerState.UNREADABLE.wire()).isEqualTo("unreadable");
    assertThat(LedgerState.EVENTS_12.wire()).isEqualTo("events_12");
  }

  @Test
  void aStateIsServedWithItsDefinitionOrNeitherIs() {
    assertThatThrownBy(() -> new WorkPackageState("WP01", "planned", null, "E", "t")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new WorkPackageState("WP01", null, DEFINITION, "E", "t")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new WorkPackageState(null, "planned", DEFINITION, "E", "t")).isInstanceOf(NullPointerException.class);
  }

  private static MissionOverview overviewOfLines(LineKind... kinds) {
    List<LedgerLine> lines = new java.util.ArrayList<>();
    for (LineKind kind : kinds) {
      lines.add(new LedgerLine(lines.size() + 1L, "0".repeat(64), 10, kind));
    }
    return derive(new StatusReducer(new AtThenEventId()).reduceLines(lines));
  }

  /** Rows [WP01 none->claimed, annotation of WP09]: two work packages, one with a recorded state. */
  @Test
  void anAnnotationOnlyWorkPackageIsListedWithoutAState() {
    ReferencedEvent claim = new ReferencedEvent("1", "2026-09-01T09:00:00Z", "WP01", null, "claimed", DEFINITION, false, null, Actor.NONE, TransitionDetail.NONE);
    MissionOverview overview = overviewOfLines(new LineKind.Referenced(claim), new LineKind.Annotation("01J00000000000000000000009", "WP09", null, Actor.NONE, Map.of()));
    assertThat(overview.wpTotal()).isEqualTo(2);
    assertThat(overview.workPackages()).extracting(WorkPackageState::wpId, WorkPackageState::state).containsExactly(org.assertj.core.groups.Tuple.tuple("WP01", "claimed"), org.assertj.core.groups.Tuple.tuple("WP09", null));
    assertThat(overview.stateCounts()).containsExactly(Map.entry("claimed", 1));
  }
}
