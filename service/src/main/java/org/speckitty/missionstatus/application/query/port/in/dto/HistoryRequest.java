package org.speckitty.missionstatus.application.query.port.in.dto;

import java.util.List;

/**
 * A page of history (FR-021, FR-022): the filter (work package ids, or Mission-level {@code event_type}s; empty: all), whether the page runs
 * in reverse record order, the cursor of the previous page (null: the first page) and the requested size (null for the default; clamped,
 * never refused).
 */
public record HistoryRequest(List<String> filter, boolean descending, String after, Integer limit) {

  public HistoryRequest {
    filter = filter == null ? List.of() : List.copyOf(filter);
  }
}
