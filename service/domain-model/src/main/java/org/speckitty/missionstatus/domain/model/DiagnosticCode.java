package org.speckitty.missionstatus.domain.model;

import java.util.Locale;

/** The closed set of diagnostic codes. */
public enum DiagnosticCode {
  LEDGER_UNREADABLE,
  /** A ledger holds a terminated line the one fold cannot read (F0, FR-030): 409 {@code ledger_unparseable} on a route that reads it. */
  LEDGER_UNPARSEABLE,
  /**
   * A torn tail that persists: a read found the log unchanged (an equal ledger stamp) since an earlier read that met its unterminated last
   * line. The read still serves the terminated rows; nothing is refused (spec-kitty-events#404, Operator ruling of 25 December 2026).
   */
  LEDGER_TORN_TAIL,
  MISSION_VANISHED,
  PATH_REFUSED,
  MISSION_DIR_UNREADABLE,
  /**
   * A row of a Mission's ledger names another Mission in its {@code mission_id} (spec-kitty-events#418): the ledger was not written through
   * the write service, which refuses such a row. The listing leaves the Mission out, a per-Mission route answers it as an unknown Mission,
   * and a stream that meets such a row appended later stops carrying the Mission.
   */
  MISSION_ID_MISMATCH;

  public String wire() {
    return name().toLowerCase(Locale.ROOT);
  }
}
