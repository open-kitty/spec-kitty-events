package org.speckitty.missionstatus.application.query.port.in.dto;

import java.util.Objects;
import org.speckitty.missionstatus.domain.model.MissionId;

/** Which Missions a change stream carries. */
public sealed interface StreamScope {

  /** Every Mission whose ledger the storage holds, live only. */
  record All() implements StreamScope {}

  /** One Mission, by its ULID; its ledger is found in the storage by that id (spec-kitty-events#418). */
  record OneMission(MissionId missionId) implements StreamScope {

    public OneMission {
      Objects.requireNonNull(missionId, "missionId");
    }
  }

  static StreamScope all() {
    return new All();
  }

  static StreamScope mission(MissionId missionId) {
    return new OneMission(missionId);
  }
}
