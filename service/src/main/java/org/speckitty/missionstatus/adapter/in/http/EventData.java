package org.speckitty.missionstatus.adapter.in.http;

import java.util.LinkedHashMap;
import java.util.Map;
import org.speckitty.missionstatus.application.query.port.in.dto.Change;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamSignal;
import org.speckitty.missionstatus.domain.model.MissionId;
import tools.jackson.databind.json.JsonMapper;

/**
 * The data of one stream event, as the contract writes it: a {@code row} event is the stored row as written with the Mission
 * ({@code RowEvent}, FR-014), unredacted; {@code log-truncated} and {@code mission-dropped} carry their reasons and codes.
 * Members are written in sorted order with explicit nulls, like every other document of the adapter.
 */
final class EventData {

  /**
   * An event ready to send: its name, its data text and the {@code event_id} a client resumes from after it (the {@code id:} of a
   * Mission-scoped stream, Q-6), null for an event that has no id.
   */
  record Frame(String name, String data, String id) {}

  private final JsonMapper mapper;

  EventData(JsonMapper mapper) {
    this.mapper = mapper;
  }

  /** The event of a forwarded change: every stored row appended is one, as written. */
  Frame of(Change change) {
    return new Frame("row", write(ReadBodies.rowEvent(change)), change.stored().eventId());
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

  /**
   * The {@code log-truncated} event: the reset cursor is null, the position of an empty ledger (Q-6), inside the data and never an id; the
   * consumer resumes from the {@code streamCursor} of the Mission's overview.
   */
  Frame of(StreamSignal.Truncated truncated) {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("missionId", truncated.missionId().value());
    data.put("reason", truncated.reason().wire());
    data.put("streamCursor", null);
    return new Frame("log-truncated", write(data), null);
  }

  private String write(Map<String, Object> data) {
    return mapper.writeValueAsString(data);
  }
}
