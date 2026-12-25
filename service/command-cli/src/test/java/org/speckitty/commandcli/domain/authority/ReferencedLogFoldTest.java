package org.speckitty.commandcli.domain.authority;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.speckitty.commandcli.adapter.out.statuslog.EventLogRowCodec;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The write fold over logs that hold referenced rows and operational facts (spec-kitty-events#377, #379): it reads them where 12.x
 * made every later write unreducible, and it holds, per work package, the state the package's reader ({@code diary.reduce}) reaches.
 *
 * <p>The write fold keeps its own continuity fold rather than calling the read service's ({@code event-log}'s {@code ReferencedFold} is
 * package-private and folds decoded ledger lines, where the write fold folds the rows a batch is judged on); the package's packaged
 * vectors are what hold the two folds, and the package, to one answer (#387 review).
 */
class ReferencedLogFoldTest {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String DEFINITION = "{\"lifecycle_id\":\"research-inquiry\",\"definition_ref\":\"d\",\"revision\":\"r\"}";

  /**
   * The package's referenced replay goldens ({@code conformance/fixtures/status_diary/referenced}): each log and the snapshot
   * {@code diary.reduce} folds it to, which the packaged conformance gate holds the package to. These are the fold vectors the write fold
   * shares with the package and the read service: the state the write fold holds for each work package is the {@code lane} of the golden,
   * no more and no fewer work packages hold one, and any order of the same lines folds to the same view.
   */
  @TestFactory
  Stream<DynamicTest> everyReferencedGoldenFoldsToThePackagesStates() throws IOException {
    List<Path> logs = vectors("referenced");
    assertThat(logs).as("the package's referenced goldens").hasSizeGreaterThanOrEqualTo(7);
    return logs.stream().map(log -> DynamicTest.dynamicTest(log.getFileName().toString(), () -> check(log)));
  }

  /** The package's refused vectors ({@code status_diary/refused}): {@code diary.reduce} refuses each whole, in any order; so does the write fold. */
  @TestFactory
  Stream<DynamicTest> everyRefusedVectorIsAnEvents12Log() throws IOException {
    List<Path> logs = vectors("refused");
    assertThat(logs).as("the package's refused vectors").isNotEmpty();
    return logs.stream().map(log -> DynamicTest.dynamicTest(log.getFileName().toString(), () -> {
      List<LogLine> lines = lines(Files.readString(log));
      for (List<LogLine> order : orders(lines)) {
        assertThatThrownBy(() -> WriteFold.fold(order)).isInstanceOf(Events12Log.class);
      }
    }));
  }

  private static List<Path> vectors(String folder) throws IOException {
    Path directory = Path.of(System.getProperty("commandCli.contractRoot"))
        .resolve("../src/spec_kitty_events/conformance/fixtures/status_diary/" + folder).normalize();
    try (Stream<Path> files = Files.list(directory)) {
      return files.filter(path -> path.toString().endsWith(".jsonl")).sorted().toList();
    }
  }

  private static void check(Path log) throws IOException {
    String name = log.getFileName().toString().replace(".jsonl", "_output.json");
    JsonNode expected = JSON.readTree(Files.readString(log.resolveSibling(name))).get("work_packages");
    List<LogLine> lines = lines(Files.readString(log));
    FoldView folded = WriteFold.fold(lines);
    Map<String, String> held = new TreeMap<>();
    folded.all().forEach((wp, state) -> {
      if (state.heldState() != null) held.put(wp, state.heldState());
    });
    Map<String, String> reduced = new TreeMap<>();
    for (String wp : expected.propertyNames()) {
      String lane = expected.get(wp).get("lane").asString();
      // "uninitialized" is the reader's sentinel for a work package with annotations and no applied transition: no state is held
      if (!"uninitialized".equals(lane)) reduced.put(wp, lane);
    }
    assertThat(held).as("held states").isEqualTo(reduced);
    for (List<LogLine> order : orders(lines)) {
      assertThat(WriteFold.fold(order)).as("a permutation of the lines").isEqualTo(folded);
    }
  }

  /** The lines reversed and in three seeded shuffles. */
  private static List<List<LogLine>> orders(List<LogLine> lines) {
    List<List<LogLine>> orders = new ArrayList<>();
    List<LogLine> reversed = new ArrayList<>(lines);
    Collections.reverse(reversed);
    orders.add(reversed);
    for (long seed : new long[] {41, 380, 396}) {
      List<LogLine> shuffled = new ArrayList<>(lines);
      Collections.shuffle(shuffled, new Random(seed));
      orders.add(shuffled);
    }
    return orders;
  }

  @Test
  void anAnnotationOnAReferencedWorkPackageLandsWithoutMovingItsState() {
    FoldView folded = WriteFold.fold(lines(referenced("01JRSRCH000000000000000001", null, "proposed", "10:00")
        + "{\"kind\":\"annotation\",\"event_id\":\"01JRSRCH000000000000000002\",\"wp_id\":\"WP01\",\"at\":\"2026-12-24T10:01:00+00:00\","
        + "\"actor\":\"claude\",\"delta\":{\"note\":\"looked at it\"}}\n"));
    WpWriteState state = folded.of("WP01");
    assertThat(state.heldState()).isEqualTo("proposed");
  }

  @Test
  void aRowWhoseFormTheReaderRefusesMakesTheLogUnreducible() {
    assertUnreducible(referenced("01JRSRCH000000000000000001", null, "two words", "10:00"));
    assertUnreducible(referenced("01JRSRCH000000000000000001", null, "proposed", "10:00").replace(DEFINITION, "{\"lifecycle_id\":\"x\"}"));
    assertUnreducible(referenced("01JRSRCH000000000000000001", null, "proposed", "10:00").replace("\"at\":\"2026-12-24T10:00:00+00:00\"", "\"at\":\"\""));
    assertUnreducible("{\"kind\":\"operational_fact\",\"event_id\":\"01JRSRCH000000000000000001\",\"wp_id\":\"WP01\"}\n");
    assertUnreducible("{\"kind\":\"retrospective\",\"event_id\":\"01JRSRCH000000000000000001\",\"wp_id\":\"WP01\"}\n");
  }

  @Test
  void anUnreferencedRowIsAnEvents12Row() {
    assertUnreducible(referenced("01JRSRCH000000000000000001", null, "proposed", "10:00").replace(",\"definition\":" + DEFINITION, ""));
  }

  private static void assertUnreducible(String log) {
    List<LogLine> lines = lines(log);
    assertThatThrownBy(() -> WriteFold.fold(lines)).isInstanceOf(UnreducibleLog.class);
  }

  private static String referenced(String id, String from, String to, String time) {
    return "{\"event_id\":\"" + id + "\",\"wp_id\":\"WP01\",\"from_lane\":" + (from == null ? "null" : "\"" + from + "\"")
        + ",\"to_lane\":\"" + to + "\",\"at\":\"2026-12-24T" + time + ":00+00:00\",\"actor\":\"claude\",\"force\":false,"
        + "\"execution_mode\":\"worktree\",\"definition\":" + DEFINITION + "}\n";
  }

  private static List<LogLine> lines(String log) {
    List<LogLine> lines = new ArrayList<>();
    new EventLogRowCodec().decode(log.getBytes(StandardCharsets.UTF_8)).values().forEach(lines::add);
    return lines;
  }
}
