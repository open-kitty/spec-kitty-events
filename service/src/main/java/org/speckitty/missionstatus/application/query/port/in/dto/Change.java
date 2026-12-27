package org.speckitty.missionstatus.application.query.port.in.dto;

import java.util.Objects;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * One forwarded row (FR-014): the stored row as written and the internal position after it. A consumer resumes from the row's
 * {@code event_id} (Q-6); the position is never served. Every stored row the one fold reads (F0) is a change, duplicates included; a blank line is none, and an unparseable one ends the
 * Mission on the stream.
 */
public record Change(MissionId missionId, StoredLine.Stored stored, StreamCursor cursor) {

  public Change {
    Objects.requireNonNull(missionId, "missionId");
    Objects.requireNonNull(stored, "stored");
    Objects.requireNonNull(cursor, "cursor");
  }
}
