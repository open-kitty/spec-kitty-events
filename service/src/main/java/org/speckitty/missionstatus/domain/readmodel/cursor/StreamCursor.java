package org.speckitty.missionstatus.domain.readmodel.cursor;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A position in one Mission's physical work-package ledger, internal to the read service and never served (Q-6): the byte offset just
 * after the last consumed line and the SHA-256 hex of that single line (its line ending included). Offset 0 carries the digest of the
 * empty input. Clients see and send only {@code event_id}s; the service maps an {@code event_id} to the position after the line holding it.
 */
public record StreamCursor(long offset, String invariant) {

  private static final Pattern INVARIANT = Pattern.compile("^[0-9a-f]{64}$");
  /** The SHA-256 hex of the empty input: the invariant of a position before any line. */
  private static final String EMPTY_DIGEST = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

  public StreamCursor {
    if (offset < 0) {
      throw new IllegalArgumentException("a stream position's offset is not negative");
    }
    Objects.requireNonNull(invariant, "invariant");
    if (!INVARIANT.matcher(invariant).matches()) {
      throw new IllegalArgumentException("a stream position's invariant is a SHA-256 hex digest");
    }
  }

  /** Nothing consumed yet. */
  public static StreamCursor start() {
    return new StreamCursor(0, EMPTY_DIGEST);
  }
}
