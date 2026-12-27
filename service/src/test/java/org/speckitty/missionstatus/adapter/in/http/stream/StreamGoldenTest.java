package org.speckitty.missionstatus.adapter.in.http.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.speckitty.missionstatus.testsupport.http.StreamRig.BOUND;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.testsupport.ConformanceTree;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.http.SseClient;
import org.speckitty.missionstatus.testsupport.http.StreamRig;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The stream scenarios of the golden ledgers against the real HTTP stream. Each scenario Mission holds a {@code status.events.before.jsonl}:
 * the log as it was when the stream connected. The test installs it as the ledger, opens a Mission-scoped stream (which starts at the end
 * of that log), replaces the ledger with {@code status.events.jsonl} and lets the feed poll once. A log that shrank or was rewritten sends
 * one {@code log-truncated} event (reason, the offset at detection, the reset cursor); a log that grew by lines with a blank line among
 * them sends a {@code row} event for each terminated non-blank line, the blank line counted in {@code seq} and never served (F0).
 */
class StreamGoldenTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String EMPTY_DIGEST = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

  private record Scenario(String missionId, String before, String current, SseClient client) {}

  private static String read(Path file) {
    try {
      return Files.readString(file, StandardCharsets.UTF_8);
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  /** Runs every scenario of one fixture against one server and returns the scenarios with their streams. */
  private static Map<String, Scenario> play(StreamRig[] holder, String tag, String fixture) {
    Path fixtureDir = ConformanceTree.root().resolve(tag).resolve(fixture);
    FilesystemFixtureFactory.Built built = FilesystemFixtureFactory.fromTree(fixtureDir);
    StreamRig rig = StreamRig.over(built);
    holder[0] = rig;
    Map<String, Scenario> scenarios = new TreeMap<>();
    try (var missions = Files.list(fixtureDir.resolve("kitty-events"))) {
      for (Path mission : missions.filter(dir -> Files.exists(dir.resolve("status.events.before.jsonl"))).sorted().toList()) {
        String id = mission.getFileName().toString();
        String current = rig.read(id);
        String before = read(rig.missionDir(id).resolve("status.events.before.jsonl"));
        rig.replace(id, before);
        scenarios.put(id, new Scenario(id, before, current, null));
      }
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
    Map<String, Scenario> open = new TreeMap<>();
    for (Scenario scenario : scenarios.values()) {
      SseClient client = rig.scoped(scenario.missionId());
      assertThat(client.status()).isEqualTo(200);
      open.put(scenario.missionId(), new Scenario(scenario.missionId(), scenario.before(), scenario.current(), client));
    }
    for (Scenario scenario : open.values()) {
      rig.replace(scenario.missionId(), scenario.current());
    }
    rig.tick();
    return open;
  }

  private static void expectLogTruncated(Scenario scenario, String reason) {
    SseClient.Event event = ValidatedEvents.valid(scenario.client().nextEvent(BOUND));
    assertThat(event.name()).isEqualTo("log-truncated");
    assertThat(event.id()).as("no id line").isNull();
    JsonNode data = JSON.readTree(event.data());
    assertThat(data.get("reason").asString()).isEqualTo(reason);
    assertThat(data.get("detectedAtOffset").asLong()).as("the end of the log the stream watched")
        .isEqualTo(scenario.before().getBytes(StandardCharsets.UTF_8).length);
    assertThat(data.get("streamCursor").get("offset").asLong()).isZero();
    assertThat(data.get("streamCursor").get("invariant").asString()).isEqualTo(EMPTY_DIGEST);
    assertThat(data.get("missionId").asString()).isEqualTo(scenario.missionId());
  }

  /** F0: a blank line is no row and no fault; every terminated non-blank line after the start is one row event, with its line number. */
  private static void expectRowsPastTheBlankLine(StreamRig rig, Scenario scenario) {
    List<String> expected = new ArrayList<>();
    String[] lines = scenario.current().split("(?<=\n)");
    long seq = scenario.before().split("(?<=\n)").length;
    for (String line : scenario.current().substring(scenario.before().length()).split("(?<=\n)")) {
      seq++;
      if (!line.endsWith("\n") || line.strip().isEmpty()) continue;
      expected.add(JSON.readTree(line).get("event_id").asString() + "#" + seq);
    }
    assertThat(lines.length).isPositive();
    List<String> delivered = new ArrayList<>();
    for (SseClient.Event event : scenario.client().events(expected.size(), BOUND)) {
      JsonNode data = ValidatedEvents.valid(event).tree();
      delivered.add(data.get("event_id").asString() + "#" + data.get("seq").asLong());
    }
    assertThat(delivered).as("every terminated non-blank line, the blank one counted").isEqualTo(expected);
    assertThat(scenario.client().awaitEnd(java.time.Duration.ofMillis(200))).as("the stream stays open").isFalse();
    assertThat(rig.built.handles().diagnostics().stream().filter(d -> d.code() == DiagnosticCode.LEDGER_UNPARSEABLE)).isEmpty();
  }

  @Test
  void aShrunkOrRewrittenLogSendsOneLogTruncatedEvent() {
    StreamRig[] holder = new StreamRig[1];
    try {
      Map<String, Scenario> scenarios = play(holder, "log-truncated", "shrunk-and-rewritten");
      assertThat(scenarios).containsOnlyKeys("01J1300000000000000000000D", "01J1400000000000000000000E");
      expectLogTruncated(scenarios.get("01J1300000000000000000000D"), "size_shrink");
      expectLogTruncated(scenarios.get("01J1400000000000000000000E"), "content_mismatch");
    } finally {
      holder[0].close();
    }
  }

  @Test
  void aBlankLineAmongTheAppendedLinesIsSkippedAndCounted() {
    for (String fixture : List.of("blank-line", "blank-line-final")) {
      StreamRig[] holder = new StreamRig[1];
      try {
        Map<String, Scenario> scenarios = play(holder, "malformed-rows", fixture);
        assertThat(scenarios).as(fixture).isNotEmpty();
        for (Scenario scenario : scenarios.values()) {
          expectRowsPastTheBlankLine(holder[0], scenario);
        }
      } finally {
        holder[0].close();
      }
    }
  }
}
