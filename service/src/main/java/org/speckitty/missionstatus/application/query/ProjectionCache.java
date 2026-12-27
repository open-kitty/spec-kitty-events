package org.speckitty.missionstatus.application.query;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerStamp;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.application.query.stream.ResumePoints;
import org.speckitty.missionstatus.domain.fold.FoldedLedger;
import org.speckitty.missionstatus.domain.fold.LedgerFold;
import org.speckitty.missionstatus.domain.fold.LedgerLine;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.readmodel.overview.LedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionLedgerState;
import org.speckitty.missionstatus.domain.wire.EventIds;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * What each Mission's ledgers gave, keyed by the {@link LedgerStamp} the source reported: whether the work-package ledger was read and, when
 * it was, the one fold of it ({@link FoldedLedger}: its history items, projections, anomalies and aggregates) and its last stored line:
 * that line's {@code event_id} (the overview's {@code streamCursor}, Q-6) and the internal position after it. An equal stamp is a hit: the ledger is not read and not folded again, also for a history page, and a ledger holding a line the
 * fold cannot read is not read again either (its verdict is kept like a fold). A changed stamp invalidates that Mission only. The stamp is
 * compared with {@code equals}; its fields are never read.
 */
final class ProjectionCache {

  /**
   * What is kept per Mission: whether the ledger was read ({@link LedgerState#READ} or {@link LedgerState#UNPARSEABLE}; an unreadable ledger
   * is never kept), for a read ledger its fold and its last stored line ({@code last}, null when it holds none), and for an unparseable one
   * the count of its unparseable lines.
   */
  record Entry(LedgerState ledger, FoldedLedger fold, ResumePoints.Point last, Long unparseableLines) {

    Entry {
      if ((ledger == LedgerState.READ) != (fold != null) || (fold == null && last != null)
          || (ledger == LedgerState.UNPARSEABLE) != (unparseableLines != null)) {
        throw new IllegalArgumentException("a read ledger keeps its fold and its last line, an unparseable one its count, any other none");
      }
    }

    /**
     * The overview's {@code streamCursor}: the {@code event_id} of the last stored line, the all-zero ULID when the read ledger holds none
     * (Q-7: a resume from it delivers every row from the start), null when the ledger was not read.
     */
    String lastEventId() {
      if (fold == null) {
        return null;
      }
      return last == null ? EventIds.ZERO : last.eventId();
    }
  }

  private record Keyed(LedgerStamp stamp, Entry entry) {}

  /**
   * What a Mission's own ledger gave under a stamp (spec-kitty-events#402): whether it was read ({@link MissionLedgerState#UNREADABLE} is
   * never kept, so it is tried again on the next call), its fold when it was (its items, position and conflicting identities), and whether a
   * row of it names another Mission ({@code foreign}: the Mission is unknown on every route, Operator ruling of 26 December 2026).
   */
  record MissionLedgerReading(MissionLedgerState state, LedgerFold.MissionLedger ledger, boolean foreign, Long unparseableLines) {

    MissionLedgerReading {
      java.util.Objects.requireNonNull(state, "state");
      if ((state == MissionLedgerState.READ && !foreign) != (ledger != null) || (state == MissionLedgerState.UNPARSEABLE) != (unparseableLines != null)) {
        throw new IllegalArgumentException("a fold is kept exactly for a Mission ledger that was read");
      }
    }
  }

  private record Positioned(LedgerStamp stamp, MissionLedgerReading reading) {}

  /** The Missions a log's rows name ({@code mission_id}), judged under a stamp: whose ledger it is (spec-kitty-events#404). */
  private record Named(LedgerStamp stamp, Set<String> missionIds) {}

  private final Map<MissionRef, Keyed> entries = new ConcurrentHashMap<>();
  private final Map<MissionRef, Named> named = new ConcurrentHashMap<>();
  private final Map<MissionRef, Positioned> positions = new ConcurrentHashMap<>();

  /** The stamp under which a read of the Mission's log last saw a torn tail (an unterminated last line that is not whitespace). */
  private final Map<MissionRef, LedgerStamp> torn = new ConcurrentHashMap<>();
  private final AtomicInteger reductions = new AtomicInteger();

  ProjectionCache() {}

  /** The entry for this stamp, if the cache holds exactly this stamp for the Mission. */
  Optional<Entry> lookup(MissionRef ref, LedgerStamp stamp) {
    Keyed keyed = entries.get(ref);
    return keyed != null && keyed.stamp().equals(stamp) ? Optional.of(keyed.entry()) : Optional.empty();
  }

