package org.speckitty.missionstatus.domain.fold;

import java.util.Map;
import java.util.Objects;

/** F6: the {@code review_result} of the latest applied transition that carried one, as written, with that transition's provenance. */
public record RecordedReviewResult(Map<String, Object> value, String eventId, long seq, String at) {

  public RecordedReviewResult {
    Objects.requireNonNull(value, "value");
    Objects.requireNonNull(eventId, "eventId");
  }
}
