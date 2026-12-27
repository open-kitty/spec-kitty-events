package org.speckitty.missionstatus.domain.fold;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A work-package ledger folded (F1 to F14): every history item in record order ({@code event_id}, then {@code seq}), each work package's
 * projection in code-point order of its id, every anomaly in record order, and the Mission aggregates (F14): {@code stateCounts} (by state
 * name as written, code-point order), {@code transitionCount} (distinct transition {@code event_id}s, applied or not), the applied
 * transition latest in record order, {@code lastSeq} (the number of terminated lines) and every conflicting {@code event_id} (FR-016).
 */
public record FoldedLedger(
    List<HistoryItem> items,
    List<WorkPackageProjection> workPackages,
    List<FoldAnomaly> anomalies,
    Map<String, Integer> stateCounts,
    int transitionCount,
    LastTransition lastTransition,
    long lastSeq,
    List<String> conflicts) {

  public FoldedLedger {
    items = List.copyOf(items);
    workPackages = List.copyOf(workPackages);
    anomalies = List.copyOf(anomalies);
    stateCounts = Collections.unmodifiableMap(new LinkedHashMap<>(stateCounts));
    conflicts = List.copyOf(conflicts);
  }

  /** The projection of one work package; empty when the ledger holds no line of it. */
  public Optional<WorkPackageProjection> workPackage(String wpId) {
    return workPackages.stream().filter(wp -> wp.wpId().equals(wpId)).findFirst();
  }

  /**
   * The same projections without the history items: what a cache keeps, so a cached ledger does not hold every stored row it was folded
   * from. History is served from a fold of a fresh read.
   */
  public FoldedLedger withoutItems() {
    return new FoldedLedger(List.of(), workPackages, anomalies, stateCounts, transitionCount, lastTransition, lastSeq, conflicts);
  }

  /** The number of work packages the ledger holds a line of. */
  public int wpTotal() {
    return workPackages.size();
  }
}
