package org.speckitty.missionstatus.domain.wire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

/** RFC 8785 over the strict reader: the cyberphone vectors byte for byte, and the strictness of FR-023 (WP03 T014). */
class JcsTest {

  @Test
  void theRfc8785VectorsCanonicaliseByteForByte() {
    assertThat(JcsConformance.vectorMismatches()).isEmpty();
  }

  @Test
  void aCanonicalLineCanonicalisesToItself() {
    byte[] once = Jcs.bytes(WireJson.parse("{ \"b\" : [1.0, 1e2, -0, \"\u2028\"], \"a\": {\"z\": null, \"\u00e9\": true}}"));

    assertThat(new String(once, StandardCharsets.UTF_8)).isEqualTo("{\"a\":{\"z\":null,\"\u00e9\":true},\"b\":[1,100,0,\"\u2028\"]}");
    assertThat(Jcs.bytes(WireJson.parse(once))).isEqualTo(once);
  }

  @Test
  void membersSortByUtf16CodeUnitsNotCodePoints() {
    // U+1F600 is the surrogate pair D83D DE00, which sorts before U+FB33 as UTF-16 but after it as a code point.
    assertThat(Jcs.text(WireJson.parse("{\"\ufb33\":1,\"\ud83d\ude00\":2}"))).isEqualTo("{\"\ud83d\ude00\":2,\"\ufb33\":1}");
  }

  @Test
  void controlCharactersAreEscapedAndNothingElse() {
    assertThat(Jcs.text(WireJson.parse("[\"\\u0001\\u001f\\u007f\\u0085/\"]"))).isEqualTo("[\"\\u0001\\u001f\u007f\u0085/\"]");
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{\"a\":1,\"a\":2}", // duplicate member
      "{\"a\":{\"b\":1,\"b\":1}}", // duplicate member, nested
      "NaN", "[Infinity]", "[-Infinity]", "[1e400]", // not finite
      "{} {}", "[1] x", // trailing tokens
      "[\"\\ud800\"]", "[\"\\udc00x\"]", "{\"\\ud800\":1}", "[\"a\\ud83d\"]", // unpaired surrogates
      "[9007199254740992]", "[-9007199254740992]", "[123456789012345678901234567890]", // integers beyond 2^53-1
      "", "   ", "[1,]", "{'a':1}", "[01]"})
  void refusesWhatIJsonRefuses(String text) {
    assertThatThrownBy(() -> WireJson.parse(text)).isInstanceOf(WireJson.Refused.class).hasMessageNotContaining(text.isBlank() ? "\u0000" : text);
  }

  @Test
  void refusesBytesThatAreNotUtf8IncludingAnEncodedSurrogate() {
    assertThatThrownBy(() -> WireJson.parse(new byte[] {'[', '"', (byte) 0xED, (byte) 0xA0, (byte) 0x80, '"', ']'}))
        .isInstanceOf(WireJson.Refused.class);
    assertThatThrownBy(() -> WireJson.parse(new byte[] {'[', '"', (byte) 0xFF, '"', ']'})).isInstanceOf(WireJson.Refused.class);
  }

  @Test
  void acceptsTheSafeIntegerBoundsAndAPairedSurrogate() {
    assertThat(Jcs.text(WireJson.parse("[9007199254740991,-9007199254740991,\"\\ud83d\\ude02\"]")))
        .isEqualTo("[9007199254740991,-9007199254740991,\"\ud83d\ude02\"]");
  }

  @Test
  void aFractionIsWrittenAsItsBinary64Value() {
    // 1e20 is no longer read: JCS would write it as an integer beyond +/-(2^53-1) (Q-23, WireJsonNumbersTest)
    assertThat(Jcs.text(WireJson.parse("[333333333.33333329, 4.50, 2e-3, 1E30, 1e21, 1e15, 0.000001, 1e-7]")))
        .isEqualTo("[333333333.3333333,4.5,0.002,1e+30,1e+21,1000000000000000,0.000001,1e-7]");
  }
}
