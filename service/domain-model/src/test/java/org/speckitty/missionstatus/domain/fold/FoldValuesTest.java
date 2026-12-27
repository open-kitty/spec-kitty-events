package org.speckitty.missionstatus.domain.fold;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.speckitty.missionstatus.domain.fold.Rows.id;
import static org.speckitty.missionstatus.domain.fold.Rows.raw;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/** The guarantees the fold's values carry beyond the rules LedgerFoldTest exercises. */
class FoldValuesTest {

  @Test
  void twoStoredRowsAreEqualExactlyWhenTheirJcsFormsAre() {
    // F2's equality: the same members in another order and spacing are one row; another value is another row
    StoredLine first = raw("{\"event_id\":\"" + id(1) + "\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{\"b\":1,\"a\":\"x\"}}");
    StoredLine reordered = raw("{ \"row\": {\"a\": \"x\", \"b\": 1}, \"sent_at\": \"2026-12-26T10:00:01+00:00\", \"event_id\": \"" + id(1) + "\" }");
    StoredLine other = raw("{\"event_id\":\"" + id(1) + "\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{\"a\":\"y\",\"b\":1}}");

    assertThat(first).isEqualTo(reordered).hasSameHashCodeAs(reordered).isNotEqualTo(other).isNotEqualTo(new StoredLine.Blank());
    assertThat(first.toString()).as("its JCS form").contains("{\"event_id\":\"" + id(1) + "\",\"row\":{\"a\":\"x\",\"b\":1},\"sent_at\":\"2026-12-26T10:00:01+00:00\"}");
  }

  @Test
  void aLineNamesTheMissionItsStoredRowNamesAndNoneOtherwise() {
    StoredLine named = raw("{\"event_id\":\"" + id(1) + "\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{\"mission_id\":\"" + Rows.MISSION + "\"}}");
    StoredLine unnamed = raw("{\"event_id\":\"" + id(1) + "\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{\"mission_id\":7}}");

    assertThat(new LedgerLine(1, "d", 1, named).missionId()).isEqualTo(Rows.MISSION);
    assertThat(new LedgerLine(1, "d", 1, unnamed).missionId()).isNull();
    assertThat(new LedgerLine(1, "d", 1, new StoredLine.Unparseable("x")).missionId()).isNull();
  }

  @Test
  void aStateIsHeldWithTheTransitionThatEnteredItOrNotAtAll() {
    assertThatThrownBy(() -> new WorkPackageProjection("WP01", "planned", null, null, 0, null, Map.of(), Map.of(), null, 0, 0, List.of()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(new WorkPackageProjection("WP01", null, null, null, 0, null, Map.of(), Map.of(), null, 0, 0, List.of()).state()).isNull();
  }

  @Test
  void anAnomalyNamesItsReasonAndTheRowsItIsAbout() {
    assertThatThrownBy(() -> new FoldAnomaly(FoldAnomaly.Reason.DISCONTINUOUS, null, "WP01", null, null, null)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new FoldAnomaly(null, id(1), "WP01", null, null, null)).isInstanceOf(NullPointerException.class);
  }
}
