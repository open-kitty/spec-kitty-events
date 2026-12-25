package org.speckitty.missionstatus.domain.model;

/** The few Python {@code str} behaviours the oracle relies on, kept in one place. */
public final class PyText {

  private PyText() {}

  private static boolean isPyWhitespace(int c) {
    return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0x85;
  }

  /** {@code not (value or "").strip()}. */
  public static boolean isBlank(String value) {
    return value == null || value.codePoints().allMatch(PyText::isPyWhitespace);
  }

  /** {@code value.strip()} for a non-null value. */
  public static String strip(String value) {
    int start = 0;
    int end = value.length();
    while (start < end && isPyWhitespace(value.charAt(start))) {
      start++;
    }
    while (end > start && isPyWhitespace(value.charAt(end - 1))) {
      end--;
    }
    return value.substring(start, end);
  }

  /** The oracle's {@code _optional_text}: an empty string is absent. */
  public static String nullIfEmpty(String value) {
    return value == null || value.isEmpty() ? null : value;
  }

  /**
   * The JSON text of a string as Python's {@code json.dumps} writes it with its defaults ({@code ensure_ascii}): quoted, with {@code "},
   * {@code \\} and the five short escapes, and every other character outside {@code ' '..'~'} as a {@code \\uXXXX} escape of its UTF-16
   * unit. Ordering by it is ordering by Python's {@code json.dumps} of the value.
   */
  public static String jsonQuote(String text) {
    StringBuilder out = new StringBuilder(text.length() + 2);
    out.append('"');
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      switch (c) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        case '\b' -> out.append("\\b");
        case '\f' -> out.append("\\f");
        default -> {
          if (c >= ' ' && c <= '~') {
            out.append(c);
          } else {
            out.append(String.format("\\u%04x", (int) c));
          }
        }
      }
    }
    return out.append('"').toString();
  }

  /**
   * Whether Python's {@code str.isprintable()} holds for one code point: it is not in a general category Other ({@code Cc}, {@code Cf},
   * {@code Cs}, {@code Co}, {@code Cn}) or Separator ({@code Zs}, {@code Zl}, {@code Zp}), except the ASCII space. The Unicode version
   * is the JDK's, which can differ from the CPython that wrote a row for a code point assigned in between.
   */
  public static boolean isPrintable(int codePoint) {
    if (codePoint == ' ') {
      return true;
    }
    return switch (Character.getType(codePoint)) {
      case Character.CONTROL,
          Character.FORMAT,
          Character.SURROGATE,
          Character.PRIVATE_USE,
          Character.UNASSIGNED,
          Character.SPACE_SEPARATOR,
          Character.LINE_SEPARATOR,
          Character.PARAGRAPH_SEPARATOR -> false;
      default -> true;
    };
  }

  /**
   * {@code diary.open_state_name}: a non-empty text in which no character is whitespace or non-printable (so no character of the general
   * categories Other and Separator, the ASCII space included). Nothing else is checked: the vocabulary is the definition's.
   */
  public static boolean isOpenStateName(String value) {
    return value != null && !value.isEmpty() && value.codePoints().allMatch(cp -> cp != ' ' && !isPyWhitespace(cp) && isPrintable(cp));
  }
}
