package org.speckitty.missionstatus.application.query.port.in.dto;

import org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused;
import org.speckitty.missionstatus.domain.wire.EventIds;

/**
 * Checks the text a client resumes from (the {@code streamCursor} parameter or the {@code Last-Event-ID} header): an {@code event_id}
 * (Q-6), of the ULID form and nothing else. Any other text is refused with {@code invalid_stream_cursor} (400).
 */
public final class StreamCursorText {

  private StreamCursorText() {}

  public static String parse(String text) {
    if (!EventIds.valid(text)) {
      throw new StreamRefused(StreamRefused.Kind.INVALID_STREAM_CURSOR);
    }
    return text;
  }
}
