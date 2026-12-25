package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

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
 * package's fixtures, valid and invalid, and every member of each valid line mutated (removed, nulled, emptied, given a space, given another
 * type, joined by an unknown sibling), gets the same verdict from {@link MissionRowForm} as from a JSON Schema 2020-12 validator over the
 * same schema file. A form check that stopped reading a keyword would disagree on the mutations that keyword refuses.
 */
class MissionRowFormTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final SchemaRegistry REGISTRY = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
  private static final MissionRowForm FORM = MissionRowForm.load();

  static Path producerContract() {
    return Path.of(System.getProperty("commandCli.producerContract", "../../src/spec_kitty_events/producer_contract"));
  }

  /** The persisted lines of the seven types: the valid ones of the upcast corpus and the package's legacy-invalid fixtures. */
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
      assertThat(files).as(type).anyMatch(file -> file.toString().contains("cli/" + type + "."));
      assertThat(files).as(type).anyMatch(file -> file.toString().contains("legacy_invalid/" + type + "."));
    }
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
      assertThat(FORM.check(mutated).isEmpty()).as("form vs schema on " + mutatedNode).isEqualTo(schemaValid(schema, mutatedNode));
    }
  }

  @Test
  void aRowOfNoMissionLevelTypeIsRefusedByItsEventType() {
    assertThat(FORM.check(Map.of("event_type", "WPCreated"))).contains("event_type");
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

  /** Each member, at any depth, removed, nulled, emptied, spaced, given a number, and an unknown member beside it. */
  private static List<Map<String, Object>> mutations(Map<String, Object> row) {
    List<Map<String, Object>> out = new ArrayList<>();
    collect(row, row, new ArrayList<>(), out);
    return out;
  }

  @SuppressWarnings("unchecked")
  private static void collect(Map<String, Object> root, Map<String, Object> object, List<String> path, List<Map<String, Object>> out) {
    out.add(mutate(root, path, null, target -> target.put("unknown_member", "x")));
    for (String key : List.copyOf(object.keySet())) {
      out.add(mutate(root, path, key, target -> target.remove(key)));
      for (Object replacement : java.util.Arrays.asList(null, "", " x", "x", BigInteger.valueOf(-1), Boolean.TRUE, List.of(), new LinkedHashMap<>())) {
        out.add(mutate(root, path, key, target -> target.put(key, replacement)));
      }
      if (object.get(key) instanceof Map<?, ?> child) {
        List<String> deeper = new ArrayList<>(path);
        deeper.add(key);
        collect(root, (Map<String, Object>) child, deeper, out);
      }
    }
  }

  private static Map<String, Object> mutate(Map<String, Object> root, List<String> path, String key,
      java.util.function.Consumer<Map<String, Object>> change) {
    Map<String, Object> copy = deepCopy(root);
    Map<String, Object> target = copy;
    for (String step : path) {
      target = cast(target.get(step));
    }
    change.accept(target);
    return copy;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> cast(Object value) {
    return (Map<String, Object>) value;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> deepCopy(Map<String, Object> source) {
    Map<String, Object> copy = new LinkedHashMap<>();
    source.forEach((key, value) -> copy.put(key, value instanceof Map<?, ?> map ? deepCopy((Map<String, Object>) map)
        : value instanceof List<?> list ? new ArrayList<>(list) : value));
    return copy;
  }
}
