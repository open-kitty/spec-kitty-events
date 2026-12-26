package org.speckitty.missionstatus.adapter.out.filesystem.codec;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.speckitty.missionstatus.domain.model.Actor;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.FactForm;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MalformedReason;
import org.speckitty.missionstatus.domain.model.MissionEvent;
import org.speckitty.missionstatus.domain.model.PyText;
import org.speckitty.missionstatus.domain.model.ReferencedEvent;
import org.speckitty.missionstatus.domain.model.TransitionDetail;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * Which kind of row a ledger line is (#436, T022). A line is a stored row {@code {event_id, idempotency_key?, row}} (FR-006): a Mission-level
 * row when its row has an {@code event_type} and no {@code kind}, else a work-package row classified by its row's {@code kind}
 * ({@link #classifyStored}): {@code transition} is a referenced row ({@link ReferencedEvent}),
 * {@code annotation} an annotation, {@code operational_fact} an operational fact ({@link OperationalFactRows}); any other kind is
 * {@link MalformedReason#UNUSABLE_ROW}. The row's members are read as the contract types them; the write service validated them against
 * the contract before it stored them, so this reader only refuses what it cannot read. A JSON object that is not a stored row
 * ({@link #classifyFlat}) is a Mission-level row when it has an {@code event_type} (or is a Retrospective row), and otherwise a row of an
 * earlier release: one without a {@code definition} was written for Events 12 ({@link MalformedReason#EVENTS_12}), and any other is
 * {@link MalformedReason#UNUSABLE_ROW}. A JSON value that is not an object is {@link MalformedReason#NOT_OBJECT}. Nothing here keeps text
 * of the row in a diagnostic.
 */
final class RowClassifier {

  private static final LineKind.Malformed UNUSABLE_ROW = new LineKind.Malformed(MalformedReason.UNUSABLE_ROW);
  private static final LineKind.Malformed EVENTS_12 = new LineKind.Malformed(MalformedReason.EVENTS_12);
  private static final String TRANSITION_KIND = "transition";
  private static final String ANNOTATION_KIND = "annotation";
  private static final String FACT_KIND = "operational_fact";
  private static final Pattern ULID = Pattern.compile("^[0-9A-HJKMNP-TV-Z]{26}$");
  private static final Set<String> RETROSPECTIVE_TYPES = Set.of("RetrospectiveCaptured", "RetrospectiveCaptureFailed", "RetrospectiveSkipped");
  private static final List<String> STATUS_REQUIRED = List.of("event_id", "wp_id", "from_lane", "to_lane", "at", "actor", "force", "definition");

  private RowClassifier() {}

  /**
   * The kind of a stored row: a Mission-level row ({@code StoredMissionRow}, #436) when its row has an {@code event_type} and no
   * {@code kind}, served as the stored document; otherwise the kind its row names, read with the stored {@code event_id} (and key) beside its
   * members.
   */
  static LineKind classifyStored(StoredLine.Stored stored) {
    if (!stored.row().containsKey("kind") && stored.row().get("event_type") instanceof String type) {
      Map<String, Object> document = new LinkedHashMap<>();
      document.put("event_id", stored.eventId());
      if (stored.idempotencyKey() != null) document.put("idempotency_key", stored.idempotencyKey());
      document.put("row", stored.row());
      return new LineKind.Mission(new MissionEvent(stored.eventId(), type, text(stored.row().get("at")), document,
          new String(stored.canonical(), StandardCharsets.UTF_8)));
    }
    Map<String, Object> row = new LinkedHashMap<>(stored.row());
    row.put("event_id", stored.eventId());
    if (stored.idempotencyKey() != null) row.put("idempotency_key", stored.idempotencyKey());
    return switch (row.get("kind") instanceof String kind ? kind : "") {
      case TRANSITION_KIND -> referenced(row, new String(stored.canonical(), StandardCharsets.UTF_8));
      case ANNOTATION_KIND -> annotation(row);
      case FACT_KIND -> OperationalFactRows.classify(row);
      default -> UNUSABLE_ROW;
    };
  }

  /** The kind of a parsed JSON value that is not a stored row: not an object, a Mission-level row, or a row of an earlier release. */
  static LineKind classifyFlat(Object document) {
    if (!(document instanceof Map<?, ?> map)) {
      return new LineKind.Malformed(MalformedReason.NOT_OBJECT);
    }
    @SuppressWarnings("unchecked")
    Map<String, Object> row = (Map<String, Object>) map;
    if (row.get("kind") == null && isNonLane(row)) {
      return mission(row);
    }
    return row.get("kind") == null && row.get("definition") == null ? EVENTS_12 : UNUSABLE_ROW;
  }

  // ---- non-lane rows --------------------------------------------------------------------------------------------------------

  private static boolean isNonLane(Map<String, Object> row) {
    return (row.get("event_name") instanceof String name && name.startsWith("retrospective."))
        || (row.get("type") instanceof String type && RETROSPECTIVE_TYPES.contains(type))
        || row.containsKey("event_type");
  }

  /** A Mission-level row: its id, type and time as text where it has them ({@link MissionEvent}), and the row itself. */
  private static LineKind mission(Map<String, Object> row) {
    String type = firstText(row, "event_type", "type", "event_name");
    return new LineKind.Mission(new MissionEvent(text(row.get("event_id")), type, firstText(row, "timestamp", "at"), row));
  }

  private static String firstText(Map<String, Object> row, String... keys) {
    for (String key : keys) {
      if (row.get(key) instanceof String value) {
        return value;
      }
    }
    return null;
  }

  // ---- lane transitions -----------------------------------------------------------------------------------------------------


  /**
   * A transition row (#377, #436): the required members, a text {@code at} and {@code wp_id}, a definition of exactly three well-formed text
   * members, open state names ({@code from_lane} may be null: no state held) and an actor of the contract's form. {@code canonicalKey} is
   * the JCS form of the stored line, by which lines that share an {@code event_id} are compared (FR-025).
   */
  private static LineKind referenced(Map<String, Object> row, String canonicalKey) {
    for (String key : STATUS_REQUIRED) {
      if (!row.containsKey(key)) {
        return UNUSABLE_ROW;
      }
    }
    if (!(row.get("event_id") instanceof String eventId)
        || !(row.get("at") instanceof String at)
        || at.isEmpty()
        || !(row.get("wp_id") instanceof String wpId)) {
      return UNUSABLE_ROW;
    }
    DefinitionRef definition = OperationalFactRows.definition(row.get("definition"));
    Object from = row.get("from_lane");
    boolean fromValid = from == null || (from instanceof String name && PyText.isOpenStateName(name));
    if (definition == null
        || !fromValid
        || !(row.get("to_lane") instanceof String to)
        || !PyText.isOpenStateName(to)
        || !validActor(row.get("actor"))
        || !(row.get("force") instanceof Boolean)) {
      return UNUSABLE_ROW;
    }
    return new LineKind.Referenced(
        new ReferencedEvent(eventId, at, wpId, (String) from, to, definition, truthy(row.get("force")), text(row.get("reason")), actor(row.get("actor")), detail(row, canonicalKey)));
  }

  /**
   * What the row records beyond the fold's members: the verdict of a truthy {@code review_result}, an object {@code policy_metadata}, the key,
   * and, as written (#411), an object {@code evidence}, a text {@code review_ref}, an object {@code review_result} and a text
   * {@code execution_mode}.
   */
  private static TransitionDetail detail(Map<String, Object> row, String canonicalKey) {
    String verdict = truthy(row.get("review_result")) && row.get("review_result") instanceof Map<?, ?> result ? text(result.get("verdict")) : null;
    return new TransitionDetail(
        verdict,
        object(row.get("policy_metadata")),
        canonicalKey,
        object(row.get("evidence")),
        row.get("review_ref") instanceof String reviewRef ? reviewRef : null,
        object(row.get("review_result")),
        row.get("execution_mode") instanceof String mode ? mode : null);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> object(Object value) {
    return value instanceof Map<?, ?> map ? Collections.unmodifiableMap((Map<String, Object>) map) : null;
  }

  /**
   * {@code decode_actor} and the contract's {@code Actor}: a string is the tool, a validated record is copied field by field (the model
   * is dropped), anything else is no actor. Python {@code str()}-coerces a number, a boolean or a null into text; the contract reads
   * such a value as no actor, and so does this (a null actor must not become a tool called "None").
   */
  static Actor actor(Object value) {
    return switch (value) {
      case String text -> Actor.ofText(text);
      case Map<?, ?> record -> new Actor(text(record.get("tool")), text(record.get("role")), text(record.get("profile")));
      case null, default -> Actor.NONE;
    };
  }


  private static String text(Object value) {
    return value instanceof String string ? string : null;
  }



  // ---- annotations ----------------------------------------------------------------------------------------------------------

  private static LineKind annotation(Map<String, Object> row) {
    for (String key : List.of("event_id", "delta", "wp_id", "at", "actor")) {
      if (!row.containsKey(key)) {
        return UNUSABLE_ROW;
      }
    }
    if (!(row.get("event_id") instanceof String eventId) || !ULID.matcher(eventId).matches()) {
      return UNUSABLE_ROW;
    }
    // #298: the wp_id is text, as the contract types it (a number, boolean, null, list or object is refused, not str()-coerced); an at
    // that is a JSON float is refused. Any other at is str()-coerced by Python and not read here.
    if (!(row.get("wp_id") instanceof String wpId) || row.get("at") instanceof Double) {
      return UNUSABLE_ROW;
    }
    if (!validActor(row.get("actor")) || !validDelta(row.get("delta"))) {
      return UNUSABLE_ROW;
    }
    @SuppressWarnings("unchecked")
    Map<String, Object> delta = (Map<String, Object>) row.get("delta");
    return new LineKind.Annotation(eventId, wpId, text(row.get("at")), actor(row.get("actor")), delta);
  }

  /**
   * The delta members the projections read, as they read them (#436): an object; {@code subtasks} a map of open state names,
   * {@code shell_pid} an integer or null, {@code review} an object or null, and an earlier release's {@code release_runtime_claim} a
   * boolean or null (#298), not coerced.
   */
  private static boolean validDelta(Object delta) {
    if (!(delta instanceof Map<?, ?> map)) {
      return false;
    }
    return validSubtasks(map.get("subtasks")) && (map.get("shell_pid") == null || map.get("shell_pid") instanceof BigInteger)
        && (map.get("review") == null || map.get("review") instanceof Map<?, ?>)
        && (map.get("release_runtime_claim") == null || map.get("release_runtime_claim") instanceof Boolean);
  }

  /**
   * A subtask's status as {@code WPInnerStateDelta.from_dict} reads it (13.0.0, #382): an open name, recorded as written, under the form rule
   * of a state name ({@code open_state_name}: a non-empty string with no whitespace and no non-printable character). There is no vocabulary.
   */
  private static boolean subtaskStatus(Object value) {
    return value instanceof String name && PyText.isOpenStateName(name);
  }

  private static boolean validSubtasks(Object subtasks) {
    if (subtasks == null) {
      return true;
    }
    if (!(subtasks instanceof Map<?, ?> map)) {
      return false;
    }
    return map.values().stream().allMatch(RowClassifier::subtaskStatus);
  }

  // ---- shared validators ----------------------------------------------------------------------------------------------------

  /**
   * {@code decode_actor} (spec-kitty-events 11.5.0): a structured binding has exactly the four keys {@code role}, {@code profile},
   * {@code tool}, {@code model}, or those four plus {@code profile_source} (#263), each with a text or null value. A {@code profile_source}
   * is one of the closed vocabulary or null, and null exactly when {@code profile} is null. Any other value is str()-coerced.
   */
  static boolean validActor(Object actor) {
    return !(actor instanceof Map<?, ?>) || FactForm.structuredActor(actor);
  }

  /** Python truthiness of a parsed JSON value. */
  static boolean truthy(Object value) {
    return switch (value) {
      case null -> false;
      case Boolean flag -> flag;
      case BigInteger integer -> integer.signum() != 0;
      case Double number -> number != 0.0;
      case String string -> !string.isEmpty();
      case List<?> list -> !list.isEmpty();
      case Map<?, ?> map -> !map.isEmpty();
      default -> true;
    };
  }
}
