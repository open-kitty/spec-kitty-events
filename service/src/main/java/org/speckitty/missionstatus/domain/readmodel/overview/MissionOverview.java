package org.speckitty.missionstatus.domain.readmodel.overview;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;

/**
 * One Mission overview, member names as the contract's {@code MissionOverview}: the Mission's identity as created, whether its status log
 * could be read, and what the log records ({@link RecordView}). Nothing in it is calculated beyond counting what the record holds (Operator
 * ruling of 25 December 2026, "Records + factual views"). When the log was not read ({@link LedgerState#UNREADABLE},
 * {@link LedgerState#EVENTS_12}) the record members are null: nothing was read, so nothing is served in their place (no empty list, no zero
 * count, no cursor at the start of an empty log). Human text ({@code friendlyName}) is NOT yet projected: redaction is the projection
 * component's job.
 */
public record MissionOverview(
    MissionId missionId,
    String mid8,
    String slug,
    String friendlyName,
    Integer displayNumber,
    String missionType,
    String targetBranch,
    String createdAt,
    LedgerState ledger,
    RecordView record) {

  public MissionOverview {
    Objects.requireNonNull(ledger, "ledger");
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
