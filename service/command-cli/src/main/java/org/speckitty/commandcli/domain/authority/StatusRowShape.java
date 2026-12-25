package org.speckitty.commandcli.domain.authority;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The one rule for which status-log rows core's reader accepts, shared by the HTTP edge (a new row) and by {@link WriteFold} (every
 * row of the log, and so the append verifier's read-back). It ports core's {@code read_events} path at {@code 512567ee}:
 * {@code StatusEvent.from_dict} and {@code InnerStateChanged.from_dict} with the dataclasses they build, and the reducer's own
 * assumptions about those fields. Each check names the Python call that fails, and a row is refused exactly when core's reader
 * raises on it. Core's dataclasses never check a field's type; a wrongly typed field fails later, in a coercion, a lookup or the
 * reducer's sort, and that is the failure ported here, so a shape core reads (an integer {@code force}, a string {@code reason})
 * is accepted. Where the package's 13.0.0 reader ({@code spec_kitty_events.diary}) is more open than that, its rule is the one applied:
 * state names and subtask statuses are open names (#377, #382).
 *
 * <p>A refusal is the fixed name of the field, never a value (FR-025). Rows are the decoded JSON values: {@code Map}, {@code List},
 * {@code String}, {@code BigInteger}, {@code Double}, {@code Boolean} and null.
 *
 * <p>One implementation answers at two points of the write order (FR-026). {@link Scope#READ_BACK} is the whole rule: the fold applies it
 * to every row, so it is what the append verifier proves before anything is acknowledged. {@link Scope#EDGE} is the part that can be
 * decided before the authority and the Mission lookup, which are never pre-empted: the contract requires only {@code event_id} of a row
 * (a row that omits a field the reader needs is refused by the read-back, after the authority). There is no lane vocabulary and no
 * done-evidence guard: state and subtask names are open ({@link OpenNames}), and a row's {@code evidence} is checked only as the reader
 * reads it ({@code DoneEvidence.from_dict}), by the read-back. Every shape the edge lets through is therefore either refused by the
 * authority's ledger checks ({@code at}, continuity) or caught by the read-back; none is acknowledged.
 */
public final class StatusRowShape {
  private static final List<String> TRANSITION_REQUIRED =
      List.of("event_id", "wp_id", "from_lane", "to_lane", "at", "actor", "force", "execution_mode");
  private static final List<String> ANNOTATION_REQUIRED = List.of("event_id", "wp_id", "at", "actor", "delta");
  private static final List<String> REVIEW_APPROVAL_KEYS = List.of("reviewer", "verdict", "reference");
  private static final List<String> REPO_EVIDENCE_KEYS = List.of("repo", "branch", "commit");
  private static final List<String> VERIFICATION_KEYS = List.of("command", "result", "summary");
  private static final List<String> REVIEW_OVERRIDE_KEYS = List.of("at", "actor", "wp_id", "reason");
  /** {@code ULID_PATTERN.match}: Python's {@code $} also matches before one final newline, which is why this is not {@code matches}. */
  private static final Pattern ULID = Pattern.compile("^[0-9A-HJKMNP-TV-Z]{26}\\n?\\z");
  /** CPython's limit on the digits of an integer built from text (3.11.15). */
  private static final int MAX_INTEGER_TEXT_DIGITS = 4300;
  /**
   * R28's {@code shell_pid} text and nothing wider: ASCII whitespace, one sign, 1 to 4300 ASCII digits, ASCII whitespace. Python's {@code
   * int()} also reads digits of every script, underscores and non-ASCII whitespace, but its digit table is the interpreter's Unicode
   * version (14.0 on 3.11) while the JVM's is newer, so a wider rule would acknowledge text core's {@code int()} refuses.
   */
  private static final Pattern SHELL_PID_TEXT =
      Pattern.compile("[ \\t\\n\\x0B\\f\\r]*[+-]?[0-9]{1," + MAX_INTEGER_TEXT_DIGITS + "}[ \\t\\n\\x0B\\f\\r]*");
  private static final Set<String> RETROSPECTIVE_TYPES =
      Set.of("RetrospectiveCaptured", "RetrospectiveCaptureFailed", "RetrospectiveSkipped");

  /** Where in the write order the rule is applied. */
  public enum Scope {
    /** Before the authority: the shapes of the fields a row carries, leaving missing fields and the reading of {@code evidence} to the read-back. */
    EDGE,
    /** After the authority and before the append: every shape core's reader refuses. */
    READ_BACK
  }

  private StatusRowShape() {}

  /** The first field of a transition row that core's reader cannot read at this {@code scope}, or empty. */
  public static Optional<String> transition(Map<String, Object> row, Scope scope) {
    if (scope == Scope.READ_BACK) {
      for (String field : TRANSITION_REQUIRED) {
        if (!row.containsKey(field)) return Optional.of(field);
      }
    } else {
      Optional<String> marker = nonLaneMarker(row);
      if (marker.isPresent()) return marker;
    }
    Optional<String> identity = identity(row, scope);
    if (identity.isPresent()) return identity;
    Optional<String> form = referenced(row) ? referencedForm(row, scope) : Optional.empty();
    return form.isPresent() ? form : coercions(row, scope);
  }

  /**
   * Whether a transition row carries its own lifecycle definition: a top-level, non-null {@code definition} (spec-kitty-events#377,
   * {@code StatusEvent.from_dict}). Such a row is <em>referenced</em>; an absent or null {@code definition} is an Events 12 row, which
   * the edge and the fold refuse.
   */
  public static boolean referenced(Map<String, Object> row) {
    return row.get("definition") != null;
  }

  /**
   * The form of a referenced row, which {@code StatusEvent.from_dict} checks in place of a state vocabulary: the definition
   * reference, the open state names ({@code from_lane} may be null: no state held), and a non-empty string {@code event_id} and
   * {@code at}. A member that is absent is left to the required-field check.
   *
   * <p>At the {@link Scope#EDGE} a new row's {@code at} must also be in {@link RecordedAt}'s form: an RFC 3339 date-time, range-checked as
   * a fact's {@code at} is, written with an upper-case {@code T} and {@code +00:00}. The record orders a work package's rows by {@code at}
   * as text, so a row the reader accepts with an {@code at} such as {@code "zzz"} would sort after every well-formed one and refuse each
   * later write to that work package as out of order. The authority adds the clock bound ({@link UnitJudge}). The reader accepts any non-empty text, so {@link Scope#READ_BACK} keeps that
   * rule: this is a producer gate.
   */
  private static Optional<String> referencedForm(Map<String, Object> row, Scope scope) {
    if (!OpenNames.definition(row.get("definition"))) return Optional.of("definition");
    if (row.get("from_lane") != null && !OpenNames.stateName(row.get("from_lane"))) return Optional.of("from_lane");
    if (row.containsKey("to_lane") && !OpenNames.stateName(row.get("to_lane"))) return Optional.of("to_lane");
    if (row.containsKey("event_id") && !(row.get("event_id") instanceof String id && !id.isEmpty())) return Optional.of("event_id");
    // at orders the record (its continuity check sorts by it), so a referenced row without a non-empty string at is malformed here,
    // never a fold failure later (#380 review).
    if (scope == Scope.EDGE && row.containsKey("at")) return RecordedAt.form(row.get("at")) ? Optional.empty() : Optional.of("at");
    return row.get("at") instanceof String at && !at.isEmpty() ? Optional.empty() : Optional.of("at");
  }

  /**
   * The field that makes core skip a row in place instead of reading it as a lane transition ({@code _is_non_lane_row}): a
   * {@code retrospective.*} {@code event_name}, a retrospective {@code type}, or any {@code event_type}. Such a row is never a
   * transition, so a new row carrying one would be acknowledged and then ignored by core and by the fold, which is refused at the edge.
   */
  public static Optional<String> nonLaneMarker(Map<String, Object> row) {
    if (row.get("event_name") instanceof String name && name.startsWith("retrospective.")) return Optional.of("event_name");
    if (row.get("type") instanceof String type && RETROSPECTIVE_TYPES.contains(type)) return Optional.of("type");
    return row.containsKey("event_type") ? Optional.of("event_type") : Optional.empty();
  }

  /** The first field of an annotation row that core's reader cannot read at this {@code scope}, or empty. */
  public static Optional<String> annotation(Map<String, Object> row, Scope scope) {
    if (scope == Scope.READ_BACK) {
      for (String field : ANNOTATION_REQUIRED) {
        if (!row.containsKey(field)) return Optional.of(field);
      }
    }
    if (row.containsKey("event_id") && (!(row.get("event_id") instanceof String id) || !ULID.matcher(id).find())) {
      return Optional.of("event_id");
    }
    // #298: the contract types wp_id as a string (operator re-ruling 2026-12-01); a float at has no shared spelling (2026-11-29)
    if (row.containsKey("wp_id") && !(row.get("wp_id") instanceof String)) return Optional.of("wp_id");
    if (row.get("at") instanceof Double) return Optional.of("at");
    if (row.containsKey("actor") && !actor(row.get("actor"), scope)) return Optional.of("actor");
    if (!row.containsKey("delta")) return Optional.empty();
    return row.get("delta") instanceof Map<?, ?> delta ? delta(castMap(delta)) : Optional.of("delta");
  }

  // ---- transition rows --------------------------------------------------------------------------------------------------------

  /**
   * The fields the reducer hashes and orders: the ids go into a {@code seen} set and the {@code (at, event_id)} sort key, so
   * {@code at} must be text (an integer or null cannot be ordered against the text of the other rows). A float id is refused too
   * (#298 case 3, operator ruling 2026-11-29): Python spells it {@code 1e+16} where Java spells {@code 1.0E16}, and the package's
   * reader refuses it, so neither fold spells one. A {@code wp_id} must be a string, as the contract types it (#298 case 2, operator
   * re-ruling 2026-12-01): the package's reader refuses any other, so a number is never keyed by its spelling. A transition row's names are
   * open and checked by {@link #referencedForm}; a row without a {@code definition} is an Events 12 row, which the edge and the fold
   * refuse.
   */
  private static Optional<String> identity(Map<String, Object> row, Scope scope) {
    if (row.get("event_id") instanceof List<?> || row.get("event_id") instanceof Map<?, ?> || row.get("event_id") instanceof Double) {
      return Optional.of("event_id");
    }
    if (row.containsKey("wp_id") && !(row.get("wp_id") instanceof String)) return Optional.of("wp_id");
    if (row.containsKey("at") && !(row.get("at") instanceof String)) return Optional.of("at");
    return !row.containsKey("actor") || actor(row.get("actor"), scope) ? Optional.empty() : Optional.of("actor");
  }

  /** A new row's actor must be one a writer may emit (four keys); a log's actor is read as core's reader reads it (five keys too). */
  private static boolean actor(Object actor, Scope scope) {
    return scope == Scope.EDGE ? Actors.writable(actor) : Actors.decodable(actor);
  }

  private static Optional<String> coercions(Map<String, Object> row, Scope scope) {
    if (slugRefused(row)) return Optional.of("mission_slug");
    if (scope == Scope.READ_BACK && truthy(row.get("evidence")) && !doneEvidence(row.get("evidence"))) return Optional.of("evidence");
    if (truthy(row.get("review_result")) && !hasKeys(row.get("review_result"), REVIEW_APPROVAL_KEYS)) {
      return Optional.of("review_result");
    }
    return Optional.empty();
  }

  /** {@code mission_slug = data.get("mission_slug") or data.get("feature_slug", "")}, which the slug resolver then calls {@code strip} on. */
  private static boolean slugRefused(Map<String, Object> row) {
    Object slug = truthy(row.get("mission_slug")) ? row.get("mission_slug") : row.getOrDefault("feature_slug", "");
    return truthy(slug) && !(slug instanceof String);
  }

  /** {@code DoneEvidence.from_dict}: a review with its three keys, then {@code repos} and {@code verification} as lists of keyed rows. */
  private static boolean doneEvidence(Object evidence) {
    if (!(evidence instanceof Map<?, ?> map) || !hasKeys(map.get("review"), REVIEW_APPROVAL_KEYS)) return false;
    return keyedRows(map, "repos", REPO_EVIDENCE_KEYS) && keyedRows(map, "verification", VERIFICATION_KEYS);
  }

  /**
   * {@code [X.from_dict(item) for item in data.get(key, [])]}: an absent key is empty, an array holds objects with the keys, and a
   * non-empty string or object iterates into strings that cannot be indexed. Null and scalars are not iterable.
   */
  private static boolean keyedRows(Map<?, ?> evidence, String key, List<String> keys) {
    if (!evidence.containsKey(key)) return true;
    Object rows = evidence.get(key);
    if (rows instanceof List<?> list) return list.stream().allMatch(item -> hasKeys(item, keys));
    return rows instanceof String text ? text.isEmpty() : rows instanceof Map<?, ?> map && map.isEmpty();
  }

  // ---- annotation deltas ------------------------------------------------------------------------------------------------------

  /** {@code WPInnerStateDelta.from_dict}: the five coercions it applies to a delta, and the boolean {@code release_runtime_claim}. */
  private static Optional<String> delta(Map<String, Object> delta) {
    if (!subtasks(delta.get("subtasks"))) return Optional.of("delta.subtasks");
    if (delta.get("review") != null && !hasKeys(delta.get("review"), REVIEW_OVERRIDE_KEYS)) return Optional.of("delta.review");
    if (delta.get("shell_pid") != null && !integerLike(delta.get("shell_pid"))) return Optional.of("delta.shell_pid");
    // #298 case 1 (operator re-ruling 2026-12-01): the contract types it as a boolean; null reads as absent
    if (delta.get("release_runtime_claim") != null && !(delta.get("release_runtime_claim") instanceof Boolean)) {
      return Optional.of("delta.release_runtime_claim");
    }
    if (!iterable(delta.get("tracker_refs"))) return Optional.of("delta.tracker_refs");
    if (!iterable(delta.get("tracker_refs_replace")) || !hashableItems(delta.get("tracker_refs_replace"))) {
      return Optional.of("delta.tracker_refs_replace");
    }
    return Optional.empty();
  }

  /**
   * {@code {str(sid): open_state_name(value, ...)}} ({@code WPInnerStateDelta.from_dict}, 13.0.0, #382): an object whose values are open
   * names, recorded as written. There is no subtask vocabulary and no alias: {@code drafted}, {@code skipped} or {@code uninitialized}
   * are names like any other, and only the form is checked ({@link OpenNames#stateName}).
   */
  private static boolean subtasks(Object subtasks) {
    if (subtasks == null) return true;
    if (!(subtasks instanceof Map<?, ?> map)) return false;
    return map.values().stream().allMatch(OpenNames::stateName);
  }

  /** {@code list(value)}: null is absent, a string, array or object iterates, a number or boolean does not. */
  private static boolean iterable(Object value) {
    return value == null || value instanceof String || value instanceof List<?> || value instanceof Map<?, ?>;
  }

  /** The reducer builds a set of the replacement refs, so an element must be hashable: arrays and objects are not. */
  private static boolean hashableItems(Object value) {
    return !(value instanceof List<?> list) || list.stream().noneMatch(item -> item instanceof List<?> || item instanceof Map<?, ?>);
  }

  // ---- shared helpers ---------------------------------------------------------------------------------------------------------

  /** {@code value["a"], value["b"], ...}: an object that holds every key. */
  private static boolean hasKeys(Object value, List<String> keys) {
    return value instanceof Map<?, ?> map && keys.stream().allMatch(map::containsKey);
  }

  /** Python truthiness of a decoded JSON value. */
  static boolean truthy(Object value) {
    return switch (value) {
      case null -> false;
      case Boolean flag -> flag;
      case String text -> !text.isEmpty();
      case BigInteger integer -> integer.signum() != 0;
      case Number number -> number.doubleValue() != 0.0;
      case List<?> list -> !list.isEmpty();
      case Map<?, ?> map -> !map.isEmpty();
      default -> true;
    };
  }

  /** {@code int(value)}: an integer, a boolean, a finite float, or text Python reads as an integer. */
  private static boolean integerLike(Object value) {
    return switch (value) {
      case Boolean ignored -> true;
      case BigInteger ignored -> true;
      case Double number -> Double.isFinite(number);
      case String text -> integerText(text);
      default -> false;
    };
  }

  /** {@code int(text)} restricted to R28's ASCII form (see {@link #SHELL_PID_TEXT}); anything else is refused, never read. */
  private static boolean integerText(String text) {
    return SHELL_PID_TEXT.matcher(text).matches();
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> castMap(Object value) {
    return (Map<String, Object>) value;
  }
}
