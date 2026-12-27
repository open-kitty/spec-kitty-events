package org.speckitty.missionstatus.adapter.in.http;

import java.util.LinkedHashMap;
import java.util.Map;
import org.speckitty.missionstatus.application.query.port.in.dto.Change;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamSignal;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import tools.jackson.databind.json.JsonMapper;

/**
 * The data of one stream event, as the contract writes it: a {@code row} event is the stored row as written with the Mission and the line's
 * {@code seq} ({@code RowEvent}, FR-014), unredacted; {@code log-truncated} and {@code mission-dropped} carry their positions and codes.
 * Members are written in sorted order with explicit nulls, like every other document of the adapter.
 */
final class EventData {

  /** An event ready to send: its name, its data text and the cursor it resumes from (the {@code id:} of a Mission-scoped stream). */
  record Frame(String name, String data, StreamCursor resumeCursor) {}

  private final JsonMapper mapper;

  EventData(JsonMapper mapper) {
    this.mapper = mapper;
  }

  /** The event of a forwarded change: every stored row appended is one, as written. */
  Frame of(Change change) {
    return new Frame("row", write(ReadBodies.rowEvent(change)), change.cursor());
  }

  /**
   * The {@code mission-dropped} event: the stream no longer carries the Mission, and {@code code} says why (the diagnostic code). On a
   * Mission-scoped stream it is the last event; on an unscoped one the connection goes on with the other Missions. It has no id.
   */
  Frame dropped(MissionId missionId, String code) {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("missionId", missionId.value());
    data.put("code", code);
    return new Frame("mission-dropped", write(data), null);
  }

  /** The {@code log-truncated} event: the reset cursor (offset 0, digest of the empty input) is inside the data and is never an id. */
  Frame of(StreamSignal.Truncated truncated) {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("missionId", truncated.missionId().value());
    data.put("reason", truncated.reason().wire());
    data.put("detectedAtOffset", truncated.detectedAtOffset());
    data.put("streamCursor", ReadBodies.cursor(StreamCursor.start()));
    return new Frame("log-truncated", write(data), null);
  }

  private String write(Map<String, Object> data) {
    return mapper.writeValueAsString(data);
  }
}
