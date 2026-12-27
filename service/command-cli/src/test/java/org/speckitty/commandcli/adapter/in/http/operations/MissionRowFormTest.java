package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Mission-level route's form check agrees with the package's persisted-row schemas (spec-kitty-events#402): every persisted line of the
 * package's fixtures, valid and invalid, and every member of each valid line, at any depth and inside arrays, mutated (removed, nulled,
 * emptied, given texts that probe the patterns, given another type, joined by an unknown sibling; an array's elements replaced, removed and
 * added), gets the same verdict from {@link MissionRowForm} as from a JSON Schema 2020-12 validator over the same schema file. A form check
 * that stopped reading a keyword would disagree on the mutations that keyword refuses. The one disagreement allowed is the documented
 * strictness: an integer sent as {@code 1.0}. A schema outside the subset the form check reads fails its load.
 */
class MissionRowFormTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final SchemaRegistry REGISTRY = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
  private static final MissionRowForm FORM = MissionRowForm.load();

  static Path producerContract() {
    return Path.of(System.getProperty("commandCli.producerContract", "../../src/spec_kitty_events/producer_contract"));
  }

  /** The persisted lines of the Mission-level types: the valid ones of the upcast corpus and the package's legacy-invalid fixtures. */
  static Stream<Path> fixtures() throws IOException {
    List<Path> files = new ArrayList<>();
    for (String directory : List.of("fixtures/upcast/cases/cli", "fixtures/rows/legacy_invalid")) {
      try (Stream<Path> listed = Files.list(producerContract().resolve(directory))) {
        listed.filter(file -> MissionRowForm.SCHEMA_OF.values().stream().anyMatch(type -> file.getFileName().toString().startsWith(type + ".")))
            .sorted().forEach(files::add);
      }
    }
    return files.stream();
  }

  @Test
  void everyTypeHasAValidAndAnInvalidFixture() throws IOException {
    List<Path> files = fixtures().toList();
    for (String type : MissionRowForm.SCHEMA_OF.values()) {
      assertThat(files).as(type).anyMatch(file -> isFixtureOf(file, "cli", type));
      assertThat(files).as(type).anyMatch(file -> isFixtureOf(file, "legacy_invalid", type));
    }
  }

  /** Matched by path segments, not by a separator in the path's text, so the check holds on Windows too. */
  private static boolean isFixtureOf(Path file, String directory, String type) {
    return file.getParent().getFileName().toString().equals(directory) && file.getFileName().toString().startsWith(type + ".");
  }

  @ParameterizedTest
  @MethodSource("fixtures")
  void theFormCheckAgreesWithTheSchemaOnEveryFixtureAndItsMutations(Path fixture) throws IOException {
    JsonNode document = JSON.readTree(Files.readString(fixture));
    JsonNode line = document.has("line") ? JSON.readTree(document.get("line").asString()) : document.get("input");
    boolean expectedValid = document.has("line") ? document.path("expected").path("valid").asBoolean(true) : false;
    Schema schema = schemaOf(line.path("event_type").asString());
    assertThat(schemaValid(schema, line)).as("the package's verdict on " + fixture.getFileName()).isEqualTo(expectedValid);
    assertThat(FORM.check(value(line)).isEmpty()).as("the form check on " + fixture.getFileName()).isEqualTo(expectedValid);
    if (!expectedValid) {
      return;
    }
    List<Map<String, Object>> mutations = mutations(value(line));
    assertThat(mutations).hasSizeGreaterThan(20);
    for (Map<String, Object> mutated : mutations) {
      JsonNode mutatedNode = JSON.valueToTree(mutated);
      boolean formValid = FORM.check(mutated).isEmpty();
      boolean valid = schemaValid(schema, mutatedNode);
      if (valid && !formValid && holdsDecimalOne(mutated)) {
        // the documented strictness: JSON Schema takes 1.0 as the integer 1, the form check does not
        assertThat(FORM.check(integerOne(mutated)).isEmpty()).as("the same row with the integer 1, " + mutatedNode).isTrue();
        continue;
      }
      assertThat(formValid).as("form vs schema on " + mutatedNode).isEqualTo(valid);
    }
  }

  @Test
  void theMutationsReachInsideArrays() throws IOException {
    JsonNode document = JSON.readTree(Files.readString(producerContract().resolve("fixtures/upcast/cases/cli/run.decision.requested.v2.json")));
    List<Map<String, Object>> mutations = mutations(value(JSON.readTree(document.get("line").asString())));
    List<Object> options = mutations.stream().<Object>map(row -> row.get("payload") instanceof Map<?, ?> payload ? payload.get("options") : null)
        .toList();
    assertThat(options).as("an element added, removed and replaced").contains(List.of("yes", "no", "x"), List.of("no"),
        java.util.Arrays.asList("yes", null));
  }

  @Test
  void anArrayShorterThanItsMinItemsIsRefused() {
    // the decision rows' options carry minItems (#427); the reader checks it rather than refusing the form at load
    MissionRowForm form = MissionRowForm.of(Map.of("NextStepIssued", JSON.readTree(
        "{\"type\": \"object\", \"properties\": {\"a\": {\"type\": \"array\", \"minItems\": 2}}}")));
    assertThat(form.check(Map.of("event_type", "NextStepIssued", "a", List.of("x")))).contains("a");
    assertThat(form.check(Map.of("event_type", "NextStepIssued", "a", List.of("x", "y")))).isEmpty();
  }

  @Test
  void anIntegerSentAsOnePointZeroIsRefusedWhereJsonSchemaAcceptsIt() throws IOException {
    JsonNode document = JSON.readTree(Files.readString(producerContract().resolve("fixtures/upcast/cases/cli/run.step.issued.v2.json")));
    JsonNode line = JSON.readTree(document.get("line").asString());
    Map<String, Object> row = value(line);
    row.put("row_version", 1.0d);
    assertThat(schemaValid(schemaOf("NextStepIssued"), JSON.valueToTree(row))).as("JSON Schema 2020-12: 1.0 is the integer 1").isTrue();
    assertThat(FORM.check(row)).as("the form check: a JSON integer literal only").contains("row_version");
  }

  @Test
  void aSchemaOutsideTheCheckedSubsetFailsItsLoad() {
    String[] outside = {
        // an anyOf beside a keyword: the form check reads only the branches, so the sibling would be skipped
        "{\"type\": \"object\", \"properties\": {\"a\": {\"anyOf\": [{\"type\": \"string\"}], \"minLength\": 2}}}",
        "{\"anyOf\": [{\"type\": \"object\"}], \"required\": [\"a\"]}",
        // a type, const or enum value the form check cannot compare: refused at load, never a 500 at request time
        "{\"type\": \"object\", \"properties\": {\"a\": {\"type\": \"decimal\"}}}",
        "{\"type\": [\"string\", \"date\"]}",
        "{\"properties\": {\"a\": {\"const\": 1.5}}}",
        "{\"properties\": {\"a\": {\"enum\": [\"x\", {\"y\": 1}]}}}",
        "{\"properties\": {\"a\": {\"items\": {\"const\": [1]}}}}",
        // a keyword it does not read, and a pattern that does not compile
        "{\"properties\": {\"a\": {\"maxLength\": 3}}}",
        "{\"properties\": {\"a\": {\"pattern\": \"[\"}}}",
        // a minItems that is no count
        "{\"properties\": {\"a\": {\"minItems\": -1}}}",
        "{\"properties\": {\"a\": {\"minItems\": 1.5}}}",
    };
    for (String schema : outside) {
      assertThatThrownBy(() -> MissionRowForm.of(Map.of("NextStepIssued", JSON.readTree(schema)))).as(schema)
          .isInstanceOf(IllegalStateException.class).hasMessageContaining("which this reader does not check");
    }
    // the control: the same shapes within the subset load
    for (String schema : List.of("{\"anyOf\": [{\"type\": \"string\", \"minLength\": 2}], \"description\": \"x\"}",
        "{\"properties\": {\"a\": {\"enum\": [\"x\", 1, true, null], \"type\": [\"string\", \"integer\", \"boolean\", \"null\"]}}}")) {
      assertThat(MissionRowForm.of(Map.of("NextStepIssued", JSON.readTree(schema)))).as(schema).isNotNull();
    }
  }

  @Test
  void aRowOfNoMissionLevelTypeIsRefusedByItsEventType() {
    assertThat(FORM.check(Map.of("event_type", "MissionNextInvoked"))).contains("event_type");
    assertThat(FORM.check(Map.of("event_type", "WPStatusChanged"))).contains("event_type");
    assertThat(FORM.check(Map.of("wp_id", "WP01"))).contains("event_type");
  }

  @Test
  void aRefusalNamesTheMemberNeverTheValue() throws IOException {
    JsonNode document = JSON.readTree(Files.readString(producerContract().resolve("fixtures/upcast/cases/cli/run.step.issued.v2.json")));
    Map<String, Object> row = value(JSON.readTree(document.get("line").asString()));
    @SuppressWarnings("unchecked")
    Map<String, Object> payload = (Map<String, Object>) row.get("payload");
    payload.put("from_step", "two words");
    assertThat(FORM.check(row)).contains("payload.from_step");
  }

  private static Schema schemaOf(String eventType) throws IOException {
    Path file = producerContract().resolve("composed/legacy/" + MissionRowForm.SCHEMA_OF.get(eventType) + ".legacy.schema.json");
    return REGISTRY.getSchema(SchemaLocation.of("urn:command-cli:mission-row-" + eventType), JSON.readTree(Files.readString(file)));
  }

  private static boolean schemaValid(Schema schema, JsonNode row) {
    return schema.validate(JSON.writeValueAsString(row), InputFormat.JSON).isEmpty();
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> value(JsonNode node) {
    return (Map<String, Object>) WriteBodies.jsonValue(node);
  }

  /** Texts that probe a pattern beyond a leading space: inner and trailing white space, controls, case, length, the forms' own values. */
  private static final List<Object> REPLACEMENTS = java.util.Arrays.asList(null, "", " x", "x", "x ", "a b", "x\n", "x\u00a0", "x\u200b",
      "\u0000", "NEXT", "next", "ungoverned", "user-defined", "sha256:" + "0".repeat(64), "sha256:ZZ", "01J0000000000000000000MSN1",
      "01j0000000000000000000msn1", "01J0000000000000000000MSNI", "x".repeat(129), "2026-12-25T21:00:00+00:00", "2026-12-25 21:00",
      BigInteger.valueOf(-1), BigInteger.ONE, 1.0d, 0.5d, Boolean.TRUE, List.of(), List.of("x"), new LinkedHashMap<>());

  /** Each member, at any depth and inside arrays, removed and replaced by each of {@link #REPLACEMENTS}, and an unknown member beside it. */
  private static List<Map<String, Object>> mutations(Map<String, Object> row) {
    List<Map<String, Object>> out = new ArrayList<>();
    collect(row, row, new ArrayList<>(), out);
    return out;
  }

  @SuppressWarnings("unchecked")
  private static void collect(Map<String, Object> root, Map<String, Object> object, List<Object> path, List<Map<String, Object>> out) {
    out.add(mutate(root, path, target -> cast(target).put("unknown_member", "x")));
    for (String key : List.copyOf(object.keySet())) {
      out.add(mutate(root, path, target -> cast(target).remove(key)));
      for (Object replacement : REPLACEMENTS) {
        out.add(mutate(root, path, target -> cast(target).put(key, replacement)));
      }
      List<Object> deeper = new ArrayList<>(path);
      deeper.add(key);
      descend(root, object.get(key), deeper, out);
    }
  }

  /** Into a member's value: an object's members, and an array's elements (each replaced and removed, one added, each descended into). */
  @SuppressWarnings("unchecked")
  private static void descend(Map<String, Object> root, Object value, List<Object> path, List<Map<String, Object>> out) {
    if (value instanceof Map<?, ?> child) {
      collect(root, (Map<String, Object>) child, path, out);
    } else if (value instanceof List<?> list) {
      out.add(mutate(root, path, target -> ((List<Object>) target).add("x")));
      for (int index = 0; index < list.size(); index++) {
        int at = index;
        out.add(mutate(root, path, target -> ((List<Object>) target).remove(at)));
        for (Object replacement : REPLACEMENTS) {
          out.add(mutate(root, path, target -> ((List<Object>) target).set(at, replacement)));
        }
        List<Object> deeper = new ArrayList<>(path);
        deeper.add(at);
        descend(root, list.get(index), deeper, out);
      }
    }
  }

  /** A deep copy of {@code root} with {@code change} applied to the object or array at {@code path} (member names and array indexes). */
  private static Map<String, Object> mutate(Map<String, Object> root, List<Object> path, java.util.function.Consumer<Object> change) {
    Map<String, Object> copy = cast(deepCopy(root));
    Object target = copy;
    for (Object step : path) {
      target = step instanceof Integer index ? ((List<?>) target).get(index) : cast(target).get(step);
    }
    change.accept(target);
    return copy;
  }

  /** Whether the row holds the JSON number 1.0 anywhere. */
  private static boolean holdsDecimalOne(Object value) {
    return switch (value) {
      case Double number -> number == 1.0d;
      case Map<?, ?> map -> map.values().stream().anyMatch(MissionRowFormTest::holdsDecimalOne);
      case List<?> list -> list.stream().anyMatch(MissionRowFormTest::holdsDecimalOne);
      case null, default -> false;
    };
  }

  /** The row with every 1.0 written as the integer 1. */
  @SuppressWarnings("unchecked")
  private static Map<String, Object> integerOne(Map<String, Object> row) {
    return (Map<String, Object>) replaceDecimalOne(row);
  }

  private static Object replaceDecimalOne(Object value) {
    return switch (value) {
      case Double number when number == 1.0d -> BigInteger.ONE;
      case Map<?, ?> map -> {
        Map<String, Object> copy = new LinkedHashMap<>();
        map.forEach((key, member) -> copy.put((String) key, replaceDecimalOne(member)));
        yield copy;
      }
      case List<?> list -> list.stream().map(MissionRowFormTest::replaceDecimalOne).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
      case null, default -> value;
    };
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> cast(Object value) {
    return (Map<String, Object>) value;
  }

  /** A deep copy: objects and arrays copied at every depth (a mutation inside an array must not reach the fixture). */
  @SuppressWarnings("unchecked")
  private static Object deepCopy(Object value) {
    return switch (value) {
      case Map<?, ?> map -> {
        Map<String, Object> copy = new LinkedHashMap<>();
        map.forEach((key, member) -> copy.put((String) key, deepCopy(member)));
        yield copy;
      }
      case List<?> list -> list.stream().map(MissionRowFormTest::deepCopy).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
      case null, default -> value;
    };
  }
}
