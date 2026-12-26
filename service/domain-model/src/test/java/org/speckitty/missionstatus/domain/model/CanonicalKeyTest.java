package org.speckitty.missionstatus.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The ordering key of an operational fact and of a reading report (until #436's WP04): {@code json.dumps(value, sort_keys=True)} with
 * Python's default separators and {@code ensure_ascii}, keys sorted by code point.
 */
class CanonicalKeyTest {

  @Test
  void membersAreSortedByCodePointWithPythonsSeparatorsAndAsciiEscapes() {
    Map<String, Object> value = new LinkedHashMap<>();
    value.put("b", Arrays.asList(BigInteger.TEN, null, true, false, "é"));
    value.put("\uD83D\uDE00", "astral");
    value.put("a", Map.of("x", "y"));

    assertThat(CanonicalKey.dumps(value)).isEqualTo("{\"a\": {\"x\": \"y\"}, \"b\": [10, null, true, false, \"\\u00e9\"], \"\\ud83d\\ude00\": \"astral\"}");
    assertThat(CanonicalKey.dumps(List.of())).isEqualTo("[]");
  }

  @Test
  void floatsAreWrittenAsPythonsReprWritesThem() {
    assertThat(CanonicalKey.dumps(List.of(2.5, 100.0, 1e16, 1.5e-5, 0.0001, -0.0, 0.0, -3.25)))
        .isEqualTo("[2.5, 100.0, 1e+16, 1.5e-05, 0.0001, -0.0, 0.0, -3.25]");
    assertThat(CanonicalKey.pyFloat(Double.NaN)).isEqualTo("NaN");
    assertThat(CanonicalKey.pyFloat(Double.POSITIVE_INFINITY)).isEqualTo("Infinity");
    assertThat(CanonicalKey.pyFloat(Double.NEGATIVE_INFINITY)).isEqualTo("-Infinity");
    assertThat(CanonicalKey.pyFloat(1.2345678901234567e20)).isEqualTo("1.2345678901234567e+20");
  }

  @Test
  void aValueOfAnotherTypeIsWrittenAsItsText() {
    assertThat(CanonicalKey.dumps(List.of(7L))).isEqualTo("[\"7\"]");
  }
}
