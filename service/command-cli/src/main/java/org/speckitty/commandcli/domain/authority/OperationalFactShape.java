package org.speckitty.commandcli.domain.authority;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.speckitty.commandcli.domain.service.IdempotencyKey;
import org.speckitty.missionstatus.domain.model.FactForm;
import org.speckitty.missionstatus.domain.model.OperationalFactReader;
import org.speckitty.missionstatus.domain.model.PyText;

/**
 * The structure of an operational-fact row ({@code kind: "operational_fact"}, spec-kitty-events#379, 13.0.0), ported from the package's
 * one authoritative representation, {@code spec_kitty_events.operational_fact.OperationalFactRow}: the common members, the four
 * {@code fact_type}s and their typed payloads, each object closed ({@code extra="forbid"}). It checks structure only. Record consistency
 * (a {@code lane_event_id} naming no lane row, a progression outcome that does not keep to the taken/refused rule, an {@code event_id}
 * shared with a lane row) is the reader's to report, never refused here, and no fact is judged for whether it should have happened
 * (wayfinder ADR-0008 §3).
 *
 * <p>This is the producer gate, strict as the package's models and published schema are: an unknown member, {@code fact_type} or closed
 * value is refused. A reader reads a log tolerantly ({@code operational_fact.read_fact}): {@link WriteFold} asks only whether the package's
 * reader reads each fact of the log ({@link #readable}), so a fact a later producer wrote never makes the log unwritable.
 *
 * <p>A refusal is the dotted name of the first member that does not conform, never a value. {@link #check} is the HTTP edge's rule for a
 * new fact; {@link WriteFold} and so the append verifier's read-back use {@link #readable}.
 */
public final class OperationalFactShape {
  /** The diary {@code kind} of an operational-fact row. */
  public static final String KIND = "operational_fact";

  private static final Set<String> COMMON = Set.of("kind", "event_id", "mission_id", "mission_slug", "wp_id", "at", "actor", "fact_type",
      "payload", "idempotency_key");
  private static final List<String> OPAQUE_COMMON = List.of("mission_id", "mission_slug");

  private OperationalFactShape() {}

  /** Whether a log row is an operational fact (it then never folds as a lane row). */
  public static boolean isFact(Map<String, Object> row) {
    return KIND.equals(row.get("kind"));
  }

  /**
   * Whether the package's reader reads a fact row of the log ({@code operational_fact.read_fact}, tolerant: an unknown member is ignored,
   * an unknown {@code fact_type} or closed text value is reported, not refused). The read service's reader is the one rule.
   */
  public static boolean readable(Map<String, Object> row) {
    return OperationalFactReader.readable(row);
  }

  /** The first member of {@code row} that does not conform to {@code OperationalFactRow}, or empty. */
  public static Optional<String> check(Map<String, Object> row) {
    if (!isFact(row)) return Optional.of("kind");
    String type = row.get("fact_type") instanceof String text ? text : null;
    Set<String> members = "progression_outcome".equals(type) ? withDefinition() : COMMON;
    Optional<String> unknown = closed(row, members, "");
    if (unknown.isPresent()) return unknown;
    Optional<String> common = common(row);
    if (common.isPresent()) return common;
    if (!(row.get("payload") instanceof Map<?, ?> payload)) return Optional.of("payload");
    return switch (type) {
      case "admission" -> admission(cast(payload));
      case "contribution_boundary" -> closedOpaque(cast(payload), List.of("contribution_id"), List.of(), "payload.");
      case "landing" -> closedOpaque(cast(payload), List.of("consolidation_id", "content_revision", "target"),
          List.of("target_revision", "strategy"), "payload.");
      case "progression_outcome" -> OpenNames.definition(row.get("definition"))
          ? progression(cast(payload)) : Optional.of("definition");
      case null, default -> Optional.of("fact_type");
    };
  }

  private static Set<String> withDefinition() {
    Set<String> members = new java.util.HashSet<>(COMMON);
    members.add("definition");
    return members;
  }

  private static Optional<String> common(Map<String, Object> row) {
    if (!FactForm.ulid(row.get("event_id"))) return Optional.of("event_id");
    for (String member : OPAQUE_COMMON) {
      if (!opaque(row.get(member))) return Optional.of(member);
    }
    if (!FactForm.identifier(row.get("wp_id"))) return Optional.of("wp_id");
    if (!FactForm.instant(row.get("at"))) return Optional.of("at");
    // optional: the key the Events write service stores in the rows of a write sent with one (spec-kitty-events#418)
    if (row.containsKey("idempotency_key") && !IdempotencyKey.valid(row.get("idempotency_key"))) return Optional.of("idempotency_key");
    return actor(row.get("actor")) ? Optional.empty() : Optional.of("actor");
  }

  /** {@code _FactRow._actor}: a non-blank string, or a structured actor {@code decode_actor} accepts; nothing else is coerced. */
  private static boolean actor(Object actor) {
    if (actor instanceof String text) return !PyText.isBlank(text);
    return actor instanceof Map<?, ?> && Actors.decodable(actor);
  }

