package org.speckitty.commandcli.domain.authority;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.speckitty.missionstatus.domain.model.CanonicalKey;
import org.speckitty.missionstatus.domain.model.CodePoints;

/**
 * The write fold: what the record holds per work package, read as the package's reader reads an Events 13 log, and the proof that the log
 * can be read at all. Every row is parsed with the reader's rules ({@link StatusRowShape}, the actor decoder, the tolerant fact reader), so
 * a log the reader refuses is {@link UnreducibleLog} here too. A transition row without a {@code definition} was written for Events 12, and
 * the whole log is refused ({@link Events12Log}; Operator ruling of 25 December 2026). Transition rows sharing an {@code event_id} keep
 * the canonical minimum ({@code diary._dedup_referenced}, the one {@link CanonicalKey}); the rest fold by record-level continuity
 * ({@code diary._fold_continuity}): in {@link RecordKey} order, a row applies when its {@code from_lane} names the state the record holds
 * for its work package (null: none). Annotations and operational facts move no state: they are read and nothing else. No lifecycle
 * projection is computed.
 */
public final class WriteFold {
  private WriteFold() {}

  /**
   * Folds the decoded lines of a log. A log that holds an Events 12 row is {@link Events12Log} even when another of its lines cannot be
   * parsed: the Events 12 scan reads every parsed line first, and only then is an unparseable line {@link UnreducibleLog}.
   */
  public static FoldView fold(Iterable<LogLine> lines) {
    List<Map<String, Object>> rows = new ArrayList<>();
    boolean unparseable = false;
    for (LogLine line : lines) {
      switch (line) {
        case LogLine.Blank ignored -> { }
        case LogLine.Value value -> rows.add(value.row());
        case LogLine.Unparseable ignored -> unparseable = true;
      }
    }
    if (rows.stream().anyMatch(WriteFold::events12Row)) throw new Events12Log();
    if (unparseable) throw new UnreducibleLog("Invalid JSON in status log");
    return fold(rows);
  }

  public static FoldView fold(List<Map<String, Object>> rows) {
    try {
      return foldRows(rows);
    } catch (UnreducibleLog exception) {
      throw exception;
    } catch (RuntimeException exception) {
      throw new UnreducibleLog("Invalid status event structure: " + exception.getMessage());
    }
  }

  /** Whether the rows hold a transition row without a {@code definition}: a row written for Events 12. */
  public static boolean holdsEvents12Rows(Iterable<LogLine> lines) {
    for (LogLine line : lines) {
      if (line instanceof LogLine.Value value && events12Row(value.row())) return true;
    }
    return false;
  }

  private static boolean events12Row(Map<String, Object> row) {
    return row.get("kind") == null && StatusRowShape.nonLaneMarker(row).isEmpty() && !StatusRowShape.referenced(row);
  }

  private static FoldView foldRows(List<Map<String, Object>> rows) {
    if (rows.stream().anyMatch(WriteFold::events12Row)) throw new Events12Log();
    Map<String, Transition> unique = new LinkedHashMap<>();
    Map<String, RecordKey> lastRows = new LinkedHashMap<>();
    for (Map<String, Object> row : rows) {
      Object kind = row.get("kind");
      if (kind != null) {
        if ("annotation".equals(kind)) readAnnotation(row);
        else if (OperationalFactShape.KIND.equals(kind)) readFact(row);
        else throw new UnreducibleLog("Unknown event kind " + kind);
      } else if (StatusRowShape.nonLaneMarker(row).isEmpty()) {
        Transition transition = new Transition(row);
        unique.merge(transition.id(), transition, (left, right) -> CANONICAL_ORDER.compare(left, right) <= 0 ? left : right);
        lastRows.merge(transition.wpId(), transition.recordKey(), (left, right) -> left.compareTo(right) >= 0 ? left : right);
      }
    }
    List<Transition> ordered = new ArrayList<>(unique.values());
    ordered.sort(Comparator.comparing(Transition::recordKey));
    Map<String, String> held = new LinkedHashMap<>();
    for (Transition event : ordered) {
      if (Objects.equals(held.get(event.wpId()), event.fromName())) held.put(event.wpId(), event.toName());
    }
    Map<String, WpWriteState> result = new LinkedHashMap<>();
    lastRows.forEach((wpId, lastRow) -> result.put(wpId, new WpWriteState(held.get(wpId), lastRow)));
    return new FoldView(result);
  }

  /** The package's {@code _canonical_key} order, by which a group of rows sharing an id keeps its canonical-minimum row. */
  private static final Comparator<Transition> CANONICAL_ORDER =
      Comparator.comparing((Transition event) -> CanonicalKey.of(event.row()), CodePoints::compare);

  /** An annotation moves no state; the fold only proves the reader can read it ({@code InnerStateChanged.from_dict}). */
  private static void readAnnotation(Map<String, Object> row) {
    StatusRowShape.annotation(row, StatusRowShape.Scope.READ_BACK).ifPresent(field -> { throw new IllegalArgumentException("status row field " + field + " cannot be read"); });
    if (!(row.get("delta") instanceof Map<?, ?>)) throw new IllegalArgumentException("an annotation's delta cannot be read");
  }

  /**
   * An operational fact moves no state; the fold only proves the reader can read it, as the reader reads it
   * ({@code operational_fact.read_fact}, tolerant). A fact of a later producer (an unknown member, {@code fact_type} or closed value) is
   * readable; the new fact a write appends is held to the strict shape at the edge.
   */
  private static void readFact(Map<String, Object> row) {
    if (!OperationalFactShape.readable(row)) throw new IllegalArgumentException("an operational fact cannot be read");
  }

  static String text(Object value) {
    return value == null ? null : String.valueOf(value);
  }

  /** A parsed transition row of an Events 13 log: referenced, so its {@code event_id} and {@code at} are non-empty strings. */
  record Transition(Map<String, Object> row) {
    Transition {
      row = new LinkedHashMap<>(row);
      StatusRowShape.transition(row, StatusRowShape.Scope.READ_BACK).ifPresent(field -> { throw new IllegalArgumentException("status row field " + field + " cannot be read"); });
      row.put("actor", Actors.decode(row.get("actor")));
    }

    String id() { return (String) row.get("event_id"); }
    String wpId() { return (String) row.get("wp_id"); }
    /** The state the row leaves, as written; null when it holds none. */
    String fromName() { return text(row.get("from_lane")); }
    String toName() { return text(row.get("to_lane")); }
    RecordKey recordKey() { return RecordKey.of(row); }
  }
}
