package org.speckitty.missionstatus.domain.readmodel.overview;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.speckitty.missionstatus.domain.model.CodePoints;
import org.speckitty.missionstatus.domain.model.MissionMeta;
import org.speckitty.missionstatus.domain.model.PyText;
import org.speckitty.missionstatus.domain.model.StatusSnapshot;
import org.speckitty.missionstatus.domain.model.WpState;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;

/**
 * The overview of one Mission from its identity and the reduction of its status log. It serves what the record holds and counts it; it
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

  /** The overview: the identity from {@code meta.json}, and the record members only when the log was read ({@code record} is null otherwise). */
  public static MissionOverview derive(MissionMeta meta, LedgerState ledger, RecordView record) {
    String friendlyName = PyText.isBlank(meta.friendlyName()) ? meta.slug() : PyText.strip(meta.friendlyName());
    return new MissionOverview(
        meta.missionId(),
        meta.missionId().mid8(),
        meta.slug(),
        friendlyName,
        meta.displayNumber(),
        meta.missionType(),
        meta.targetBranch(),
        meta.createdAt(),
        ledger,
        record);
  }

  /** The overview of a Mission whose log was read, from its reduction. */
  public static MissionOverview derive(MissionMeta meta, StatusSnapshot snapshot, StreamCursor streamCursor) {
    return derive(meta, LedgerState.READ, view(snapshot, streamCursor));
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
