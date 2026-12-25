package org.speckitty.missionstatus.domain.model;

import java.util.Objects;

/**
 * One physical ledger line already decoded by the outbound codec. {@code rawLineSha256} is the cursor invariant. {@code missionId} is the
 * text of the row's top-level {@code mission_id} member when it is a string, null otherwise (no such member, another type, or a line that
 * is not a JSON object): the Mission the row names, which decides whose ledger this is (spec-kitty-events#404). It is read whatever the
 * line's kind, so a row the reducer refuses still names its Mission.
 */
public record LedgerLine(long lineNumber, String rawLineSha256, long byteLength, LineKind kind, String missionId) {

  public LedgerLine {
    Objects.requireNonNull(rawLineSha256, "rawLineSha256");
    Objects.requireNonNull(kind, "kind");
  }

  /** A line that names no Mission. */
  public LedgerLine(long lineNumber, String rawLineSha256, long byteLength, LineKind kind) {
    this(lineNumber, rawLineSha256, byteLength, kind, null);
  }
}
