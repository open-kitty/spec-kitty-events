package org.speckitty.missionstatus.application.query.stream;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.application.query.port.in.dto.Change;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.InMemoryMissionEventSource;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * A resume after an {@code event_id} that several lines hold (JCS-equal duplicates) continues after the last of them, whether the position
 * is read from a kept point or found by scanning the ledger (Q-6): the two paths serve the same rows.
 */
class ResumeTest {

  private static final String AT = "2026-09-01T10:00:00+00:00";

  private static List<String> ids(Resume.Result result) {
    return result.changes().stream().map(Change::stored).map(stored -> stored.eventId()).toList();
  }

  @Test
  void aCopyOfTheResumedLineAppendedAfterThePointWasKeptIsPassedOverAsTheScanPassesItOver() {
    String first = Rows.status(Rows.id(1), AT, "WP01", null, "claimed");
    InMemoryMissionEventSource source = InMemoryMissionEventSource.from(
        FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, AT, first + Rows.status(Rows.id(2), AT, "WP01", "claimed", "in_progress"))));
    MissionRef ref = new MissionRef(Rows.ALPHA_ID);
    MissionId id = new MissionId(Rows.ALPHA_ID);
    ResumePoints kept = new ResumePoints();

    assertThat(ids(Resume.from(source, ref, id, Rows.id(1), kept))).containsExactly(Rows.id(2));
    assertThat(kept.find(ref, Rows.id(1))).isPresent();

    source.appendLedger("alpha", first + Rows.status(Rows.id(3), AT, "WP01", "in_progress", "for_review"));

    Resume.Result fromThePoint = Resume.from(source, ref, id, Rows.id(1), kept);
    Resume.Result byScanning = Resume.from(source, ref, id, Rows.id(1), new ResumePoints());
    assertThat(ids(byScanning)).containsExactly(Rows.id(3));
    assertThat(ids(fromThePoint)).isEqualTo(ids(byScanning));
    assertThat(fromThePoint.end()).isEqualTo(byScanning.end());
  }
}
