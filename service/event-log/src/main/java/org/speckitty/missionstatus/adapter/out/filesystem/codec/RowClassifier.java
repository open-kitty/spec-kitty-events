package org.speckitty.missionstatus.adapter.out.filesystem.codec;

import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.speckitty.missionstatus.domain.model.Actor;
import org.speckitty.missionstatus.domain.model.CanonicalKey;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.FactForm;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MalformedReason;
import org.speckitty.missionstatus.domain.model.MissionEvent;
import org.speckitty.missionstatus.domain.model.PyText;
import org.speckitty.missionstatus.domain.model.ReferencedEvent;
import org.speckitty.missionstatus.domain.model.TransitionDetail;

/**
 * Which kind of row a parsed JSON object is, in the order the Python readers decide it
 * ({@code specify_cli.status.store._partition_event_stream_from_text}, which calls {@code spec_kitty_events.diary}'s
 * {@code StatusEvent.from_dict} and {@code InnerStateChanged.from_dict}, and {@code parse_diary}):
 *
 * <ol>
 *   <li>a {@code kind} that is not null: {@code "annotation"} is an annotation row (validated like {@code InnerStateChanged.from_dict});
 *       {@code "operational_fact"} is an operational fact (validated like {@code OperationalFactRow}, spec-kitty-events#379, by
 *       {@link OperationalFactRows}); any other value, of any type, is an unknown kind and malformed;
 *   <li>a non-lane row is a Mission-level row, recorded as it stands and never interpreted: an {@code event_name} starting
 *       {@code retrospective.}, a {@code type} of one of the three retrospective lifecycle events, or any row that has an {@code event_type}
 *       key (the package skips them in place; they move no work package);
 *   <li>a row without a {@code definition} (absent or null) was written for Events 12 and is {@link MalformedReason#EVENTS_12} (13.0.0 reads
 *       none), whatever else it holds: {@code parse_diary} decides on the {@code definition} alone, so an empty object is one too;
 *   <li>everything else must decode as a lane transition ({@code StatusEvent.from_dict}) carrying a non-null {@code definition}
 *       (spec-kitty-events#377): its state names are open and its {@code from_lane} may be null; a missing key or a bad nested value makes
 *       the row malformed.
 * </ol>
 *
 * A JSON value that is not an object is {@link MalformedReason#NOT_OBJECT}. An object that is no usable row (the third case above, and an
 * unknown {@code kind}) is {@link MalformedReason#UNUSABLE_ROW}: Python's {@code poll_once} raises only on invalid JSON and on a non-object
 * and hands every other object on, so a stream skips such a row and a request route refuses it like any malformed line. Nothing here
 * keeps text of the row in a diagnostic.
 *
 * <p>The scalars the Events contract types are read as it types them (spec-kitty-events #298, operator re-ruling of 2026-12-01; read
 * side #328, operator ruling "Read side follows"; core's status reader applies the same rules): a {@code wp_id} must be text on a
 * transition and on an annotation, an annotation's {@code at} must not be a JSON float, and {@code delta.release_runtime_claim} must be
 * a boolean or null. Each refusal makes the row {@link MalformedReason#UNUSABLE_ROW}.
 */
final class RowClassifier {

  private static final LineKind.Malformed UNUSABLE_ROW = new LineKind.Malformed(MalformedReason.UNUSABLE_ROW);
  private static final LineKind.Malformed EVENTS_12 = new LineKind.Malformed(MalformedReason.EVENTS_12);
  private static final String ANNOTATION_KIND = "annotation";
  private static final String FACT_KIND = "operational_fact";
  private static final Pattern ULID = Pattern.compile("^[0-9A-HJKMNP-TV-Z]{26}$", Pattern.UNIX_LINES);
  private static final Pattern PYTHON_INT = Pattern.compile("^[+-]?\\d+(?:_\\d+)*$", Pattern.UNICODE_CHARACTER_CLASS);
  private static final Set<String> RETROSPECTIVE_TYPES = Set.of("RetrospectiveCaptured", "RetrospectiveCaptureFailed", "RetrospectiveSkipped");
  private static final List<String> STATUS_REQUIRED = List.of("event_id", "wp_id", "from_lane", "to_lane", "at", "actor", "force", "execution_mode");

  private RowClassifier() {}

