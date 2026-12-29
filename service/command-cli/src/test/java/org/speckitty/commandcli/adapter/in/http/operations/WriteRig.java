package org.speckitty.commandcli.adapter.in.http.operations;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.speckitty.commandcli.adapter.in.http.edge.OwnPortSource;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import org.speckitty.launcher.filesystem.RepositoryIdentity;
import org.speckitty.launcher.filesystem.ServiceLock;
import org.speckitty.launcher.filesystem.StateDirectory;
import org.speckitty.launcher.lifecycle.ServiceLifecycle;
import org.speckitty.commandcli.config.CommandCliApplication;
import org.speckitty.launcher.process.ServeOptions;
import org.speckitty.commandcli.config.ServeRuntime;
import org.speckitty.launcher.domain.InstanceId;
import org.speckitty.launcher.domain.ServiceToken;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * A real temporary root and the production HTTP application started on it, with its state directory outside the root and its storage
 * directory the tests' {@code <root>/kitty-events} (spec-kitty-events#418; the service has no default, #465). The rig's Mission's ledger is seeded with one row.
 */
final class WriteRig implements AutoCloseable {
  static final String MISSION = "01J6XW9KQT7M0YB3N4R5CQZ2EX";
  static final String PRIOR_ID = "00000000000000000000000001";

  final Path repository;
  final Path storage;
  final Path stateParent;
  final ServeRuntime runtime;
  final ServiceToken token;
  Path missionDirectory;
  private String missionId = MISSION;
  private final ServiceLock serviceLock;
  private final ConfigurableApplicationContext context;

  private WriteRig(Duration budget, java.util.function.Consumer<org.springframework.context.support.GenericApplicationContext> customizer)
      throws Exception {
    repository = Files.createTempDirectory("command-cli-write-repository").toRealPath();
    stateParent = Files.createTempDirectory("command-cli-write-state");
    storage = Files.createDirectory(repository.resolve("kitty-events"));
    missionDirectory = storage.resolve(MISSION);
    Files.createDirectories(missionDirectory);
    Files.writeString(missionDirectory.resolve("status.events.jsonl"), priorPlannedLine());
    StateDirectory directory = StateDirectory.prepare(stateParent.resolve("spec-kitty-write-service"));
    serviceLock = ServiceLock.tryAcquire(directory).orElseThrow();
    SecureRandom random = new SecureRandom();
    token = ServiceToken.mint(random);
    runtime = new ServeRuntime(
        new ServeOptions(repository, directory.path(), repository.resolve("kitty-events"), Duration.ofMinutes(5)), directory, serviceLock,
        InstanceId.mint(System.currentTimeMillis(), random), token, RepositoryIdentity.of(repository),
        "0.0.0-dev", ignored -> { });
    ServeRuntime.install(runtime);
    SpringApplicationBuilder application = new SpringApplicationBuilder(CommandCliApplication.class);
    application.initializers(registry -> {
      org.springframework.context.support.GenericApplicationContext generic =
          (org.springframework.context.support.GenericApplicationContext) registry;
      // A @Primary Duration wins over ServiceWiring's default, so a test can shorten the shared write budget.
      if (budget != null) generic.registerBean("writeBudget", Duration.class, () -> budget, definition -> definition.setPrimary(true));
      if (customizer != null) customizer.accept(generic);
    });
    context = application.run();
  }

  static WriteRig start() {
    return start(null);
  }

  /** A rig whose write and repair share the given budget instead of the production ten seconds. */
  static WriteRig start(Duration budget) {
    return start(budget, null);
  }

  /** As {@link #start(Duration)}, with a hook on the context before it refreshes (for example a bean post-processor around a port). */
  static WriteRig start(Duration budget, java.util.function.Consumer<org.springframework.context.support.GenericApplicationContext> customizer) {
    try {
      return new WriteRig(budget, customizer);
    } catch (Exception exception) {
      throw new IllegalStateException("Cannot start write test rig", exception);
    }
  }

