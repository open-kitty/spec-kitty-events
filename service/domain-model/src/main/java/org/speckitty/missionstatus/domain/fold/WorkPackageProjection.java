package org.speckitty.missionstatus.domain.fold;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What the fold holds for one work package (F4 to F11), served as {@code WorkPackageState}: the state its last applied transition entered
 * (null: none applied) with that transition's {@code definition} and members ({@link LastTransition}), {@code forceCount}, the recorded
 * {@code reviewResult}, the claim and binding slots from annotations only ({@code slots}, keyed by the delta member names, F7, FR-038),
 * {@code subtasks} (F8), {@code review} (F9), the number of its facts that fold (F11), the number of anomalies about its lines, and the
 * {@code event_id}s of the conflicting identities among its lines (FR-016), none of which folded.
 */
public record WorkPackageProjection(
    String wpId,
    String state,
    Map<String, Object> definition,
    LastTransition lastTransition,
    int forceCount,
    RecordedReviewResult reviewResult,
    Map<String, Object> slots,
    Map<String, String> subtasks,
    Map<String, Object> review,
    int factCount,
    int anomalyCount,
    List<String> conflicts) {

  public WorkPackageProjection {
    Objects.requireNonNull(wpId, "wpId");
    if ((state == null) != (lastTransition == null) || (state == null) != (definition == null)) {
      throw new IllegalArgumentException("a state is held with the transition that entered it and its definition, or none is");
    }
    slots = Collections.unmodifiableMap(new LinkedHashMap<>(slots));
    subtasks = Collections.unmodifiableMap(new LinkedHashMap<>(subtasks));
    conflicts = List.copyOf(conflicts);
  }
}
