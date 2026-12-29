package org.speckitty.missionstatus.domain.fold;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.model.MissionLedgerLine;
import org.speckitty.missionstatus.domain.wire.OccurrenceTime;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * F0 (FR-030): the one rule by which both services read a terminated line of a ledger. A line is blank, a stored row the ledger reads, or
 * unparseable; nothing else. The raw line is read by {@link StoredLine#read} (I-JSON, a stored row {@code {event_id, idempotency_key?, sent_at, activation_id?, row}},
 * FR-006); then each ledger's rule says which stored rows it reads, and the rest is {@link StoredLine.Unparseable}, with a reason that names
 * no value of the line. An unparseable line answers {@code 409 LEDGER_UNPARSEABLE} on a write route and {@code 409 ledger_unparseable} on a
 * read route; it is a result, never an exception, so any exception on a ledger's path is a defect ({@code SERVICE_FAULT}, #440).
 *
 * <p>The rule checks the members the fold and the identity check read, as the contract types them (a {@code mission_id} is a
 * {@code MissionId}, the {@code wp_id} a projection is keyed by a {@code WpId}, a transition's {@code at} an {@code Instant}, a state
 * name a {@code StateName}), and nothing
 * else; which Mission a row names is the identity check's. The write service validated every row against the contract before it stored it, and the read side tolerates what a newer writer may store where the
 * contract keeps it open (FR-039). It does not validate a stored row against the schema, so no {@code enum} check runs on a stored line: an
 * operational fact of a {@code fact_type} or with a closed value this reader does not know is read and reported (F13), never refused.
 */
public final class LineDecoder {

  /** The work-package row kinds (FR-001): a discriminator value, closed. */
  public static final Set<String> KINDS = Set.of("transition", "annotation", "operational_fact");

  /** The annotation delta members that set a slot (F7), as the contract names them. */
  public static final List<String> SLOTS = List.of("agent", "shell_pid", "shell_pid_created_at", "assignee", "role", "agent_profile",
      "agent_profile_version", "model", "provider", "implementer");

  // the pattern of StateName, its \\s spelled out as ECMA-262 reads it (the JSON Schema dialect), so both services agree with the contract
  private static final java.util.regex.Pattern STATE_NAME = java.util.regex.Pattern.compile(
      "^[^\\t\\n\\u000b\\f\\r \\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff\\u0000-\\u001f\\u007f-\\u009f]+$");
  private static final java.util.regex.Pattern WP_ID = java.util.regex.Pattern.compile("^WP[0-9]{2,}$");
  private static final List<String> DEFINITION_MEMBERS = List.of("lifecycle_id", "definition_ref", "revision");
  private static final List<String> TRANSITION_TEXTS = List.of("reason", "reason_source", "review_ref", "execution_mode");
  private static final List<String> TRANSITION_OBJECTS = List.of("review_result", "evidence", "policy_metadata");

  private LineDecoder() {}

  /** F0 for a raw line of a Mission's work-package ledger ({@code status.events.jsonl}), its newline excluded. */
  public static StoredLine workPackage(byte[] line) {
    return workPackage(StoredLine.read(line));
  }

  /** F0 for a line of a Mission's work-package ledger: a stored row whose row is a work-package row of a known kind, read as the fold reads it. */
  public static StoredLine workPackage(StoredLine line) {
    if (!(line instanceof StoredLine.Stored stored)) return line;
    String fault = workPackageFault(stored.row());
    return fault == null ? line : new StoredLine.Unparseable(fault);
  }

  /** F0 for a raw line of a Mission's own ledger ({@code mission.events.jsonl}), its newline excluded. */
  public static StoredLine mission(byte[] line) {
    return mission(StoredLine.read(line));
  }

  /**
   * F0 for a line of a Mission's own ledger: a stored row whose row is a Mission-level row ({@link MissionLedgerLine}: one of the contract's
   * {@code event_type}s, a text {@code mission_id}, a move that can be read). Whose Mission it names is the identity check's, not this rule's.
   */
  public static StoredLine mission(StoredLine line) {
    if (!(line instanceof StoredLine.Stored stored)) return line;
    Object missionId = stored.row().get("mission_id");
    if (!(missionId instanceof String id) || MissionLedgerLine.of(stored.row(), id) != MissionLedgerLine.Verdict.ROW) {
      return new StoredLine.Unparseable("a stored row that is no Mission-level row");
    }
    return line;
  }

