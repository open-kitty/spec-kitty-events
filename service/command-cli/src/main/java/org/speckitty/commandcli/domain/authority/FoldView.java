package org.speckitty.commandcli.domain.authority;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.speckitty.missionstatus.domain.fold.FoldedLedger;
import org.speckitty.missionstatus.domain.fold.WorkPackageProjection;

/**
 * What the write service's continuity reads of a folded work-package ledger ({@code LedgerFold}, FR-010): the state held per work package,
 * and the {@code event_id}s shared by lines that are not JCS-equal (conflicting identities, FR-016), none of which folded.
 */
public record FoldView(Map<String, WpWriteState> all, Set<String> conflicts) {
  public FoldView {
    all = Map.copyOf(all);
    conflicts = Set.copyOf(conflicts);
  }

  /** The view of the ledger the one fold folded: the write service's continuity sees exactly what the read projections serve. */
  public static FoldView of(FoldedLedger ledger) {
    Map<String, WpWriteState> states = new HashMap<>();
    for (WorkPackageProjection wp : ledger.workPackages()) {
      if (wp.state() != null) states.put(wp.wpId(), new WpWriteState(wp.state()));
    }
    return new FoldView(states, Set.copyOf(ledger.conflicts()));
  }

  /** What the record holds for {@code wpId}; {@link WpWriteState#none()} when no transition of it applied. */
  public WpWriteState of(String wpId) {
    return all.getOrDefault(wpId, WpWriteState.none());
  }

  /** The view after a new transition of {@code wpId} to {@code toLane} applied: it has the greatest event_id, so it folds last. */
  public FoldView after(String wpId, String toLane) {
    Map<String, WpWriteState> next = new HashMap<>(all);
    next.put(wpId, new WpWriteState(toLane));
    return new FoldView(next, conflicts);
  }
}
