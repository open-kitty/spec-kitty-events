package org.speckitty.missionstatus.domain.readmodel.overview;

/**
 * Whether the overview's record members were read from the Mission's status log, the contract's {@code LedgerState}. With
 * {@link #UNREADABLE} or {@link #EVENTS_12} nothing was read, and the overview serves its record members as null: it does not stand in
 * an empty list, a zero count or a cursor at the start of an empty log for what it did not read.
 */
public enum LedgerState {
  /** The log was read; an absent log is read as one with no row. */
  READ("read"),
  /** The log exists but could not be read; nothing of it is served. */
  UNREADABLE("unreadable"),
  /**
   * The log holds a lane row without a {@code definition}: it was written for Events 12, which this release does not read (Operator ruling
   * of 25 December 2026). Nothing of it is served; a 12.x release reads it.
   */
  EVENTS_12("events_12");

  private final String wire;

  LedgerState(String wire) {
    this.wire = wire;
  }

  public String wire() {
    return wire;
  }
}