  String host() {
    return "Host: 127.0.0.1:" + port();
  }

  String bearer() {
    return "Authorization: Bearer " + token.reveal();
  }

  RawClient.Reply request(String requestLine, String body, String... headers) {
    return RawClient.request(port(), requestLine, body, headers);
  }

  RawClient.Reply post(String operation, String body) {
    return postMission(missionId, operation, body);
  }

  /** {@link #post} with an {@code Idempotency-Key} header. */
  RawClient.Reply postKeyed(String operation, String body, String key) {
    return postMission(missionId, operation, body, "Idempotency-Key: " + key);
  }

  /** The id a test gave each row, by the id the service minted for it. */
  private final java.util.Map<String, String> testIdOf = new java.util.concurrent.ConcurrentHashMap<>();

  /** {@code text} with every id the service minted for a row posted through {@link #post} replaced by the id the test gave that row. */
  String asWritten(String text) {
    String out = text;
    for (var minted : testIdOf.entrySet()) out = out.replace(minted.getKey(), minted.getValue());
    return out;
  }

  /** The ledger's text, with the minted ids replaced by the test's ({@link #asWritten}). */
  String logText() throws IOException {
    return asWritten(Files.readString(log()));
  }

  /** The ids an acknowledgement names, every unit's in order. */
  static List<String> ackedIds(RawClient.Reply reply) {
    tools.jackson.databind.JsonNode ack = tools.jackson.databind.json.JsonMapper.builder().build().readTree(reply.body());
    List<String> ids = new java.util.ArrayList<>();
    for (tools.jackson.databind.JsonNode unit : ack.has("units") ? ack.get("units") : List.of(ack)) {
      unit.get("eventIds").forEach(id -> ids.add(id.asString()));
    }
    return ids;
  }

  RawClient.Reply postMission(String targetMission, String operation, String body, String... extraHeaders) {
    List<String> testIds = new java.util.ArrayList<>();
    java.util.regex.Matcher ids = java.util.regex.Pattern.compile("\"event_id\":\"([^\"]*)\"").matcher(body);
    while (ids.find()) testIds.add(ids.group(1));
    RawClient.Reply reply = send(targetMission, operation, sent(body), extraHeaders);
    if (reply.status() == 201) {
      List<String> minted = ackedIds(reply);
      for (int i = 0; i < Math.min(minted.size(), testIds.size()); i++) testIdOf.putIfAbsent(minted.get(i), testIds.get(i));
    }
    return reply;
  }

  /** POSTs {@code body} exactly as given (a row carrying an {@code event_id} included). */
  RawClient.Reply send(String targetMission, String operation, String body, String... extraHeaders) {
    String path = switch (operation) {
      case "unit" -> "/work-package-transitions";
      case "batch" -> "/work-package-transitions/batch";
      case "annotation" -> "/inner-state-annotations";
      case "fact" -> "/operational-facts";
      case "mission-rows" -> "/mission-rows";
      default -> throw new IllegalArgumentException(operation);
    };
    List<String> headers = new java.util.ArrayList<>(List.of(host(), bearer(), "Spec-Kitty-Write-Protocol: 2", "Content-Type: application/json"));
    // every write carries the client's Sent-At (Q-5) unless a test sends its own, or none ("Sent-At:" with no value leaves it out)
    if (java.util.Arrays.stream(extraHeaders).noneMatch(header -> header.startsWith("Sent-At:"))) headers.add("Sent-At: " + SENT_AT);
    java.util.Arrays.stream(extraHeaders).filter(header -> !header.equals("Sent-At:")).forEach(headers::add);
    return RawClient.request(port(), "POST /api/v1/missions/" + targetMission + path + " HTTP/1.1", body, headers.toArray(String[]::new));
  }

  /** POST /missions/{id}/status-log-repairs with the standard guards. */
  RawClient.Reply postRepair(String targetMission, String body) {
    return RawClient.request(port(), "POST /api/v1/missions/" + targetMission + "/status-log-repairs HTTP/1.1", body,
        host(), bearer(), "Spec-Kitty-Write-Protocol: 2", "Content-Type: application/json");
  }

