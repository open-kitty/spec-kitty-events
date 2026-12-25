package org.speckitty.missionstatus.application.query.port.in.dto;

import java.util.Objects;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;

/**
 * One forwarded row and the cursor after it (the position a consumer resumes from). Every row of the log is a change: a lane transition, an
 * operational fact (one of a {@code fact_type} this reader does not know too: it is forwarded with what reading it reported, not recorded),
 * an annotation and a Mission-level row. A blank or malformed line is not a row and is not.
 */
public record Change(MissionId missionId, LineKind kind, StreamCursor cursor) {

  public Change {
    Objects.requireNonNull(missionId, "missionId");
    Objects.requireNonNull(cursor, "cursor");
    if (!isForwarded(kind)) {
      throw new IllegalArgumentException("only a recorded row is a change");
    }
  }

  /** Whether a decoded line is a recorded row the feed forwards. */
  public static boolean isForwarded(LineKind kind) {
    return switch (kind) {
      case LineKind.Referenced referenced -> true;
      case LineKind.Annotation annotation -> true;
      case LineKind.Mission mission -> true;
      case LineKind.Fact fact -> true;
      case LineKind.Blank blank -> false;
      case LineKind.Malformed malformed -> false;
      case null -> false;
    };
  }
}
