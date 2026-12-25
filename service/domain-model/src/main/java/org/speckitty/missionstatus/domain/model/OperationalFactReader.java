package org.speckitty.missionstatus.domain.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How a reader reads an operational-fact row ({@code kind: operational_fact}, spec-kitty-events#379): the package's
 * {@code spec_kitty_events.operational_fact.read_fact}, tolerant of what a later producer may add (the Operator's decision of 24 December
 * 2026). It is the one rule the read service ({@code event-log}) and the write fold ({@code command-cli}) apply to the facts of a log.
 *
 * <ul>
 *   <li>A member this reader does not know is ignored, at the top level and in every object of the row (the payload's and the
 *       {@code definition}'s); a {@code definition} on a fact other than a progression outcome is such a member.
 *   <li>A {@code fact_type} it does not know is read as unknown ({@link Read#payload()} null): the reader reports it
 *       ({@code fact_type_unknown}) and does not record the row. Only the common members are checked.
 *   <li>A non-empty text it does not know as the value of a closed member ({@code decision}, {@code result}, a guard's {@code result}) is
 *       noted ({@link Unknown}: its dotted path and the text) and kept as written; the reader reports it ({@code value_unknown}). A value of
 *       another type, or the empty text, is a malformed known member.
 *   <li>Anything else malformed in a member it knows (a common member, a missing or mistyped payload member, a {@code definition}) makes
 *       the row {@link Unreadable}, and the log with it. Text is never coerced from another type.
 * </ul>
 *
 * <p>The payload read is the one the package records ({@code model_dump(exclude_none=True)}, each unknown value put back at its path): an
 * unset optional member is absent, a progression outcome without {@code guard_outcomes} has the empty list. Producers are held to the strict
 * models, not to this reader ({@code command-cli}'s {@code OperationalFactShape}).
 */
public final class OperationalFactReader {

  private static final List<String> DEFINITION_KEYS = List.of("lifecycle_id", "definition_ref", "revision");
  private static final String PROGRESSION = "progression_outcome";
  private static final Set<String> KNOWN_TYPES = Set.of("admission", "contribution_boundary", "landing", PROGRESSION);

  /** The reader refuses the row; carries no text of it. */
  public static final class Unreadable extends RuntimeException {
    private static final long serialVersionUID = 1L;

    Unreadable() {
      super("an operational-fact row the reader refuses", null, false, false);
    }
  }

  /** One unknown value of a closed member: its dotted path (such as {@code payload.decision}) and the text as written. */
  public record Unknown(String path, String value) {}

  /**
   * A row as read. {@code actor} is the actor as written (a text, or the structured actor with its keys); {@code definition} is the three
   * members of a progression outcome's definition, null otherwise; {@code payload} is null for an unknown {@code fact_type}, whose
   * {@code unknown} is empty.
   */
  public record Read(String eventId, String wpId, String at, String factType, Object actor, Map<String, Object> definition, Map<String, Object> payload, List<Unknown> unknown) {
    public Read {
      unknown = List.copyOf(unknown);
    }

    /** Whether the {@code fact_type} is one this reader knows (the row is recorded). */
    public boolean known() {
      return payload != null;
    }
  }

  private OperationalFactReader() {}

  /** Whether the reader reads the row: a row of an unknown {@code fact_type} or with an unknown closed text is readable. */
  public static boolean readable(Map<String, Object> row) {
    try {
      read(row);
      return true;
    } catch (Unreadable refused) {
      return false;
    }
  }

  /** The row as read; {@link Unreadable} when the reader refuses it. */
  public static Read read(Map<String, Object> row) {
    if (!"operational_fact".equals(row.get("kind")) || !FactForm.ulid(row.get("event_id"))) {
      throw new Unreadable();
    }
    opaque(row.get("mission_id"));
    opaque(row.get("mission_slug"));
    String wpId = identifier(row.get("wp_id"));
    if (!FactForm.instant(row.get("at"))) {
      throw new Unreadable();
    }
    Object actor = actor(row.get("actor"));
    String factType = opaque(row.get("fact_type"));
    String eventId = (String) row.get("event_id");
    String at = (String) row.get("at");
    if (!KNOWN_TYPES.contains(factType)) {
      return new Read(eventId, wpId, at, factType, actor, null, null, List.of());
    }
    List<Unknown> unknown = new ArrayList<>();
    Object rawPayload = row.get("payload");
    Map<String, Object> payload =
        switch (factType) {
          case "admission" -> admission(rawPayload, unknown);
          case "contribution_boundary" -> contributionBoundary(rawPayload);
          case "landing" -> landing(rawPayload);
          default -> progressionOutcome(rawPayload, unknown);
        };
    Map<String, Object> definition = null;
    if (factType.equals(PROGRESSION)) {
      definition = Collections.unmodifiableMap(definitionMembers(known(row.get("definition"), DEFINITION_KEYS)));
    }
    return new Read(eventId, wpId, at, factType, actor, definition, Collections.unmodifiableMap(payload), unknown);
  }

  // ---- the four payloads ----------------------------------------------------------------------------------------------------

  private static Map<String, Object> admission(Object value, List<Unknown> unknown) {
    Map<String, Object> payload = object(value);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("decision", closed(payload.get("decision"), "payload.decision", unknown, "admit", "exclude"));
    out.put("content_revision", opaque(payload.get("content_revision")));
    Map<String, Object> basis = object(payload.get("basis"));
    Map<String, Object> basisOut = new LinkedHashMap<>();
    basisOut.put("kind", opaque(basis.get("kind")));
    optionalOpaque(basis, "ref", basisOut);
    out.put("basis", basisOut);
    optionalIdentifier(payload, "lane_event_id", out);
    return out;
  }

  private static Map<String, Object> contributionBoundary(Object value) {
    Map<String, Object> payload = object(value);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("contribution_id", opaque(payload.get("contribution_id")));
    return out;
  }

  private static Map<String, Object> landing(Object value) {
    Map<String, Object> payload = object(value);
    Map<String, Object> out = new LinkedHashMap<>();
    for (String member : List.of("consolidation_id", "content_revision", "target")) {
      out.put(member, opaque(payload.get(member)));
    }
    optionalOpaque(payload, "target_revision", out);
    optionalOpaque(payload, "strategy", out);
    return out;
  }

  private static Map<String, Object> progressionOutcome(Object value, List<Unknown> unknown) {
    Map<String, Object> payload = object(value);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("occurrence", opaque(payload.get("occurrence")));
    if (payload.get("from_state") != null) {
      out.put("from_state", stateName(payload.get("from_state")));
    }
    Map<String, Object> transition = object(payload.get("transition"));
    Map<String, Object> transitionOut = new LinkedHashMap<>();
    transitionOut.put("to", stateName(transition.get("to")));
    transitionOut.put("event", opaque(transition.get("event")));
    out.put("transition", transitionOut);
    out.put("result", closed(payload.get("result"), "payload.result", unknown, "taken", "refused"));
    optionalOpaque(payload, "reason", out);
    List<Object> outcomes = new ArrayList<>();
    if (payload.containsKey("guard_outcomes")) {
      List<?> given = list(payload.get("guard_outcomes"));
      for (int i = 0; i < given.size(); i++) {
        outcomes.add(guardOutcome(given.get(i), "payload.guard_outcomes." + i, unknown));
      }
    }
    out.put("guard_outcomes", Collections.unmodifiableList(outcomes));
    optionalIdentifier(payload, "lane_event_id", out);
    return out;
  }

  private static Map<String, Object> guardOutcome(Object value, String path, List<Unknown> unknown) {
    Map<String, Object> outcome = object(value);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("guard", opaque(outcome.get("guard")));
    out.put("result", closed(outcome.get("result"), path + ".result", unknown, "pass", "fail", "indeterminate"));
    Object blocking = outcome.get("blocking");
    if (blocking != null) {
      if (!(blocking instanceof Boolean)) {
        throw new Unreadable();
      }
      out.put("blocking", blocking);
    }
    if (outcome.get("findings") != null) {
      List<Object> findings = new ArrayList<>();
      for (Object finding : list(outcome.get("findings"))) {
        Map<String, Object> members = object(finding);
        Map<String, Object> findingOut = new LinkedHashMap<>();
        findingOut.put("message", opaque(members.get("message")));
        optionalOpaque(members, "path", findingOut);
        optionalOpaque(members, "severity", findingOut);
        findings.add(Collections.unmodifiableMap(findingOut));
      }
      out.put("findings", Collections.unmodifiableList(findings));
    }
    return Collections.unmodifiableMap(out);
  }

  // ---- members --------------------------------------------------------------------------------------------------------------

  /**
   * {@code DefinitionRef.from_dict}: an object of exactly the three keys, each a non-empty, printable text without surrounding whitespace.
   * The lane row's rule (#377); a fact's {@code definition} is first narrowed to the three keys, as the model ignores the others.
   */
  public static Map<String, Object> definitionMembers(Object value) {
    if (!(value instanceof Map<?, ?> map) || !map.keySet().equals(Set.copyOf(DEFINITION_KEYS))) {
      throw new Unreadable();
    }
    Map<String, Object> out = new LinkedHashMap<>();
    for (String key : DEFINITION_KEYS) {
      if (!(map.get(key) instanceof String text) || text.isEmpty() || !text.equals(PyText.strip(text)) || !text.codePoints().allMatch(PyText::isPrintable)) {
        throw new Unreadable();
      }
      out.put(key, text);
    }
    return out;
  }

    /** The members of an object this reader knows; the others are ignored. */
  private static Map<String, Object> known(Object value, List<String> members) {
    Map<String, Object> given = object(value);
    Map<String, Object> out = new LinkedHashMap<>();
    for (String member : members) {
      if (given.containsKey(member)) {
        out.put(member, given.get(member));
      }
    }
    return out;
  }

  /** The {@code actor} validator of a fact row: a text that is not blank, or a structured actor {@code decode_actor} accepts. */
  private static Object actor(Object value) {
    if (value instanceof String text && !PyText.isBlank(text)) {
      return text;
    }
    if (value instanceof Map<?, ?> && FactForm.structuredActor(value)) {
      return value;
    }
    throw new Unreadable();
  }

  /** A JSON object; the members this reader does not know are ignored. */
  @SuppressWarnings("unchecked")
  private static Map<String, Object> object(Object value) {
    if (!(value instanceof Map<?, ?> map)) {
      throw new Unreadable();
    }
    return (Map<String, Object>) map;
  }

  private static List<?> list(Object value) {
    if (!(value instanceof List<?> list)) {
      throw new Unreadable();
    }
    return list;
  }

  /** A non-empty text: Events checks presence only. */
  private static String opaque(Object value) {
    if (!(value instanceof String text) || text.isEmpty()) {
      throw new Unreadable();
    }
    return text;
  }

  private static String identifier(Object value) {
    if (!FactForm.identifier(value)) {
      throw new Unreadable();
    }
    return (String) value;
  }

  /** An optional opaque member: absent or null is unset (and not written), anything else must be a non-empty text. */
  private static void optionalOpaque(Map<String, Object> source, String member, Map<String, Object> out) {
    if (source.get(member) != null) {
      out.put(member, opaque(source.get(member)));
    }
  }

  /** An optional identifier ({@code lane_event_id}): absent or null is unset, anything else must be an identifier. */
  private static void optionalIdentifier(Map<String, Object> source, String member, Map<String, Object> out) {
    if (source.get(member) != null) {
      out.put(member, identifier(source.get(member)));
    }
  }

  /**
   * A required member of a closed vocabulary. A known value is kept; another non-empty text is noted at {@code path} and kept as written;
   * anything else (absent, null, the empty text, another type) refuses the row.
   */
  private static String closed(Object value, String path, List<Unknown> unknown, String... known) {
    String text = opaque(value);
    if (!List.of(known).contains(text)) {
      unknown.add(new Unknown(path, text));
    }
    return text;
  }

  /** An open state name, by the lane row's rule ({@code diary.open_state_name} and the model's pattern, which it subsumes). */
  private static String stateName(Object value) {
    if (!(value instanceof String text) || !PyText.isOpenStateName(text)) {
      throw new Unreadable();
    }
    return text;
  }
}
