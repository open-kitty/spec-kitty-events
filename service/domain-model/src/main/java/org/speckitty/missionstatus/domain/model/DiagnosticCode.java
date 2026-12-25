package org.speckitty.missionstatus.domain.model;

import java.util.Locale;

/** The closed set of diagnostic codes. */
public enum DiagnosticCode {
  LEDGER_UNREADABLE,
  LEDGER_UNPARSEABLE,
  LEDGER_TORN_TAIL,
  META_UNPARSEABLE,
  MISSION_VANISHED,
  PATH_REFUSED,
  MISSION_DIR_UNREADABLE,
  PROJECTION_REFUSED,
  MISSION_ID_DUPLICATE,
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
