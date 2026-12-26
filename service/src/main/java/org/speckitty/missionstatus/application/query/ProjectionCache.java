package org.speckitty.missionstatus.application.query;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerStamp;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.model.LedgerLine;
import org.speckitty.missionstatus.domain.model.StatusSnapshot;
import org.speckitty.missionstatus.domain.model.WorkPackageHistory;
import org.speckitty.missionstatus.domain.readmodel.overview.LedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionLedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.RecordView;
import org.speckitty.missionstatus.domain.readmodel.reducer.StatusReducer;

/**
 * What each Mission's ledger gave, keyed by the {@link LedgerStamp} the source reported: whether it was read, and the record members the
 * overview serves from it, already projected. An equal stamp is a hit: the ledger is not read, not reduced and not projected again, and
 * an Events 12 log is not read again either (its verdict is kept like a reduction). A changed stamp invalidates that Mission only. The
 * stamp is compared with {@code equals}; its fields are never read.
 */
final class ProjectionCache {

  /**
   * What is kept per Mission: whether the log was read ({@link LedgerState#READ} or {@link LedgerState#EVENTS_12}; an unreadable log is
   * never kept), and for a read log the projected record members ({@code view}, null otherwise).
   */
  record Entry(LedgerState ledger, RecordView view) {

    Entry {
      if ((ledger == LedgerState.READ) != (view != null)) {
        throw new IllegalArgumentException("a read log keeps its view, any other keeps none");
      }
    }
  }

  private record Keyed(LedgerStamp stamp, Entry entry) {}

  /** Whether a log is an Events 12 log, judged under a stamp without its record being kept (a stream connect). */
  private record Verdict(LedgerStamp stamp, boolean events12) {}

  /**
   * What a Mission's own ledger gave under a stamp (spec-kitty-events#402): whether it was read ({@link MissionLedgerState#UNREADABLE} is
   * never kept, so it is tried again on the next call), the position it records (null: none, or not read), and whether a row of it names
   * another Mission ({@code foreign}: the Mission is unknown on every route, Operator ruling of 26 December 2026).
   */
  record MissionLedgerReading(MissionLedgerState state, MissionPosition position, boolean foreign) {

    MissionLedgerReading {
      // a position only from a ledger that was read: MissionOverview holds that invariant for what is served
      java.util.Objects.requireNonNull(state, "state");
    }
  }

  private record Positioned(LedgerStamp stamp, MissionLedgerReading reading) {}

  /** The Missions a log's rows name ({@code mission_id}), judged under a stamp: whose ledger it is (spec-kitty-events#404). */
  private record Named(LedgerStamp stamp, Set<String> missionIds) {}

  private final StatusReducer reducer;
  private final Map<MissionRef, Keyed> entries = new ConcurrentHashMap<>();
  private final Map<MissionRef, Verdict> verdicts = new ConcurrentHashMap<>();
  private final Map<MissionRef, Named> named = new ConcurrentHashMap<>();
  private final Map<MissionRef, Positioned> positions = new ConcurrentHashMap<>();

  /** The stamp under which a read of the Mission's log last saw a torn tail (an unterminated last line that is not whitespace). */
  private final Map<MissionRef, LedgerStamp> torn = new ConcurrentHashMap<>();
  private final AtomicInteger reductions = new AtomicInteger();

  ProjectionCache(StatusReducer reducer) {
    this.reducer = Objects.requireNonNull(reducer, "reducer");
  }

  /** The entry for this stamp, if the cache holds exactly this stamp for the Mission. */
  Optional<Entry> lookup(MissionRef ref, LedgerStamp stamp) {
    Keyed keyed = entries.get(ref);
    return keyed != null && keyed.stamp().equals(stamp) ? Optional.of(keyed.entry()) : Optional.empty();
  }

  /**
   * Reduces the lines, counting the reduction. Nothing is kept: the caller keeps the projected result with {@link #put}.
   *
   * @throws org.speckitty.missionstatus.domain.readmodel.reducer.UnreducibleLedgerException when a line is malformed
   */
  StatusSnapshot reduce(List<LedgerLine> lines) {
    StatusSnapshot snapshot = reducer.reduceLines(lines);
    reductions.incrementAndGet();
    return snapshot;
  }

  /** Keeps the entry under the stamp (replacing what the Mission had) and returns it. */
  Entry put(MissionRef ref, LedgerStamp stamp, Entry entry) {
    entries.put(ref, new Keyed(stamp, entry));
    return entry;
  }

  /**
   * The history of one work package over the lines, reduced on every call and never kept: a history read is rare and its records are the
   * rows themselves, which the cache does not hold.
   *
   * @throws org.speckitty.missionstatus.domain.readmodel.reducer.UnreducibleLedgerException when a line is malformed
   */
  WorkPackageHistory history(List<LedgerLine> lines, String wpId) {
    return reducer.historyOf(lines, wpId);
  }

  /**
   * Whether the log is an Events 12 log under this stamp, as far as the cache knows: from the kept entry, or from a verdict kept by
   * {@link #judged}; empty when neither is for this stamp.
   */
  Optional<Boolean> events12(MissionRef ref, LedgerStamp stamp) {
    Optional<Entry> entry = lookup(ref, stamp);
    if (entry.isPresent()) {
      return Optional.of(entry.get().ledger() == LedgerState.EVENTS_12);
    }
    Verdict verdict = verdicts.get(ref);
    return verdict != null && verdict.stamp().equals(stamp) ? Optional.of(verdict.events12()) : Optional.empty();
  }

  /** Keeps a verdict judged from the whole log under the stamp, so the next connect or listing does not read the log again for it. */
  boolean judged(MissionRef ref, LedgerStamp stamp, boolean events12) {
    verdicts.put(ref, new Verdict(stamp, events12));
    return events12;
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
    verdicts.keySet().retainAll(live);
    named.keySet().retainAll(live);
    torn.keySet().retainAll(live);
  }

  /** How many times a ledger was reduced. */
  int reductions() {
    return reductions.get();
  }

  int size() {
    return entries.size();
  }

  /** The cursor after the last terminated line: its byte offset, and the digest of that single line (of nothing at offset 0). */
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
