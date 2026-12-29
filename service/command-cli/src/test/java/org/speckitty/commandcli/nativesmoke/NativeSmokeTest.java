package org.speckitty.commandcli.nativesmoke;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import org.speckitty.commandcli.adapter.in.http.operations.ContractSchemas;
import org.speckitty.commandcli.process.LauncherContractProcessTest;
import org.speckitty.commandcli.process.ServiceProcess;
import tools.jackson.databind.JsonNode;

/** Launcher, response latency and a real FFM-locked Mission write against the built native binary. */
@Tag("native-binary")
class NativeSmokeTest {
  private static final String MISSION = "01J6XW9KQT7M0YB3N4R5CQZ2EX";
  /** The seeded stored line (#436, FR-006): WP01 moved from no state to planned. */
  private static final String PRIOR = "{\"event_id\":\"00000000000000000000000001\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{\"actor\":\"a\",\"at\":\"2026-11-07T09:00:00+00:00\","
      + "\"definition\":{\"definition_ref\":\"kitty-specs/x/\",\"lifecycle_id\":\"research-inquiry\",\"revision\":\"1\"},\"force\":false,"
      + "\"from_lane\":null,\"kind\":\"transition\",\"mission_id\":\"" + MISSION + "\",\"to_lane\":\"planned\",\"wp_id\":\"WP01\"}}\n";
  /** The line the image must write for the claim below: the JCS form (RFC 8785) of the stored row, its key beside it. */
  private static final String CLAIM = "{\"event_id\":\"%s\",\"idempotency_key\":\"native-1\",\"row\":{\"actor\":\"a\","
      + "\"at\":\"2026-11-07T10:00:00+00:00\",\"definition\":{\"definition_ref\":\"kitty-specs/x/\",\"lifecycle_id\":\"research-inquiry\","
      + "\"revision\":\"1\"},\"force\":false,\"from_lane\":\"planned\",\"kind\":\"transition\",\"mission_id\":\"" + MISSION + "\","
      + "\"policy_metadata\":{\"lane_head\":\"caf\u00e9\",\"n\":1},\"to_lane\":\"claimed\",\"wp_id\":\"WP01\"},\"sent_at\":\"2026-12-26T10:00:01+00:00\"}\n";

  @TempDir Path repository;

  @Test
  void theNativeBinaryHonoursTheLauncherContractAndPerformsALockedWrite() throws Exception {
    assertThat(System.getProperty("nativeBinary")).as("run through nativeSmoke -PnativeBinary=<path>").isNotBlank();
    Path mission = repository.resolve("kitty-events").resolve(MISSION);
    Files.createDirectories(mission);
    Path eventLog = mission.resolve("status.events.jsonl");
    Files.writeString(eventLog, PRIOR);

    long started = System.nanoTime();
    try (ServiceProcess service = ServiceProcess.launch(repository)) {
      JsonNode endpoint = LauncherContractProcessTest.assertReady(service);
      Duration toReady = Duration.ofNanos(System.nanoTime() - started);
      assertThat(toReady).as("the native binary is ready within 2 s").isLessThan(Duration.ofSeconds(2));
      assertHandshakeAndHealthLatency(endpoint);

      int port = endpoint.get("port").asInt();
      String row = "{\"mission_id\":\"" + MISSION + "\",\"wp_id\":\"WP01\",\"kind\":\"transition\",\"from_lane\":\"planned\","
          + "\"to_lane\":\"claimed\",\"at\":\"2026-11-07T10:00:00+00:00\",\"actor\":\"a\",\"force\":false,"
          + "\"policy_metadata\":{\"n\":1.0,\"lane_head\":\"caf\u00e9\"},"
          + "\"definition\":{\"lifecycle_id\":\"research-inquiry\",\"definition_ref\":\"kitty-specs/x/\",\"revision\":\"1\"}}";
      String body = "{\"transition\":" + row + "}";
      // the schema validator inside the image refuses a member the closed form does not declare (FR-001, T019)
      RawClient.Reply refused = RawClient.request(port,
          "POST /api/v1/missions/" + MISSION + "/work-package-transitions HTTP/1.1", body.replace("\"force\":false", "\"force\":false,\"agent\":\"a\""),
          "Host: 127.0.0.1:" + port, "Authorization: Bearer " + endpoint.get("token").asString(),
          "Spec-Kitty-Write-Protocol: 2", "Content-Type: application/json", "Sent-At: 2026-12-26T10:00:01+00:00");
      assertThat(refused.status()).as(refused.text()).isEqualTo(400);
      RawClient.Reply write = RawClient.request(port,
          "POST /api/v1/missions/" + MISSION + "/work-package-transitions HTTP/1.1", body,
          "Host: 127.0.0.1:" + port, "Authorization: Bearer " + endpoint.get("token").asString(),
          "Spec-Kitty-Write-Protocol: 2", "Content-Type: application/json", "Sent-At: 2026-12-26T10:00:01+00:00", "Idempotency-Key: native-1");
      assertThat(write.status()).as(write.text()).isEqualTo(201);
      assertThat(ContractSchemas.violations("DurabilityAck", write.body())).isEmpty();
      // the service minted the row's id (a SecureRandom in the native image) and stored the key (#418)
      String minted = tools.jackson.databind.json.JsonMapper.builder().build().readTree(write.body()).get("eventIds").get(0).asString();
      assertThat(Files.readString(eventLog)).isEqualTo(PRIOR + CLAIM.formatted(minted));
      assertThat(mission.resolve("status.events.jsonl.lock")).as("the ledger lock beside the ledger (#404, #418)").exists();

      assertThat(ServiceProcess.shutdown(endpoint).status()).isEqualTo(202);
      assertThat(service.awaitExit(Duration.ofSeconds(10))).isTrue();
      assertThat(service.process.exitValue()).isZero();
      assertThat(service.endpointFile()).doesNotExist();
      assertThat(service.log()).doesNotContain(endpoint.get("token").asString());
    }
  }

