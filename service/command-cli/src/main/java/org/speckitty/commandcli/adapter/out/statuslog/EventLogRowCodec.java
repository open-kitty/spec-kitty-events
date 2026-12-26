package org.speckitty.commandcli.adapter.out.statuslog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.speckitty.commandcli.application.write.port.RowCodec;
import org.speckitty.commandcli.domain.authority.LogLine;
import org.speckitty.missionstatus.domain.wire.StoredLine;
import org.speckitty.missionstatus.domain.wire.WireValues;

/**
 * The write service's ledger codec over domain-model's wire layer (FR-023, FR-024): it writes every line in JCS form plus a newline and
 * reads every line by the rule the read service reads it by ({@link StoredLine}), so a valid line that is not in JCS form is read and an
 * unparseable one is refused alike on both sides.
 */
public final class EventLogRowCodec implements RowCodec {
  @Override
  public byte[] encodeLine(Map<String, Object> row) {
    return WireValues.line(row);
  }

  @Override
  public byte[] encodeStored(String eventId, String idempotencyKey, Map<String, Object> row) {
    Map<String, Object> stored = new LinkedHashMap<>();
    stored.put("event_id", eventId);
    if (idempotencyKey != null) stored.put("idempotency_key", idempotencyKey);
    stored.put("row", row);
    return WireValues.line(stored);
  }

  @Override
  public byte[] canonical(Map<String, Object> row) {
    return WireValues.jcs(row);
  }

  @Override
  public DecodedLog decode(byte[] log) {
    List<Line> lines = new ArrayList<>();
    int start = 0;
    for (int index = 0; index < log.length; index++) {
      if (log[index] != '\n') continue;
      lines.add(line(Arrays.copyOfRange(log, start, index > start && log[index - 1] == '\r' ? index - 1 : index)));
      start = index + 1;
    }
    if (start < log.length) lines.add(line(Arrays.copyOfRange(log, start, log.length)));
    return new DecodedLog(lines);
  }

  private static Line line(byte[] raw) {
    LogLine value = switch (StoredLine.read(raw)) {
      case StoredLine.Blank ignored -> new LogLine.Blank();
      case StoredLine.Stored stored -> new LogLine.Stored(stored.eventId(), stored.idempotencyKey(), stored.row(), stored.canonical(),
          stored.rowCanonical());
      case StoredLine.Flat flat -> new LogLine.Value(flat.value());
      case StoredLine.Unparseable ignored -> new LogLine.Unparseable();
    };
    return new Line(value, raw);
  }
}
