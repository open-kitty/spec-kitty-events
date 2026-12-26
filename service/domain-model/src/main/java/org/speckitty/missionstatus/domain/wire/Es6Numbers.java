package org.speckitty.missionstatus.domain.wire;

import java.io.IOException;
import org.erdtman.jcs.NumberToJSON;

/**
 * Numbers in ECMAScript's {@code Number::toString} form (ECMA-262 section 7.1.12.1), the form RFC 8785 section 3.2.2.3 writes: through
 * {@code io.github.erdtman:java-json-canonicalization}'s {@link NumberToJSON}, with {@link #formatInRepo} as the fallback should the
 * library refuse a finite value. Both are held to the RFC 8785 vectors and to the same sample of binary64 values by the tests
 * ({@code Es6NumbersTest}), so either may write a line.
 */
public final class Es6Numbers {

  private Es6Numbers() {}

  /** The ES6 form of a finite {@code value}. */
  public static String format(double value) {
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException("JSON has no non-finite number");
    }
    try {
      return NumberToJSON.serializeNumber(value);
    } catch (IOException | RuntimeException refused) {
      return formatInRepo(value);
    }
  }

  /**
   * The in-repo formatter: the shortest decimal digits that round-trip ({@link Double#toString}, exact since JDK 19, JDK-4511638), laid out
   * by ECMA-262's rules. {@link Double#toString} writes {@link Double#MIN_VALUE} as {@code 4.9E-324}, one digit longer than the shortest
   * form, so that value is written {@code 5e-324} here (the only such case among 200,000 sampled values, WP01 section 5).
   */
  static String formatInRepo(double value) {
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException("JSON has no non-finite number");
    }
    if (value == 0) return "0";
    if (value < 0) return "-" + formatInRepo(-value);
    if (value == Double.MIN_VALUE) return "5e-324";
    String java = Double.toString(value);
    int e = java.indexOf('E');
    String mantissa = e < 0 ? java : java.substring(0, e);
    int exponent = e < 0 ? 0 : Integer.parseInt(java.substring(e + 1));
    int point = mantissa.indexOf('.');
    StringBuilder digits = new StringBuilder(mantissa.substring(0, point)).append(mantissa.substring(point + 1));
    int n = point + exponent;
    while (digits.length() > 1 && digits.charAt(0) == '0') {
      digits.deleteCharAt(0);
      n--;
    }
    while (digits.length() > 1 && digits.charAt(digits.length() - 1) == '0') {
      digits.deleteCharAt(digits.length() - 1);
    }
    return layout(digits.toString(), n);
  }

  /** ECMA-262 7.1.12.1 steps 6-10 for the digits {@code s} (k of them, no leading or trailing zero) and the decimal exponent {@code n}. */
  private static String layout(String s, int n) {
    int k = s.length();
    if (k <= n && n <= 21) return s + "0".repeat(n - k);
    if (0 < n && n <= 21) return s.substring(0, n) + "." + s.substring(n);
    if (-6 < n && n <= 0) return "0." + "0".repeat(-n) + s;
    int exponent = n - 1;
    String sign = exponent < 0 ? "-" : "+";
    String head = k == 1 ? s : s.charAt(0) + "." + s.substring(1);
    return head + "e" + sign + Math.abs(exponent);
  }
}
