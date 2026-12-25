package org.speckitty.commandcli.process;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import tools.jackson.databind.JsonNode;

@Tag("process")
class WriteProcessTest {
  private static final String MISSION = "01J6XW9KQT7M0YB3N4R5CQZ2EX";

  @TempDir Path repository;

  @Test
  void bootJarWritesALegalUnitWithoutRestrictedMethodWarnings() throws Exception {
    Path mission = repository.resolve("kitty-events").resolve(MISSION);
    Files.createDirectories(mission);
    Files.writeString(mission.resolve("status.events.jsonl"),
        "{\"actor\": \"java-jenny\", \"at\": \"2026-11-07T09:00:00+00:00\", \"definition\": {\"definition_ref\": \"kitty-specs/x/\", \"lifecycle_id\": \"research-inquiry\", \"revision\": \"1\"}, \"event_id\": \"00000000000000000000000001\", "
            + "\"evidence\": null, \"execution_mode\": \"direct_repo\", \"force\": false, \"from_lane\": null, \"mission_id\": \"" + MISSION + "\", "
            + "\"policy_metadata\": null, \"reason\": null, \"review_ref\": null, \"to_lane\": \"planned\", \"wp_id\": \"WP01\"}\n");
    try (ServiceProcess service = ServiceProcess.launch(repository)) {
      JsonNode endpoint = LauncherContractProcessTest.assertReady(service);
      String row = "{\"mission_id\":\"" + MISSION + "\",\"wp_id\":\"WP01\",\"from_lane\":\"planned\","
          + "\"to_lane\":\"claimed\",\"at\":\"2026-11-07T10:00:00+00:00\",\"actor\":\"java-jenny\",\"force\":false,"
          + "\"execution_mode\":\"direct_repo\",\"reason\":null,\"review_ref\":null,\"evidence\":null,\"policy_metadata\":null,\"definition\":{\"lifecycle_id\":\"research-inquiry\",\"definition_ref\":\"kitty-specs/x/\",\"revision\":\"1\"}}";
      String context = "{\"actor\":\"java-jenny\"}";
      String body = "{\"wpId\":\"WP01\",\"rows\":[" + row + "],\"context\":" + context + "}";
      int port = endpoint.get("port").asInt();
      RawClient.Reply reply = RawClient.request(port,
          "POST /api/v1/missions/" + MISSION + "/work-package-transitions HTTP/1.1", body,
          "Host: 127.0.0.1:" + port, "Authorization: Bearer " + endpoint.get("token").asString(),
          "Spec-Kitty-Write-Protocol: 1", "Content-Type: application/json");
      assertThat(reply.status()).as(reply.text()).isEqualTo(201);
      assertThat(service.log()).doesNotContainIgnoringCase("restricted method");
      assertThat(ServiceProcess.shutdown(endpoint).status()).isEqualTo(202);
      assertThat(service.awaitExit(Duration.ofSeconds(10))).isTrue();
    }
  }

  /**
   * #354: a stop that lands during a stalled write ends the process within the stop budget and leaves the ledger consistent. The
   * acknowledged row is present and complete, no partial row exists, and a second instance on the same root and state directory takes the
   * service and ledger locks and appends after it.
   */
  @Test
  void aStopDuringAStalledWriteKeepsTheLedgerConsistentForTheNextInstance() throws Exception {
    Path mission = repository.resolve("kitty-events").resolve(MISSION);
    Files.createDirectories(mission);
    Path log = mission.resolve("status.events.jsonl");
    Files.writeString(log, genesis("WP01", "00000000000000000000000001") + genesis("WP02", "00000000000000000000000002"));
    String[] firstId = new String[1];

    try (ServiceProcess first = ServiceProcess.launch(repository)) {
      JsonNode endpoint = LauncherContractProcessTest.assertReady(first);
      int port = endpoint.get("port").asInt();
      RawClient.Reply acknowledged = claim(endpoint, "WP01");
      assertThat(acknowledged.status()).as(acknowledged.text()).isEqualTo(201);
      firstId[0] = mintedId(acknowledged);

      // a write to the same Mission that declares 100 bytes, sends 5 and stalls with the connection open
      try (Socket stalled = new Socket("127.0.0.1", port)) {
        String head =
            "POST /api/v1/missions/" + MISSION + "/work-package-transitions HTTP/1.1\r\nHost: 127.0.0.1:" + port
                + "\r\nAuthorization: Bearer " + endpoint.get("token").asString()
                + "\r\nSpec-Kitty-Write-Protocol: 1\r\nContent-Type: application/json\r\nContent-Length: 100\r\n\r\n{\"wp";
        stalled.getOutputStream().write(head.getBytes(StandardCharsets.UTF_8));
        stalled.getOutputStream().flush();
        Thread.sleep(300);
        assertThat(ServiceProcess.shutdown(endpoint).status()).isEqualTo(202);
        assertThat(first.awaitExit(Duration.ofSeconds(10))).as("NFR-003 with a stalled write; log:\n" + first.log()).isTrue();
      }
    }

    List<String> afterStop = completeRows(log);
    assertThat(afterStop).as("the seed rows and the acknowledged row, nothing partial").hasSize(3);
    assertThat(afterStop.get(2)).contains(firstId[0]);

    String[] nextId = new String[1];
    try (ServiceProcess second = ServiceProcess.launch(repository)) {
      JsonNode endpoint = LauncherContractProcessTest.assertReady(second);
      RawClient.Reply next = claim(endpoint, "WP02");
      assertThat(next.status()).as(next.text()).isEqualTo(201);
      nextId[0] = mintedId(next);
      assertThat(ServiceProcess.shutdown(endpoint).status()).isEqualTo(202);
      assertThat(second.awaitExit(Duration.ofSeconds(10))).isTrue();
    }
    List<String> afterReopen = completeRows(log);
    assertThat(afterReopen).hasSize(4);
    assertThat(afterReopen.subList(0, 3)).isEqualTo(afterStop);
    assertThat(afterReopen.get(3)).contains(nextId[0]);
    assertThat(nextId[0]).as("the next instance mints after the ledger's last id").isGreaterThan(firstId[0]);
  }