  /** The kind of a parsed document: not an object, or the kind of the row. */
  static LineKind classify(Object document) {
    if (!(document instanceof Map<?, ?> map)) {
      return new LineKind.Malformed(MalformedReason.NOT_OBJECT);
    }
    @SuppressWarnings("unchecked")
    Map<String, Object> row = (Map<String, Object>) map;
    Object kind = row.get("kind");
    if (kind != null) {
      if (ANNOTATION_KIND.equals(kind)) {
        return annotation(row);
      }
      return FACT_KIND.equals(kind) ? OperationalFactRows.classify(row) : UNUSABLE_ROW;
    }
    if (isNonLane(row)) {
      return mission(row);
    }
    // A non-null definition makes a referenced row (spec-kitty-events#377). A row without one was written for Events 12, whatever else it
    // holds or lacks: parse_diary sets it aside on row.get("definition") is None alone, before StatusEvent.from_dict looks at the rest.
    return row.get("definition") != null ? referenced(row) : EVENTS_12;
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
   * A referenced row ({@code StatusEvent.from_dict} with a {@code definition}, spec-kitty-events#377): the required lane-row members, a non-empty text {@code event_id} and {@code at}, a text {@code wp_id}, a definition of exactly three well-formed text members, and
   * open state names ({@code from_lane} may be null: no state held). Any other refusal is the 12.x row's (actor, evidence, review result).
   */
  private static LineKind referenced(Map<String, Object> row) {
    for (String key : STATUS_REQUIRED) {
      if (!row.containsKey(key)) {
        return UNUSABLE_ROW;
      }
    }
    if (!(row.get("event_id") instanceof String eventId)
        || eventId.isEmpty()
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
        || !validEvidence(row.get("evidence"))
        || !validReviewResult(row.get("review_result"))) {
      return UNUSABLE_ROW;
    }
    String canonicalKey = CanonicalKey.of(row);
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
    if (!(row.get("event_id") instanceof String eventId) || !ULID.matcher(eventId).find()) {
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

  private static boolean validDelta(Object delta) {
    if (!(delta instanceof Map<?, ?> map)) {
      return false;
    }
    return validSubtasks(map.get("subtasks"))
        && validOverride(map.get("review"))
        && validPythonInt(map.get("shell_pid"))
        && validList(map.get("tracker_refs"))
        && validList(map.get("tracker_refs_replace"))
        && validReleaseFlag(map.get("release_runtime_claim"));
  }

  /** {@code release_runtime_claim} is a boolean; null reads as absent; anything else is refused, not {@code bool()}-coerced (#298). */
  private static boolean validReleaseFlag(Object value) {
    return value == null || value instanceof Boolean;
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

  private static boolean validOverride(Object review) {
    if (review == null) {
      return true;
    }
    return review instanceof Map<?, ?> map && hasKeys(map, "at", "actor", "wp_id", "reason");
  }

  /** {@code int(value)} must not raise (Python's {@code ValueError}, {@code TypeError}, and the {@code OverflowError} of infinity). */
  private static boolean validPythonInt(Object value) {
    return switch (value) {
      case null -> true;
      case Boolean flag -> true;
      case BigInteger integer -> true;
      case Double number -> !number.isNaN() && !number.isInfinite();
      case String string -> PYTHON_INT.matcher(PyText.strip(string)).matches();
      default -> false;
    };
  }

  /** {@code list(value)} must not raise: a list, a string and an object can be iterated. */
  private static boolean validList(Object value) {
    return value == null || value instanceof List<?> || value instanceof String || value instanceof Map<?, ?>;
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

  /** {@code DoneEvidence.from_dict}, applied only to a truthy value. */
  private static boolean validEvidence(Object evidence) {
    if (!truthy(evidence)) {
      return true;
    }
    if (!(evidence instanceof Map<?, ?> map) || !(map.get("review") instanceof Map<?, ?> review) || !hasKeys(review, "reviewer", "verdict", "reference")) {
      return false;
    }
    return validElements(map, "repos", "repo", "branch", "commit") && validElements(map, "verification", "command", "result", "summary");
  }

  /**
   * {@code [Item.from_dict(x) for x in data.get(key, [])]}: absent is an empty list; a list is checked element by element; an empty
   * object or string iterates nothing; anything else raises.
   */
  private static boolean validElements(Map<?, ?> evidence, String key, String... required) {
    if (!evidence.containsKey(key)) {
      return true;
    }
    return switch (evidence.get(key)) {
      case List<?> list -> list.stream().allMatch(element -> element instanceof Map<?, ?> map && hasKeys(map, required));
      case Map<?, ?> map -> map.isEmpty();
      case String string -> string.isEmpty();
      case null, default -> false;
    };
  }

  /** {@code ReviewResult.from_dict}, applied only to a truthy value. */
  private static boolean validReviewResult(Object reviewResult) {
    return !truthy(reviewResult) || (reviewResult instanceof Map<?, ?> map && hasKeys(map, "reviewer", "verdict", "reference"));
  }

  private static boolean hasKeys(Map<?, ?> map, String... keys) {
    for (String key : keys) {
      if (!map.containsKey(key)) {
        return false;
      }
    }
    return true;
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
