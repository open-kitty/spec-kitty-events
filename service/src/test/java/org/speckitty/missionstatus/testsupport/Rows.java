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
        + "\"execution_mode\":\"worktree\",\"force\":false,\"from_lane\":" + fromLane + ",\"kind\":\"transition\",\"reason\":null,\"review_ref\":null,"
        + "\"to_lane\":\"" + to + "\",\"wp_id\":\"" + wpId + "\"}");
  }

  /** One terminated stored line {@code {event_id, row}} (#436) around a row given as JSON text (in JCS when the row is). */
  public static String stored(String eventId, String row) {
    return "{\"event_id\":\"" + eventId + "\",\"row\":" + row + "}\n";
  }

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
    row.putIfAbsent("kind", "transition");
    stored.put("row", row);
    return new String(org.speckitty.missionstatus.domain.wire.WireValues.line(stored), java.nio.charset.StandardCharsets.UTF_8);
  }

  /** One terminated 12.x lane row (no {@code definition}): 13.0.0 refuses the Mission whose log holds one ({@code EVENTS_12_LOG}). */
  public static String events12(String eventId, String at, String wpId, String from, String to) {
    return "{\"actor\":\"claude\",\"at\":\"" + at + "\",\"event_id\":\"" + eventId + "\",\"evidence\":null,\"execution_mode\":\"worktree\",\"force\":false,"
        + "\"from_lane\":\"" + from + "\",\"reason\":null,\"review_ref\":null,\"to_lane\":\"" + to + "\",\"wp_id\":\"" + wpId + "\"}\n";
  }

  /** One terminated Mission-level row (an envelope row with an {@code event_type}). */
  public static String lifecycle(String eventId, String type, String at) {
    return "{\"event_id\":\"" + eventId + "\",\"event_type\":\"" + type + "\",\"timestamp\":\"" + at + "\"}\n";
  }

  /** One terminated annotation line for a work package, stored like {@link #status}. */
  public static String annotation(String eventId, String at, String wpId) {
    return stored(eventId, "{\"actor\":\"claude\",\"at\":\"" + at + "\",\"delta\":{\"note\":\"hello\"},\"kind\":\"annotation\",\"wp_id\":\"" + wpId + "\"}");
  }

  /** A decision-point row: a Mission-level row like any other, recorded and served as written. */
  public static String unknownType(String eventId) {
    return "{\"event_id\":\"" + eventId + "\",\"event_type\":\"DecisionPointOpened\",\"timestamp\":\"2026-09-01T10:00:00Z\"}\n";
  }

  /** The Nth event id (26 characters, ULID alphabet). */
  public static String id(int n) {
    return String.format("%026d", n);
  }
}
