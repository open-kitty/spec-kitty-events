package org.speckitty.missionstatus.application.query.stream;

import java.util.ArrayList;
import java.util.List;
import org.speckitty.missionstatus.application.query.port.in.dto.Change;
import org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused;
import org.speckitty.missionstatus.application.query.port.out.MissionEventSource;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerWindow;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.domain.fold.LedgerLine;
import org.speckitty.missionstatus.domain.fold.LineDecoder;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * Reading a Mission's work-package ledger from a cursor: the refusals that make a cursor untrustworthy (checked in the order of the tail
 * reader: {@code out_of_range}, {@code misaligned}, {@code content_mismatch}; a negative offset cannot reach here) and the forwarded rows
 * after it, each with its line's {@code seq}. The same code serves the batch call and the connect of a resuming stream.
 */
public final class Resume {

  /** The forwarded rows after the cursor, the cursor after the last row consumed, and whether an unparseable line stopped the read. */
  public record Result(List<Change> changes, StreamCursor end, boolean unparseable) {}

  private Resume() {}

  public static Result from(MissionEventSource source, MissionRef ref, MissionId id, StreamCursor from) {
    LedgerWindow window = source.readLedgerFrom(ref, from.offset());
    if (window.size() < from.offset()) {
      throw new StreamRefused(StreamRefused.Kind.OUT_OF_RANGE);
    }
    if (!window.aligned()) {
      throw new StreamRefused(StreamRefused.Kind.MISALIGNED);
    }
    if (!window.precedingLineSha256().equals(from.invariant())) {
      throw new StreamRefused(StreamRefused.Kind.CONTENT_MISMATCH);
    }
    long seq = linesBefore(source, ref, from.offset());
    List<Change> changes = new ArrayList<>();
    long offset = from.offset();
    String invariant = from.invariant();
    for (LedgerLine line : window.lines()) {
      StoredLine read = LineDecoder.workPackage(line.line());
      if (read instanceof StoredLine.Unparseable) {
        return new Result(changes, new StreamCursor(offset, invariant), true);
      }
      offset += line.byteLength();
      invariant = line.rawLineSha256();
      seq++;
      if (read instanceof StoredLine.Stored stored) {
        changes.add(new Change(id, seq, stored, new StreamCursor(offset, invariant)));
      }
    }
    return new Result(changes, new StreamCursor(offset, invariant), false);
  }

  /** The number of terminated lines that end at or before {@code offset}, an aligned position: the {@code seq} of the line before it. */
  static long linesBefore(MissionEventSource source, MissionRef ref, long offset) {
    if (offset == 0) return 0;
    long consumed = 0;
    long count = 0;
    for (LedgerLine line : source.readLedgerFrom(ref, 0).lines()) {
      if (consumed >= offset) break;
      consumed += line.byteLength();
      count++;
    }
    return count;
  }
}