  /**
   * The launcher's file safety, single instance and binding in the built binary (contracts/service-launch/LAUNCHER.md; the launcher's unit
   * tests run in this module's native test image too, #434): the state directory the binary creates is owner-only (0700, or an ACL
   * granting its owner alone on Windows) and so is its endpoint file (0600); a second start on the held state directory exits 0 and leaves
   * the endpoint file alone; a start with another root on the bound state directory exits 3 with {@code STATE_DIR_ROOT_MISMATCH}.
   */
  @Test
  void theNativeBinaryKeepsItsFilesOwnerOnlyAndRefusesASecondInstanceAndAnotherRoot() throws Exception {
    assertThat(System.getProperty("nativeBinary")).as("run through nativeSmoke -PnativeBinary=<path>").isNotBlank();
    Path state = ServiceProcess.stateDirectory(repository);
    Path other = Files.createDirectory(repository.resolve("other-root"));
    List<String> serve = new ArrayList<>(ServiceProcess.argvPrefix());
    serve.add("serve");
    serve.addAll(ServiceProcess.serveFlags(repository));
    // the state directory is absent: the binary creates it, owner-only
    try (ServiceProcess service = ServiceProcess.start(repository, serve)) {
      JsonNode endpoint = LauncherContractProcessTest.assertReady(service);
      OwnerOnlyAssert.directory(state);
      OwnerOnlyAssert.file(service.endpointFile());
      String published = Files.readString(service.endpointFile());

      try (ServiceProcess second = ServiceProcess.launch(repository)) {
        assertThat(second.awaitExit(Duration.ofSeconds(15))).as("a second instance on the held state directory").isTrue();
        assertThat(second.process.exitValue()).isZero();
      }
      assertThat(Files.readString(service.endpointFile())).as("the running instance's endpoint file is untouched").isEqualTo(published);

      List<String> otherRoot = new ArrayList<>(ServiceProcess.argvPrefix());
      otherRoot.addAll(List.of("serve", "--root", other.toAbsolutePath().toString(), "--state-dir", state.toAbsolutePath().toString(),
          "--storage-dir", ServiceProcess.storageDirectory(repository).toAbsolutePath().toString()));
      try (ServiceProcess mismatch = ServiceProcess.start(repository, otherRoot)) {
        assertThat(mismatch.awaitExit(Duration.ofSeconds(15))).as("another root on the bound state directory").isTrue();
        assertThat(mismatch.process.exitValue()).isEqualTo(3);
      }
      assertThat(service.log()).contains("STATE_DIR_ROOT_MISMATCH");
      assertThat(Files.readString(service.endpointFile())).isEqualTo(published);

      assertThat(ServiceProcess.shutdown(endpoint).status()).isEqualTo(202);
      assertThat(service.awaitExit(Duration.ofSeconds(10))).isTrue();
      assertThat(service.process.exitValue()).isZero();
    }
  }

  private static void assertHandshakeAndHealthLatency(JsonNode endpoint) {
    List<Long> nanos = new ArrayList<>();
    for (int i = 0; i < 50; i++) {
      for (String path : List.of("/api/v1/handshake", "/api/v1/health")) {
        long started = System.nanoTime();
        RawClient.Reply reply = ServiceProcess.get(endpoint, path);
        nanos.add(System.nanoTime() - started);
        assertThat(reply.status()).isEqualTo(200);
      }
    }
    Collections.sort(nanos);
    Duration p95 = Duration.ofNanos(nanos.get((int) Math.ceil(nanos.size() * 0.95) - 1));
    assertThat(p95).as("handshake and health p95").isLessThanOrEqualTo(Duration.ofMillis(50));
  }
}