  private static Optional<String> admission(Map<String, Object> payload) {
    Optional<String> members = closed(payload, Set.of("decision", "content_revision", "basis", "lane_event_id"), "payload.");
    if (members.isPresent()) return members;
    if (!oneOf(payload.get("decision"), "admit", "exclude")) return Optional.of("payload.decision");
    if (!opaque(payload.get("content_revision"))) return Optional.of("payload.content_revision");
    if (!optionalIdentifier(payload, "lane_event_id")) return Optional.of("payload.lane_event_id");
    if (!(payload.get("basis") instanceof Map<?, ?> basis)) return Optional.of("payload.basis");
    Optional<String> basisMembers = closed(cast(basis), Set.of("kind", "ref"), "payload.basis.");
    if (basisMembers.isPresent()) return basisMembers;
    // Core's name for the basis (review, attestation, none, ...): opaque to Events
    if (!opaque(basis.get("kind"))) return Optional.of("payload.basis.kind");
    return optionalOpaque(cast(basis), "ref") ? Optional.empty() : Optional.of("payload.basis.ref");
  }

  private static Optional<String> progression(Map<String, Object> payload) {
    Optional<String> members = closed(payload,
        Set.of("occurrence", "from_state", "transition", "result", "reason", "guard_outcomes", "lane_event_id"), "payload.");
    if (members.isPresent()) return members;
    if (!opaque(payload.get("occurrence"))) return Optional.of("payload.occurrence");
    if (payload.get("from_state") != null && !OpenNames.stateName(payload.get("from_state"))) return Optional.of("payload.from_state");
    Optional<String> transition = transition(payload.get("transition"));
    if (transition.isPresent()) return transition;
    if (!oneOf(payload.get("result"), "taken", "refused")) return Optional.of("payload.result");
    if (!optionalOpaque(payload, "reason")) return Optional.of("payload.reason");
    if (!optionalIdentifier(payload, "lane_event_id")) return Optional.of("payload.lane_event_id");
    return guardOutcomes(payload);
  }

  private static Optional<String> transition(Object value) {
    if (!(value instanceof Map<?, ?> transition)) return Optional.of("payload.transition");
    Optional<String> members = closed(cast(transition), Set.of("to", "event"), "payload.transition.");
    if (members.isPresent()) return members;
    if (!OpenNames.stateName(transition.get("to"))) return Optional.of("payload.transition.to");
    return opaque(transition.get("event")) ? Optional.empty() : Optional.of("payload.transition.event");
  }

  /** {@code guard_outcomes}: absent is {@code []}; otherwise a list of closed guard outcomes, each with optional findings. */
  private static Optional<String> guardOutcomes(Map<String, Object> payload) {
    if (!payload.containsKey("guard_outcomes")) return Optional.empty();
    if (!(payload.get("guard_outcomes") instanceof List<?> outcomes)) return Optional.of("payload.guard_outcomes");
    for (Object item : outcomes) {
      if (!(item instanceof Map<?, ?> outcome) || !guardOutcome(cast(outcome))) return Optional.of("payload.guard_outcomes");
    }
    return Optional.empty();
  }

  private static boolean guardOutcome(Map<String, Object> outcome) {
    if (closed(outcome, Set.of("guard", "result", "blocking", "findings"), "").isPresent()) return false;
    if (!opaque(outcome.get("guard")) || !oneOf(outcome.get("result"), "pass", "fail", "indeterminate")) return false;
    // StrictBool: a JSON boolean or null, never a number or a string
    if (outcome.get("blocking") != null && !(outcome.get("blocking") instanceof Boolean)) return false;
    Object findings = outcome.get("findings");
    if (findings == null) return true;
    return findings instanceof List<?> list && list.stream().allMatch(OperationalFactShape::finding);
  }

  private static boolean finding(Object value) {
    return value instanceof Map<?, ?> finding
        && closedOpaque(cast(finding), List.of("message"), List.of("path", "severity"), "").isEmpty();
  }

  /** An object of exactly the required opaque members and, optionally, the optional ones (each an opaque string or null). */
  private static Optional<String> closedOpaque(Map<String, Object> value, List<String> required, List<String> optional, String prefix) {
    Set<String> allowed = new java.util.HashSet<>(required);
    allowed.addAll(optional);
    Optional<String> members = closed(value, allowed, prefix);
    if (members.isPresent()) return members;
    for (String member : required) {
      if (!opaque(value.get(member))) return Optional.of(prefix + member);
    }
    for (String member : optional) {
      if (!optionalOpaque(value, member)) return Optional.of(prefix + member);
    }
    return Optional.empty();
  }

  /** {@code extra="forbid"}: a member outside {@code allowed}, named by a fixed placeholder (a client's key is never echoed). */
  private static Optional<String> closed(Map<String, Object> value, Set<String> allowed, String prefix) {
    return value.keySet().stream().anyMatch(key -> !allowed.contains(key)) ? Optional.of(prefix + "member") : Optional.empty();
  }

  /** {@code _Opaque}: a non-empty string; Events checks presence only. */
  private static boolean opaque(Object value) {
    return value instanceof String text && !text.isEmpty();
  }

  /** An optional {@code _Opaque}: absent, null, or a non-empty string. */
  private static boolean optionalOpaque(Map<String, Object> value, String member) {
    return value.get(member) == null || opaque(value.get(member));
  }

  /** An optional {@code _Identifier}: absent, null, or a non-empty string with no whitespace, control or zero-width character. */
  private static boolean optionalIdentifier(Map<String, Object> value, String member) {
    return value.get(member) == null || FactForm.identifier(value.get(member));
  }

  private static boolean oneOf(Object value, String... allowed) {
    return value instanceof String text && List.of(allowed).contains(text);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> cast(Map<?, ?> value) {
    return (Map<String, Object>) value;
  }
}
