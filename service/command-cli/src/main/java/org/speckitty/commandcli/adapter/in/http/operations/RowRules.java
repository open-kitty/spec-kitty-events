package org.speckitty.commandcli.adapter.in.http.operations;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.speckitty.commandcli.domain.authority.Actors;
import org.speckitty.commandcli.domain.authority.OperationalFactShape;
import org.speckitty.commandcli.domain.authority.StatusRowShape;
import org.speckitty.missionstatus.domain.model.PyIsoDateTime;
import tools.jackson.databind.JsonNode;

/** The row-kind, definition, finite-number and session-time checks that run before the ledger checks. */
final class RowRules {

  private static final Pattern ANNOTATION_WP_ID = Pattern.compile("^WP[0-9]+$");

  private static final String UNREADABLE_PREFIX = "A row's field ";
  private static final String UNREADABLE_SUFFIX = " has a shape the status event log reader cannot read.";

  private RowRules() {}

  /** The detail of a transition row without a definition: an Events 12 row, which Events 13 does not record. */
  static final String EVENTS_12_ROW = "A transition row must carry a definition: this service records Events 13 rows only, and a row "
      + "without one is an Events 12 row; use service-v0.1.0-rc.5, the last write service release that records Events 12 rows, to write it.";

  /**
   * A transition row (spec-kitty-events#377): it carries a top-level, non-null {@code definition}, or it is an Events 12 row and refused.
   * Its state names are open, so no spelling rule applies, and its {@code from_lane} may be null (no state held). The definition and the
   * names are checked for form by the shared rule; nothing is checked against a lifecycle.
   */
  static Optional<WriteBodies.Malformed> transition(JsonNode row) {
    if (!row.hasNonNull("definition")) {
      return bad(EVENTS_12_ROW);
    }
    boolean from = row.has("from_lane") && (row.get("from_lane").isNull() || row.get("from_lane").isString());
    if (row.has("kind") || !from || !row.path("to_lane").isString() || !validActor(row.get("actor"))) {
      return bad("A transition row must have no kind, a from_lane that is a string or null, a string to_lane, and a non-empty string actor or a four-key structured actor the status log can read back.");
    }
    return common(row, StatusRowShape.transition(WriteBodies.rowValue(row), StatusRowShape.Scope.EDGE));
  }

  /**
   * An operational-fact row ({@code kind: "operational_fact"}, spec-kitty-events#379), by the structure of the package's
   * {@code OperationalFactRow} and nothing else: record consistency is the reader's to report.
   */
  static Optional<WriteBodies.Malformed> fact(JsonNode row) {
    if (!row.path("kind").isString() || !OperationalFactShape.KIND.equals(row.get("kind").asString())) {
      return bad("An operational fact row must have kind operational_fact.");
    }
    return common(row, OperationalFactShape.check(WriteBodies.rowValue(row)));
  }

  static Optional<WriteBodies.Malformed> annotation(JsonNode row) {
    if (!row.path("kind").isString() || !"annotation".equals(row.get("kind").asString())) {
      return bad("An annotation row must have kind annotation.");
    }
    if (!row.path("wp_id").isString() || !ANNOTATION_WP_ID.matcher(row.get("wp_id").asString()).matches()) {
      return bad("An annotation row's wp_id is not a work package identifier.");
    }
    if (!nonEmptyDelta(row.get("delta"))) {
      return bad("An annotation row's delta must hold at least one non-empty value.");
    }
    return common(row, StatusRowShape.annotation(WriteBodies.rowValue(row), StatusRowShape.Scope.EDGE));
  }

  /**
   * The checks every row passes: no non-finite number, session times that can be subtracted, and, last, the shared rule for the
   * shapes core's reader refuses ({@code unreadable} names the first such field). The detail holds that field's name, never its value.
   */
  private static Optional<WriteBodies.Malformed> common(JsonNode row, Optional<String> unreadable) {
    if (containsNonFinite(row)) {
      return bad("A row must not contain a non-finite number.");
    }
    if (sessionTimesCannotBeSubtracted(row)) {
      return bad("A row's session timestamps must both be naive or both be aware.");
    }
    return unreadable.map(field -> new WriteBodies.Malformed(UNREADABLE_PREFIX + field + UNREADABLE_SUFFIX, null));
  }

  private static boolean validActor(JsonNode actor) {
    if (actor == null) return false;
    return actor.isObject() ? Actors.writable(WriteBodies.jsonValue(actor)) : actor.isString() && !actor.asString().isEmpty();
  }

  private static boolean nonEmptyDelta(JsonNode delta) {
    if (delta == null || !delta.isObject() || delta.isEmpty()) {
      return false;
    }
    for (Map.Entry<String, JsonNode> member : delta.properties()) {
      if (!member.getValue().isNull() && !(member.getValue().isString() && member.getValue().asString().isEmpty())) {
        return true;
      }
    }
    return false;
  }

  private static boolean containsNonFinite(JsonNode value) {
    if (value.isFloatingPointNumber()) {
      return !Double.isFinite(value.doubleValue());
    }
    if (value.isArray()) {
      for (JsonNode item : value) {
        if (containsNonFinite(item)) {
          return true;
        }
      }
    } else if (value.isObject()) {
      for (JsonNode item : value) {
        if (containsNonFinite(item)) {
          return true;
        }
      }
    }
    return false;
  }

  private static boolean sessionTimesCannotBeSubtracted(JsonNode row) {
    JsonNode started = row.get("session_started_at");
    JsonNode ended = row.get("session_ended_at");
    if (started == null || ended == null || !started.isString() || !ended.isString()) {
      return false;
    }
    Optional<PyIsoDateTime> start = PyIsoDateTime.parse(started.asString());
    Optional<PyIsoDateTime> end = PyIsoDateTime.parse(ended.asString());
    return start.isPresent() && end.isPresent() && start.get().aware() != end.get().aware();
  }

  private static Optional<WriteBodies.Malformed> bad(String detail) {
    return Optional.of(new WriteBodies.Malformed(detail, null));
  }
}
