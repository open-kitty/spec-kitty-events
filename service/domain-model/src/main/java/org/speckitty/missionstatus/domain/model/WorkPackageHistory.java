package org.speckitty.missionstatus.domain.model;

import java.util.List;
import java.util.Objects;

/**
 * The history of one work package (spec-kitty-events#380): the lane transitions and operational facts the record keeps for it, in
 * {@code (at, event_id)} order (a transition before a fact of the same key), and the anomalies reported for it, in the package's order.
 * Empty when the log holds no row of the work package: no lane row, no fact and no fact row reported unread (a {@code fact_type} this
 * reader does not know). A work package whose only rows are such facts has no record and its reports.
 */
public record WorkPackageHistory(List<HistoryRecord> records, List<HistoryAnomaly> anomalies) {

  public WorkPackageHistory {
    records = List.copyOf(Objects.requireNonNull(records, "records"));
    anomalies = List.copyOf(Objects.requireNonNull(anomalies, "anomalies"));
  }

  public boolean isEmpty() {
    return records.isEmpty() && anomalies.isEmpty();
  }
}
