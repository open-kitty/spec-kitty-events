package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import org.speckitty.commandcli.adapter.out.filesystem.RepositoryIdentity;
import org.speckitty.commandcli.application.lifecycle.ServiceLifecycle;
import org.speckitty.commandcli.application.repair.StatusLogRepairService;
import org.speckitty.commandcli.application.write.WriteOutcome;
import org.speckitty.commandcli.application.write.WriteService;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The seven operations of contracts/mission-write on a running service (spec FR-008 to FR-011, FR-015, SC-003): the handshake and the
 * health answer what the service is, a well-formed write to an unknown Mission is refused with nothing written, a malformed write is
 * REQUEST_MALFORMED, and every body validates against the contract's schemas.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OperationsTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String MISSION = "01J6XW9KQT7M0YB3N4R5CQZ2EX";

  private WriteRig server;

  @BeforeAll
  void start() throws Exception {
    server = WriteRig.start();
    server.removeMission();
  }

  @AfterAll
  void stop() throws Exception {
    server.close();
  }

  private RawClient.Reply get(String path) {
    return server.request("GET " + path + " HTTP/1.1", "", server.host(), server.bearer());
  }

  private RawClient.Reply post(String path, String body) {
    return server.request("POST " + path + " HTTP/1.1", body, server.host(), server.bearer(), "Spec-Kitty-Write-Protocol: 1", "Content-Type: application/json");
  }

  @Test
  void theHandshakeNamesTheProtocolTheInstanceAndTheRepository() throws Exception {
    RawClient.Reply reply = get("/api/v1/handshake");

    assertThat(reply.status()).isEqualTo(200);
    assertThat(ContractSchemas.violations("Handshake", reply.body())).isEmpty();
    JsonNode handshake = JSON.readTree(reply.body());
    assertThat(handshake.get("protocolVersions").get(0).asInt()).isEqualTo(1);
    assertThat(handshake.get("protocolVersions").size()).isEqualTo(1);
    assertThat(handshake.get("instanceId").asString()).isEqualTo(server.runtime.instance().value());
    assertThat(handshake.get("repositoryId").asString()).isEqualTo(RepositoryIdentity.of(server.repository).value());
    assertThat(handshake.get("serviceVersion").asString()).isEqualTo("0.0.0-dev");
    assertThat(reply.text()).doesNotContain(server.token.reveal());
  }

  @Test
  void theHealthIsReadyWithTheSameInstance() {
    RawClient.Reply reply = get("/api/v1/health");

    assertThat(reply.status()).isEqualTo(200);
    assertThat(ContractSchemas.violations("Health", reply.body())).isEmpty();
    JsonNode health = JSON.readTree(reply.body());
    assertThat(health.get("status").asString()).isEqualTo("ready");
    assertThat(health.get("instanceId").asString()).isEqualTo(server.runtime.instance().value());
  }

  /** Every request example of the contract, at the path its operation serves. */
  static Stream<Arguments> validWrites() {
    Path examples = ContractSchemas.root().resolve("examples");
    String base = "/api/v1/missions/" + MISSION;
    return Stream.of(
        Arguments.of("TransitionUnit.claim", base + "/work-package-transitions", examples.resolve("TransitionUnit.claim.yaml")),
        Arguments.of("TransitionUnit.claim-wp-window", base + "/work-package-transitions", examples.resolve("TransitionUnit.claim-wp-window.yaml")),
        Arguments.of("TransitionBatch.two-units", base + "/work-package-transitions/batch", examples.resolve("TransitionBatch.two-units.yaml")),
        Arguments.of("AnnotationRequest.note", base + "/inner-state-annotations", examples.resolve("AnnotationRequest.note.yaml")),
        Arguments.of("TransitionUnit.referenced-first-row", base + "/work-package-transitions",
            examples.resolve("TransitionUnit.referenced-first-row.yaml")),
        Arguments.of("OperationalFactRequest.landing", base + "/operational-facts", examples.resolve("OperationalFactRequest.landing.yaml")),
        Arguments.of("OperationalFactRequest.progression-outcome", base + "/operational-facts",
            examples.resolve("OperationalFactRequest.progression-outcome.yaml")));
  }

  /** The example's value, with each row's mission_id set to the Mission of the path. */
  static String body(Path example) {
    return body(example, MISSION);
  }

  static String body(Path example, String mission) {
    JsonNode value = ContractSchemas.yaml(example);
    JsonNode inner = value.has("value") ? value.get("value") : value;
    String text = JSON.writeValueAsString(inner);
    return text.replaceAll("\"mission_id\":\"[0-9A-HJKMNP-TV-Z]{26}\"", "\"mission_id\":\"" + mission + "\"");
  }

  /**
   * #418: a write to a Mission with no ledger is its first write. Each contract example, sent to a Mission of its own that has no ledger, is
   * well-formed: the record decides, so it is written (the Mission's ledger is created) or refused as the record's continuity says (a row
   * leaving a state the empty record does not hold), and a refused first write creates nothing.
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("validWrites")
  void aWellFormedFirstWriteOfEachExampleIsWrittenOrRefusedByTheRecordAndARefusalCreatesNothing(String name, String path, Path example) {
    int index = validWrites().map(arguments -> (String) arguments.get()[0]).toList().indexOf(name);
    String mission = "01J6XW9KQT7M0YB3N4R5CQZ3" + String.format("%02d", index);
    List<String> before = server.tree();

    RawClient.Reply reply = post(path.replace(MISSION, mission), body(example, mission));

    assertThat(reply.status()).as(reply.text()).isIn(201, 409);
    if (reply.status() == 201) {
      assertThat(ContractSchemas.violations(path.endsWith("/batch") ? "BatchDurabilityAck" : "DurabilityAck", reply.body())).isEmpty();
      assertThat(server.storage.resolve(mission).resolve("status.events.jsonl")).exists();
    } else {
      assertThat(ContractSchemas.violations("WriteRefusal", reply.body())).isEmpty();
      assertThat(JSON.readTree(reply.body()).get("code").asString()).isEqualTo("TRANSITION_REJECTED");
      assertThat(server.tree()).as("nothing created").isEqualTo(before);
      assertThat(server.storage.resolve(mission)).doesNotExist();
    }
    assertThat(reply.text()).doesNotContain(server.token.reveal()).doesNotContain(server.repository.toString());
  }

  static Stream<Arguments> malformedWrites() {
    String base = "/api/v1/missions/" + MISSION;
    String context = "{\"actor\":\"claude\"}";
    String row = "{\"mission_id\":\"" + MISSION + "\",\"wp_id\":\"WP01\",\"from_lane\":\"planned\",\"to_lane\":\"claimed\","
        + "\"at\":\"2026-10-27T18:00:00+00:00\",\"actor\":\"claude\",\"force\":false,\"execution_mode\":\"direct_repo\","
        + "\"reason\":null,\"review_ref\":null,\"evidence\":null,\"policy_metadata\":null,\"definition\":{\"lifecycle_id\":\"research-inquiry\",\"definition_ref\":\"kitty-specs/x/\",\"revision\":\"1\"}}";
    String unit = "{\"wpId\":\"WP01\",\"rows\":[" + row + "],\"context\":" + context + "}";
    List<Arguments> cases = new ArrayList<>();
    String transitions = base + "/work-package-transitions";
    cases.add(Arguments.of("empty body", transitions, "", null));
    cases.add(Arguments.of("not JSON", transitions, "{", null));
    cases.add(Arguments.of("an array", transitions, "[]", null));
    cases.add(Arguments.of("trailing content", transitions, unit + " {}", null));
    cases.add(Arguments.of("duplicate member", transitions, "{\"wpId\":\"WP01\",\"wpId\":\"WP02\",\"rows\":[" + row + "],\"context\":" + context + "}", null));
    cases.add(Arguments.of("unknown member", transitions, unit.replace("{\"wpId\"", "{\"extra\":1,\"wpId\""), null));
    cases.add(Arguments.of("no rows", transitions, unit.replace("[" + row + "]", "[]"), null));
    cases.add(Arguments.of("bad wpId", transitions, unit.replace("\"wpId\":\"WP01\"", "\"wpId\":\"wp1\""), null));
    cases.add(Arguments.of("row of another WP", transitions, unit.replace("\"wp_id\":\"WP01\"", "\"wp_id\":\"WP02\""), null));
    cases.add(Arguments.of("row of another Mission", transitions, unit.replace(MISSION, "01J6XW9KQT7M0YB3N4R5CQZ2EZ"), null));
    cases.add(Arguments.of("row without mission_id", transitions, unit.replace("\"mission_id\":\"" + MISSION + "\",", ""), null));
    cases.add(Arguments.of("row with a null mission_id", transitions, unit.replace("\"mission_id\":\"" + MISSION + "\"", "\"mission_id\":null"), null));
    // #418: the service mints the id and stores the key; a row carrying either is malformed
    cases.add(Arguments.of("row with an event_id", transitions, unit.replace("{\"mission_id\"", "{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2EY\",\"mission_id\""), null));
    cases.add(Arguments.of("row with an idempotency_key", transitions, unit.replace("{\"mission_id\"", "{\"idempotency_key\":\"k\",\"mission_id\""), null));
    // #418: the context is the actor only; the #404 missionDirectory and every retired member (checkout, writeSurface, destinationRef)
    // is unknown, so a body carrying one is malformed
    String closing = "\"actor\":\"claude\"}";
    cases.add(Arguments.of("former missionDirectory", transitions, unit.replace(closing, "\"actor\":\"claude\",\"missionDirectory\":\"kitty-specs/m\"}"), null));
    cases.add(Arguments.of("absolute directory", transitions, unit.replace(closing, "\"actor\":\"claude\",\"missionDirectory\":\"/home/me\"}"), null));
    cases.add(Arguments.of("dot-dot directory", transitions, unit.replace(closing, "\"actor\":\"claude\",\"missionDirectory\":\"../outside\"}"), null));
    cases.add(Arguments.of("retired checkout", transitions, unit.replace(closing, "\"actor\":\"claude\",\"checkout\":\".\"}"), null));
    cases.add(Arguments.of("retired write surface", transitions, unit.replace(closing, "\"actor\":\"claude\",\"writeSurface\":\"checkout_append\"}"), null));
    cases.add(Arguments.of("retired coordination ref commit", transitions,
        unit.replace(closing, "\"actor\":\"claude\",\"writeSurface\":\"coordination_ref_commit\",\"destinationRef\":\"kitty/mission-m\"}"), null));
    cases.add(Arguments.of("retired destinationRef", transitions, unit.replace(closing, "\"actor\":\"claude\",\"destinationRef\":null}"), null));
    cases.add(Arguments.of("empty actor", transitions, unit.replace("\"actor\":\"claude\"}", "\"actor\":\"\"}"), null));
    cases.add(Arguments.of("missing context member", transitions, unit.replace("{\"actor\":\"claude\"}", "{}"), null));
    cases.add(Arguments.of("ill-formed missionId", "/api/v1/missions/not-a-ulid/work-package-transitions", unit, null));
    cases.add(Arguments.of("lower-case missionId", "/api/v1/missions/" + MISSION.toLowerCase(java.util.Locale.ROOT) + "/work-package-transitions",
        unit.replace(MISSION, MISSION.toLowerCase(java.util.Locale.ROOT)), null));
    String batch = base + "/work-package-transitions/batch";
    cases.add(Arguments.of("empty batch", batch, "{\"units\":[]}", null));
    cases.add(Arguments.of("65 units", batch, "{\"units\":[" + String.join(",", java.util.Collections.nCopies(65, unit)) + "]}", null));
    cases.add(Arguments.of("batch unit of another Mission", batch, "{\"units\":[" + unit + "," + unit.replace(MISSION, "01J6XW9KQT7M0YB3N4R5CQZ2EZ") + "]}", "#/units/1"));
    cases.add(Arguments.of("bad second unit", batch, "{\"units\":[" + unit + "," + unit.replace("\"wpId\":\"WP01\"", "\"wpId\":\"x\"") + "]}", "#/units/1"));
    String annotations = base + "/inner-state-annotations";
    cases.add(Arguments.of("annotation without row", annotations, "{\"wpId\":\"WP01\",\"context\":" + context + "}", null));
    cases.add(Arguments.of("annotation of another WP", annotations, "{\"wpId\":\"WP01\",\"row\":" + row.replace("WP01", "WP03") + ",\"context\":" + context + "}", null));
    return cases.stream();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("malformedWrites")
  void aMalformedWriteIsRefusedBeforeTheGateAndEchoesNothing(String name, String path, String body, String instance) {
    List<String> before = server.tree();

    RawClient.Reply reply = post(path, body);

    assertThat(reply.status()).as(reply.text()).isEqualTo(400);
    assertThat(ContractSchemas.violations("WriteRefusal", reply.body())).isEmpty();
    JsonNode refusal = JSON.readTree(reply.body());
    assertThat(refusal.get("code").asString()).isEqualTo("REQUEST_MALFORMED");
    if (instance == null) {
      assertThat(refusal.has("instance")).isFalse();
    } else {
      assertThat(refusal.get("instance").asString()).isEqualTo(instance);
    }
    assertThat(server.tree()).isEqualTo(before);
    assertThat(reply.body()).doesNotContain("/home/me").doesNotContain("outside").doesNotContain("kitty/mission-m");
  }

  @Test
  void theContractsRepairExampleToAnUnknownMissionWritesNothing() {
    String body = body(ContractSchemas.root().resolve("examples/StatusLogRepairRequest.yaml"));
    List<String> before = server.tree();

    RawClient.Reply reply = post("/api/v1/missions/" + MISSION + "/status-log-repairs", body);

    assertThat(reply.status()).as(reply.text()).isEqualTo(404);
    assertThat(ContractSchemas.violations("WriteRefusal", reply.body())).isEmpty();
    assertThat(JSON.readTree(reply.body()).get("code").asString()).isEqualTo("MISSION_NOT_FOUND");
    assertThat(server.tree()).as("nothing written").isEqualTo(before);
    assertThat(reply.text()).doesNotContain(server.token.reveal()).doesNotContain(server.repository.toString());
  }

  @Test
  void aMalformedRepairIsRefusedBeforeTheGateAndEchoesNothing() {
    String path = "/api/v1/missions/" + MISSION + "/status-log-repairs";
    String context = WriteRig.context();
    for (String body : List.of("", "{", "[]", "{}", "{\"context\":" + context + ",\"extra\":1}", "{\"context\":" + context.replace("}", ",\"missionDirectory\":\"../outside\"}") + "}")) {
      RawClient.Reply reply = post(path, body);

      assertThat(reply.status()).as(body).isEqualTo(400);
      assertThat(ContractSchemas.violations("WriteRefusal", reply.body())).isEmpty();
      assertThat(JSON.readTree(reply.body()).get("code").asString()).isEqualTo("REQUEST_MALFORMED");
      assertThat(reply.text()).doesNotContain("outside").doesNotContain("extra");
    }
    assertThat(post("/api/v1/missions/not-a-ulid/status-log-repairs", WriteRig.repairRequest(context)).status()).isEqualTo(400);
  }

  @Test
  void anUnexpectedFailureOnTheRepairPathStillAnswersAContractRefusalWithAFixedDetail() throws Exception {
    StatusLogRepairService repairs = mock(StatusLogRepairService.class);
    when(repairs.repair(any(), any(), any())).thenThrow(new IllegalStateException("secret-row-value /tmp/path"));
    StatusLogRepairController controller = new StatusLogRepairController(new ServiceLifecycle(Clock.systemUTC(), () -> { }), repairs,
        new WriteBodies(), JSON);

    ResponseEntity<byte[]> response = controller.repairStatusLog(MISSION, WriteRig.repairRequest(WriteRig.context()).getBytes());

    assertThat(response.getStatusCode().value()).isEqualTo(500);
    assertThat(JSON.readTree(response.getBody()).get("code").asString()).isEqualTo("STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED");
    assertThat(new String(response.getBody())).doesNotContain("secret").doesNotContain("/tmp");
    assertThat(ContractSchemas.violations("WriteRefusal", new String(response.getBody()))).isEmpty();
  }

  @Test
  void theRefusalCodesUsedAreContractCodesWithTheirStatus() {
    List<String> codes = ContractSchemas.constants("WriteRefusalCode");
    for (org.speckitty.commandcli.domain.service.RefusalCode code : org.speckitty.commandcli.domain.service.RefusalCode.values()) {
      assertThat(codes).contains(code.name());
      String body = "{\"code\":\"" + code.name() + "\",\"status\":" + code.status() + ",\"title\":\"" + code.title() + "\"}";
      assertThat(ContractSchemas.violations("WriteRefusal", body)).as(code.name()).isEmpty();
      String wrongStatus = "{\"code\":\"" + code.name() + "\",\"status\":" + (code.status() == 500 ? 501 : 500) + ",\"title\":\"x\"}";
      assertThat(ContractSchemas.violations("WriteRefusal", wrongStatus)).as(code.name() + " with another status").isNotEmpty();
    }
  }

  @Test
  void aBusyWriteCarriesRetryAfterOneSecond() {
    WriteService writes = mock(WriteService.class);
    when(writes.write(any())).thenReturn(new WriteOutcome.Refused(
        RefusalCode.SERVICE_BUSY, null, "Another write is still in progress.", null));
    WriteController controller = new WriteController(new ServiceLifecycle(Clock.systemUTC(), () -> { }), writes,
        new WriteBodies(), JSON);

    ResponseEntity<byte[]> response = controller.recordWorkPackageTransition(
        MISSION, null, WriteRig.sent(WriteRig.unit(WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2EY"))).getBytes());

    assertThat(response.getStatusCode().value()).isEqualTo(503);
    assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  @Test
  void anUnexpectedFailureOnTheWritePathStillAnswersAContractRefusalWithAFixedDetail() throws Exception {
    WriteService writes = mock(WriteService.class);
    when(writes.write(any())).thenThrow(new IllegalStateException("secret-row-value /tmp/path"));
    WriteController controller = new WriteController(new ServiceLifecycle(Clock.systemUTC(), () -> { }), writes,
        new WriteBodies(), JSON);

    ResponseEntity<byte[]> response = controller.recordWorkPackageTransition(
        MISSION, null, WriteRig.sent(WriteRig.unit(WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2EY"))).getBytes());

    assertThat(response.getStatusCode().value()).isEqualTo(500);
    assertThat(JSON.readTree(response.getBody()).get("code").asString()).isEqualTo("STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED");
    assertThat(new String(response.getBody())).doesNotContain("secret").doesNotContain("/tmp");
    assertThat(ContractSchemas.violations("WriteRefusal", new String(response.getBody()))).isEmpty();
  }

  @Test
  void theContractExamplesAreWhereTheTestsReadThem() {
    assertThat(Files.isDirectory(ContractSchemas.root().resolve("examples"))).isTrue();
  }
}
