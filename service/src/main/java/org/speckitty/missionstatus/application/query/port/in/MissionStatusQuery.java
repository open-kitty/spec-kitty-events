package org.speckitty.missionstatus.application.query.port.in;

import java.util.Optional;
import org.speckitty.missionstatus.application.query.port.in.dto.ChangeBatch;
import org.speckitty.missionstatus.application.query.port.in.dto.MissionDirectory;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused;
import java.util.List;
import org.speckitty.missionstatus.domain.model.MissionEvent;
import org.speckitty.missionstatus.domain.model.WorkPackageHistory;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionPage;

/**
 * The inbound seam, and the only one the HTTP adapter depends on. Every operation serves what a Mission's status log records, or a count of
 * it; {@link #subscribe} is the continuous form of {@link #changesSince}.
 */
public interface MissionStatusQuery {

  /** A page of Mission overviews in contract order. */
  MissionPage missions(PageRequest request);

  /** The forwarded rows after a cursor (none for a stream without one), and the cursor to resume from. */
  ChangeBatch changesSince(StreamScope scope, Optional<StreamCursor> cursor);

  /**
   * The history of one work package (spec-kitty-events#380), read from the status log in the Mission directory the caller names: its lane rows and operational facts in record order, with the anomalies the
   * record reports for it, projected for serving. It throws {@link
   * org.speckitty.missionstatus.application.query.port.in.exceptions.WorkPackageHistoryNotFound} for an unknown Mission or a work package
   * with no row, and {@link MissionStatusUnavailable} when the log cannot be read whole.
   */
  WorkPackageHistory workPackageHistory(String missionId, MissionDirectory directory, String wpId);

  /**
   * The Mission-level rows of one Mission's status log, in the Mission directory the caller names (rows that are no work-package lane transition, annotation or operational fact), in
   * the order of the log, as recorded and projected for serving; empty when it has none. It throws {@link
   * org.speckitty.missionstatus.application.query.port.in.exceptions.MissionHistoryNotFound} for an unknown Mission and {@link
   * MissionStatusUnavailable} when the log cannot be read whole.
   */
  List<MissionEvent> missionHistory(String missionId, MissionDirectory directory);

  /** A live stream. Every connect-time outcome is decided before it exists: it throws {@link StreamRefused} or {@link MissionStatusUnavailable}. */
  Subscription subscribe(StreamScope scope, Optional<StreamCursor> cursor);
}