  /** Why a stored row is no work-package row the fold reads; null when it is one. */
  static String workPackageFault(Map<String, Object> row) {
    if (!(row.get("kind") instanceof String kind) || !KINDS.contains(kind)) return "a stored row of no known kind";
    if (!(row.get("mission_id") instanceof String missionId) || !MissionId.valid(missionId)) return "a row without its Mission";
    if (!(row.get("wp_id") instanceof String wpId) || !wpId(wpId)) return "a row without its work package";
    return switch (kind) {
      case "transition" -> transitionFault(row);
      case "annotation" -> annotationFault(row);
      default -> factFault(row);
    };
  }

  private static String transitionFault(Map<String, Object> row) {
    // an applied transition serves its at and actor (F4)
    Object actor = row.get("actor");
    if (!(row.get("at") instanceof String at) || !OccurrenceTime.valid(at) || !text(actor) && !(actor instanceof Map<?, ?>)) return "a transition without its time or actor";
    Object from = row.get("from_lane");
    if (!row.containsKey("from_lane") || !(from == null || stateName(from)) || !stateName(row.get("to_lane"))) return "a transition without its state names";
    if (!(row.get("force") instanceof Boolean)) return "a transition without its force";
    if (!(row.get("definition") instanceof Map<?, ?> definition) || !DEFINITION_MEMBERS.stream().allMatch(member -> text(definition.get(member)))) {
      return "a transition without its definition";
    }
    for (String member : TRANSITION_TEXTS) {
      if (row.get(member) != null && !(row.get(member) instanceof String)) return "a transition member that is no text";
    }
    for (String member : TRANSITION_OBJECTS) {
      if (row.get(member) != null && !(row.get(member) instanceof Map<?, ?>)) return "a transition member that is no object";
    }
    if (row.containsKey("authority") && !(row.get("authority") instanceof Map<?, ?>)) return "an authority that is no object";
    return null;
  }

  private static String annotationFault(Map<String, Object> row) {
    if (!(row.get("delta") instanceof Map<?, ?> delta)) return "an annotation without its delta";
    for (String slot : SLOTS) {
      Object value = delta.get(slot);
      boolean form = "shell_pid".equals(slot) ? value instanceof BigInteger : value instanceof String;
      if (value != null && !form) return "an annotation slot of another form";
    }
    if (delta.containsKey("subtasks")
        && !(delta.get("subtasks") instanceof Map<?, ?> subtasks && subtasks.values().stream().allMatch(LineDecoder::stateName))) {
      return "an annotation's subtasks of another form";
    }
    if (delta.get("review") != null && !(delta.get("review") instanceof Map<?, ?>)) return "an annotation's review that is no object";
    return null;
  }

  private static String factFault(Map<String, Object> row) {
    if (!(row.get("payload") instanceof Map<?, ?> payload) || !text(payload.get("fact_type"))) return "a fact without its payload";
    Object laneEventId = payload.get("lane_event_id");
    if (laneEventId != null && !(laneEventId instanceof String)) return "a fact's lane_event_id that is no text";
    return null;
  }

  /** The contract's {@code WpId}: {@code WP} and at least two digits, at most 64 characters. A projection is keyed by it. */
  public static boolean wpId(String text) {
    return text.length() <= 64 && WP_ID.matcher(text).matches();
  }

  /**
   * The contract's {@code StateName}: an open name of 1 to 64 code points (JSON Schema counts code points, not UTF-16 units), none of them
   * whitespace or a control character.
   */
  static boolean stateName(Object value) {
    return value instanceof String text && text.codePointCount(0, text.length()) <= 64 && STATE_NAME.matcher(text).matches();
  }

  private static boolean text(Object value) {
    return value instanceof String text && !text.isEmpty();
  }
}
