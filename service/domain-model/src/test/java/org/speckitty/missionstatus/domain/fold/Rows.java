package org.speckitty.missionstatus.domain.fold;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.speckitty.missionstatus.domain.wire.StoredLine;
import org.speckitty.missionstatus.domain.wire.WireValues;

/** Stored lines for the fold's tests: each row is built as the write contract types it and read back through the one line reader. */
final class Rows {

  static final String MISSION = "01J0000000000000000000MSN1";
  static final Map<String, Object> DEFINITION = Map.of("lifecycle_id", "software-dev", "definition_ref", "kitty-specs/demo/mission-type/",
      "revision", "sha256:5b1e2c4a");

  private Rows() {}

  /** An event_id of the ULID form whose order follows {@code n}. */
  static String id(int n) {
    return String.format("01J00000000000000000%06d", n);
  }

  static Map<String, Object> transition(String wp, String from, String to) {
    Map<String, Object> row = base("transition", wp);
    row.put("from_lane", from);
    row.put("to_lane", to);
    row.put("force", false);
    row.put("definition", DEFINITION);
    return row;
  }

  static Map<String, Object> annotation(String wp, Map<String, Object> delta) {
    Map<String, Object> row = base("annotation", wp);
    row.put("delta", delta);
    return row;
  }

  static Map<String, Object> fact(String wp, Map<String, Object> payload) {
    Map<String, Object> row = base("operational_fact", wp);
    row.put("run_id", "run-1");
    row.put("payload", payload);
    return row;
  }

  static Map<String, Object> base(String kind, String wp) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("kind", kind);
    row.put("mission_id", MISSION);
    row.put("wp_id", wp);
    row.put("at", "2026-12-26T10:00:00+00:00");
    row.put("actor", "claude");
    return row;
  }

  static Map<String, Object> with(Map<String, Object> row, String member, Object value) {
    Map<String, Object> copy = new LinkedHashMap<>(row);
    copy.put(member, value);
    return copy;
  }

  /** The writer's send time every stored line of these tests carries (Q-5). */
  static final String SENT_AT = "2026-12-26T10:00:01+00:00";

  /** The stored line {@code {event_id, sent_at, row}} as written. */
  static StoredLine line(String eventId, Map<String, Object> row) {
    Map<String, Object> stored = new LinkedHashMap<>();
    stored.put("event_id", eventId);
    stored.put("sent_at", SENT_AT);
    stored.put("row", row);
    return StoredLine.read(WireValues.jcs(stored));
  }

  static StoredLine raw(String text) {
    return StoredLine.read(text.getBytes(StandardCharsets.UTF_8));
  }

  /** Every order of {@code lines} (they are few). */
  static List<List<StoredLine>> permutations(List<StoredLine> lines) {
    List<List<StoredLine>> out = new ArrayList<>();
    permute(new ArrayList<>(lines), 0, out);
    return out;
  }

  private static void permute(List<StoredLine> lines, int from, List<List<StoredLine>> out) {
    if (from == lines.size()) {
      out.add(List.copyOf(lines));
      return;
    }
    for (int i = from; i < lines.size(); i++) {
      java.util.Collections.swap(lines, from, i);
      permute(lines, from + 1, out);
      java.util.Collections.swap(lines, from, i);
    }
  }

  static FoldedLedger fold(List<StoredLine> lines) {
    LedgerFold.Result result = LedgerFold.workPackages(lines);
    if (!(result instanceof LedgerFold.Read read)) throw new AssertionError("not read: " + result);
    return read.ledger();
  }
}
