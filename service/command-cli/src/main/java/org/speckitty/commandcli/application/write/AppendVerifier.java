package org.speckitty.commandcli.application.write;

import java.util.ArrayList;
import java.util.List;
import org.speckitty.commandcli.application.write.port.RowCodec;
import org.speckitty.commandcli.domain.authority.LogLine;
import org.speckitty.commandcli.domain.authority.MissionContinuity;
import org.speckitty.commandcli.domain.authority.UnreducibleLog;

/**
 * Proves, before Mission-level rows are appended, that the service can read its own write back: the encoded bytes of every new row decode
 * to one Mission-level row of the Mission, and the Mission's ledger followed by them still gives its position. A row that fails must never
 * be acknowledged, because it would make every later write to the Mission refuse. Work-package rows need no such proof: they are validated
 * against the contract's schema and written as the JCS form of what was validated.
 */
final class AppendVerifier {
  private AppendVerifier() {}

  /**
   * The index of the first row of a Mission-level unit (spec-kitty-events#402) the service could not read back, or -1: every row must decode
   * to one row of the Mission ({@code MissionLedgerLine}), and the Mission's ledger followed by them must still give its position.
   */
  static int firstUnreadableMissionRow(RowCodec codec, RowCodec.DecodedLog log, LedgerAppend.Unit unit, String missionId) {
    List<LogLine> lines = new ArrayList<>(log.values());
    for (int index = 0; index < unit.encodedRows().size(); index++) {
      LogLine row = decodeRow(codec, unit.encodedRows().get(index));
      if (row == null) return index;
      lines.add(row);
      try {
        MissionContinuity.held(lines, missionId);
      } catch (UnreducibleLog unreadable) {
        return index;
      }
    }
    return -1;
  }

  /** The row one encoded line decodes to, or null when it does not decode to exactly one flat row. */
  private static LogLine decodeRow(RowCodec codec, byte[] encoded) {
    List<RowCodec.Line> lines = codec.decode(encoded).lines().stream().filter(line -> !(line.value() instanceof LogLine.Blank)).toList();
    return lines.size() == 1 && lines.getFirst().value() instanceof LogLine.Value value ? value : null;
  }
}
