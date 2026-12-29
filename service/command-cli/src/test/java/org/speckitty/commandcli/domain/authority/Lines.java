package org.speckitty.commandcli.domain.authority;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.speckitty.missionstatus.domain.wire.StoredLine;
import org.speckitty.missionstatus.domain.wire.WireValues;

/** Ledger lines of the work-package ledger, for the fold and judge tests: stored rows {@code {event_id, idempotency_key?, sent_at, activation_id?, row}}. */
public final class Lines {
  public static final String MISSION = "01J6XW9KQT7M0YB3N4R5CQZ2EX";

  private Lines() {}

  /** A transition row of {@code wp} from {@code from} (null: none held) to {@code to}, occurring at {@code at}. */
  public static Map<String, Object> transition(String wp, String from, String to, String at) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("kind", "transition");
    row.put("mission_id", MISSION);
    row.put("wp_id", wp);
    row.put("from_lane", from);
    row.put("to_lane", to);
    row.put("at", at);
    row.put("actor", "claude");
    row.put("force", false);
    row.put("definition", Map.of("lifecycle_id", "software-dev", "definition_ref", "d", "revision", "sha256:0"));
    return row;
  }

  public static Map<String, Object> transition(String wp, String from, String to) {
    return transition(wp, from, to, "2026-12-26T10:00:00+00:00");
  }

  /** An annotation of {@code wp} with a note. */
  public static Map<String, Object> annotation(String wp, String note) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("kind", "annotation");
    row.put("mission_id", MISSION);
    row.put("wp_id", wp);
    row.put("at", "2026-12-26T10:00:00+00:00");
    row.put("actor", "claude");
    row.put("delta", Map.of("note", note));
    return row;
  }

  /** The stored line of {@code row} under {@code eventId} (and {@code key} when not null), as the reader decodes it. */
  public static StoredLine stored(String eventId, String key, Map<String, Object> row) {
    Map<String, Object> stored = new LinkedHashMap<>();
    stored.put("event_id", eventId);
    if (key != null) stored.put("idempotency_key", key);
    stored.put("sent_at", "2026-12-26T10:00:01+00:00");
    stored.put("row", row);
    return decode(new String(WireValues.jcs(stored), StandardCharsets.UTF_8));
  }

  public static StoredLine stored(String eventId, Map<String, Object> row) {
    return stored(eventId, null, row);
  }

  /** One line's text as the codec decodes it. */
  public static StoredLine decode(String line) {
    return new org.speckitty.commandcli.adapter.out.statuslog.EventLogRowCodec().decode(line.getBytes(StandardCharsets.UTF_8)).values().getFirst();
  }

  /** The view the one fold gives of {@code lines}, as the write service reads its ledger before judging a write. */
  public static FoldView view(java.util.List<StoredLine> lines) {
    return FoldView.of(((org.speckitty.missionstatus.domain.fold.LedgerFold.Read) org.speckitty.missionstatus.domain.fold.LedgerFold.workPackages(lines)).ledger());
  }

  /** The id of the n-th row of a test ledger: 26 characters, increasing with n. */
  public static String id(int n) {
    return String.format("01J6XW9KQT7M0YB3N4R5CQ%04d", n);
  }
}
