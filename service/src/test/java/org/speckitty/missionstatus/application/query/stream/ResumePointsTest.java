package org.speckitty.missionstatus.application.query.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;

/** The positions kept by event_id (Q-6) are bounded, by Mission, and the least recently used go first. */
class ResumePointsTest {

  private static final MissionRef ALPHA = new MissionRef("alpha");
  private static final MissionRef BETA = new MissionRef("beta");

  private static StreamCursor at(long offset) {
    return new StreamCursor(offset, StreamCursor.start().invariant());
  }

  @Test
  void aPositionIsFoundByMissionAndEventIdAndALaterLineHoldingTheIdReplacesIt() {
    ResumePoints points = new ResumePoints();
    points.record(ALPHA, "A", at(10));
    points.record(ALPHA, "A", at(30));

    assertThat(points.find(ALPHA, "A")).contains(at(30));
    assertThat(points.find(BETA, "A")).as("an id of another Mission's ledger").isEmpty();
  }

  @Test
  void theCapacityIsABoundAndTheLeastRecentlyUsedPositionGoesFirst() {
    ResumePoints points = new ResumePoints(2);
    points.record(ALPHA, "A", at(1));
    points.record(ALPHA, "B", at(2));
    assertThat(points.find(ALPHA, "A")).isPresent();
    points.record(ALPHA, "C", at(3));

    assertThat(points.size()).isEqualTo(2);
    assertThat(points.find(ALPHA, "B")).as("the least recently used").isEmpty();
    assertThat(points.find(ALPHA, "A")).isPresent();
    assertThatThrownBy(() -> new ResumePoints(0)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aMissionsPositionsAreForgottenWithItsTruncationOrWhenItLeavesTheListing() {
    ResumePoints points = new ResumePoints();
    points.record(ALPHA, "A", at(1));
    points.record(BETA, "B", at(2));

    points.forget(ALPHA);
    assertThat(points.find(ALPHA, "A")).isEmpty();
    assertThat(points.find(BETA, "B")).isPresent();
    points.retainOnly(Set.of(ALPHA));
    assertThat(points.size()).isZero();
  }
}
