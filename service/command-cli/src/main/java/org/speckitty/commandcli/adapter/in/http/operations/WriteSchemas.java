package org.speckitty.commandcli.adapter.in.http.operations;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.speckitty.missionstatus.domain.wire.WireValues;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The request schemas of {@code contracts/mission-write} (FR-007, T019): the contract's own schema files, which the build copies into the
 * service's resources unchanged, each inlined (every {@code $ref} to a file replaced by that file's schema; {@code examples} and the
 * {@code x-*} annotations dropped) and compiled with the networknt validator, JSON Schema 2020-12 with format assertions on. The service
 * validates a request body against the schema the contract names for its route, and reads no schema from anywhere else. A schema is
 * compiled once, on first use.
 */
public final class WriteSchemas {

  /** Where the build puts the contract's schema files on the class path. */
  public static final String ROOT = "contracts/";
  static final String MODULE = "mission-write/schemas/";

  private static final JsonNodeFactory NODES = JsonNodeFactory.instance;
  private static final SchemaRegistry REGISTRY = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
      builder -> builder.schemaRegistryConfig(SchemaRegistryConfig.builder().formatAssertionsEnabled(true).build()));

  private final Map<String, Schema> compiled = new ConcurrentHashMap<>();

  /**
   * The JSON pointers of the instance locations where {@code instance} fails the schema titled {@code title} (its file name); empty when it
   * validates. A pointer names a place in the request only, never a value of it.
   */
  public List<String> violations(String title, JsonNode instance) {
    Schema schema = compiled.computeIfAbsent(title, WriteSchemas::compile);
    return schema.validate(instance).stream().map(WriteSchemas::pointer).distinct().toList();
  }

  private static String pointer(Error error) {
    String location = error.getInstanceLocation() == null ? "" : error.getInstanceLocation().toString();
    // NodePath prints as $.units[1].transition: give the JSON pointer of the same place
    StringBuilder pointer = new StringBuilder("#");
    for (String part : location.replaceFirst("^\\$", "").split("(?=[.\\[])")) {
      if (part.isEmpty()) continue;
      pointer.append('/').append(part.startsWith("[") ? part.substring(1, part.length() - 1) : part.substring(1));
    }
    return pointer.toString();
  }

  private static Schema compile(String title) {
    JsonNode schema = inline(ROOT + MODULE + title + ".yaml", new ArrayDeque<>());
    return REGISTRY.getSchema(SchemaLocation.of("urn:mission-write:" + title), schema);
  }

  /** The schema of the resource {@code path}, its file references inlined; {@code active} guards against a cycle. */
  static JsonNode inline(String path, Deque<String> active) {
    if (active.contains(path)) throw new IllegalStateException("a $ref cycle in the bundled contract at " + path);
    active.push(path);
    try {
      return resolve(WireValues.node(load(path)), directory(path), active);
    } finally {
      active.pop();
    }
  }

  private static JsonNode resolve(JsonNode node, String directory, Deque<String> active) {
    if (node.isArray()) {
      ArrayNode array = NODES.arrayNode();
      node.forEach(item -> array.add(resolve(item, directory, active)));
      return array;
    }
    if (!node.isObject()) return node;
    JsonNode ref = node.get("$ref");
    if (ref != null && ref.isString() && !ref.asString().startsWith("#")) {
      JsonNode target = inline(normalise(directory + ref.asString()), active);
      ObjectNode merged = ((ObjectNode) target).deepCopy();
      for (Map.Entry<String, JsonNode> sibling : node.properties()) {
        if (!sibling.getKey().equals("$ref") && keep(sibling.getKey())) merged.set(sibling.getKey(), resolve(sibling.getValue(), directory, active));
      }
      return merged;
    }
    ObjectNode out = NODES.objectNode();
    for (Map.Entry<String, JsonNode> member : node.properties()) {
      // a "properties" map holds member names, not keywords: each value is resolved and every name kept
      if (member.getKey().equals("properties") && member.getValue().isObject()) {
        ObjectNode properties = NODES.objectNode();
        member.getValue().properties().forEach(property -> properties.set(property.getKey(), resolve(property.getValue(), directory, active)));
        out.set("properties", properties);
      } else if (keep(member.getKey())) {
        out.set(member.getKey(), resolve(member.getValue(), directory, active));
      }
    }
    return out;
  }

  private static boolean keep(String keyword) {
    return !keyword.equals("examples") && !keyword.startsWith("x-") && !keyword.equals("description");
  }

  private static Object load(String path) {
    try (InputStream in = WriteSchemas.class.getClassLoader().getResourceAsStream(path)) {
      if (in == null) throw new IllegalStateException("the contract schema " + path + " is not on the class path");
      return new Yaml(new LoaderOptions()).load(new String(in.readAllBytes(), StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String directory(String path) {
    return path.substring(0, path.lastIndexOf('/') + 1);
  }

  /** {@code a/b/../c/./d.yaml} as {@code a/c/d.yaml}. */
  static String normalise(String path) {
    Deque<String> parts = new ArrayDeque<>();
    for (String part : path.split("/")) {
      if (part.isEmpty() || part.equals(".")) continue;
      if (part.equals("..")) {
        if (parts.isEmpty()) throw new IllegalArgumentException("a $ref leaves the contract: " + path);
        parts.removeLast();
      } else {
        parts.addLast(part);
      }
    }
    return String.join("/", parts);
  }
}
