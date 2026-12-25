package org.speckitty.missionstatus.domain.readmodel.paging;

import java.util.ArrayList;
import java.util.List;
import org.speckitty.missionstatus.domain.model.CodePoints;
import org.speckitty.missionstatus.domain.readmodel.cursor.InvalidPageCursor;
import org.speckitty.missionstatus.domain.readmodel.cursor.PageCursor;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionPage;

/** Paging over one enumeration of overviews; {@code missionCount} comes from the same list as the items. */
public final class Pager {

  private Pager() {}

  /**
   * @param requestedSize the requested page size, or null
   * @param pageCursor the incoming cursor, or null for the first page (an empty string is a forged cursor)
   * @throws InvalidPageCursor when the cursor is malformed
   */
  public static MissionPage page(List<MissionOverview> listing, Integer requestedSize, String pageCursor) {
    List<MissionOverview> sorted = new ArrayList<>(listing);
    sorted.sort(MissionOrder.COMPARATOR);
    int size = PageSize.resolve(requestedSize);
    int start = pageCursor == null ? 0 : positionAfter(sorted, PageCursor.decode(pageCursor));
    int end = Math.min(start + size, sorted.size());
    List<MissionOverview> items = List.copyOf(sorted.subList(start, end));
    String next = end < sorted.size() ? PageCursor.encode(items.getLast().missionId().value()) : null;
    return new MissionPage(items, next, sorted.size(), size);
  }

  /** The first position after the cursor's id in the order (descending): the first Mission whose id sorts below it. */
  private static int positionAfter(List<MissionOverview> sorted, PageCursor cursor) {
    for (int i = 0; i < sorted.size(); i++) {
      if (CodePoints.compare(sorted.get(i).missionId().value(), cursor.missionId()) < 0) {
        return i;
      }
    }
    return sorted.size();
  }
}