  /** Folds the work-package ledger's lines (F0 to F14), counting the fold. Nothing is kept: the caller keeps the result with {@link #put}. */
  LedgerFold.Result fold(List<LedgerLine> lines) {
    LedgerFold.Result result = LedgerFold.workPackages(lines.stream().map(LedgerLine::line).toList());
    reductions.incrementAndGet();
    return result;
  }

  /** Keeps the entry under the stamp (replacing what the Mission had) and returns it. */
  Entry put(MissionRef ref, LedgerStamp stamp, Entry entry) {
    entries.put(ref, new Keyed(stamp, entry));
    return entry;
  }

  /** The Missions the log's rows name under this stamp, when a read under it was kept by {@link #named}; empty otherwise. */
  Optional<Set<String>> missionIds(MissionRef ref, LedgerStamp stamp) {
    Named kept = named.get(ref);
    return kept != null && kept.stamp().equals(stamp) ? Optional.of(kept.missionIds()) : Optional.empty();
  }

  /** Keeps the Missions the lines name, read under the stamp, and returns them. */
  Set<String> named(MissionRef ref, LedgerStamp stamp, List<LedgerLine> lines) {
    Set<String> ids = new java.util.TreeSet<>();
    for (LedgerLine line : lines) {
      if (line.missionId() != null) {
        ids.add(line.missionId());
      }
    }
    Set<String> kept = Set.copyOf(ids);
    named.put(ref, new Named(stamp, kept));
    return kept;
  }

  /**
   * Whether a torn tail persists under this stamp: whether an earlier read under the same stamp already saw one. The stamp is the size, the
   * modification time, the file key, the terminated length and the digest of the last terminated line, so an append in flight changes it
   * and is never reported; a log that stays as it was across two reads is (Operator ruling of 25 December 2026, "Add a diagnostic"). For a
   * route that serves from the cache without reading the log: the log is unchanged since the read that saw the tail.
   */
  boolean tornBefore(MissionRef ref, LedgerStamp stamp) {
    return stamp.equals(torn.get(ref));
  }

  /**
   * Keeps what a read under the stamp saw of the tail and answers whether that torn tail persists: true when this read saw a torn tail and
   * an earlier read under the same stamp saw it too. The first read that sees a torn tail answers false (an append may be in flight).
   */
  boolean tornAgain(MissionRef ref, LedgerStamp stamp, boolean tornNow) {
    if (!tornNow) {
      torn.remove(ref);
      return false;
    }
    return stamp.equals(torn.put(ref, stamp));
  }

  /** What the Mission's own ledger gave, kept under this stamp; empty when nothing is kept for it. */
  Optional<MissionLedgerReading> missionLedger(MissionRef ref, LedgerStamp stamp) {
    Positioned kept = positions.get(ref);
    return kept != null && kept.stamp().equals(stamp) ? Optional.of(kept.reading()) : Optional.empty();
  }

  /** Keeps what the Mission's own ledger gave under the stamp, unless it could not be read, and returns it. */
  MissionLedgerReading missionLedgerRead(MissionRef ref, LedgerStamp stamp, MissionLedgerReading reading) {
    if (reading.state() != MissionLedgerState.UNREADABLE) {
      positions.put(ref, new Positioned(stamp, reading));
    }
    return reading;
  }

  /** Forgets every Mission that is not in the set. */
  void retainOnly(Set<MissionRef> live) {
    positions.keySet().retainAll(live);
    entries.keySet().retainAll(live);
    named.keySet().retainAll(live);
    torn.keySet().retainAll(live);
  }

  /** How many times a work-package ledger was folded. */
  int reductions() {
    return reductions.get();
  }

  int size() {
    return entries.size();
  }

  /**
   * The last stored line of the terminated lines and the position after it, or null when there is none. The position is after that line,
   * not after a blank line that may follow it, so it is bound to the line holding the id.
   */
  static ResumePoints.Point lastRowOf(List<LedgerLine> lines) {
    long offset = 0;
    ResumePoints.Point last = null;
    for (LedgerLine line : lines) {
      offset += line.byteLength();
      if (line.line() instanceof StoredLine.Stored stored) {
        last = new ResumePoints.Point(stored.eventId(), new StreamCursor(offset, line.rawLineSha256()));
      }
    }
    return last;
  }

  /** The position after the last terminated line: its byte offset, and the digest of that single line (of nothing at offset 0). */
  static StreamCursor cursorOf(List<LedgerLine> lines) {
    if (lines.isEmpty()) {
      return StreamCursor.start();
    }
    long offset = 0;
    for (LedgerLine line : lines) {
      offset += line.byteLength();
    }
    return new StreamCursor(offset, lines.getLast().rawLineSha256());
  }
}
