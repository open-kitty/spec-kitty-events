package org.speckitty.missionstatus.domain.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * What the reduction produces: the recorded state of each work package (in the order the fold first met each work package, like the
 * package's dict), the count of distinct transitions, the id of the last transition in sorted order (null when none) and its {@code at}.
 */
public record StatusSnapshot(Map<String, WpState> workPackages, int eventCount, String lastEventId, String materializedAt) {

  public StatusSnapshot {
    Objects.requireNonNull(workPackages, "workPackages");
    Objects.requireNonNull(materializedAt, "materializedAt");
    workPackages = Collections.unmodifiableMap(new LinkedHashMap<>(workPackages));
  }

  /**
   * The work packages that hold a recorded state, counted by that state's name as written, keyed in code-point order of the name; only
   * names that are held appear. A count of names, never a classification: the same name under two definitions is one key, and which is
   * which is each work package's {@code definition}. A work package known only from annotations holds no state and is not counted.
   */
  public Map<String, Integer> stateCounts() {
    Map<String, Integer> counts = new TreeMap<>(CodePoints::compare);
    for (WpState state : workPackages.values()) {
      if (state.hasTransition()) {
        counts.merge(state.state(), 1, Integer::sum);
      }
    }
    return Collections.unmodifiableMap(counts);
  }
}
