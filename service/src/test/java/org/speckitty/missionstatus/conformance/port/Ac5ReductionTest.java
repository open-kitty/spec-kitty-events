package org.speckitty.missionstatus.conformance.port;

import org.speckitty.missionstatus.testsupport.Directories;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.Arrays;
import java.util.Map;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.domain.readmodel.overview.WorkPackageState;
import org.speckitty.missionstatus.domain.model.MissionEvent;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.PortLevelTest;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * AC-5a and AC-5c: the two interleaved Missions reduce, through the inbound port only, to the states and counts the package's
 * {@code diary.reduce} gives for the same rows (derived by hand from its rules: canonical-minimum dedup, {@code (at, event_id)} text order,
 * record-level continuity); a sort by parsed instant, a file-order dedup or an event-id-first sort each change at least one of them.
 */
public class Ac5ReductionTest {

  private static MissionOverview overview(MissionStatusQuery query, String slug) {
    return query.missions(new PageRequest(null, null)).items().stream().filter(item -> item.slug().equals(slug)).findFirst().orElseThrow();
  }

  private static Map<String, Integer> states(MissionOverview overview) {
    return overview.stateCounts();
  }

  @PortLevelTest("AC-5a/alpha-sort-and-dedup")
  public void alphaReducesToTheOracleLanesAndCounts() {
    MissionOverview alpha = overview(PortFixtures.open(PortFixtures.interleavedPair()), "interleaved-alpha");

    // WP01: file order says blocked, (at, event_id) order says claimed (the blocked row then no longer continues the state in force). WP05: the duplicated event id keeps its canonical-minimum row (claimed at 11:00, the earlier at).
    assertThat(alpha.wpTotal()).isEqualTo(5);
    assertThat(states(alpha)).containsExactly(Map.entry("claimed", 5));
    assertThat(alpha.transitionCount()).as("distinct event ids").isEqualTo(6);
    // The last event in (at-text, event_id) order is the +02:00 row, not the latest instant.
    assertThat(alpha.lastTransitionEventId()).isEqualTo(Rows.id(9));
    // each work package's at is served as written: the .123456 row and the +02:00 row keep their own text
    assertThat(alpha.workPackages()).extracting(WorkPackageState::lastTransitionAt).contains("2026-09-01T11:00:00.123456Z");
    // The cursor over the same bytes: the log's length and the SHA-256 of its last line.
    assertThat(alpha.streamCursor().offset()).isEqualTo(2325);
    assertThat(alpha.streamCursor().invariant()).isEqualTo("76bdeb69125c90037ae30fb831649badfaff9bedc3fb0d17c6ca68945603a350");
  }

  @PortLevelTest("AC-5a/beta-at-before-event-id")
  public void betaOrdersByAtBeforeEventId() {
    MissionOverview beta = overview(PortFixtures.open(PortFixtures.interleavedPair()), "interleaved-beta");

    // WP01 ends in for_review (the latest at) although an event with a larger id sorts earlier; WP02 ends in in_progress.
    assertThat(beta.wpTotal()).isEqualTo(2);
    assertThat(states(beta)).containsExactly(Map.entry("for_review", 1), Map.entry("in_progress", 1));
    assertThat(beta.workPackages()).extracting(WorkPackageState::wpId, WorkPackageState::state).containsExactly(tuple("WP01", "for_review"), tuple("WP02", "in_progress"));
    assertThat(beta.transitionCount()).isEqualTo(6);
    assertThat(beta.lastTransitionEventId()).isEqualTo(Rows.id(26));
    assertThat(beta.streamCursor().offset()).isEqualTo(2004);
    assertThat(beta.streamCursor().invariant()).isEqualTo("13c2b21da8e5ed1c04c66318a2cc7ee9774d29ee842a86cd1ec0174a354f5d4f");
  }

  @PortLevelTest("AC-5a/mission-level-rows")
  public void theMissionLevelRowsAreServedInLogOrderAsRecorded() {
    String ledger =
        Rows.lifecycle(Rows.id(31), "PlanCompleted", "2026-09-01T10:05:00Z")
            + Rows.status(Rows.id(1), "2026-09-01T10:00:00Z", "WP01", "planned", "claimed")
            + Rows.unknownType(Rows.id(32))
            + Rows.lifecycle(Rows.id(30), "MissionCreated", "2026-09-01T09:00:00Z");
    MissionStatusQuery query = PortFixtures.open(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, ledger)));

    // file order, every type (no list of forwarded types), nothing sorted by time or deduplicated; the lane row is not one of them
    assertThat(query.missionHistory(Rows.ALPHA_ID, Directories.of(Rows.ALPHA_ID))).extracting(MissionEvent::eventId).containsExactly(Rows.id(31), Rows.id(32), Rows.id(30));
    assertThat(query.missionHistory(Rows.ALPHA_ID, Directories.of(Rows.ALPHA_ID)).getFirst().eventType()).isEqualTo("PlanCompleted");
    assertThat(query.missionHistory(Rows.ALPHA_ID, Directories.of(Rows.ALPHA_ID)).getFirst().row()).containsEntry("event_type", "PlanCompleted");
    // and the overview counts the lane row only
    assertThat(overview(query, "alpha").transitionCount()).isEqualTo(1);
  }

  @PortLevelTest("AC-5c")
  public void theReductionNeedsNoSpringContext() {
    MissionStatusQuery query = PortFixtures.open(PortFixtures.interleavedPair());

    // The reduction runs here with no Spring context: neither this class nor the service behind the port carries a Spring annotation.
    assertThat(overview(query, "interleaved-alpha").transitionCount()).isEqualTo(6);
    for (Class<?> type : new Class<?>[] {Ac5ReductionTest.class, query.getClass()}) {
      assertThat(Arrays.stream(type.getAnnotations()).map(annotation -> annotation.annotationType().getName()))
          .as("annotations of %s", type.getSimpleName())
          .noneMatch(name -> name.startsWith("org.springframework"));
    }
  }
}
