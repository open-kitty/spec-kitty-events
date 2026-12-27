package org.speckitty.missionstatus.application.query.port.in;

import java.util.Optional;
import org.speckitty.missionstatus.application.query.port.in.dto.ChangeBatch;
import org.speckitty.missionstatus.application.query.port.in.dto.HistoryRequest;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused;
import org.speckitty.missionstatus.domain.fold.WorkPackageProjection;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionPage;
import org.speckitty.missionstatus.domain.readmodel.paging.HistoryPage;

/**
 * The inbound seam, and the only one the HTTP adapter depends on. Every operation serves what a Mission's ledgers record, as stored, or a
 * projection the one fold gives of them ({@code LedgerFold}, F0 to F14); {@link #subscribe} is the continuous form of {@link #changesSince}. A
 * Mission is named by its id only: the service finds its ledgers in the storage it is configured with (spec-kitty-events#418).
 */
public interface MissionStatusQuery {

  /** A page of Mission overviews in contract order: the Missions whose ledgers the storage holds. */
  MissionPage missions(PageRequest request);

  /**
   * The overview of one Mission, the same as its item of {@link #missions}, with its work packages. It throws {@link
   * org.speckitty.missionstatus.application.query.port.in.exceptions.MissionHistoryNotFound} for an ill-formed or unknown Mission.
   */
  MissionOverview mission(String missionId);

  /**
   * What the record holds for one work package (FR-012). It throws {@link
   * org.speckitty.missionstatus.application.query.port.in.exceptions.WorkPackageHistoryNotFound} for an unknown Mission or a work package
   * the ledger holds no line of, and {@link MissionStatusUnavailable} when the ledger cannot be read or holds a line the fold cannot read.
   */
  WorkPackageProjection workPackage(String missionId, String wpId);

  /**
   * A page of work-package history (FR-021): every line of the work packages {@code request} names (all when it names none), in record
   * order. With {@code wpId} set (the single-work-package route) a work package the ledger holds no line of is not found.
   */
  HistoryPage workPackageHistory(String missionId, String wpId, HistoryRequest request);

  /** A page of the Mission's own ledger (FR-022): its lines of the {@code event_type}s {@code request} names (all when none). */
  HistoryPage missionHistory(String missionId, HistoryRequest request);

  /**
   * The forwarded rows appended after the line holding {@code lastEventId} (none without one), Q-6; every row from the start for the
   * all-zero ULID (Q-7). An {@code event_id} the ledger does not hold gives a {@link ChangeBatch#reset() reset} batch; a text that is no
   * {@code event_id} is refused with {@link StreamRefused}.
   */
  ChangeBatch changesSince(StreamScope scope, Optional<String> lastEventId);

  /**
   * A live stream, resuming after the line holding {@code lastEventId} when one is given (Q-6), from the start for the all-zero ULID (Q-7);
   * an {@code event_id} the ledger does not hold opens it with a {@code log-truncated} reset. Every connect-time refusal is decided before it exists: it throws {@link StreamRefused} or
   * {@link MissionStatusUnavailable}.
   */
  Subscription subscribe(StreamScope scope, Optional<String> lastEventId);
}