  RawClient.Reply repair() {
    return postRepair(missionId, repairRequest(context()));
  }

  static String repairRequest(String context) {
    return "{\"context\":" + context + "}";
  }

  /** A bean of the running service context. */
  <T> T bean(Class<T> type) {
    return context.getBean(type);
  }

  /** The turn the service's writes and repairs share, as the Spring context holds it. */
  org.speckitty.commandcli.application.write.WriteTurn turn() {
    return context.getBean(org.speckitty.commandcli.application.write.WriteTurn.class);
  }

  /** Every regular file of the Mission's folder, as relative path, size and modification time. */
  List<String> missionTree() {
    try (Stream<Path> files = Files.walk(missionDirectory)) {
      return files.filter(Files::isRegularFile).sorted().map(path -> {
        try {
          return missionDirectory.relativize(path) + " " + Files.size(path) + " " + Files.getLastModifiedTime(path).toMillis();
        } catch (IOException exception) {
          return missionDirectory.relativize(path) + " ?";
        }
      }).toList();
    } catch (IOException exception) {
      throw new java.io.UncheckedIOException(exception);
    }
  }

  void removeMission() throws IOException {
    try (Stream<Path> paths = Files.walk(missionDirectory)) {
      paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
    }
  }

  /** Every regular file under the root and the service's state directory, as relative path, size and modification time. */
  List<String> tree() {
    List<String> files = new java.util.ArrayList<>();
    for (Path base : List.of(repository, stateParent)) {
      try (Stream<Path> paths = Files.walk(base)) {
        paths.filter(Files::isRegularFile).sorted().forEach(path -> {
          try {
            files.add(base.getFileName() + "/" + base.relativize(path) + " " + Files.size(path) + " " + Files.getLastModifiedTime(path).toMillis());
          } catch (IOException exception) {
            files.add(base.getFileName() + "/" + base.relativize(path) + " ?");
          }
        });
      } catch (IOException exception) {
        throw new java.io.UncheckedIOException(exception);
      }
    }
    return files;
  }

  Path log() {
    return missionDirectory.resolve("status.events.jsonl");
  }

  /** The Mission's own ledger of Mission-level rows (spec-kitty-events#402). */
  Path missionLedger() {
    return missionDirectory.resolve("mission.events.jsonl");
  }

  Path quarantine() {
    return missionDirectory.resolve("status.events.jsonl.torn");
  }

  /** Replaces the status log with exactly these bytes. */
  void seedLog(byte[] bytes) throws IOException {
    Files.write(log(), bytes);
  }

