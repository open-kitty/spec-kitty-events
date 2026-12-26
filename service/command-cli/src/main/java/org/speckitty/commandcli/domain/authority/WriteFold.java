package org.speckitty.commandcli.domain.authority;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * The write fold of a Mission's work-package ledger (FR-008, FR-016, FR-020): what the record holds per work package, read in record order,
 * ascending {@code event_id}, never by line position. Every line must be a stored work-package row ({@link LogLine.Stored}); a line that is
 * not (not I-JSON, a flat row such as an Events 12 row, a row of no known kind, a transition without its state names) makes the ledger
 * unreadable ({@link UnreducibleLog}, answered {@code LEDGER_UNPARSEABLE}). Lines that share an {@code event_id} and are JCS-equal are one
 * row and fold once; lines that share one and are not are a conflicting identity: none of them folds and none is chosen by its position.
 * The transitions then fold by record continuity: a transition applies when its {@code from_lane} names the state held for its work package
 * (null: none). Annotations and operational facts move no state. The result is the same for every order of the same lines.
 */
public final class WriteFold {
  static final Set<String> KINDS = Set.of("transition", "annotation", "operational_fact");

  private WriteFold() {}

  public static FoldView fold(Iterable<LogLine> lines) {
    Map<String, List<LogLine.Stored>> byId = new TreeMap<>();
    for (LogLine line : lines) {
      switch (line) {
        case LogLine.Blank ignored -> { }
        case LogLine.Stored stored -> {
          readable(stored.row());
          byId.computeIfAbsent(stored.eventId(), id -> new ArrayList<>()).add(stored);
        }
        case LogLine.Value ignored -> throw new UnreducibleLog("a line that is no stored work-package row");
        case LogLine.Unparseable ignored -> throw new UnreducibleLog("a line that is no I-JSON");
      }
    }
    Set<String> conflicts = new HashSet<>();
    Map<String, String> held = new LinkedHashMap<>();
    for (Map.Entry<String, List<LogLine.Stored>> group : byId.entrySet()) {
      if (!jcsEqual(group.getValue())) {
        conflicts.add(group.getKey());
        continue;
      }
      Map<String, Object> row = group.getValue().getFirst().row();
      if (!"transition".equals(row.get("kind"))) continue;
      String wpId = (String) row.get("wp_id");
      if (Objects.equals(held.get(wpId), row.get("from_lane"))) held.put(wpId, (String) row.get("to_lane"));
    }
    Map<String, WpWriteState> states = new LinkedHashMap<>();
    held.forEach((wpId, state) -> states.put(wpId, new WpWriteState(state)));
    return new FoldView(states, conflicts);
  }

  /** Whether every line of a group is the same stored row, byte for byte as JCS (FR-025). */
  private static boolean jcsEqual(List<LogLine.Stored> group) {
    LogLine.Stored first = group.getFirst();
    return group.stream().allMatch(first::sameAs);
  }

  /** The members the fold reads must be of their form; the rest of a stored row is the reader's (WP04's one line decoder). */
  private static void readable(Map<String, Object> row) {
    if (!(row.get("kind") instanceof String kind) || !KINDS.contains(kind) || !(row.get("wp_id") instanceof String)) {
      throw new UnreducibleLog("a stored row of no known kind or work package");
    }
    if ("transition".equals(kind) && (!(row.get("to_lane") instanceof String) || !(row.get("from_lane") == null
        || row.get("from_lane") instanceof String) || !row.containsKey("from_lane"))) {
      throw new UnreducibleLog("a transition without its state names");
    }
  }
}
