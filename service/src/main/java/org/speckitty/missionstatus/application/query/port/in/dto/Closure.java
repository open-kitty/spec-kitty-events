package org.speckitty.missionstatus.application.query.port.in.dto;

/** Why a Mission-scoped stream ends (rows S3 to S5 of the stream table, and the overflow of a slow consumer). */
public enum Closure {
  LEDGER_UNREADABLE,
  LEDGER_UNPARSEABLE,
  /** A lane row without a {@code definition} was appended: the log is an Events 12 log, which this release does not read. */
  EVENTS_12_LOG,
  MISSION_VANISHED,
  /** A row naming another Mission in its {@code mission_id} was appended (spec-kitty-events#418): not forwarded, and the Mission ends. */
  MISSION_ID_MISMATCH,
  SLOW_CONSUMER;

  /** The diagnostic code the stream reports for this end, and names in its {@code mission-dropped} event. */
  public org.speckitty.missionstatus.domain.model.DiagnosticCode code() {
    return switch (this) {
      case MISSION_VANISHED -> org.speckitty.missionstatus.domain.model.DiagnosticCode.MISSION_VANISHED;
      case LEDGER_UNPARSEABLE -> org.speckitty.missionstatus.domain.model.DiagnosticCode.LEDGER_UNPARSEABLE;
      case EVENTS_12_LOG -> org.speckitty.missionstatus.domain.model.DiagnosticCode.EVENTS_12_LOG;
      case MISSION_ID_MISMATCH -> org.speckitty.missionstatus.domain.model.DiagnosticCode.MISSION_ID_MISMATCH;
      case LEDGER_UNREADABLE, SLOW_CONSUMER -> org.speckitty.missionstatus.domain.model.DiagnosticCode.LEDGER_UNREADABLE;
    };
  }

  /** The stable name, in the style of the diagnostic codes. */
  public String wire() {
    return name().toLowerCase(java.util.Locale.ROOT);
  }
}
