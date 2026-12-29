package org.speckitty.commandcli.application.write.port;

import java.util.List;
import java.util.Map;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/** The ledger line codec: lines are written in JCS form (RFC 8785), and read by the one line rule both services share. */
public interface RowCodec {
  record Line(StoredLine value, byte[] bytesWithoutLfOrCr) {}
  record DecodedLog(List<Line> lines) {
    public DecodedLog {
      lines = List.copyOf(lines);
    }
    public List<StoredLine> values() {
      return lines.stream().map(Line::value).toList();
    }
  }

  /** The ledger line of a flat row (a Mission-level row): its JCS form and one newline. */
  byte[] encodeLine(Map<String, Object> row);

  /** The ledger line of a stored row {@code {event_id, idempotency_key?, sent_at, activation_id?, row}} (FR-006, Q-5, spec-kitty-events#461): its JCS form and one newline. */
  byte[] encodeStored(String eventId, String idempotencyKey, String sentAt, String activationId, Map<String, Object> row);

  /** The JCS form (RFC 8785) of a row: what a retried request's rows are compared by (FR-037). */
  byte[] canonical(Map<String, Object> row);

  DecodedLog decode(byte[] log);
}
