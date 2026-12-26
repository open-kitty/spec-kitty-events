package org.speckitty.missionstatus.domain.model;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The ordering key of an operational fact and of a fact reading report, until #436's WP04 replaces the read fold: {@code json.dumps(value,
 * sort_keys=True)} of the decoded value ({@code Map}, {@code List}, {@code String}, {@code BigInteger}, {@code Double}, {@code Boolean},
 * null), with Python's default separators and {@code ensure_ascii}. The keys are compared as text by code point. A transition row is no
 * longer keyed here: stored lines are compared by their JCS form (#436, FR-025).
 */
public final class CanonicalKey {

  private CanonicalKey() {}

  /** {@code json.dumps(value, sort_keys=True)} of decoded JSON, with Python's default separators and {@code ensure_ascii}. */
  public static String dumps(Object value) {
    StringBuilder out = new StringBuilder();
    dump(value, out);
    return out.toString();
  }

  // ---- json.dumps(sort_keys=True), default separators, ensure_ascii ----------------------------------------------------------

  @SuppressWarnings("unchecked")
  private static void dump(Object value, StringBuilder out) {
    switch (value) {
      case null -> out.append("null");
      case Boolean flag -> out.append(flag ? "true" : "false");
      case BigInteger integer -> out.append(integer);
      case Double number -> out.append(pyFloat(number));
      case String string -> quote(string, out);
      case List<?> list -> {
        out.append('[');
        for (int i = 0; i < list.size(); i++) {
          if (i > 0) {
            out.append(", ");
          }
          dump(list.get(i), out);
        }
        out.append(']');
      }
      case Map<?, ?> map -> {
        List<String> keys = new ArrayList<>((java.util.Set<String>) map.keySet());
        keys.sort(CodePoints::compare);
        out.append('{');
        for (int i = 0; i < keys.size(); i++) {
          if (i > 0) {
            out.append(", ");
          }
          quote(keys.get(i), out);
          out.append(": ");
          dump(map.get(keys.get(i)), out);
        }
        out.append('}');
      }
      default -> quote(String.valueOf(value), out);
    }
  }

  private static void quote(String text, StringBuilder out) {
    out.append(PyText.jsonQuote(text));
  }

  /** Python's {@code float.__repr__}: the shortest digits, scientific below 1e-4 and from 1e16. */
  public static String pyFloat(double number) {
    if (Double.isNaN(number)) {
      return "NaN";
    }
    if (Double.isInfinite(number)) {
      return number > 0 ? "Infinity" : "-Infinity";
    }
    if (number == 0.0) {
      return 1 / number < 0 ? "-0.0" : "0.0";
    }
    BigDecimal decimal = new BigDecimal(Double.toString(Math.abs(number))).stripTrailingZeros();
    String digits = decimal.unscaledValue().toString();
    int exponent = digits.length() - decimal.scale() - 1;
    String sign = number < 0 ? "-" : "";
    if (exponent < -4 || exponent >= 16) {
      String mantissa = digits.length() == 1 ? digits : digits.charAt(0) + "." + digits.substring(1);
      return sign + mantissa + "e" + (exponent < 0 ? "-" : "+") + String.format("%02d", Math.abs(exponent));
    }
    String plain = decimal.toPlainString();
    return sign + (plain.contains(".") ? plain : plain + ".0");
  }
}
