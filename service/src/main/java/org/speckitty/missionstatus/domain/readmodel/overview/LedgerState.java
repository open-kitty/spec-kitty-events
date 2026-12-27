package org.speckitty.missionstatus.domain.readmodel.overview;

/**
 * Whether the overview's members were read from the Mission's work-package ledger, the contract's {@code LedgerState} (closed, FR-039).
 * With {@link #UNREADABLE} or {@link #UNPARSEABLE} nothing was read, and the overview serves those members as null: it does not stand in an
 * empty list, a zero count or a cursor at the start of an empty ledger for what it did not read.
 */
public enum LedgerState {
  /** The ledger was read; an absent ledger is read as one with no line. */
  READ("read"),
  /** The ledger exists but could not be read; nothing of it is served. */
  UNREADABLE("unreadable"),
  /** The ledger holds a terminated line the one fold cannot read (F0); nothing of it is served. */
  UNPARSEABLE("unparseable");

  private final String wire;

  LedgerState(String wire) {
    this.wire = wire;
  }

  public String wire() {
    return wire;
  }
}
