package org.speckitty.missionstatus.domain.readmodel.overview;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.speckitty.missionstatus.domain.fold.FoldedLedger;
import org.speckitty.missionstatus.domain.fold.WorkPackageProjection;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.model.MissionPosition;

/**
 * One Mission overview (F14, FR-013): the Mission's id, whether each of its ledgers was read, the one fold of its work-package ledger
 * ({@code ledgerFold}, null unless {@code ledger} is {@link LedgerState#READ}) with {@code streamCursor}, the {@code event_id} of its last
 * stored line (the point a client resumes the event stream from, Q-6), the all-zero ULID when it holds none (Q-7), null when it was not
 * read, and the position
 * and conflicting identities of its own ledger (null unless {@code missionLedger} is {@link MissionLedgerState#READ}), and, for a ledger
 * that is unparseable, how many unparseable lines it holds (F0, Q-4: a read reports their count, never their position). Nothing in it is
 * judged and nothing comes from {@code meta.json}.
 */
public record MissionOverview(
    MissionId missionId,
    LedgerState ledger,
    FoldedLedger ledgerFold,
    String streamCursor,
    MissionLedgerState missionLedger,
    MissionPosition missionPosition,
    List<String> missionPositionConflicts,
    Long unparseableLines,
    Long missionLedgerUnparseableLines) {

  public MissionOverview {
    Objects.requireNonNull(missionId, "missionId");
    Objects.requireNonNull(ledger, "ledger");
    Objects.requireNonNull(missionLedger, "missionLedger");
    if ((ledger == LedgerState.READ) != (ledgerFold != null) || ((ledgerFold == null) != (streamCursor == null))) {
      throw new IllegalArgumentException("the ledger's members are served exactly when it was read");
    }
    if ((missionLedger == MissionLedgerState.READ) != (missionPositionConflicts != null)
        || (missionLedger != MissionLedgerState.READ && missionPosition != null)) {
      throw new IllegalArgumentException("the Mission ledger's members are served exactly when it was read");
    }
    if ((ledger != LedgerState.UNPARSEABLE && unparseableLines != null)
        || (missionLedger != MissionLedgerState.UNPARSEABLE && missionLedgerUnparseableLines != null)) {
      throw new IllegalArgumentException("a count of unparseable lines is served for an unparseable ledger only");
    }
    missionPositionConflicts = missionPositionConflicts == null ? null : List.copyOf(missionPositionConflicts);
  }

  /** An overview without the counts of unparseable lines (none of its ledgers is unparseable, or they were not counted). */
  public MissionOverview(MissionId missionId, LedgerState ledger, FoldedLedger ledgerFold, String streamCursor, MissionLedgerState missionLedger,
      MissionPosition missionPosition, List<String> missionPositionConflicts) {
    this(missionId, ledger, ledgerFold, streamCursor, missionLedger, missionPosition, missionPositionConflicts, null, null);
  }

  public String mid8() {
    return missionId.mid8();
  }

  /** What the record holds for each work package (F4 to F11), by id in code-point order; null when the ledger was not read. */
  public List<WorkPackageProjection> workPackages() {
    return ledgerFold == null ? null : ledgerFold.workPackages();
  }

  /** The number of work packages holding each state (F14); null when the ledger was not read. */
  public Map<String, Integer> stateCounts() {
    return ledgerFold == null ? null : ledgerFold.stateCounts();
  }

  /** The number of work packages the ledger holds a line of; null when the ledger was not read. */
  public Integer wpTotal() {
    return ledgerFold == null ? null : ledgerFold.wpTotal();
  }

  /** The number of distinct transition {@code event_id}s, applied or not (F14); null when the ledger was not read. */
  public Integer transitionCount() {
    return ledgerFold == null ? null : ledgerFold.transitionCount();
  }

  /** The {@code event_id} of the applied transition latest in record order; null when none, or when the ledger was not read. */
  public String lastTransitionEventId() {
    return ledgerFold == null || ledgerFold.lastTransition() == null ? null : ledgerFold.lastTransition().eventId();
  }
}
