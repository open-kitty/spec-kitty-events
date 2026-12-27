package org.speckitty.missionstatus.application.query.port.in.dto;

import java.util.List;
import java.util.Objects;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;

/**
 * The changes after an {@code event_id}, in log order, and the internal position after the last line read. {@code reset} is set when the
 * ledger does not hold the {@code event_id} resumed from (Q-6): there are no changes, the position is the ledger's end, and a stream
 * answers with {@code log-truncated}.
 */
public record ChangeBatch(List<Change> changes, StreamCursor cursor, boolean reset) {

  public ChangeBatch {
    changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
    Objects.requireNonNull(cursor, "cursor");
  }

  public ChangeBatch(List<Change> changes, StreamCursor cursor) {
    this(changes, cursor, false);
  }
}
