package org.speckitty.commandcli.domain.authority;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;

/**
 * A decoded terminated line of a ledger, read by the line rule both services share (domain-model's {@code StoredLine}): blank, a stored row
 * ({@code {event_id, idempotency_key?, row}}, FR-006: a work-package row or a Mission-level row), another JSON object (a flat row of an
 * earlier release, which neither ledger reads), or unparseable.
 */
public sealed interface LogLine permits LogLine.Blank, LogLine.Value, LogLine.Stored, LogLine.Unparseable {
  record Blank() implements LogLine {}

  /** A JSON object that is no stored row: a flat row of an earlier release, which makes either ledger unreadable. */
  record Value(Map<String, Object> row) implements LogLine {}

  /**
   * A stored row: its {@code event_id}, its {@code idempotency_key} (null when absent), its {@code row}, the JCS form of the
   * whole line, by which two lines are equal (FR-025), and the JCS form of the row alone, by which a retried request's rows are compared
   * (FR-037).
   */
  record Stored(String eventId, String idempotencyKey, Map<String, Object> row, byte[] canonical, byte[] rowCanonical) implements LogLine {
    public Stored {
      Objects.requireNonNull(eventId, "eventId");
      row = Collections.unmodifiableMap(Objects.requireNonNull(row, "row"));
      canonical = canonical.clone();
      rowCanonical = rowCanonical.clone();
    }

    @Override
    public byte[] rowCanonical() {
      return rowCanonical.clone();
    }

    /** Whether {@code other} is the same stored row, byte for byte as JCS. */
    public boolean sameAs(Stored other) {
      return Arrays.equals(canonical, other.canonical);
    }
  }

  record Unparseable() implements LogLine {}
}
