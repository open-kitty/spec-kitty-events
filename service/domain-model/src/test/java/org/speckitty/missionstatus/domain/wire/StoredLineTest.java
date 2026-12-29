package org.speckitty.missionstatus.domain.wire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The line rule both services read a ledger line by (#436, FR-006, FR-023, FR-024): a stored work-package row {@code {event_id,
 * idempotency_key?, row}} is read whatever its member order or spacing and compared by its JCS form; anything that is not I-JSON, not an
 * object, or a stored row out of its form is unparseable.
 */
class StoredLineTest {

  private static final String ID = "01JQPFT0000000000000000F01";

  private static StoredLine read(String line) {
    return StoredLine.read(line.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void aLineOfSpacesTabsAndACarriageReturnIsBlankAndNothingElseIs() {
    assertThat(read("")).isInstanceOf(StoredLine.Blank.class);
    assertThat(read(" \t\r")).isInstanceOf(StoredLine.Blank.class);
    // a form feed is no blank: the line is not JSON
    assertThat(read("\f")).isInstanceOf(StoredLine.Unparseable.class);
  }

  @Test
  void aValidLineThatIsNotInJcsFormIsReadAndComparedByItsJcsForm() {
    StoredLine written = read("{\"event_id\":\"" + ID + "\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{\"kind\":\"annotation\",\"wp_id\":\"WP01\"}}");
    StoredLine handEdited = read("{ \"row\" : { \"wp_id\": \"WP01\", \"kind\": \"annotation\" }, \"sent_at\": \"2026-12-26T10:00:01+00:00\", \"event_id\": \"" + ID + "\" }");

    assertThat(handEdited).isInstanceOfSatisfying(StoredLine.Stored.class, stored -> {
      assertThat(stored.eventId()).isEqualTo(ID);
      assertThat(stored.idempotencyKey()).isNull();
      assertThat(stored.row()).containsEntry("kind", "annotation").containsEntry("wp_id", "WP01");
      assertThat(stored.canonical()).isEqualTo(((StoredLine.Stored) written).canonical());
      assertThat(new String(stored.canonical(), StandardCharsets.UTF_8))
          .isEqualTo("{\"event_id\":\"" + ID + "\",\"row\":{\"kind\":\"annotation\",\"wp_id\":\"WP01\"},\"sent_at\":\"2026-12-26T10:00:01+00:00\"}");
      assertThat(new String(stored.rowCanonical(), StandardCharsets.UTF_8)).isEqualTo("{\"kind\":\"annotation\",\"wp_id\":\"WP01\"}");
    });
  }

  @Test
  void theCanonicalBytesCannotBeChangedThroughTheRecord() {
    StoredLine.Stored stored = (StoredLine.Stored) read("{\"event_id\":\"" + ID + "\",\"idempotency_key\":\"k-1\",\"row\":{},\"sent_at\":\"2026-12-26T10:00:01+00:00\"}");
    byte[] copy = stored.canonical();
    Arrays.fill(copy, (byte) 'x');

    assertThat(stored.idempotencyKey()).isEqualTo("k-1");
    assertThat(new String(stored.canonical(), StandardCharsets.UTF_8)).startsWith("{\"event_id\"");
  }

  @Test
  void anObjectWithoutARowIsNoStoredRowAndUnparseable() {
    // a flat row of an earlier release, whatever it holds: neither ledger reads one (FR-006, FR-030)
    assertThat(read("{\"event_id\":\"e1\",\"event_type\":\"MissionCreated\",\"n\":1.5,\"ok\":true,\"list\":[1,null]}"))
        .isEqualTo(new StoredLine.Unparseable(StoredLine.NOT_A_STORED_ROW));
  }

  @Test
  void whatIsNoIJsonOrNoObjectOrAStoredRowOutOfItsFormIsUnparseable() {
    assertThat(read("[1]")).isEqualTo(new StoredLine.Unparseable(StoredLine.NOT_AN_OBJECT));
    for (String line :
        List.of(
            "{\"a\":1,\"a\":2}",
            "{\"a\":NaN}",
            "{\"a\":\"\\ud800\"}",
            "{\"a\":1} trailing",
            "{\"event_id\":\"" + ID + "\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{},\"seq\":1}",
            "{\"event_id\":\"not-a-ulid\",\"row\":{}}",
            "{\"row\":{}}",
            // an event_id above 2^128 names no ULID (#443 review): it would fix the record order for good
            "{\"event_id\":\"Z0000000000000000000000000\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{}}",
            "{\"event_id\":\"" + ID + "\",\"idempotency_key\":7,\"row\":{}}",
            "{\"event_id\":\"" + ID + "\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":[]}",
            // a stored row names the writer's send time (Q-5), an Instant
            "{\"event_id\":\"" + ID + "\",\"row\":{}}",
            "{\"event_id\":\"" + ID + "\",\"row\":{},\"sent_at\":\"2026-12-26T10:00:01Z\"}",
            // an activation_id is text (spec-kitty-events#461)
            "{\"activation_id\":7,\"event_id\":\"" + ID + "\",\"row\":{},\"sent_at\":\"2026-12-26T10:00:01+00:00\"}")) {
      assertThat(read(line)).as(line).isInstanceOf(StoredLine.Unparseable.class);
    }
  }

  @Test
  void plainValuesRoundTripThroughTheTreeAndAreWrittenAsJcsLines() {
    Map<String, Object> value = new LinkedHashMap<>();
    value.put("z", List.of(1L, 2, new BigInteger("9007199254740991")));
    value.put("a", Arrays.asList("text", null, false, 0.5, new BigDecimal("2.5")));

    assertThat(WireValues.text(value)).isEqualTo("{\"a\":[\"text\",null,false,0.5,2.5],\"z\":[1,2,9007199254740991]}");
    assertThat(new String(WireValues.line(value), StandardCharsets.UTF_8)).isEqualTo(WireValues.text(value) + "\n");
    assertThat(WireValues.value(WireValues.node(value))).isEqualTo(Map.of(
        "z", List.of(BigInteger.ONE, BigInteger.TWO, new BigInteger("9007199254740991")),
        "a", Arrays.asList("text", null, false, 0.5, 2.5)));
    assertThatThrownBy(() -> WireValues.node(new Object())).isInstanceOf(IllegalArgumentException.class);
  }
}
