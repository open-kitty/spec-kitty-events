package org.speckitty.missionstatus.domain.model;

import java.util.regex.Pattern;

/**
 * The one form rule of the strings of a {@code definition} (13.0.0, #402), as the package states it: {@code diary.definition_string}, whose
 * schema form is {@code definition_reference.DEFINITION_STRING_PATTERN}. A definition string is non-empty, neither starts nor ends with a
 * character Python's {@code str.isspace} accepts, and holds no C0 or C1 control, no DEL and no line or paragraph separator (U+2028,
 * U+2029). Anything else is stored as written, a NO-BREAK SPACE, a soft hyphen or another format character inside a free label included:
 * Events never interprets the value. The read codec and the write service's form check both apply it here, so the package, its schemas, the
 * Java binding and both services accept the same strings (the rule was Python's {@code str.isprintable} before, which refused more than the
 * schemas did).
 */
public final class DefinitionString {

  /** {@code definition_reference.WHITESPACE}: every code point Python's {@code str.isspace} accepts, all in the Basic Multilingual Plane. */
  private static final Pattern WHITESPACE =
      Pattern.compile("[\\u0009-\\u000d\\u001c-\\u001f\\u0020\\u0085\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000]");

  /** The characters a definition string may not hold: C0 and C1 controls, DEL, and the line and paragraph separators. */
  private static final Pattern REFUSED = Pattern.compile("[\\u0000-\\u001f\\u007f-\\u009f\\u2028\\u2029]");

  private DefinitionString() {}

  /** Whether {@code value} is a definition string by {@code diary.definition_string}. */
  public static boolean test(Object value) {
    // the whitespace class holds BMP characters only, so the first and the last char decide
    return value instanceof String text && !text.isEmpty() && !WHITESPACE.matcher(text.substring(0, 1)).matches()
        && !WHITESPACE.matcher(text.substring(text.length() - 1)).matches() && !REFUSED.matcher(text).find();
  }
}
