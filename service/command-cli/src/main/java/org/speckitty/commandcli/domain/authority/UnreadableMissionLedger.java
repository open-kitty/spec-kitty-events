package org.speckitty.commandcli.domain.authority;

/**
 * A Mission's own ledger holds a complete line that is no Mission-level row of the Mission ({@link
 * org.speckitty.missionstatus.domain.model.MissionLedgerLine}, spec-kitty-events#402): a line that is no JSON value, no object, or an
 * object of no Mission-level type, not naming the Mission or with a move that cannot be read. The ledger cannot establish the Mission's
 * position, so nothing is appended to it; the write is refused with {@code LEDGER_UNPARSEABLE}, as the read service refuses to serve it
 * ({@code ledger_unparseable}). An unterminated last line is not such a line: it is not yet written (a torn tail), which the write path
 * refuses before reading and the repair completes or quarantines.
 */
public final class UnreadableMissionLedger extends UnreducibleLog {

  private static final long serialVersionUID = 1L;

  /** The refusal detail: fixed text, naming no line content and no host path. */
  public static final String DETAIL = "The Mission's ledger holds a line that is no Mission-level row of this Mission, so its position cannot "
      + "be read; nothing was written. A line so damaged is corrected by hand (the status-log repair, with ledger mission, completes or "
      + "quarantines only an unterminated last line).";

  public UnreadableMissionLedger(String message) {
    super(message);
  }
}
