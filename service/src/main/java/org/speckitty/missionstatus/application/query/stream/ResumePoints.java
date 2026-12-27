package org.speckitty.missionstatus.application.query.stream;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;

/**
 * Where the lines holding recently served {@code event_id}s end (Q-6): the internal position after the line, by Mission and
 * {@code event_id}, so that a client resuming from an id the service has just served (an SSE {@code id}, an overview's
 * {@code streamCursor}) is answered with a read from that position instead of a scan of the whole ledger. A position is only a hint: the
 * resume checks it against the ledger (the line ending there must still hash to it) and scans when it does not hold. Bounded: the least
 * recently used positions are forgotten first. Thread-safe.
 */
public final class ResumePoints {

  /** The default number of positions kept across all Missions. */
  public static final int DEFAULT_CAPACITY = 65_536;

  /** An {@code event_id} and the position just after the line holding it. */
  public record Point(String eventId, StreamCursor after) {}

  private record Key(MissionRef ref, String eventId) {}

  private final Map<Key, StreamCursor> points;

  public ResumePoints() {
    this(DEFAULT_CAPACITY);
  }

  public ResumePoints(int capacity) {
    if (capacity < 1) {
      throw new IllegalArgumentException("capacity must be at least 1");
    }
    this.points =
        new LinkedHashMap<>(16, 0.75f, true) {
          private static final long serialVersionUID = 1L;

          @Override
          protected boolean removeEldestEntry(Map.Entry<Key, StreamCursor> eldest) {
            return size() > capacity;
          }
        };
  }

  /** Keeps the position after the line holding {@code eventId}; a later line holding the same id replaces it. */
  public synchronized void record(MissionRef ref, String eventId, StreamCursor after) {
    points.put(new Key(ref, eventId), after);
  }

  public void record(MissionRef ref, Point point) {
    record(ref, point.eventId(), point.after());
  }

  /** The position kept for the id, if any. */
  public synchronized Optional<StreamCursor> find(MissionRef ref, String eventId) {
    return Optional.ofNullable(points.get(new Key(ref, eventId)));
  }

  /** Forgets every position of one Mission (its ledger was found truncated or rewritten). */
  public synchronized void forget(MissionRef ref) {
    points.keySet().removeIf(key -> key.ref().equals(ref));
  }

  /** Forgets every Mission that is not in the set. */
  public synchronized void retainOnly(Set<MissionRef> live) {
    points.keySet().removeIf(key -> !live.contains(key.ref()));
  }

  synchronized int size() {
    return points.size();
  }
}
