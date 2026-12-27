package org.speckitty.missionstatus.adapter.in.http.contract;

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Validates response documents against the schemas of the bundled contract ({@code contract/openapi.yaml} on the classpath), with the
 * networknt validator (JSON Schema 2020-12: {@code unevaluatedProperties}, {@code type: [string, 'null']}, format assertions on).
 * Reusable: WP20 validates the data of every SSE event through {@link #validateEventData}.
 */
public final class ContractValidator {

  public static final String HISTORY_PATH = "/missions/{missionId}/work-packages/{wpId}/history";

  public static final String MISSION_HISTORY_PATH = "/missions/{missionId}/history";

  /** The event names of the stream, each with the title of its data schema, in the contract's order. */
  public static final Map<String, String> EVENT_SCHEMAS = eventSchemaTitles();

  public static final List<String> EVENT_NAMES = List.copyOf(EVENT_SCHEMAS.keySet());

  private static Map<String, String> eventSchemaTitles() {
    Map<String, String> titles = new LinkedHashMap<>();
    titles.put("row", "RowEvent");
    titles.put("log-truncated", "LogTruncatedEvent");
    titles.put("mission-dropped", "MissionDroppedEvent");
    return java.util.Collections.unmodifiableMap(titles);
  }

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final SchemaRegistry REGISTRY =
      SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12, builder -> builder.schemaRegistryConfig(com.networknt.schema.SchemaRegistryConfig.builder().formatAssertionsEnabled(true).build()));

  private final JsonNode document;
  private final java.util.Map<JsonNode, Schema> compiled = new java.util.IdentityHashMap<>();
  private static final java.util.concurrent.atomic.AtomicInteger SEQUENCE = new java.util.concurrent.atomic.AtomicInteger();

  private ContractValidator(JsonNode document) {
    this.document = document;
  }

  private static ContractValidator classpath;

  /**
   * The validator over the bundle served by the application itself: one instance for the whole run, so each response schema is compiled
   * once however many test classes validate against it (the registry keeps every schema it compiled).
   */
  public static synchronized ContractValidator fromClasspath() {
    if (classpath == null) {
      classpath = loadClasspath();
    }
    return classpath;
  }

  private static ContractValidator loadClasspath() {
    try (InputStream in = ContractValidator.class.getResourceAsStream("/contract/openapi.yaml")) {
      if (in == null) {
        throw new IllegalStateException("contract/openapi.yaml is not on the classpath");
      }
      return fromYaml(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
    } catch (IOException failure) {
      throw new java.io.UncheckedIOException(failure);
    }
  }

  public static ContractValidator fromYaml(String yaml) {
    Object loaded = new Yaml().load(yaml);
    return new ContractValidator(JSON.valueToTree(loaded));
  }

  /** The validator over a document whose every {@code $ref} is already inlined (the split service-launch module, {@link LaunchContract}). */
  static ContractValidator fromTree(JsonNode document) {
    return new ContractValidator(document);
  }

  /** Whether the contract maps {@code path} (a path key, without the {@code /api/v1} prefix). */
  public boolean hasPath(String path) {
    return document.path("paths").has(path);
  }

  /** The schema node of {@code path} {@code GET} for a status key and a media type; fails when the contract has none. */
  public JsonNode responseSchema(String path, String status, String mediaType) {
    JsonNode node = document.path("paths").path(path).path("get").path("responses").path(status).path("content").path(mediaType).path("schema");
    if (node.isMissingNode()) {
      throw new IllegalArgumentException("the contract has no " + status + " " + mediaType + " schema for GET " + path);
    }
    return node;
  }

  public List<String> validate(JsonNode schema, String jsonText) {
    // one compilation per schema node: the registry keeps every schema it compiled, so a fresh location per call would grow it without
    // bound over a suite that validates the same response schemas many times
    Schema compiled;
    synchronized (this.compiled) {
      compiled = this.compiled.computeIfAbsent(schema, node -> REGISTRY.getSchema(SchemaLocation.of("urn:wp10:schema-" + SEQUENCE.getAndIncrement()), node));
    }
    return compiled.validate(jsonText, InputFormat.JSON).stream().map(Error::toString).toList();
  }

  public List<String> validateMissions(String json) {
    return validate(responseSchema("/missions", "200", "application/json"), json);
  }

  /** The shared Problem (the {@code default} response). */
  public List<String> validateProblem(String json) {
    return validate(responseSchema("/missions", "default", "application/problem+json"), json);
  }

  /** The {@code 200} body of the work package history route (spec-kitty-events#380). */
  public List<String> validateWorkPackageHistory(String json) {
    return validate(responseSchema(HISTORY_PATH, "200", "application/json"), json);
  }

  /** The {@code 200} body of the Mission history route. */
  public List<String> validateMissionHistory(String json) {
    return validate(responseSchema(MISSION_HISTORY_PATH, "200", "application/json"), json);
  }

  /** A refusal body of the Mission history route: {@code 404} or {@code 500}. */
  public List<String> validateMissionHistoryRefusal(int status, String json) {
    return validate(responseSchema(MISSION_HISTORY_PATH, Integer.toString(status), "application/problem+json"), json);
  }

  /** A refusal body of the work package history route: {@code 404} ({@code WorkPackageHistoryRefusal}) or {@code 500} (Problem). */
  public List<String> validateWorkPackageHistoryRefusal(int status, String json) {
    return validate(responseSchema(HISTORY_PATH, Integer.toString(status), "application/problem+json"), json);
  }

  public List<String> validatePageCursorRefusal(String json) {
    return validate(responseSchema("/missions", "400", "application/problem+json"), json);
  }

  /** The problem body of a refused event stream request, by its status. */
  public List<String> validateStreamRefusal(int status, String json) {
    return validate(responseSchema("/events", Integer.toString(status), "application/problem+json"), json);
  }

  /** The data of one SSE event (WP20 reuses this): the schema is picked by the event name from the five the contract defines. */
  public List<String> validateEventData(String eventName, String jsonText) {
    String title = EVENT_SCHEMAS.get(eventName);
    if (title == null) {
      throw new IllegalArgumentException("not an event name of the contract: " + eventName);
    }
    return validate(eventSchema(title), jsonText);
  }

  /** The data schema of one event by its title. */
  public JsonNode eventSchema(String title) {
    for (JsonNode candidate : responseSchema("/events", "200", "text/event-stream").path("oneOf")) {
      if (title.equals(candidate.path("title").asString())) {
        return candidate;
      }
    }
    throw new IllegalArgumentException("the contract has no event schema titled " + title);
  }

  /** The {@code examples} of a schema, as JSON text. */
  public List<String> examples(JsonNode schema) {
    List<String> out = new java.util.ArrayList<>();
    for (JsonNode example : schema.path("examples")) {
      out.add(example.toString());
    }
    return out;
  }

  /** The schema node by the member path inside the document, for tests. */
  public Map<String, JsonNode> eventSchemas() {
    Map<String, JsonNode> out = new LinkedHashMap<>();
    EVENT_SCHEMAS.forEach((name, title) -> out.put(name, eventSchema(title)));
    return out;
  }
}
