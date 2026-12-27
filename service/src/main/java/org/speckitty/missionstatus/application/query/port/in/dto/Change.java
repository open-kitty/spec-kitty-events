package org.speckitty.missionstatus.application.query.port.in.dto;

import java.util.Objects;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * One forwarded row (FR-014): the stored row as written, its line's {@code seq}, and the cursor after it (the position a consumer resumes
 * from). Every stored row the one fold reads (F0) is a change, duplicates included; a blank line is none, and an unparseable one ends the
 * Mission on the stream.
 */
public record Change(MissionId missionId, long seq, StoredLine.Stored stored, StreamCursor cursor) {

  public Change {
    Objects.requireNonNull(missionId, "missionId");
    Objects.requireNonNull(stored, "stored");
    Objects.requireNonNull(cursor, "cursor");
    if (seq < 1) throw new IllegalArgumentException("a line's seq is 1-based");
  }
}
