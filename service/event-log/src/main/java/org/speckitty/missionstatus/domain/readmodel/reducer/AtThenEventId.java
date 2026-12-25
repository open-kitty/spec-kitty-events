package org.speckitty.missionstatus.domain.readmodel.reducer;

import org.speckitty.missionstatus.domain.model.CodePoints;
import org.speckitty.missionstatus.domain.model.ReferencedEvent;

/**
 * The production ordering, the package's {@code diary._record_key}: {@code (at, event_id)}, each compared as TEXT by Unicode code point,
 * the way Python's {@code sorted} key does. {@code at} is never parsed.
 */
public final class AtThenEventId implements EventOrdering {

  @Override
  public int compare(ReferencedEvent left, ReferencedEvent right) {
    int byAt = CodePoints.compare(left.at(), right.at());
    return byAt != 0 ? byAt : CodePoints.compare(left.eventId(), right.eventId());
  }
}
