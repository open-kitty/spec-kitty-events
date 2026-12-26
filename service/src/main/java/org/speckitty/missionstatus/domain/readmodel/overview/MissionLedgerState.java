package org.speckitty.missionstatus.domain.readmodel.overview;

/**
 * Whether the overview's {@code missionPosition} was read from the Mission's own ledger of Mission-level rows (spec-kitty-events#402), the
 * contract's {@code MissionLedgerState}: so that a ledger that could not be read, or holds a line that is no row, never looks like a ledger
 * that records no move. With {@link #UNREADABLE} or {@link #UNPARSEABLE} no position is served (null), and the Mission's history refuses
 * the read with the same fault; the status log's members are served whatever this says.
 */
public enum MissionLedgerState {
  /** The ledger was read; an absent ledger is read as one with no row. */
  READ("read"),
  /** The ledger is there and cannot be read: a link, no regular file, a file that cannot be opened or read, or one over the size cap. */
  UNREADABLE("unreadable"),
  /** The ledger holds a complete line that is no Mission-level row of the Mission. */
  UNPARSEABLE("unparseable");

  private final String wire;

  MissionLedgerState(String wire) {
    this.wire = wire;
  }

  public String wire() {
    return wire;
  }
}
