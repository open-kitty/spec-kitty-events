package org.speckitty.missionstatus.domain.readmodel.overview;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;

/**
 * What a Mission overview serves from its status log, when the log was read ({@link LedgerState#READ}): the recorded state of each work
 * package, the count of those states by name, the number of work packages, the last lane-transition row and the number of distinct ones,
 * and the position of the log's end. It depends on the log alone, so it is derived, projected and kept once per state of the log; a log that
 * was not read has none, and the overview serves these members as null rather than as an empty record.
 */
public record RecordView(
    List<WorkPackageState> workPackages, Map<String, Integer> stateCounts, int wpTotal, String lastTransitionEventId, int transitionCount, StreamCursor streamCursor) {

  public RecordView {
    workPackages = List.copyOf(workPackages);
    // the order of the names is the contract's (code points): keep it
    stateCounts = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(stateCounts));
    Objects.requireNonNull(streamCursor, "streamCursor");
  }
}
