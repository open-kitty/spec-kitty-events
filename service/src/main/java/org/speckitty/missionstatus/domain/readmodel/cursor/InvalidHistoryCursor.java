package org.speckitty.missionstatus.domain.readmodel.cursor;

/** A history cursor this service did not issue: 400 {@code invalid_history_cursor}. Carries no text of it. */
public final class InvalidHistoryCursor extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public InvalidHistoryCursor() {
    super("invalid history cursor", null, false, false);
  }
}
