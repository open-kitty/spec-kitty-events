package org.speckitty.missionstatus.domain.readmodel.overview;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.speckitty.missionstatus.domain.model.CodePoints;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import org.speckitty.missionstatus.domain.model.StatusSnapshot;
import org.speckitty.missionstatus.domain.model.WpState;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;

/**
 * The overview of one Mission from its id and the reduction of its status log. It serves what the record holds and counts it; it
 * derives no lifecycle status, progress, lane count, blockage or next action (Operator rulings of 25 December 2026: "a simple ledger, no
 * additional state logic or calculated states", "only serve what can be shown from the events itself"). Interpreting a Mission's work
 * packages under their lifecycle is Core's.
 */
public final class OverviewDeriver {

  private OverviewDeriver() {}

  /** What a read log records, as the overview serves it: from the reduction and the cursor of the terminated prefix it describes. */
  public static RecordView view(StatusSnapshot snapshot, StreamCursor streamCursor) {
    return new RecordView(
        workPackages(snapshot.workPackages()), snapshot.stateCounts(), snapshot.workPackages().size(), snapshot.lastEventId(), snapshot.eventCount(), streamCursor);
  }

  /** The overview: the Mission's id, and the record members only when the log was read ({@code record} is null otherwise). */
  public static MissionOverview derive(MissionId missionId, LedgerState ledger, RecordView record) {
    return derive(missionId, ledger, record, MissionLedgerState.READ, null);
  }

  /**
   * The overview with the position the Mission's own ledger records (spec-kitty-events#402; null: none, or the ledger was not read, as
   * {@code missionLedger} says), taken as written from its last position-moving row: no fold of any other kind, and nothing of the work
   * packages.
   */
  public static MissionOverview derive(
      MissionId missionId, LedgerState ledger, RecordView record, MissionLedgerState missionLedger, MissionPosition missionPosition) {
    return new MissionOverview(missionId, missionId.mid8(), ledger, record, missionLedger, missionPosition);
  }

  /** The overview of a Mission whose log was read, from its reduction. */
  public static MissionOverview derive(MissionId missionId, StatusSnapshot snapshot, StreamCursor streamCursor) {
    return derive(missionId, LedgerState.READ, view(snapshot, streamCursor));
  }

  /** One entry per work package the record holds, in code-point order of the work package id. */
  static List<WorkPackageState> workPackages(Map<String, WpState> states) {
    List<WorkPackageState> out = new ArrayList<>();
    states.forEach((wpId, state) -> out.add(of(wpId, state)));
    out.sort((left, right) -> CodePoints.compare(left.wpId(), right.wpId()));
    return out;
  }

  private static WorkPackageState of(String wpId, WpState state) {
    return new WorkPackageState(wpId, state.state(), state.definition(), state.lastEventId(), state.lastTransitionAt());
  }
}