  void seedLog(String text) throws IOException {
    seedLog(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }

  /** Replaces the rig's Mission by the Mission {@code id}, whose folder holds {@code initialLog} (no ledger when null). */
  void replaceMission(String id, byte[] initialLog) throws IOException {
    try (Stream<Path> paths = Files.walk(missionDirectory)) {
      paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
    }
    missionId = id;
    missionDirectory = storage.resolve(id);
    Files.createDirectories(missionDirectory);
    if (initialLog == null) {
      Files.deleteIfExists(log());
    } else {
      Files.write(log(), initialLog);
    }
  }

  /** The request context of a Mission-level write or a repair: the actor only (spec-kitty-events#418). */
  static String context() {
    return "{\"actor\":\"java-jenny\"}";
  }

  /** The member every row of the rig's Mission carries: its id, which must be the request path's. */
  static final String MISSION_MEMBER = "\"mission_id\":\"" + MISSION + "\",";

  /**
   * A claim of WP01 (planned to claimed) as a test writes it: with an {@code event_id} the rig strips before sending ({@link #sent}) and maps
   * the minted id back to ({@link #asWritten}), so a test can state the ledger line it expects ({@link #encodedRow}).
   */
  static String claimRow(String eventId) {
    return transitionRow(eventId, "WP01", "planned", "claimed", "java-jenny");
  }

  /** A {@code TransitionUnitRequest} of one transition row (#436, FR-038). */
  static String unit(String row) {
    return "{\"transition\":" + row + "}";
  }

  /** As {@link #unit(String)}; the work package is the row's own. */
  static String unit(String wp, String row) {
    return unit(row);
  }

  /** A {@code TransitionUnitRequest} of a transition and the delta of its annotation (a claim, for example). */
  static String unitWithAnnotation(String row, String delta) {
    return "{\"transition\":" + row + ",\"annotation\":" + delta + "}";
  }

  /**
   * A body as a client sends it (spec-kitty-events#418): its rows without their {@code event_id}, which the service mints. The row helpers
   * give every row an id, so that a test can seed a log with the same rows and state the bytes it expects; {@link #post} sends the body
   * through this and maps the ids the service minted to those ids ({@link #asWritten}).
   */
  static String sent(String rows) {
    return rows.replaceAll("\"event_id\":\"[^\"]*\",?", "");
  }

  static String batch(String... units) {
    return "{\"units\":[" + String.join(",", units) + "]}";
  }

  static String transitionRow(String id, String wp, String from, String to, String actor) {
    return "{\"event_id\":\"" + id + "\",\"kind\":\"transition\"," + MISSION_MEMBER + "\"wp_id\":\"" + wp + "\",\"from_lane\":"
        + (from == null ? "null" : "\"" + from + "\"") + ",\"to_lane\":\"" + to
        + "\",\"at\":\"2026-11-07T10:00:00+00:00\",\"actor\":\"" + actor + "\",\"force\":false,"
        + "\"execution_mode\":\"direct_repo\",\"reason\":null,\"review_ref\":null,\"evidence\":null,\"policy_metadata\":null,"
        + "\"definition\":" + DEFINITION + "}";
  }

  /**
   * The ledger line the service writes for a row a test wrote with its {@code event_id} (#436, FR-006, FR-024): the JCS form of the stored
   * row {@code {event_id, sent_at, row}} (the rig's {@link #SENT_AT}), the id taken out of the row, and a newline.
   */
  /** The Sent-At every write of these tests sends unless a test sends its own (Q-5), and so the sent_at of the lines they expect. */
  static final String SENT_AT = "2026-12-26T10:00:01+00:00";

  static String encodedRow(String raw) {
    return storedLine(raw, null);
  }

  /** {@link #encodedRow} of a row stored under {@code key}. */
  static String storedLine(String raw, String key) {
    @SuppressWarnings("unchecked")
    java.util.Map<String, Object> row = new java.util.LinkedHashMap<>((java.util.Map<String, Object>)
        org.speckitty.missionstatus.domain.wire.WireValues.value(org.speckitty.missionstatus.domain.wire.WireJson.parse(raw)));
    Object id = row.remove("event_id");
    java.util.Map<String, Object> stored = new java.util.LinkedHashMap<>();
    stored.put("event_id", id);
    if (key != null) stored.put("idempotency_key", key);
    stored.put("sent_at", SENT_AT);
    stored.put("row", row);
    return new String(org.speckitty.missionstatus.domain.wire.WireValues.line(stored), java.nio.charset.StandardCharsets.UTF_8);
  }

  /** The ledger line of a flat row, the form of an earlier release that neither ledger reads: its JCS form and a newline. */
  static String flatLine(String raw) {
    return new String(org.speckitty.missionstatus.domain.wire.WireValues.line(
        org.speckitty.missionstatus.domain.wire.WireValues.value(org.speckitty.missionstatus.domain.wire.WireJson.parse(raw))),
        java.nio.charset.StandardCharsets.UTF_8);
  }

  static String annotationRow(String id, String wp, String note) {
    return "{\"event_id\":\"" + id + "\"," + MISSION_MEMBER + "\"kind\":\"annotation\",\"wp_id\":\"" + wp
        + "\",\"at\":\"2026-11-07T10:00:00+00:00\",\"actor\":\"java-jenny\",\"delta\":{\"note\":\"" + note + "\"}}";
  }

  /** The body of a standalone annotation: the {@code AnnotationRow} itself. */
  static String annotation(String wp, String row) {
    return row;
  }

  /** The definition reference of the referenced rows and progression facts of these tests (a research-inquiry lifecycle). */
  static final String DEFINITION = "{\"lifecycle_id\":\"research-inquiry\",\"definition_ref\":\"kitty-specs/044-crossroads/mission-type/\","
      + "\"revision\":\"sha256:1f0c6e0d\"}";

  /** A transition row (spec-kitty-events#377, #436): open state names, {@code from} null for no state held. */
  static String referencedRow(String id, String wp, String from, String to, String at, boolean force) {
    return "{\"event_id\":\"" + id + "\",\"kind\":\"transition\"," + MISSION_MEMBER + "\"wp_id\":\"" + wp + "\",\"from_lane\":"
        + (from == null ? "null" : "\"" + from + "\"") + ",\"to_lane\":\"" + to + "\",\"at\":\"" + at + "\",\"actor\":\"java-jenny\",\"force\":"
        + force + ",\"execution_mode\":\"worktree\",\"reason\":" + (force ? "\"operator override\"" : "null")
        + ",\"review_ref\":null,\"evidence\":null,\"definition\":" + DEFINITION + "}";
  }

  /**
   * One operational-fact row (spec-kitty-events#379, #436) of the rig's Mission: {@code payload} is the payload's own members (an object), to
   * which the {@code fact_type} and, when given, the {@code definition} are added (FR-032).
   */
  static String factRow(String id, String wp, String type, String payload, String definition) {
    String members = payload.substring(1, payload.length() - 1);
    String body = "\"fact_type\":\"" + type + "\"" + (members.isBlank() ? "" : "," + members)
        + (definition == null ? "" : ",\"definition\":" + definition);
    return "{\"kind\":\"operational_fact\",\"event_id\":\"" + id + "\",\"mission_id\":\"" + MISSION
        + "\",\"wp_id\":\"" + wp + "\",\"at\":\"2026-12-24T10:00:00+00:00\",\"actor\":\"java-jenny\",\"payload\":{" + body + "}}";
  }

  /** The body of one operational fact: the {@code OperationalFactRow} itself. */
  static String fact(String wp, String row) {
    return row;
  }

  static String expectedClaimLine(String eventId) {
    return encodedRow(claimRow(eventId));
  }

  /** A stored line with the {@code idempotency_key} the service stores beside the rows of a keyed write (#418, FR-006). */
  static String keyed(String encodedLine, String key) {
    @SuppressWarnings("unchecked")
    java.util.Map<String, Object> stored = new java.util.LinkedHashMap<>((java.util.Map<String, Object>)
        org.speckitty.missionstatus.domain.wire.WireValues.value(org.speckitty.missionstatus.domain.wire.WireJson.parse(encodedLine.strip())));
    stored.put("idempotency_key", key);
    return new String(org.speckitty.missionstatus.domain.wire.WireValues.line(stored), java.nio.charset.StandardCharsets.UTF_8);
  }

  /** The rig's seeded line: WP01 moved from no state to planned, stored under {@link #PRIOR_ID}. */
  static String priorPlannedLine() {
    return encodedRow(referencedRow(PRIOR_ID, "WP01", null, "planned", "2026-11-07T09:00:00+00:00", false)
        .replace("\"execution_mode\":\"worktree\"", "\"execution_mode\":\"direct_repo\""));
  }

  int inFlight() {
    return context.getBean(ServiceLifecycle.class).inFlight();
  }

  void beginDrain() {
    context.getBean(ServiceLifecycle.class).beginDrain();
  }

  private int port() {
    return context.getBean(OwnPortSource.class).port();
  }

  @Override
  public void close() throws Exception {
    context.close();
    serviceLock.close();
    for (Path tree : List.of(repository, stateParent)) {
      try (Stream<Path> paths = Files.walk(tree)) {
        paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
      }
    }
  }
}
