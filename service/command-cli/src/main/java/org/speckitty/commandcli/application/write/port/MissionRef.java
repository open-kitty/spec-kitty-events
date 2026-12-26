package org.speckitty.commandcli.application.write.port;

import java.util.Objects;

/**
 * One ledger of the Mission a request names by the {@code missionId} of its path (spec-kitty-events#418): the Mission's id is the only key
 * of its ledgers, and {@code ledger} says which of them (spec-kitty-events#402: the work-package status ledger, or the Mission's own ledger
 * of Mission-level rows). Where a ledger is stored is the {@link StatusLog}'s to compute from them; no caller names a path.
 */
public record MissionRef(String missionId, Ledger ledger) {

  /** The ledgers of a Mission, each a file of its own with a lock of its own. */
  public enum Ledger {
    /** The work packages' status ledger. */
    STATUS,
    /** The Mission's own ledger of Mission-level rows (spec-kitty-events#402). */
    MISSION
  }

  public MissionRef {
    Objects.requireNonNull(missionId, "missionId");
    Objects.requireNonNull(ledger, "ledger");
  }

  /** The Mission's work-package status ledger. */
  public MissionRef(String missionId) {
    this(missionId, Ledger.STATUS);
  }
}
