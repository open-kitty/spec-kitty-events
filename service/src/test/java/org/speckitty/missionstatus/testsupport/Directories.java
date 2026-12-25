package org.speckitty.missionstatus.testsupport;

import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.domain.model.MissionId;

/** The Mission-scoped stream of a Mission: since spec-kitty-events#418 a Mission is named by its id alone. */
public final class Directories {

  private Directories() {}

  /** The Mission-scoped stream of a Mission. */
  public static StreamScope scope(MissionId missionId) {
    return StreamScope.mission(missionId);
  }
}
