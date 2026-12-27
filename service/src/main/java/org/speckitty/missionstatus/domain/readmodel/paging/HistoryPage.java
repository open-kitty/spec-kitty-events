package org.speckitty.missionstatus.domain.readmodel.paging;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.speckitty.missionstatus.domain.fold.FoldAnomaly;
import org.speckitty.missionstatus.domain.fold.HistoryItem;
import org.speckitty.missionstatus.domain.readmodel.cursor.HistoryCursor;

/**
 * One page of history (FR-021, FR-022): items in the request's order (record order, {@code event_id} then {@code seq}, or its reverse), the
 * number of terminated lines of the ledger, the anomalies naming a {@code seq} of the page, and the cursor of the next page (null at the
 * end). Every item is served exactly once across the pages of one ledger, whatever the boundaries (SC-011).
 */
public record HistoryPage(List<HistoryItem> items, long lastSeq, List<FoldAnomaly> anomalies, String next) {

  /** The largest page; a requested size outside 1 to this is clamped. */
  public static final int MAX_LIMIT = 500;

  /** The page size when none is requested. */
  public static final int DEFAULT_LIMIT = 100;

  public HistoryPage {
    items = List.copyOf(items);
    anomalies = List.copyOf(anomalies);
  }

  /**
   * The page of {@code all} (in record order) that {@code filter} keeps, after {@code after} (null: from the start) in the request's order.
   *
   * @throws org.speckitty.missionstatus.domain.readmodel.cursor.InvalidHistoryCursor a cursor this service did not issue
   */
  public static HistoryPage of(List<HistoryItem> all, Predicate<HistoryItem> filter, boolean descending, String after, Integer limit,
      long lastSeq, List<FoldAnomaly> anomalies) {
    HistoryCursor cursor = after == null ? null : HistoryCursor.decode(after);
    int size = limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(MAX_LIMIT, limit));
    List<HistoryItem> ordered = new ArrayList<>(all.stream().filter(filter).toList());
    if (descending) ordered.sort(Comparator.comparing((HistoryItem item) -> item, HistoryItem::compare).reversed());
    List<HistoryItem> page = new ArrayList<>();
    boolean more = false;
    for (HistoryItem item : ordered) {
      if (cursor != null && (descending ? cursor.compareTo(item) >= 0 : cursor.compareTo(item) <= 0)) continue;
      if (page.size() == size) {
        more = true;
        break;
      }
      page.add(item);
    }
    Set<Long> seqs = new HashSet<>();
    page.forEach(item -> seqs.add(item.seq()));
    List<FoldAnomaly> about = anomalies.stream().filter(anomaly -> anomaly.seqs().stream().anyMatch(seqs::contains)).toList();
    String next = more ? HistoryCursor.of(page.getLast()).encode() : null;
    return new HistoryPage(page, lastSeq, about, next);
  }
}
