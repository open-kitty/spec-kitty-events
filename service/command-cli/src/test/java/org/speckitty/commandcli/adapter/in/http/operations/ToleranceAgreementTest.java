package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * FR-039, SC-013 (T070), the work-package side: the open objects of the write contract are exactly the named ones, each states why it is
 * open, and the service's validator (the contract's own schemas, {@link WriteSchemas}) agrees with the contract at every object of every
 * request example: an unknown member is kept inside an open object and refused everywhere else, whatever its name.
 */
class ToleranceAgreementTest {

  /** FR-039's named open objects that the work-package rows carry. A new open location is a contract decision, not an accident. */
  private static final Set<String> OPEN = Set.of("policy_metadata", "evidence", "review_result", "review");
  /** The request bodies of the work-package routes. */
  private static final List<String> REQUESTS = List.of("TransitionUnitRequest", "TransitionBatch", "AnnotationRow", "OperationalFactRow");
  private static final String UNKNOWN = "a_member_no_contract_declares";
  /** The Mission-level row keeps its earlier form until #436's WP08 re-specifies it; it is no work-package form. */
  private static final Set<String> MISSION_SIDE = Set.of("MissionRow.yaml");

  private final WriteSchemas schemas = new WriteSchemas();

  @Test
  void theOpenObjectsAreExactlyTheNamedOnesAndEachSaysWhyItIsOpen() throws IOException {
    Set<String> open = new TreeSet<>();
    try (Stream<Path> files = Files.list(ContractSchemas.root().resolve("schemas"))) {
      for (Path file : files.filter(file -> !MISSION_SIDE.contains(file.getFileName().toString())).sorted().toList()) {
        JsonNode schema = ContractSchemas.yaml(file);
        for (Map.Entry<String, JsonNode> property : schema.path("properties").properties()) {
          JsonNode member = property.getValue();
          if (member.has("x-open")) {
            open.add(property.getKey());
            assertThat(member.path("x-open").asString()).as(file.getFileName() + " " + property.getKey()).isEqualTo("writer-vocabulary");
            assertThat(member.path("description").asString()).as("the reason it is open").contains("Open (x-open writer-vocabulary)");
            assertThat(member.has("additionalProperties")).as("an open object states no additionalProperties").isFalse();
          } else if (member.path("type").toString().contains("object") && member.has("properties")) {
            assertThat(member.path("additionalProperties").asBoolean(true)).as(file.getFileName() + " " + property.getKey() + " is closed").isFalse();
          }
        }
        if (schema.path("type").toString().contains("object") && schema.has("properties")) {
          assertThat(schema.path("additionalProperties").asBoolean(true)).as(file.getFileName() + " is closed").isFalse();
        }
      }
    }
    assertThat(open).isEqualTo(new TreeSet<>(OPEN));
  }

  @Test
  void anUnknownMemberIsKeptInsideAnOpenObjectAndRefusedAtEveryOtherObjectOfEveryRequest() throws IOException {
    int keptProbes = 0;
    int refusedProbes = 0;
    for (String request : REQUESTS) {
      for (Path example : examples(request)) {
        JsonNode body = ContractSchemas.yaml(example);
        assertThat(schemas.violations(request, body)).as(example.getFileName().toString()).isEmpty();
        for (Probe probe : probes(body, "", false)) {
          JsonNode probed = body.deepCopy();
          ((ObjectNode) probed.at(probe.pointer())).put(UNKNOWN, true);
          List<String> violations = schemas.violations(request, probed);
          if (probe.open()) {
            assertThat(violations).as(example.getFileName() + " " + probe.pointer() + " is open").isEmpty();
            keptProbes++;
          } else {
            assertThat(violations).as(example.getFileName() + " " + probe.pointer() + " is closed").isNotEmpty();
            refusedProbes++;
          }
        }
      }
    }
    assertThat(keptProbes).as("open locations probed").isGreaterThanOrEqualTo(3);
    assertThat(refusedProbes).as("closed locations probed").isGreaterThanOrEqualTo(20);
  }

  private record Probe(String pointer, boolean open) {}

  /** Every object of {@code node} with its JSON pointer, open when it is, or lies inside, a named open object. */
  private static List<Probe> probes(JsonNode node, String pointer, boolean insideOpen) {
    List<Probe> probes = new ArrayList<>();
    if (node.isObject()) {
      probes.add(new Probe(pointer, insideOpen));
      for (Map.Entry<String, JsonNode> member : node.properties()) {
        probes.addAll(probes(member.getValue(), pointer + "/" + member.getKey(), insideOpen || OPEN.contains(member.getKey())));
      }
    } else if (node.isArray()) {
      for (int i = 0; i < node.size(); i++) {
        probes.addAll(probes(node.get(i), pointer + "/" + i, insideOpen));
      }
    }
    return probes;
  }

  private static List<Path> examples(String request) throws IOException {
    try (Stream<Path> files = Files.list(ContractSchemas.root().resolve("examples"))) {
      return files.filter(file -> file.getFileName().toString().startsWith(request + ".") && !file.getFileName().toString().contains(".invalid-"))
          .sorted().toList();
    }
  }
}
