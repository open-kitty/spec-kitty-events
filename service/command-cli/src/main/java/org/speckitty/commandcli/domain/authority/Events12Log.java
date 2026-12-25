package org.speckitty.commandcli.domain.authority;

/**
 * The log holds a transition row without a {@code definition}: a row written for Events 12. Events 13 records and reads referenced rows only
 * (Operator ruling of 25 December 2026, "Require definition, we will not support 12.x versions anymore"), so such a log is refused whole,
 * never read in part; {@code service-v0.1.0-rc.5}, the last release of the write service that served Events 12, serves it.
 */
public final class Events12Log extends UnreducibleLog {
  /** The detail every refusal of such a log carries. */
  public static final String DETAIL = "The status event log was written for Events 12: it holds a transition row without a definition. "
      + "This service reads Events 13 logs only; use service-v0.1.0-rc.5, the last write service release that serves Events 12, for this Mission.";

  public Events12Log() {
    super(DETAIL);
  }
}
