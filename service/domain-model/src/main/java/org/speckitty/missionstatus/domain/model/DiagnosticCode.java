package org.speckitty.missionstatus.domain.model;

import java.util.Locale;

/** The closed set of diagnostic codes. */
public enum DiagnosticCode {
  LEDGER_UNREADABLE,
  LEDGER_UNPARSEABLE,
  /**
   * A torn tail that persists: a read found the log unchanged (an equal ledger stamp) since an earlier read that met its unterminated last
   * line. The read still serves the terminated rows; nothing is refused (spec-kitty-events#404, Operator ruling of 25 December 2026).
   */
  LEDGER_TORN_TAIL,
  MISSION_VANISHED,
  PATH_REFUSED,
  MISSION_DIR_UNREADABLE,
  PROJECTION_REFUSED,
  /**
   * A row of a Mission's ledger names another Mission in its {@code mission_id} (spec-kitty-events#418): the ledger was not written through
   * the write service, which refuses such a row. The listing leaves the Mission out, a per-Mission route answers it as an unknown Mission,
   * and a stream that meets such a row appended later stops carrying the Mission.
   */
  MISSION_ID_MISMATCH,
  /**
   * The Mission's status log holds a lane row without a {@code definition}: it was written for Events 12, which 13.0.0 no longer reads
   * (Operator ruling of 25 December 2026). The Mission's log is neither folded nor served; a 12.x release reads it. Its wire code is the
   * package's own, {@code EVENTS_12_LOG} ({@code spec_kitty_events.diary.Events12LogError.code}, #396), spelt as the package spells it so
   * that a consumer matches one code on both sides.
   */
  EVENTS_12_LOG;

  public String wire() {
    return this == EVENTS_12_LOG ? name() : name().toLowerCase(Locale.ROOT);
  }
}
