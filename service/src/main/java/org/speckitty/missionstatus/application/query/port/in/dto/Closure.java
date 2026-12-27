package org.speckitty.missionstatus.application.query.port.in.dto;

/** Why a Mission-scoped stream ends (rows S3 to S5 of the stream table, and the overflow of a slow consumer). */
public enum Closure {
  LEDGER_UNREADABLE,
  /** A line the one fold cannot read (F0) was appended: not forwarded, and the Mission ends. */
  LEDGER_UNPARSEABLE,
  MISSION_VANISHED,
  /** A row naming another Mission in its {@code mission_id} was appended (spec-kitty-events#418): not forwarded, and the Mission ends. */
  MISSION_ID_MISMATCH,
  SLOW_CONSUMER;

  /** The diagnostic code the stream reports for this end, and names in its {@code mission-dropped} event. */
  public org.speckitty.missionstatus.domain.model.DiagnosticCode code() {
    return switch (this) {
      case MISSION_VANISHED -> org.speckitty.missionstatus.domain.model.DiagnosticCode.MISSION_VANISHED;
      case LEDGER_UNPARSEABLE -> org.speckitty.missionstatus.domain.model.DiagnosticCode.LEDGER_UNPARSEABLE;
      case MISSION_ID_MISMATCH -> org.speckitty.missionstatus.domain.model.DiagnosticCode.MISSION_ID_MISMATCH;
      case LEDGER_UNREADABLE, SLOW_CONSUMER -> org.speckitty.missionstatus.domain.model.DiagnosticCode.LEDGER_UNREADABLE;
    };
  }

  /** The stable name, in the style of the diagnostic codes. */
  public String wire() {
    return name().toLowerCase(java.util.Locale.ROOT);
  }
}
