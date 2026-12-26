package org.speckitty.missionstatus.domain.readmodel.overview;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;

/**
 * One Mission overview, member names as the contract's {@code MissionOverview}: the Mission's id, whether its status log could be read, and
 * what the log records ({@link RecordView}). Nothing in it is calculated beyond counting what the record holds (Operator ruling of 25
 * December 2026, "Records + factual views"), and nothing comes from {@code meta.json} (spec-kitty-events#418: the display members it gave,
 * a slug, a friendly name, a number, a type, a target branch and a creation time, left the API pending a storage-domain decision). When the
 * log was not read ({@link LedgerState#UNREADABLE}, {@link LedgerState#EVENTS_12}) the record members are null: nothing was read, so nothing
 * is served in their place. {@code missionPosition} is read from the Mission's own ledger, not the status log (spec-kitty-events#402): the
 * position its last position-moving row records, as written, or null when none does; it is served whatever the status log's state.
 * {@code missionLedger} says whether that ledger was read: when it was not, the position is null because nothing was read, not because
 * nothing is recorded.
 */
public record MissionOverview(
    MissionId missionId, String mid8, LedgerState ledger, RecordView record, MissionLedgerState missionLedger, MissionPosition missionPosition) {

  public MissionOverview {
    Objects.requireNonNull(missionId, "missionId");
    Objects.requireNonNull(ledger, "ledger");
    Objects.requireNonNull(missionLedger, "missionLedger");
    if (missionLedger != MissionLedgerState.READ && missionPosition != null) {
      throw new IllegalArgumentException("a position is served only from a Mission ledger that was read");
    }
    if ((ledger == LedgerState.READ) != (record != null)) {
      throw new IllegalArgumentException("the record members are served exactly when the log was read");
    }
  }

  /** The recorded state of each work package; null when the log was not read. */
  public List<WorkPackageState> workPackages() {
    return record == null ? null : record.workPackages();
  }

  /** The count of the recorded states by name; null when the log was not read. */
  public Map<String, Integer> stateCounts() {
    return record == null ? null : record.stateCounts();
  }

  /** The number of work packages the log records a row of; null when the log was not read. */
  public Integer wpTotal() {
    return record == null ? null : record.wpTotal();
  }

  /** The {@code event_id} of the last lane-transition row in fold order; null when there is none or the log was not read. */
  public String lastTransitionEventId() {
    return record == null ? null : record.lastTransitionEventId();
  }

  /** The number of distinct lane-transition rows; null when the log was not read. */
  public Integer transitionCount() {
    return record == null ? null : record.transitionCount();
  }

  /** The position at the end of the log; null when the log was not read. */
  public StreamCursor streamCursor() {
    return record == null ? null : record.streamCursor();
  }
}
