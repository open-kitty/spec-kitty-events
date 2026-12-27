package org.speckitty.missionstatus.domain.readmodel.paging;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import org.speckitty.missionstatus.domain.fold.FoldAnomaly;
import org.speckitty.missionstatus.domain.fold.HistoryItem;
import org.speckitty.missionstatus.domain.readmodel.cursor.HistoryCursor;

/**
 * One page of history (FR-021, FR-022): records in the request's order ({@code event_id}, or its reverse), the anomalies about the
 * {@code event_id}s the page spans, and the cursor of the next page (null at the end). A record is one {@code event_id} (JCS-equal duplicates
 * once, a conflicting identity none, Q-4), so every record is served exactly once across the pages of one ledger, whatever the boundaries
 * (SC-011).
 */
public record HistoryPage(List<HistoryItem> items, List<FoldAnomaly> anomalies, String next) {

  /** The largest page; a requested size outside 1 to this is clamped. */
  public static final int MAX_LIMIT = 500;

  /** The page size when none is requested. */
  public static final int DEFAULT_LIMIT = 100;

  public HistoryPage {
    items = List.copyOf(items);
    anomalies = List.copyOf(anomalies);
  }

  /**
   * The page of {@code all} (in record order) that {@code filter} keeps, after {@code after} (null: from the start) in the request's order,
   * with the anomalies {@code about} keeps whose {@code event_id} lies in the span the page covers (from the cursor to its last record, or to
   * the end of the ledger on the last page).
   *
   * @throws org.speckitty.missionstatus.domain.readmodel.cursor.InvalidHistoryCursor a cursor this service did not issue
   */
  public static HistoryPage of(List<HistoryItem> all, Predicate<HistoryItem> filter, boolean descending, String after, Integer limit,
      List<FoldAnomaly> anomalies, Predicate<FoldAnomaly> about) {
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
    String from = cursor == null ? null : cursor.eventId();
    String to = more ? page.getLast().eventId() : null;
    List<FoldAnomaly> spanned = anomalies.stream().filter(about).filter(anomaly -> within(anomaly.eventId(), from, to, descending)).toList();
    String next = more ? HistoryCursor.of(page.getLast()).encode() : null;
    return new HistoryPage(page, spanned, next);
  }

  /** Whether {@code id} lies after {@code from} (exclusive) and up to {@code to} (inclusive) in the request's order; null is open. */
  private static boolean within(String id, String from, String to, boolean descending) {
    int sign = descending ? -1 : 1;
    return (from == null || sign * id.compareTo(from) > 0) && (to == null || sign * id.compareTo(to) <= 0);
  }
}
