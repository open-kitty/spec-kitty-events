package org.speckitty.commandcli.domain.authority;

import java.util.Map;
import org.speckitty.missionstatus.domain.model.CodePoints;

/** A transition row's place in the record: the package's {@code diary._record_key}, {@code (at, event_id)} compared by code point. */
public record RecordKey(String at, String id) implements Comparable<RecordKey> {
  static RecordKey of(Map<String, Object> row) {
    return new RecordKey(WriteFold.text(row.get("at")), WriteFold.text(row.get("event_id")));
  }

  @Override
  public int compareTo(RecordKey other) {
    int result = CodePoints.compare(at, other.at);
    return result != 0 ? result : CodePoints.compare(id, other.id);
  }
}
