package org.speckitty.missionstatus.application.query.stream;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.speckitty.missionstatus.application.query.port.in.dto.Change;
import org.speckitty.missionstatus.application.query.port.out.MissionEventSource;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerWindow;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.domain.fold.LedgerLine;
import org.speckitty.missionstatus.domain.fold.LineDecoder;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.wire.EventIds;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * Reading a Mission's work-package ledger after an {@code event_id} (Q-6): the forwarded rows appended after the line holding it. The
 * service mints each id above the ledger's greatest, so the append order is the {@code event_id} order; when several lines hold the id
 * (JCS-equal duplicates), the last of them is the one resumed after. The position after that line is internal: a position {@link
 * ResumePoints} kept is read from directly when the line ending there still hashes to it, and the ledger is scanned otherwise. An id the
 * ledger does not hold is reported ({@link Result#held()} false), and the caller resets the client with {@code log-truncated}. The all-zero
 * ULID ({@link EventIds#ZERO}, Q-7) is the point before every row, never looked up: a resume from it delivers every row from the start,
 * whatever the ledger holds, and is never a reset. The same code serves the batch call and the connect of a resuming stream.
 *
 * <p><b>Assumption: file order is {@code event_id} order.</b> A resume serves the lines after the one holding the id in file order, not the
 * rows with a greater {@code event_id}. The service's own appends keep the two the same; a ledger whose lines were reordered or inserted by
 * hand breaks it, and a resume over it can skip rows (a greater id written before the resumed one) or serve a row again (a smaller id
 * written after it). The history and the overview fold in {@code event_id} order and are not affected. Editing a ledger by hand is
 * unsupported.
 */
public final class Resume {

  /**
   * The forwarded rows after the id, the position after the last line consumed, whether an unparseable line stopped the read, and whether
   * the ledger holds the id at all (when it does not, {@code changes} is empty and {@code end} is the end of the ledger's terminated lines).
   */
  public record Result(List<Change> changes, StreamCursor end, boolean unparseable, boolean held) {}

  private Resume() {}

  public static Result from(MissionEventSource source, MissionRef ref, MissionId id, String eventId, ResumePoints points) {
    if (EventIds.ZERO.equals(eventId)) {
      return forward(source.readLedgerFrom(ref, 0).lines(), StreamCursor.start(), ref, id, points);
    }
    Optional<StreamCursor> kept = points.find(ref, eventId);
    if (kept.isPresent()) {
      StreamCursor point = kept.get();
      LedgerWindow window = source.readLedgerFrom(ref, point.offset());
      if (window.size() >= point.offset() && window.aligned() && window.precedingLineSha256().equals(point.invariant())) {
        // a JCS-equal copy of the line appended after the point was kept is passed over, as the scan below passes it over
        Last last = last(window.lines(), eventId, point);
        if (last.index() >= 0) points.record(ref, eventId, last.after());
        return forward(window.lines().subList(last.index() + 1, window.lines().size()), last.after(), ref, id, points);
      }
    }
    List<LedgerLine> lines = source.readLedgerFrom(ref, 0).lines();
    Last last = last(lines, eventId, StreamCursor.start());
    if (last.index() < 0) {
      return new Result(List.of(), last.end(), false, false);
    }
    points.record(ref, eventId, last.after());
    return forward(lines.subList(last.index() + 1, lines.size()), last.after(), ref, id, points);
  }

  /**
   * The last of {@code lines} (read from {@code from}) holding {@code eventId}: its index (-1 when none does), the position after it ({@code
   * from} when none does), and the end of the lines.
   */
  private record Last(int index, StreamCursor after, StreamCursor end) {}

  private static Last last(List<LedgerLine> lines, String eventId, StreamCursor from) {
    long offset = from.offset();
    String invariant = from.invariant();
    int found = -1;
    StreamCursor after = from;
    for (int index = 0; index < lines.size(); index++) {
      LedgerLine line = lines.get(index);
      offset += line.byteLength();
      invariant = line.rawLineSha256();
      if (LineDecoder.workPackage(line.line()) instanceof StoredLine.Stored stored && stored.eventId().equals(eventId)) {
        found = index;
        after = new StreamCursor(offset, invariant);
      }
    }
    return new Last(found, after, new StreamCursor(offset, invariant));
  }

  private static Result forward(List<LedgerLine> lines, StreamCursor from, MissionRef ref, MissionId id, ResumePoints points) {
    List<Change> changes = new ArrayList<>();
    long offset = from.offset();
    String invariant = from.invariant();
    for (LedgerLine line : lines) {
      StoredLine read = LineDecoder.workPackage(line.line());
      if (read instanceof StoredLine.Unparseable) {
        return new Result(changes, new StreamCursor(offset, invariant), true, true);
      }
      offset += line.byteLength();
      invariant = line.rawLineSha256();
      if (read instanceof StoredLine.Stored stored) {
        StreamCursor after = new StreamCursor(offset, invariant);
        points.record(ref, stored.eventId(), after);
        changes.add(new Change(id, stored, after));
      }
    }
    return new Result(changes, new StreamCursor(offset, invariant), false, true);
  }
}
