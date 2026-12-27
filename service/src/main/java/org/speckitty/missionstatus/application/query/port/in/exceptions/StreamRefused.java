package org.speckitty.missionstatus.application.query.port.in.exceptions;

import java.util.Objects;

/** A stream request refused before any subscription exists: a cursor that is no {@code event_id}, a cursor without a Mission, or an unknown
 * Mission. An {@code event_id} the ledger does not hold is not refused: the stream opens with a {@code log-truncated} reset (Q-6). */
public final class StreamRefused extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /** The refusal kinds. The HTTP status of each is the adapter's to map. */
  public enum Kind {
    INVALID_STREAM_CURSOR("invalid_stream_cursor"),
    CURSOR_WITHOUT_MISSION("cursor_without_mission"),
    UNKNOWN_MISSION("unknown_mission");

    private final String wire;

    Kind(String wire) {
      this.wire = wire;
    }

    public String wire() {
      return wire;
    }
  }

  private final Kind kind;

  public StreamRefused(Kind kind) {
    super("stream refused: " + Objects.requireNonNull(kind, "kind").wire());
    this.kind = kind;
  }

  public Kind kind() {
    return kind;
  }

  public String code() {
    return kind.wire();
  }
}
