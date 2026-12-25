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
import org.speckitty.missionstatus.domain.model.MissionPosition;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The persisted-row form of the seven Mission-level row types (spec-kitty-events#402, 13.0.0), checked against the package's own schemas:
 * {@code composed/legacy/<type>.legacy.schema.json} of {@code spec_kitty_events/producer_contract}, the persisted line of each type (the
 * journal envelope of the six step-progression rows, the lifecycle envelope of {@code MissionCreated}), which the build copies into the
 * classpath unchanged. The package is the one authoritative representation of these forms; nothing of them is restated here.
 *
 * <p>The schemas use a small subset of JSON Schema 2020-12, and this reads exactly that subset: {@code type}, {@code const}, {@code enum},
 * {@code pattern}, {@code minLength}, {@code minimum}, {@code properties}, {@code required}, {@code additionalProperties} (false or a
 * schema), {@code items} and {@code anyOf}; {@code format}, {@code description}, {@code title}, {@code $id} and {@code $schema} are
 * annotations. A schema with any other keyword fails the load, so a later form that needs one is never checked loosely. A {@code pattern}
 * is searched for, unanchored, as JSON Schema does; the package writes each with its anchors. An integer is a JSON integer literal (the
 * row's {@code BigInteger}), as the ordering contract requires.
 *
 * <p>A refusal names the dotted path of the first member that does not conform, never its value.
 */
final class MissionRowForm {

  /** The schema of each Mission-level {@code event_type}: the contract's set of row forms ({@link MissionPosition#LEDGER_TYPES}). */
  static final Map<String, String> SCHEMA_OF = Map.of(
      "MissionCreated", "mission.created.v2",
      "MissionRunStarted", "run.started.v2",
      "NextStepIssued", "run.step.issued.v2",
      "NextStepAutoCompleted", "run.step.autocompleted.v2",
      "DecisionInputRequested", "run.decision.requested.v2",
      "DecisionInputAnswered", "run.decision.answered.v2",
      "MissionRunCompleted", "run.completed.v2");

  /** Where the build puts the package's persisted-row schemas in the classpath. */
  static final String RESOURCE_DIRECTORY = "spec_kitty_events/producer_contract/composed/legacy/";

  private static final Set<String> KEYWORDS = Set.of("type", "const", "enum", "pattern", "minLength", "minimum", "properties", "required",
      "additionalProperties", "items", "anyOf");
  private static final Set<String> ANNOTATIONS = Set.of("format", "description", "title", "$id", "$schema");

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
        JsonNode schema = mapper.readTree(in);
        requireSubset(schema);
        schemas.put(type.getKey(), schema);
      } catch (IOException unreadable) {
        throw new UncheckedIOException(unreadable);
      }
    }
    return new MissionRowForm(Map.copyOf(schemas));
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
      default -> throw new IllegalStateException("unknown JSON type " + type);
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
    throw new IllegalStateException("a const or enum value of a kind the forms do not use");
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

  /** Fails the load of a schema with a keyword this reader does not check. */
  private static void requireSubset(JsonNode schema) {
    List<JsonNode> pending = new ArrayList<>(List.of(schema));
    while (!pending.isEmpty()) {
      JsonNode node = pending.removeLast();
      if (!node.isObject()) continue;
      for (Map.Entry<String, JsonNode> member : node.properties()) {
        String keyword = member.getKey();
        if (!KEYWORDS.contains(keyword) && !ANNOTATIONS.contains(keyword)) {
          throw new IllegalStateException("the persisted-row form uses the keyword " + keyword + ", which this reader does not check");
        }
        switch (keyword) {
          case "properties" -> member.getValue().forEach(pending::add);
          case "anyOf" -> member.getValue().forEach(pending::add);
          case "items", "additionalProperties" -> pending.add(member.getValue());
          default -> { }
        }
      }
    }
  }

  private static String child(String path, String key) {
    return path.isEmpty() ? key : path + "." + key;
  }

  private static String name(String path) {
    return path.isEmpty() ? "row" : path;
  }
}