  private static String mintedId(RawClient.Reply reply) {
    return tools.jackson.databind.json.JsonMapper.builder().build().readTree(reply.body()).get("eventIds").get(0).asString();
  }

  private static String genesis(String wp, String eventId) {
    return "{\"actor\": \"java-jenny\", \"at\": \"2026-11-07T09:00:00+00:00\", \"definition\": {\"definition_ref\": \"kitty-specs/x/\", \"lifecycle_id\": \"research-inquiry\", \"revision\": \"1\"}, \"event_id\": \"" + eventId + "\", "
        + "\"evidence\": null, \"execution_mode\": \"direct_repo\", \"force\": false, \"from_lane\": null, \"mission_id\": \"" + MISSION + "\", "
        + "\"policy_metadata\": null, \"reason\": null, \"review_ref\": null, \"to_lane\": \"planned\", \"wp_id\": \"" + wp + "\"}\n";
  }

  /** A claim of {@code wp}; the service mints its id (#418), which the acknowledgement names. */
  private static RawClient.Reply claim(JsonNode endpoint, String wp) {
    String row = "{\"mission_id\":\"" + MISSION + "\",\"wp_id\":\"" + wp + "\",\"from_lane\":\"planned\","
        + "\"to_lane\":\"claimed\",\"at\":\"2026-11-07T10:00:00+00:00\",\"actor\":\"java-jenny\",\"force\":false,"
        + "\"execution_mode\":\"direct_repo\",\"reason\":null,\"review_ref\":null,\"evidence\":null,\"policy_metadata\":null,\"definition\":{\"lifecycle_id\":\"research-inquiry\",\"definition_ref\":\"kitty-specs/x/\",\"revision\":\"1\"}}";
    String context = "{\"actor\":\"java-jenny\"}";
    String body = "{\"wpId\":\"" + wp + "\",\"rows\":[" + row + "],\"context\":" + context + "}";
    int port = endpoint.get("port").asInt();
    return RawClient.request(port, "POST /api/v1/missions/" + MISSION + "/work-package-transitions HTTP/1.1", body,
        "Host: 127.0.0.1:" + port, "Authorization: Bearer " + endpoint.get("token").asString(),
        "Spec-Kitty-Write-Protocol: 1", "Content-Type: application/json");
  }

  /** The log's rows, after checking it ends on a row boundary and every row is one complete JSON object. */
  private static List<String> completeRows(Path log) throws Exception {
    byte[] bytes = Files.readAllBytes(log);
    assertThat(bytes).isNotEmpty();
    assertThat(bytes[bytes.length - 1]).as("the log ends on a complete row").isEqualTo((byte) '\n');
    assertThat(log.resolveSibling("status.events.jsonl.torn")).as("nothing was quarantined").doesNotExist();
    List<String> rows = new String(bytes, StandardCharsets.UTF_8).lines().toList();
    tools.jackson.databind.json.JsonMapper json = tools.jackson.databind.json.JsonMapper.builder().build();
    for (String row : rows) {
      assertThat(json.readTree(row).isObject()).as(row).isTrue();
    }
    return rows;
  }
}
