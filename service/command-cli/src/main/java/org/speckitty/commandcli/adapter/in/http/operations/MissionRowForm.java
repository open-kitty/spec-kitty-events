package org.speckitty.commandcli.adapter.in.http.operations;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The persisted-row form of the Mission-level row types (spec-kitty-events#402, 13.0.0), checked against the package's own schemas:
 * {@code composed/legacy/<type>.legacy.schema.json} of {@code spec_kitty_events/producer_contract}, the persisted line of each type (the
 * journal envelope of the six step-progression rows; the lifecycle envelope of {@code MissionCreated} and of the ten further rows of a
 * Mission's history, the scope widening of 26 December 2026, #427; the decision envelope of {@code DecisionPointOpened},
 * {@code DecisionPointResolved}, {@code DecisionPointDeferred} and {@code DecisionPointCanceled}, of the same widening; and, brought into #428,
 * the journal envelope of {@code SignificanceEvaluated}, {@code DecisionTimeoutExpired} and {@code DecisionAuthorityDenied} and the lifecycle
 * envelope of {@code MissionStarted}, {@code MissionClosed}, {@code MissionCompleted}, {@code MissionCancelled} and {@code PhaseEntered}),
 * which the build copies into the classpath unchanged. The package is the one authoritative representation of these forms; nothing of them is restated here.
 *
 * <p>The schemas use a small subset of JSON Schema 2020-12, and this reads exactly that subset: {@code type}, {@code const}, {@code enum},
 * {@code pattern}, {@code minLength}, {@code minimum}, {@code properties}, {@code required}, {@code additionalProperties} (false or a
 * schema), {@code items}, {@code minItems} (a non-negative integer; the decision rows' {@code options}) and {@code anyOf}; {@code format}, {@code description}, {@code title}, {@code $id} and {@code $schema} are
 * annotations. A schema with any other keyword fails the load, so a later form that needs one is never checked loosely; so does an
 * {@code anyOf} beside another keyword (this reader checks only the branches), a {@code type} that is no JSON type, a {@code const} or
 * {@code enum} value that is not text, an integer, a boolean or null (the only kinds it compares), and a {@code pattern} that does not
 * compile. Every such refusal is a load failure, never a request-time one. A {@code pattern} is searched for, unanchored, as JSON Schema
 * does; the package writes each with its anchors.
 *
 * <p>Deliberately stricter than JSON Schema in one place: an integer is a JSON integer literal (the row's {@code BigInteger}), as the
 * ordering contract requires, so {@code 1.0} is no integer here (nor equal to a {@code const} or {@code enum} value 1), where JSON Schema
 * 2020-12 accepts it. The package never writes an integer as {@code 1.0}.
 *
 * <p>A refusal names the dotted path of the first member that does not conform, never its value.
 */
final class MissionRowForm {

  /** The schema of each Mission-level {@code event_type}: the contract's set of row forms ({@link MissionPosition#LEDGER_TYPES}). */
  static final Map<String, String> SCHEMA_OF = Map.ofEntries(
      Map.entry("MissionCreated", "mission.created.v2"),
      Map.entry("MissionRunStarted", "run.started.v2"),
      Map.entry("NextStepIssued", "run.step.issued.v2"),
      Map.entry("NextStepAutoCompleted", "run.step.autocompleted.v2"),
      Map.entry("DecisionInputRequested", "run.decision.requested.v2"),
      Map.entry("DecisionInputAnswered", "run.decision.answered.v2"),
      Map.entry("MissionRunCompleted", "run.completed.v2"),
      // the ten lifecycle-envelope rows of the scope widening of 26 December 2026 (#427): form checks only, none moves the position
      Map.entry("SpecifyStarted", "mission.specify.started.v2"),
      Map.entry("SpecifyCompleted", "mission.specify.completed.v2"),
      Map.entry("PlanStarted", "mission.plan.started.v2"),
      Map.entry("PlanCompleted", "mission.plan.completed.v2"),
      Map.entry("TasksStarted", "mission.tasks.started.v2"),
      Map.entry("TasksCompleted", "mission.tasks.completed.v2"),
      Map.entry("WPCreated", "wp.created.v2"),
      Map.entry("ReviewerSelfApproval", "wp.reviewer.selfapproved.v2"),
      Map.entry("MissionReopened", "mission.reopened.v2"),
      Map.entry("FollowUpRecorded", "mission.followup.recorded.v2"),
      // the four decision-envelope rows of the same widening (#427, #428): form checks only, no decision rule (no order, no finality),
      // none moves the position
      Map.entry("DecisionPointOpened", "decision.opened.v2"),
      Map.entry("DecisionPointResolved", "decision.resolved.v2"),
      Map.entry("DecisionPointDeferred", "decision.deferred.v2"),
      Map.entry("DecisionPointCanceled", "decision.canceled.v2"),
      // the eight further Mission-scope rows brought into #428 (Operator ruling of 26 December 2026): three in the journal envelope, five in
      // the lifecycle envelope; form checks only, none moves the position
      Map.entry("SignificanceEvaluated", "run.significance.evaluated.v2"),
      Map.entry("DecisionTimeoutExpired", "run.decision.timeoutexpired.v2"),
      Map.entry("DecisionAuthorityDenied", "run.decision.denied.v2"),
      Map.entry("MissionStarted", "mission.started.v2"),
      Map.entry("MissionClosed", "mission.closed.v2"),
      Map.entry("MissionCompleted", "mission.completed.v2"),
      Map.entry("MissionCancelled", "mission.cancelled.v2"),
      Map.entry("PhaseEntered", "mission.phase.entered.v2"));

  /** Where the build puts the package's persisted-row schemas in the classpath. */
  static final String RESOURCE_DIRECTORY = "spec_kitty_events/producer_contract/composed/legacy/";

  private static final Set<String> KEYWORDS = Set.of("type", "const", "enum", "pattern", "minLength", "minimum", "properties", "required",
      "additionalProperties", "items", "minItems", "anyOf");
  private static final Set<String> ANNOTATIONS = Set.of("format", "description", "title", "$id", "$schema");
  private static final Set<String> TYPES = Set.of("string", "integer", "number", "boolean", "null", "object", "array");

  private final Map<String, JsonNode> schemas;
  private final Map<String, Pattern> patterns = new ConcurrentHashMap<>();

  private MissionRowForm(Map<String, JsonNode> schemas) {
    this.schemas = schemas;
  }

  /** The forms, read from the classpath. */
  static MissionRowForm load() {
    JsonMapper mapper = JsonMapper.builder().build();
    Map<String, JsonNode> schemas = new LinkedHashMap<>();
    for (Map.Entry<String, String> type : SCHEMA_OF.entrySet()) {
      String resource = RESOURCE_DIRECTORY + type.getValue() + ".legacy.schema.json";
      try (InputStream in = MissionRowForm.class.getClassLoader().getResourceAsStream(resource)) {
        if (in == null) throw new IllegalStateException("the persisted-row form " + resource + " is not on the classpath");
        schemas.put(type.getKey(), mapper.readTree(in));
      } catch (IOException unreadable) {
        throw new UncheckedIOException(unreadable);
      }
    }
    return of(schemas);
  }

  /**
   * The forms of {@code schemas} (event_type to schema), each checked at load to be within the subset this reader checks.
   *
   * @throws IllegalStateException a schema outside the subset
   */
  static MissionRowForm of(Map<String, JsonNode> schemas) {
    MissionRowForm form = new MissionRowForm(Map.copyOf(schemas));
    schemas.values().forEach(form::requireSubset);
    return form;
  }

  /** Whether {@code eventType} names one of the Mission-level row types. */
  static boolean isMissionLevel(Object eventType) {
    return eventType instanceof String type && SCHEMA_OF.containsKey(type);
  }

  /** The dotted path of the first member of {@code row} that its type's form refuses, or empty when it conforms. */
  Optional<String> check(Map<String, Object> row) {
    JsonNode schema = row.get("event_type") instanceof String type ? schemas.get(type) : null;
    if (schema == null) return Optional.of("event_type");
    return violation(schema, row, "");
  }

  private Optional<String> violation(JsonNode schema, Object value, String path) {
    if (schema.has("anyOf")) {
      for (JsonNode branch : schema.get("anyOf")) {
        if (violation(branch, value, path).isEmpty()) return Optional.empty();
      }
      return Optional.of(name(path));
    }
    if (!typed(schema, value) || !constant(schema, value) || !enumerated(schema, value) || !text(schema, value) || !bounded(schema, value)) {
      return Optional.of(name(path));
    }
    if (value instanceof Map<?, ?> object) return members(schema, object, path);
    if (value instanceof List<?> list && schema.has("minItems") && list.size() < schema.get("minItems").asInt()) {
      return Optional.of(name(path));
    }
    if (value instanceof List<?> list && schema.has("items")) {
      for (int index = 0; index < list.size(); index++) {
        Optional<String> item = violation(schema.get("items"), list.get(index), path + "[" + index + "]");
        if (item.isPresent()) return item;
      }
    }
    return Optional.empty();
  }

  private Optional<String> members(JsonNode schema, Map<?, ?> object, String path) {
    if (schema.has("required")) {
      for (JsonNode required : schema.get("required")) {
        if (!object.containsKey(required.asString())) return Optional.of(child(path, required.asString()));
      }
    }
    JsonNode properties = schema.path("properties");
    JsonNode additional = schema.get("additionalProperties");
    for (Map.Entry<?, ?> member : object.entrySet()) {
      String key = (String) member.getKey();
      JsonNode memberSchema = properties.has(key) ? properties.get(key) : additional;
      if (memberSchema == null) continue;
      if (memberSchema.isBoolean()) {
        if (!memberSchema.asBoolean()) return Optional.of(child(path, key));
        continue;
      }
      Optional<String> refused = violation(memberSchema, member.getValue(), child(path, key));
      if (refused.isPresent()) return refused;
    }
    return Optional.empty();
  }

  private static boolean typed(JsonNode schema, Object value) {
    JsonNode type = schema.get("type");
    if (type == null) return true;
    if (type.isString()) return is(type.asString(), value);
    for (JsonNode one : type) {
      if (is(one.asString(), value)) return true;
    }
    return false;
  }

  private static boolean is(String type, Object value) {
    return switch (type) {
      case "string" -> value instanceof String;
      case "integer" -> value instanceof BigInteger;
      case "number" -> value instanceof BigInteger || value instanceof Double;
      case "boolean" -> value instanceof Boolean;
      case "null" -> value == null;
      case "object" -> value instanceof Map<?, ?>;
      case "array" -> value instanceof List<?>;
      default -> throw new IllegalStateException("unknown JSON type " + type); // refused at load
    };
  }

  private static boolean constant(JsonNode schema, Object value) {
    return !schema.has("const") || same(schema.get("const"), value);
  }

  private static boolean enumerated(JsonNode schema, Object value) {
    if (!schema.has("enum")) return true;
    for (JsonNode allowed : schema.get("enum")) {
      if (same(allowed, value)) return true;
    }
    return false;
  }

  /** A scalar of the schema against a row value; only the scalars the forms use (text, integers, booleans, null). */
  private static boolean same(JsonNode expected, Object value) {
    if (expected.isString()) return expected.asString().equals(value);
    if (expected.isIntegralNumber()) return expected.bigIntegerValue().equals(value);
    if (expected.isBoolean()) return Boolean.valueOf(expected.asBoolean()).equals(value);
    if (expected.isNull()) return value == null;
    throw new IllegalStateException("a const or enum value of a kind the forms do not use"); // refused at load
  }

  private boolean text(JsonNode schema, Object value) {
    if (!(value instanceof String string)) return true;
    if (schema.has("minLength") && string.codePointCount(0, string.length()) < schema.get("minLength").asInt()) return false;
    return !schema.has("pattern") || patterns.computeIfAbsent(schema.get("pattern").asString(), Pattern::compile).matcher(string).find();
  }

  private static boolean bounded(JsonNode schema, Object value) {
    if (!schema.has("minimum") || !(value instanceof BigInteger || value instanceof Double)) return true;
    BigDecimal number = value instanceof BigInteger integer ? new BigDecimal(integer) : BigDecimal.valueOf((Double) value);
    return number.compareTo(schema.get("minimum").decimalValue()) >= 0;
  }

  /** Fails the load of a schema this reader would not check exactly: the refusals of the class comment. Compiles every pattern. */
  private void requireSubset(JsonNode schema) {
    List<JsonNode> pending = new ArrayList<>(List.of(schema));
    while (!pending.isEmpty()) {
      JsonNode node = pending.removeLast();
      if (!node.isObject()) continue;
      for (Map.Entry<String, JsonNode> member : node.properties()) {
        String keyword = member.getKey();
        if (!KEYWORDS.contains(keyword) && !ANNOTATIONS.contains(keyword)) {
          throw unsupported("the keyword " + keyword);
        }
        if (node.has("anyOf") && KEYWORDS.contains(keyword) && !"anyOf".equals(keyword)) {
          throw unsupported("an anyOf beside the keyword " + keyword);
        }
        switch (keyword) {
          case "properties" -> member.getValue().forEach(pending::add);
          case "anyOf" -> member.getValue().forEach(pending::add);
          case "items", "additionalProperties" -> pending.add(member.getValue());
          case "type" -> requireTypes(member.getValue());
          case "const" -> requireScalar(member.getValue());
          case "enum" -> member.getValue().forEach(MissionRowForm::requireScalar);
          case "pattern" -> requirePattern(member.getValue());
          case "minItems" -> requireCount(member.getValue());
          default -> { }
        }
      }
    }
  }

  private void requirePattern(JsonNode pattern) {
    if (!pattern.isString()) throw unsupported("a pattern that is no text");
    try {
      patterns.computeIfAbsent(pattern.asString(), Pattern::compile);
    } catch (PatternSyntaxException invalid) {
      throw unsupported("a pattern that does not compile");
    }
  }

  private static void requireCount(JsonNode count) {
    if (!count.isIntegralNumber() || !count.canConvertToInt() || count.asInt() < 0) throw unsupported("a minItems that is no non-negative integer");
  }

  private static void requireTypes(JsonNode type) {
    List<JsonNode> names = new ArrayList<>();
    if (type.isArray()) type.forEach(names::add);
    else names.add(type);
    for (JsonNode name : names) {
      if (!name.isString() || !TYPES.contains(name.asString())) throw unsupported("the type " + name);
    }
  }

  private static void requireScalar(JsonNode value) {
    if (!(value.isString() || value.isIntegralNumber() || value.isBoolean() || value.isNull())) {
      throw unsupported("a const or enum value of kind " + value.getNodeType());
    }
  }

  private static IllegalStateException unsupported(String what) {
    return new IllegalStateException("the persisted-row form uses " + what + ", which this reader does not check");
  }

  private static String child(String path, String key) {
    return path.isEmpty() ? key : path + "." + key;
  }

  private static String name(String path) {
    return path.isEmpty() ? "row" : path;
  }
}
