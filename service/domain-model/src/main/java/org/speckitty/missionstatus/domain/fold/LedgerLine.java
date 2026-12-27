package org.speckitty.missionstatus.domain.fold;

import java.util.Objects;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * One terminated line of a ledger as the read service holds it: its {@code lineNumber} (the 1-based line number, blank lines
 * counted; internal, for diagnostics only, never served), the digest and length of its raw bytes (the change feed's cursor invariant), and the line as read
 * ({@link StoredLine}: blank, a stored row, or unparseable). Which stored rows the ledger reads is the ledger's rule ({@link LineDecoder}).
 */
public record LedgerLine(long lineNumber, String rawLineSha256, long byteLength, StoredLine line) {

  public LedgerLine {
    Objects.requireNonNull(rawLineSha256, "rawLineSha256");
    Objects.requireNonNull(line, "line");
  }

  /**
   * The text of the stored row's {@code mission_id}, the Mission the row names (spec-kitty-events#404), or null: no stored row, or no such
   * text member. It is read whatever else the row holds, so a row the ledger's rule refuses still names its Mission.
   */
  public String missionId() {
    return line instanceof StoredLine.Stored stored && stored.row().get("mission_id") instanceof String id ? id : null;
  }
}
