package org.speckitty.commandcli.application.write.port;

import java.util.Objects;

/**
 * The Mission a request names by the {@code missionId} of its path (spec-kitty-events#418): the only key of its ledger. Where the ledger
 * is stored is the {@link StatusLog}'s to compute from it; no caller names a path.
 */
public record MissionRef(String missionId) {

  public MissionRef {
    Objects.requireNonNull(missionId, "missionId");
  }
}
