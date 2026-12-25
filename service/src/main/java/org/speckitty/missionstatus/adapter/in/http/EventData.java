package org.speckitty.missionstatus.adapter.in.http;

import java.util.Map;
import java.util.TreeMap;
import org.speckitty.missionstatus.application.query.port.in.dto.Change;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamSignal;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.model.HistoryRecord;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.redaction.LeakClasses;
import org.speckitty.missionstatus.domain.redaction.ProjectionError;
import org.speckitty.missionstatus.domain.redaction.Projector;
import org.speckitty.missionstatus.domain.redaction.RecordProjection;
import tools.jackson.databind.json.JsonMapper;

/**
 * The data of one stream event, built from the record shapes the history routes serve and nothing else: a row is projected through the same
 * {@link RecordProjection} as those routes, so a value that carries a path or a secret is refused here too: the
 * {@link org.speckitty.missionstatus.domain.redaction.ProjectionError} is the caller's to report, and the event is dropped. Members are
 * written in sorted order with explicit nulls, like every other document of the adapter.
 */
final class EventData {

  /** An event ready to send: its name, its data text and the cursor it resumes from (the {@code id:} of a Mission-scoped stream). */
  record Frame(String name, String data, StreamCursor resumeCursor) {}

  private final JsonMapper mapper;
  private final LeakClasses leaks;

  EventData(JsonMapper mapper, LeakClasses leaks) {
    this.mapper = mapper;
    this.leaks = leaks;
  }

  /** The event of a forwarded change: every recorded row is one, in the record shape the history routes serve. */
  Frame of(Change change) {
    Projector projector = new Projector(leaks);
    RecordProjection records = new RecordProjection(projector);
    Map<String, Object> data = new TreeMap<>();
    data.put("missionId", projector.strict(change.missionId().value(), "missionId", false));
    data.put("streamCursor", cursor(change.cursor()));
    String name =
        switch (change.kind()) {
          case LineKind.Referenced referenced -> transition(data, records, referenced.event().wpId(), HistoryRecord.Transition.of(referenced.event()));
          case LineKind.Fact fact -> {
            // a fact of a fact_type this reader does not know is forwarded too: no record, and what reading it reported
            String wpId = fact.fact() != null ? fact.fact().wpId() : fact.reports().getFirst().wpId();
            data.put("wpId", records.wpId(wpId));
            data.put("record", fact.fact() == null ? null : HistoryBodies.fact(records.fact(fact.fact())));
            data.put("readingReports", fact.reports().stream().map(reading -> HistoryBodies.factReading(records.factReading(reading))).toList());
            yield "operational-fact";
          }
          case LineKind.Annotation annotation -> {
            data.put("eventId", records.eventId(annotation.eventId()));
            data.put("wpId", records.wpId(annotation.wpId()));
            data.put("at", projector.strict(required(annotation.at(), "at"), "at", false));
            data.put("actor", HistoryBodies.actor(records.actor(annotation.actor())));
            data.put("delta", records.object(annotation.delta(), "delta"));
            yield "annotation";
          }
          case LineKind.Mission mission -> {
            data.put("record", HistoryBodies.missionRecord(records.missionEvent(mission.event())));
            yield "mission-event";
          }
          default -> throw new IllegalStateException("a change is a recorded row");
        };
    return new Frame(name, write(data), change.cursor());
  }

  private static String transition(Map<String, Object> data, RecordProjection records, String wpId, HistoryRecord.Transition record) {
    data.put("wpId", records.wpId(wpId));
    data.put("record", HistoryBodies.transition(records.transition(record)));
    return "transition";
  }

  /** A member the contract requires that the row does not hold as text: the event is not representable and is dropped. */
  private static String required(String value, String field) {
    if (value == null) {
      throw new ProjectionError(field, ProjectionError.Reason.MISSING);
    }
    return value;
  }

  /**
   * The {@code mission-dropped} event: the stream no longer carries the Mission, and {@code code} says why (the diagnostic code). On a
   * Mission-scoped stream it is the last event; on an unscoped one the connection goes on with the other Missions. It has no id.
   */
  Frame dropped(MissionId missionId, String code) {
    Map<String, Object> data = new TreeMap<>();
    data.put("missionId", missionId.value());
    data.put("code", code);
    return new Frame("mission-dropped", write(data), null);
  }

  /** The {@code log-truncated} event: the reset cursor (offset 0, digest of the empty input) is inside the data and is never an id. */
  Frame of(StreamSignal.Truncated truncated) {
    Projector projector = new Projector(leaks);
    Map<String, Object> data = new TreeMap<>();
    data.put("missionId", projector.strict(truncated.missionId().value(), "missionId", false));
    data.put("reason", truncated.reason().wire());
    data.put("detectedAtOffset", truncated.detectedAtOffset());
    data.put("streamCursor", cursor(StreamCursor.start()));
    return new Frame("log-truncated", write(data), null);
  }

  /** The Mission a truncation names, for the diagnostic of a refused projection. */
  static String mid8(MissionId id) {
    return id.mid8();
  }

  private static Map<String, Object> cursor(StreamCursor cursor) {
    Map<String, Object> position = new TreeMap<>();
    position.put("offset", cursor.offset());
    position.put("invariant", cursor.invariant());
    return position;
  }

  private String write(Map<String, Object> data) {
    return mapper.writeValueAsString(data);
  }
}
