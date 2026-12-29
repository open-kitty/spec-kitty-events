package org.speckitty.missionstatus.domain.readmodel.paging;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.fold.FoldAnomaly;
import org.speckitty.missionstatus.domain.fold.HistoryItem;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * A history page carries the anomalies about the {@code event_id}s it spans (Q-4: anomalies are reported by {@code event_id}): across the
 * pages of one ledger, each anomaly is served once, on the page whose span holds its id, in either order; an anomaly about an id between two
 * served records (a conflicting identity, served as no record) lands on the page that spans it.
 */
class HistoryPageTest {

  private static String id(int n) {
    return "0000000000000000000000000" + n;
  }

  private static HistoryItem item(int n) {
    return new HistoryItem(new StoredLine.Stored(id(n), null, "2026-12-26T10:00:01+00:00", null, Map.of("kind", "transition"),
        ("{\"event_id\":\"" + id(n) + "\"}").getBytes(StandardCharsets.UTF_8)));
  }

  private static FoldAnomaly about(int n) {
    return new FoldAnomaly(FoldAnomaly.Reason.DUPLICATE_EVENT_ID_DISAGREES, id(n), null, null, null, null);
  }

  /** Records 1, 2, 4, 5 and 7 (3 and 6 conflicting identities, served as none), anomalies about 3, 5 and 6. */
  private static final List<HistoryItem> RECORDS = List.of(item(1), item(2), item(4), item(5), item(7));
  private static final List<FoldAnomaly> ANOMALIES = List.of(about(3), about(5), about(6));

  private static List<List<String>> walk(boolean descending, int limit) {
    List<List<String>> pages = new ArrayList<>();
    String after = null;
    do {
      HistoryPage page = HistoryPage.of(RECORDS, item -> true, descending, after, limit, ANOMALIES, anomaly -> true);
      List<String> served = new ArrayList<>(page.items().stream().map(HistoryItem::eventId).toList());
      served.add("|");
      served.addAll(page.anomalies().stream().map(FoldAnomaly::eventId).toList());
      pages.add(served);
      after = page.next();
    } while (after != null);
    return pages;
  }

  @Test
  void ascendingPagesCarryTheAnomaliesTheirSpanHolds() {
    assertThat(walk(false, 2)).containsExactly(
        List.of(id(1), id(2), "|"),
        List.of(id(4), id(5), "|", id(3), id(5)),
        List.of(id(7), "|", id(6)));
  }

  @Test
  void descendingPagesCarryTheAnomaliesTheirSpanHolds() {
    assertThat(walk(true, 2)).containsExactly(
        List.of(id(7), id(5), "|", id(5), id(6)),
        List.of(id(4), id(2), "|", id(3)),
        List.of(id(1), "|"));
  }

  @Test
  void oneWholePageCarriesEveryAnomaly() {
    assertThat(walk(false, 500)).containsExactly(List.of(id(1), id(2), id(4), id(5), id(7), "|", id(3), id(5), id(6)));
  }
}
