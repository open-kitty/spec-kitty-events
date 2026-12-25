package org.speckitty.missionstatus.application.query.port.in;

import java.util.List;
import java.util.Optional;
import org.speckitty.missionstatus.application.query.port.in.dto.ChangeBatch;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused;
import org.speckitty.missionstatus.domain.model.MissionEvent;
import org.speckitty.missionstatus.domain.model.WorkPackageHistory;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionPage;
import org.speckitty.missionstatus.domain.readmodel.overview.WorkPackageState;

/**
 * The inbound seam, and the only one the HTTP adapter depends on. Every operation serves what a Mission's status log records, or a count of
 * it; {@link #subscribe} is the continuous form of {@link #changesSince}. A Mission is named by its id only: the service finds its ledger in
 * the storage it is configured with (spec-kitty-events#418), and no request names a location.
 */
public interface MissionStatusQuery {

  /** A page of Mission overviews in contract order: the Missions whose ledger the storage holds. */
  MissionPage missions(PageRequest request);

  /**
   * The overview of one Mission, the same as its item of {@link #missions} (spec-kitty-events#385). It throws {@link
   * org.speckitty.missionstatus.application.query.port.in.exceptions.MissionHistoryNotFound} for an ill-formed or unknown Mission.
   */
  MissionOverview mission(String missionId);

  /**
   * The latest recorded state of one work package, its entry in the Mission's overview (spec-kitty-events#385). It throws {@link
   * org.speckitty.missionstatus.application.query.port.in.exceptions.WorkPackageHistoryNotFound} for an unknown Mission or a work package
   * the log holds no row of, and {@link MissionStatusUnavailable} when the log cannot be read (an Events 12 log included).
   */
  WorkPackageState workPackage(String missionId, String wpId);

  /** The forwarded rows after a cursor (none for a stream without one), and the cursor to resume from. */
  ChangeBatch changesSince(StreamScope scope, Optional<StreamCursor> cursor);

  /**
   * The history of one work package (spec-kitty-events#380): its lane rows and operational facts in record order, with the anomalies the
   * record reports for it, projected for serving. It throws {@link
   * org.speckitty.missionstatus.application.query.port.in.exceptions.WorkPackageHistoryNotFound} for an unknown Mission or a work package
   * with no row, and {@link MissionStatusUnavailable} when the log cannot be read whole.
   */
  WorkPackageHistory workPackageHistory(String missionId, String wpId);

  /**
   * The Mission-level rows of one Mission's status log (rows that are no work-package lane transition, annotation or operational fact), in
   * the order of the log, as recorded and projected for serving; empty when it has none. It throws {@link
   * org.speckitty.missionstatus.application.query.port.in.exceptions.MissionHistoryNotFound} for an unknown Mission and {@link
   * MissionStatusUnavailable} when the log cannot be read whole.
   */
  List<MissionEvent> missionHistory(String missionId);

  /** A live stream. Every connect-time outcome is decided before it exists: it throws {@link StreamRefused} or {@link MissionStatusUnavailable}. */
  Subscription subscribe(StreamScope scope, Optional<StreamCursor> cursor);
}
