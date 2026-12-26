package org.speckitty.missionstatus.adapter.out.statuslog;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The status-log repair of a work-package ledger (FR-009, section 3.7 of #436's interface design), held to the goldens of
 * {@code torn-tail/repair-cases.json} as Java test cases of the rule, with no comparison to another implementation: a torn tail is a last
 * byte that is not a newline; under the ledger's lock the bytes after the last newline go to {@code <ledger>.torn}, followed by a newline,
 * then the ledger is truncated to its last newline and synced; a ledger that ends in a newline (or is empty) is left as it is. A work-package
 * ledger's tail is never completed: the repair is a quarantine ({@code NEVER} below is the write service's classifier for that ledger).
 */
class StatusLogRepairGoldenTest {

  private static final TailClassifier NEVER = (prefix, fragment) -> false;

  private static final String GOLDENS = "/torn-tail/repair-cases.json";

  @TempDir Path dir;

  record Golden(String name, byte[] ledger, byte[] tornBefore, boolean repaired, byte[] expectedLedger, byte[] expectedTorn) {
    @Override
    public String toString() {
      return name;
    }
  }

  static Stream<Golden> goldens() throws IOException {
    JsonNode cases;
    try (InputStream in = StatusLogRepairGoldenTest.class.getResourceAsStream(GOLDENS)) {
      assertThat(in).as(GOLDENS).isNotNull();
      cases = JsonMapper.builder().build().readTree(in).get("cases");
    }
    List<Golden> goldens = new ArrayList<>();
    for (JsonNode node : cases) {
      goldens.add(
          new Golden(
              node.get("name").asString(),
              bytes(node.get("ledger")),
              bytes(node.get("torn_before")),
              node.get("repaired").asBoolean(),
              bytes(node.get("expected_ledger")),
              bytes(node.get("expected_torn"))));
    }
    return goldens.stream();
  }

  private static byte[] bytes(JsonNode segments) {
    if (segments == null || segments.isNull()) {
      return null;
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (JsonNode segment : segments) {
      byte[] chunk = HexFormat.of().parseHex(segment.get("hex").asString());
      for (int i = 0; i < segment.get("repeat").asInt(); i++) {
        out.writeBytes(chunk);
      }
    }
    return out.toByteArray();
  }

  @Test
  void theGoldensAreNotEmpty() throws IOException {
    assertThat(goldens().toList()).hasSizeGreaterThanOrEqualTo(10).anyMatch(Golden::repaired).anyMatch(golden -> !golden.repaired());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("goldens")
  void theRepairTurnsTheLedgerIntoTheGolden(Golden golden) throws IOException {
    Path ledger = dir.resolve(LedgerLayout.STATUS_LEDGER);
    Files.write(ledger, golden.ledger());
    Path torn = dir.resolve(LedgerLayout.STATUS_LEDGER + ".torn");
    if (golden.tornBefore() != null) {
      Files.write(torn, golden.tornBefore());
    }

    TailRepair repair = repair();

    assertThat(repair.action()).as("repaired").isEqualTo(golden.repaired() ? TailRepair.Action.QUARANTINED : TailRepair.Action.NONE);
    assertThat(Files.readAllBytes(ledger)).as("ledger").isEqualTo(golden.expectedLedger());
    assertThat(Files.exists(torn) ? Files.readAllBytes(torn) : null).as("quarantine").isEqualTo(golden.expectedTorn());
    assertThat(repair.movedBytes()).isEqualTo(golden.ledger().length - golden.expectedLedger().length);
    assertThat(repair().action()).as("a second repair finds the tail whole").isEqualTo(TailRepair.Action.NONE);
  }

  private TailRepair repair() throws IOException {
    return new StatusLogAppender().withLedgerLock(dir, System.nanoTime() + 10_000_000_000L, session -> session.repairTail(NEVER));
  }
}
