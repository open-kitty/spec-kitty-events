package org.speckitty.commandcli.domain.authority;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.speckitty.missionstatus.domain.model.PyText;

/**
 * The two form rules of a referenced row (spec-kitty-events#377, 13.0.0), as the package states them: an open state name
 * ({@code diary.open_state_name}) and a definition reference ({@code diary.DefinitionRef.from_dict}). Events checks the form only: a
 * name is never checked against a lifecycle (wayfinder ADR-0008 §3, §4, §7).
 *
 * <p>Python's {@code str.isprintable} refuses every code point of the Unicode categories Other (Cc, Cf, Cs, Co, Cn) and Separator (Zl,
 * Zp, Zs) except the ASCII space, and every code point {@code str.isspace} accepts lies in those categories too. The categories are the
 * JVM's (a newer Unicode version than an older CPython's), so a code point assigned after the reader's Unicode version is accepted here
 * and refused by that reader; no such name is known to be in use.
 *
 * <p>The whitespace half of {@code open_state_name} is spelled out as the package spells it ({@code definition_reference.WHITESPACE}, the
 * code points {@code str.isspace} accepts), never {@code \s}: Java reads {@code \s} as ASCII whitespace only.
 */
public final class OpenNames {
  private static final List<String> DEFINITION_KEYS = List.of("lifecycle_id", "definition_ref", "revision");
  /** {@code definition_reference.WHITESPACE}: every code point Python's {@code str.isspace} accepts. */
  private static final Pattern WHITESPACE =
      Pattern.compile("[\\u0009-\\u000d\\u001c-\\u001f\\u0020\\u0085\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000]");

  private OpenNames() {}

  /**
   * {@code open_state_name}: a non-empty string with no whitespace ({@code str.isspace}) and no non-printable character
   * ({@code str.isprintable}). The rule of a transition row's state names and of an annotation's subtask statuses alike (#382): a name is
   * recorded as written, never checked against a vocabulary.
   */
  public static boolean stateName(Object value) {
    return value instanceof String name && !name.isEmpty() && !WHITESPACE.matcher(name).find() && name.codePoints().allMatch(OpenNames::printable);
  }

  /** {@code DefinitionRef.from_dict}: an object of exactly the three keys, each a non-empty, printable string without surrounding whitespace. */
  public static boolean definition(Object value) {
    if (!(value instanceof Map<?, ?> map) || map.size() != DEFINITION_KEYS.size() || !map.keySet().containsAll(DEFINITION_KEYS)) {
      return false;
    }
    return DEFINITION_KEYS.stream().allMatch(key -> definitionString(map.get(key)));
  }

  private static boolean definitionString(Object value) {
    return value instanceof String text && !text.isEmpty() && PyText.strip(text).equals(text)
        && text.codePoints().allMatch(OpenNames::printable);
  }

  /** Python's {@code str.isprintable} for one code point. */
  static boolean printable(int point) {
    if (point == ' ') return true;
    return switch (Character.getType(point)) {
      case Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED,
          Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SPACE_SEPARATOR -> false;
      default -> true;
    };
  }
}
