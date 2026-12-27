package org.speckitty.missionstatus.domain.wire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Every number the wire reader accepts survives its own JCS form (Q-23, FR-023): what the writer stores, the reader reads back. A number
 * that is not an integer literal but whose magnitude lies above 2^53−1 and below 1e21 is written by JCS (ES6) as an integer literal outside
 * ±(2^53−1), which the reader refuses, so it is refused on reading the request already, and an accepted write cannot store a line its own
 * reader refuses.
 */
class WireJsonNumbersTest {

  private static JsonNode parse(String text) {
    return WireJson.parse(text.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void aNumberWhoseJcsFormIsAnIntegerBeyondTheSafeRangeIsRefused() {
    for (String number : List.of("1e16", "9007199254740992.0", "9007199254740993.5", "-1e20", "123456789012345680000.0", "9.99e20",
        "-9007199254740992.0")) {
      assertThatThrownBy(() -> parse("{\"n\":" + number + "}")).as(number)
          .isInstanceOf(WireJson.Refused.class)
          .hasMessage("a number whose JCS form is an integer outside +/-(2^53-1)");
    }
  }

  @Test
  void aNonZeroNumberThatBinary64RoundsToZeroIsRefused() {
    // JCS would write it as 0, another value, so the stored line would not say what was sent
    for (String number : List.of("1e-400", "-1e-400", "2.4703282292062327e-324")) {
      assertThatThrownBy(() -> parse("{\"n\":" + number + "}")).as(number)
          .isInstanceOf(WireJson.Refused.class)
          .hasMessage("a non-zero number that binary64 rounds to zero");
    }
  }

  @Test
  void aNumberWhoseExponentLiesOutsideIntRangeIsRefusedNotAFault() {
    // the exact reader (USE_BIG_DECIMAL_FOR_FLOATS) throws NumberFormatException for these; it must be a refusal, never a fault
    for (String number : List.of("1e2147483648", "1e-2147483649", "0.1e-99999999999", "-1e99999999999", "1E+2147483648")) {
      assertThatThrownBy(() -> parse("{\"n\":" + number + "}")).as(number).isInstanceOf(WireJson.Refused.class);
      String line = "{\"event_id\":\"01JQPFT0000000000000000F01\",\"row\":{\"n\":" + number + "},\"sent_at\":\"2026-12-26T10:00:01+00:00\"}";
      assertThat(StoredLine.read(line.getBytes(StandardCharsets.UTF_8))).as("stored " + number).isInstanceOf(StoredLine.Unparseable.class);
    }
  }

  @Test
  void everyAcceptedNumberIsReadBackFromItsOwnJcsForm() {
    for (String number : List.of("0e-400", "0.0", "-0.0e5", "1e21", "-1e21", "1.7976931348623157e308", "5e-324", "1.0", "0.5", "-0.0", "1.5e15",
        "9007199254740991.0", "-9007199254740991.0", "9007199254740991", "1e15", "123.456")) {
      JsonNode read = parse("{\"n\":" + number + "}");
      byte[] written = Jcs.bytes(read);
      assertThat(Jcs.bytes(WireJson.parse(written))).as(number + " as " + new String(written, StandardCharsets.UTF_8)).isEqualTo(written);
    }
  }

  @Test
  void theStoredLineReaderRefusesTheSameNumbersAsTheRequestReader() {
    String line = "{\"event_id\":\"01JQPFT0000000000000000F01\",\"row\":{\"n\":1e16},\"sent_at\":\"2026-12-26T10:00:01+00:00\"}";
    assertThat(StoredLine.read(line.getBytes(StandardCharsets.UTF_8))).isInstanceOf(StoredLine.Unparseable.class);
  }
}
