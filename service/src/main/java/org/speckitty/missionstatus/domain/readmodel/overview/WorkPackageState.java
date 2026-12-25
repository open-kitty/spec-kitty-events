package org.speckitty.missionstatus.domain.readmodel.overview;

import java.util.Objects;
import org.speckitty.missionstatus.domain.model.DefinitionRef;

/**
 * The latest recorded state of one work package, the contract's {@code WorkPackageSummary}: the open state its last applied lane row
 * entered, as written, the {@code definition} that row carries, and that row's {@code event_id} and {@code at} as written. A work package
 * known only from annotations has no applied row: its {@code state}, {@code definition}, {@code lastEventId} and {@code lastTransitionAt}
 * are null.
 */
public record WorkPackageState(String wpId, String state, DefinitionRef definition, String lastEventId, String lastTransitionAt) {

  public WorkPackageState {
    Objects.requireNonNull(wpId, "wpId");
    if ((state == null) != (definition == null)) {
      throw new IllegalArgumentException("a recorded state is served with the definition of the row that entered it, or neither is");
    }
  }
}
