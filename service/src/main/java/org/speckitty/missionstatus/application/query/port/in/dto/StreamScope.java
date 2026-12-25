package org.speckitty.missionstatus.application.query.port.in.dto;

import java.util.Objects;
import org.speckitty.missionstatus.domain.model.MissionId;

/** Which Missions a change stream carries. */
public sealed interface StreamScope {

  /** Every Mission, live only. */
  record All() implements StreamScope {}

  /** One Mission, by its ULID, whose status log is in the Mission directory the caller names. */
  record OneMission(MissionId missionId, MissionDirectory directory) implements StreamScope {

    public OneMission {
      Objects.requireNonNull(missionId, "missionId");
      Objects.requireNonNull(directory, "directory");
    }
  }

  static StreamScope all() {
    return new All();
  }

  static StreamScope mission(MissionId missionId, MissionDirectory directory) {
    return new OneMission(missionId, directory);
  }
}
