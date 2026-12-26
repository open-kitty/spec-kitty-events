package org.speckitty.missionstatus.adapter.in.http.contract;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The launch contract both services serve (contracts/service-launch, spec-kitty-events#436): {@code /handshake}, {@code /health},
 * {@code /shutdown} and the endpoint file's schema. It is not part of the contract document this service serves (that is
 * mission-status's), so it is read from the split module in place (the build passes the contract root as {@code missionStatus.contractRoot})
 * and inlined: every {@code $ref} to a file is replaced by that file's content, its siblings kept over it.
 */
public final class LaunchContract {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private LaunchContract() {}

  public static Path root() {
    return Path.of(System.getProperty("missionStatus.contractRoot", "../contracts")).resolve("service-launch");
  }

  /** The validator over the module's root document, every reference inlined. */
  public static ContractValidator validator() {
    return ContractValidator.fromTree(inline(root().resolve("openapi.yaml")));
  }

  /** The inlined schema of {@code schemas/<name>.yaml}. */
  public static JsonNode schema(String name) {
    return inline(root().resolve("schemas").resolve(name + ".yaml"));
  }

  private static JsonNode inline(Path file) {
    try {
      Object loaded = new Yaml().load(Files.readString(file));
      return resolve(JSON.valueToTree(loaded), file.getParent());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static JsonNode resolve(JsonNode node, Path directory) {
    if (node.isArray()) {
      ArrayNode array = JSON.createArrayNode();
      node.forEach(item -> array.add(resolve(item, directory)));
      return array;
    }
    if (!node.isObject()) {
      return node;
    }
    ObjectNode result = JSON.createObjectNode();
    JsonNode reference = node.get("$ref");
    if (reference != null && reference.isString()) {
      Path target = directory.resolve(reference.asString()).normalize();
      result.setAll((ObjectNode) inline(target));
    }
    for (Iterator<Map.Entry<String, JsonNode>> fields = node.properties().iterator(); fields.hasNext(); ) {
      Map.Entry<String, JsonNode> field = fields.next();
      if (!field.getKey().equals("$ref")) {
        result.set(field.getKey(), resolve(field.getValue(), directory));
      }
    }
    return result;
  }
}
