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
 * FR-039, SC-013 (T070, T074), the work-package and the Mission side: the open objects of the write contract are exactly the named ones,
 * each states why it is open, and the service's validator (the contract's own schemas, {@link WriteSchemas}) agrees with the contract at
 * every object of every request example, and of every Mission row variant's example sent in a request: an unknown member is kept inside an
 * open object and refused everywhere else, whatever its name. The generated client's side is scripts/ci/python-client/exercise.py.
 */
class ToleranceAgreementTest {

  /**
   * FR-039's named open objects: those the work-package rows carry, and the Mission side's (the items of actual_participants among them).
   * A new open location is a contract decision, not an accident.
   */
  private static final Set<String> OPEN = Set.of("policy_metadata", "evidence", "review_result", "review", "cleared_merge", "significance_score",
      "policy_source", "actual_participants[]");
  /** The request bodies of the write routes. */
  private static final List<String> REQUESTS = List.of("TransitionUnitRequest", "TransitionBatch", "AnnotationRow", "OperationalFactRow",
      "MissionRowsRequest");
  private static final String UNKNOWN = "a_member_no_contract_declares";

  private final WriteSchemas schemas = new WriteSchemas();

  @Test
  void theOpenObjectsAreExactlyTheNamedOnesAndEachSaysWhyItIsOpen() throws IOException {
    Set<String> open = new TreeSet<>();
    int closed = 0;
    try (Stream<Path> files = Files.list(ContractSchemas.root().resolve("schemas"))) {
      for (Path file : files.filter(file -> !file.getFileName().toString().equals("_index.yaml")).sorted().toList()) {
        closed += walk(ContractSchemas.yaml(file), file.getFileName().toString(), "", open);
      }
    }
    assertThat(open).isEqualTo(new TreeSet<>(OPEN));
    // the floors are the counts at the 13.0.0 additions (#436 WP09: GuardOutcome a schema of its own, the step rows' authority and
    // guard outcomes, the lifecycle rows' agent and model, the StepTransitionRefused row), which add no open object
    assertThat(closed).as("closed objects checked").isGreaterThanOrEqualTo(100);
  }

  /**
   * Every object schema in {@code schema}, at every depth (properties, array items, oneOf variants): an open one ({@code x-open}) is
   * recorded under its member's name ({@code []} for array items) with its reason checked; every other object with properties is closed.
   * Answers the number of closed objects seen.
   */
  private static int walk(JsonNode schema, String file, String name, Set<String> open) {
    int closed = 0;
    if (schema.has("x-open")) {
      open.add(name);
      assertThat(schema.path("x-open").asString()).as(file + " " + name).isEqualTo("writer-vocabulary");
      assertThat(schema.path("description").asString()).as(file + " " + name + ": the reason it is open").contains("Open (x-open writer-vocabulary)");
      // an open object with declared members says additionalProperties true, so the generated client keeps the others (FR-036)
      assertThat(schema.path("additionalProperties").asBoolean(true)).as(file + " " + name + ": an open object refuses no member").isTrue();
      assertThat(schema.has("properties") == schema.has("additionalProperties")).as(file + " " + name
          + ": an open object with declared members states additionalProperties true, one without states none").isTrue();
    } else if (schema.path("type").toString().contains("object") && schema.has("properties")) {
      assertThat(schema.path("additionalProperties").asBoolean(true)).as(file + " " + name + " is closed").isFalse();
      closed++;
    }
    for (Map.Entry<String, JsonNode> property : schema.path("properties").properties()) {
      closed += walk(property.getValue(), file, property.getKey(), open);
    }
    if (schema.has("items")) closed += walk(schema.get("items"), file, name + "[]", open);
    for (JsonNode variant : schema.path("oneOf")) closed += walk(variant, file, name, open);
    return closed;
  }

  @Test
  void anUnknownMemberIsKeptInsideAnOpenObjectAndRefusedAtEveryOtherObjectOfEveryRequest() throws IOException {
    int keptProbes = 0;
    int refusedProbes = 0;
    for (String request : REQUESTS) {
      for (Map.Entry<String, JsonNode> named : bodies(request).entrySet()) {
        String example = named.getKey();
        JsonNode body = named.getValue();
        assertThat(schemas.violations(request, body)).as(example).isEmpty();
        for (Probe probe : probes(body, "", false)) {
          JsonNode probed = body.deepCopy();
          ((ObjectNode) probed.at(probe.pointer())).put(UNKNOWN, true);
          List<String> violations = schemas.violations(request, probed);
          if (probe.open()) {
            assertThat(violations).as(example + " " + probe.pointer() + " is open").isEmpty();
            keptProbes++;
          } else {
            assertThat(violations).as(example + " " + probe.pointer() + " is closed").isNotEmpty();
            refusedProbes++;
          }
        }
      }
    }
    assertThat(keptProbes).as("open locations probed").isGreaterThanOrEqualTo(11);
    assertThat(refusedProbes).as("closed locations probed").isGreaterThanOrEqualTo(298);
  }

  private record Probe(String pointer, boolean open) {}

  /** Every object of {@code node} with its JSON pointer, open when it is, or lies inside, a named open object. */
  private static List<Probe> probes(JsonNode node, String pointer, boolean insideOpen) {
    List<Probe> probes = new ArrayList<>();
    if (node.isObject()) {
      probes.add(new Probe(pointer, insideOpen));
      for (Map.Entry<String, JsonNode> member : node.properties()) {
        probes.addAll(probes(member.getValue(), pointer + "/" + member.getKey(), insideOpen || OPEN.contains(member.getKey())
            || member.getValue().isArray() && OPEN.contains(member.getKey() + "[]")));
      }
    } else if (node.isArray()) {
      for (int i = 0; i < node.size(); i++) {
        probes.addAll(probes(node.get(i), pointer + "/" + i, insideOpen));
      }
    }
    return probes;
  }

  /**
   * The request bodies probed for {@code request}, by name: its own examples, and for the Mission route each valid example of every
   * {@code MissionRow} variant, sent as the one row of a request.
   */
  private static Map<String, JsonNode> bodies(String request) throws IOException {
    Map<String, JsonNode> bodies = new java.util.LinkedHashMap<>();
    for (Path example : examples(request)) bodies.put(example.getFileName().toString(), ContractSchemas.yaml(example));
    if (request.equals("MissionRowsRequest")) {
      for (String type : org.speckitty.missionstatus.domain.model.MissionPosition.LEDGER_TYPES) {
        for (Path example : examples(type + "Row")) {
          ObjectNode body = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();
          body.putArray("rows").add(ContractSchemas.yaml(example));
          body.putObject("context").put("actor", "claude");
          bodies.put(example.getFileName().toString(), body);
        }
      }
      assertThat(bodies).as("every variant's example is probed").hasSizeGreaterThan(33);
    }
    return bodies;
  }

  private static List<Path> examples(String request) throws IOException {
    try (Stream<Path> files = Files.list(ContractSchemas.root().resolve("examples"))) {
      return files.filter(file -> file.getFileName().toString().startsWith(request + ".") && !file.getFileName().toString().contains(".invalid-"))
          .sorted().toList();
    }
  }
}
