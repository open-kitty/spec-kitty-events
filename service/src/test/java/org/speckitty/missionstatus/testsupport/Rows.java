package org.speckitty.missionstatus.testsupport;

/** Text builders for ledger lines, in the shape the write service stores them (#436). */
public final class Rows {

  public static final String ALPHA_ID = "01J01000000000000000000001";
  public static final String BETA_ID = "01J02000000000000000000002";
  public static final String GAMMA_ID = "01J03000000000000000000003";

  private Rows() {}

  /** The name a test gives the Mission of a well-known id (alpha, beta, gamma); any other id is its own name. */
  public static String nameOf(String missionId) {
    return missionId.equals(ALPHA_ID) ? "alpha" : missionId.equals(BETA_ID) ? "beta" : missionId.equals(GAMMA_ID) ? "gamma" : missionId;
  }

  /** The id of the Mission a test names alpha, beta or gamma; any other name is taken to be the id itself. */
  public static String idOf(String name) {
    return switch (name) {
      case "alpha" -> ALPHA_ID;
      case "beta" -> BETA_ID;
      case "gamma" -> GAMMA_ID;
      default -> name;
    };
  }

  /** The definition every lane row of these builders references. */
  public static final String DEFINITION =
      "{\"definition_ref\":\"charter:software-dev\",\"lifecycle_id\":\"software-dev\",\"revision\":\"1\"}";

  /**
   * One terminated transition line in the stored form the write service writes (#436): {@code {event_id, row}} with the row's {@code kind}
   * and its {@code definition}, in JCS. A {@code from} of {@code planned} or null is written as {@code from_lane: null}, the first row of a
   * work package entering from no state, so a fixture that starts a work package "from planned" holds the state it moves to.
   */
  public static String status(String eventId, String at, String wpId, String from, String to) {
    String fromLane = from == null || from.equals("planned") ? "null" : "\"" + from + "\"";
    return stored(eventId, "{\"actor\":\"claude\",\"at\":\"" + at + "\",\"definition\":" + DEFINITION + ",\"evidence\":null,"
        + "\"execution_mode\":\"worktree\",\"force\":false,\"from_lane\":" + fromLane + ",\"kind\":\"transition\",\"mission_id\":\"" + ALPHA_ID + "\",\"reason\":null,\"review_ref\":null,"
        + "\"to_lane\":\"" + to + "\",\"wp_id\":\"" + wpId + "\"}");
  }

  /** One terminated stored line {@code {event_id, row, sent_at}} (#436, Q-5) around a row given as JSON text (in JCS when the row is). */
  public static String stored(String eventId, String row) {
    return "{\"event_id\":\"" + eventId + "\",\"row\":" + row + ",\"sent_at\":\"" + SENT_AT + "\"}\n";
  }

  /** The writer's send time every stored line of these builders carries (Q-5). */
  public static final String SENT_AT = "2026-09-01T10:00:01+00:00";

  /**
   * The stored line (#436) of a terminated flat work-package row written as JSON text: its {@code event_id} (and {@code idempotency_key})
   * beside the rest as {@code row}, the row's {@code kind} set ({@code transition} for a row with a {@code definition} and no kind), in JCS.
   * A test that writes a row by hand writes it flat and stores it through this.
   */
  public static String nest(String flatLine) {
    @SuppressWarnings("unchecked")
    java.util.Map<String, Object> flat = (java.util.Map<String, Object>) org.speckitty.missionstatus.domain.wire.WireValues.value(
        org.speckitty.missionstatus.domain.wire.WireJson.parse(flatLine.strip()));
    java.util.Map<String, Object> row = new java.util.LinkedHashMap<>(flat);
    java.util.Map<String, Object> stored = new java.util.LinkedHashMap<>();
    stored.put("event_id", row.remove("event_id"));
    if (row.containsKey("idempotency_key")) stored.put("idempotency_key", row.remove("idempotency_key"));
    stored.put("sent_at", row.containsKey("sent_at") ? row.remove("sent_at") : SENT_AT);
    row.putIfAbsent("kind", "transition");
    row.putIfAbsent("mission_id", ALPHA_ID);
    stored.put("row", row);
    return new String(org.speckitty.missionstatus.domain.wire.WireValues.line(stored), java.nio.charset.StandardCharsets.UTF_8);
  }

  /** One terminated 12.x lane row (no {@code definition}, flat): a line the one fold cannot read (F0, {@code ledger_unparseable}). */
  public static String events12(String eventId, String at, String wpId, String from, String to) {
    return "{\"actor\":\"claude\",\"at\":\"" + at + "\",\"event_id\":\"" + eventId + "\",\"evidence\":null,\"execution_mode\":\"worktree\",\"force\":false,"
        + "\"from_lane\":\"" + from + "\",\"reason\":null,\"review_ref\":null,\"to_lane\":\"" + to + "\",\"wp_id\":\"" + wpId + "\"}\n";
  }

  /**
   * One terminated row that moves no work package: since #436 WP04 a Mission-level row belongs to the Mission's own ledger and is a line the
   * work-package ledger cannot read (F0), so the rows these tests once wrote as Mission-level rows are annotations of {@code WP99} whose note
   * is {@code type}.
   */
  public static String lifecycle(String eventId, String type, String at) {
    return stored(eventId, "{\"actor\":\"claude\",\"at\":\"" + at + "\",\"delta\":{\"note\":\"" + type + "\"},\"kind\":\"annotation\",\"mission_id\":\"" + ALPHA_ID + "\",\"wp_id\":\"WP99\"}");
  }

  /** One terminated annotation line for a work package, stored like {@link #status}. */
  public static String annotation(String eventId, String at, String wpId) {
    return stored(eventId, "{\"actor\":\"claude\",\"at\":\"" + at + "\",\"delta\":{\"note\":\"hello\"},\"kind\":\"annotation\",\"mission_id\":\"" + ALPHA_ID + "\",\"wp_id\":\"" + wpId + "\"}");
  }

  /** Another row that moves no work package (see {@link #lifecycle}). */
  public static String unknownType(String eventId) {
    return lifecycle(eventId, "DecisionPointOpened", "2026-09-01T10:00:00+00:00");
  }

  /**
   * The ledger text as the Mission {@code missionId} holds it: the builders write alpha's {@code mission_id} (a stored row names its
   * Mission, FR-006), and a fixture of another Mission gets its own id in its place. The ids are of one length, so every offset is kept.
   */
  public static String forMission(String missionId, String text) {
    return text == null || missionId.equals(ALPHA_ID) || missionId.length() != ALPHA_ID.length() ? text : text.replace("\"mission_id\":\"" + ALPHA_ID + "\"", "\"mission_id\":\"" + missionId + "\"");
  }

  /** The Nth event id (26 characters, ULID alphabet). */
  public static String id(int n) {
    return String.format("%026d", n);
  }
}
