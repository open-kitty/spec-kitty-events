package org.speckitty.missionstatus.application.query.port.out.dto;

import java.util.Objects;

/**
 * The handle of one Mission's ledger: the Mission's id, a 26-character upper-case ULID (spec-kitty-events#418). The source keeps the ledger
 * at {@code <storage>/<missionId>/status.events.jsonl} in the storage it is configured with; the application only passes the handle back,
 * and no caller names a path (Operator ruling of 25 December 2026, "Land #416, follow up").
 */
public record MissionRef(String missionId) {

  public MissionRef {
    Objects.requireNonNull(missionId, "missionId");
  }
}
