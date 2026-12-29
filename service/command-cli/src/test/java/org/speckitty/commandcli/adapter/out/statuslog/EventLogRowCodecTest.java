package org.speckitty.commandcli.adapter.out.statuslog;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/** The ledger codec (FR-006, FR-023, FR-024): JCS lines written, every line read by the one line rule both services share. */
class EventLogRowCodecTest {
  private static final String ID = "01J6XW9KQT7M0YB3N4R5CQZ2EX";
  private final EventLogRowCodec codec = new EventLogRowCodec();

  @Test
  void aStoredRowIsWrittenAsTheJcsOfTheNestedFormAndANewline() {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("wp_id", "WP01");
    row.put("kind", "annotation");
    row.put("delta", Map.of("note", "caf\u00e9 \u2028"));

    assertThat(new String(codec.encodeStored(ID, "k-1", "2026-12-26T10:00:01+00:00", null, row), StandardCharsets.UTF_8))
        .isEqualTo("{\"event_id\":\"" + ID + "\",\"idempotency_key\":\"k-1\",\"row\":{\"delta\":{\"note\":\"caf\u00e9 \u2028\"},"
            + "\"kind\":\"annotation\",\"wp_id\":\"WP01\"},\"sent_at\":\"2026-12-26T10:00:01+00:00\"}\n");
    assertThat(new String(codec.encodeStored(ID, null, "2026-12-26T10:00:01+00:00", null, row), StandardCharsets.UTF_8)).doesNotContain("idempotency_key");
  }

  @Test
  void aFlatRowIsWrittenAsItsJcs() {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("z", 1.0);
    row.put("a", List.of());
    assertThat(new String(codec.encodeLine(row), StandardCharsets.UTF_8)).isEqualTo("{\"a\":[],\"z\":1}\n");
  }

  @Test
  void linesAreReadOneByOneAndAValidNonJcsLineIsRead() {
    String text = "{\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\": {\"kind\": \"annotation\"}, \"event_id\": \"" + ID + "\"}\r\n"
        + "   \n"
        + "{\"event_type\":\"MissionCreated\"}\n"
        + "{\"a\":1,\"a\":2}\n"
        + "{\"event_id\":\"" + ID + "\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{}}";

    List<StoredLine> lines = codec.decode(text.getBytes(StandardCharsets.UTF_8)).values();

    assertThat(lines).hasSize(5);
    assertThat(lines.get(0)).isInstanceOfSatisfying(StoredLine.Stored.class, stored -> {
      assertThat(stored.eventId()).isEqualTo(ID);
      assertThat(stored.idempotencyKey()).isNull();
      assertThat(stored.row()).containsEntry("kind", "annotation");
    });
    assertThat(lines.get(1)).isInstanceOf(StoredLine.Blank.class);
    assertThat(lines.get(2)).as("a flat row is no stored row").isEqualTo(new StoredLine.Unparseable(StoredLine.NOT_A_STORED_ROW));
    assertThat(lines.get(3)).as("a duplicate member is no I-JSON").isInstanceOf(StoredLine.Unparseable.class);
    assertThat(lines.get(4)).as("an unterminated last line is read like any other; the session refuses a torn tail first")
        .isInstanceOf(StoredLine.Stored.class);
  }

  @Test
  void aRawLineSeparatorNoLongerMakesTheLedgerUnreadable() {
    String text = "{\"event_id\":\"" + ID + "\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{\"note\":\"a\u2028b\u0085c\"}}\n";

    assertThat(codec.decode(text.getBytes(StandardCharsets.UTF_8)).values()).singleElement().isInstanceOf(StoredLine.Stored.class);
  }

  @Test
  void bytesThatAreNotUtf8MakeOnlyTheirLineUnparseable() {
    byte[] log = ("{\"event_id\":\"" + ID + "\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{}}\n\"\u00ff\"\n").getBytes(StandardCharsets.ISO_8859_1);

    assertThat(codec.decode(log).values()).extracting(Object::getClass).map(Class::getSimpleName).containsExactly("Stored", "Unparseable");
  }
}
