package org.speckitty.missionstatus.domain.redaction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Member names that denote a credential (spec-kitty-events#411, Operator decision of 26 December 2026, "Also drop secret-ish names"): a
 * member of a lane row's {@code evidence} or {@code review_result} so named is left out, whatever its value.
 *
 * <p>The rule. The name is cut into segments at every character that is neither a letter nor a digit ({@code _}, {@code -}, {@code .},
 * a space, ...) and at camelCase boundaries (before an upper-case letter that follows a lower-case letter or a digit, and before the last
 * upper-case letter of a run that a lower-case letter follows: {@code APIKey} is {@code API Key}); segments are compared in lower case. The
 * name denotes a credential when
 *
 * <ul>
 *   <li>its last segment is {@code password}, {@code passwd}, {@code secret}, {@code token}, {@code apikey}, {@code credential} or
 *       {@code credentials}; or
 *   <li>its last two segments are {@code api key}, {@code private key}, {@code access key}, {@code client secret} or {@code auth token}.
 * </ul>
 *
 * Only the last segment, or the last pair, counts: a name in which such a word qualifies another ({@code token_count},
 * {@code api_key_present}, {@code secret_santa}, {@code tokens_used}, {@code password_hint}) names something about a credential, not the
 * credential itself, and is served.
 */
final class CredentialNames {

  private static final Set<String> LAST = Set.of("password", "passwd", "secret", "token", "apikey", "credential", "credentials");
  private static final Set<String> LAST_PAIR = Set.of("api key", "private key", "access key", "client secret", "auth token");

  private CredentialNames() {}

  /** Whether {@code name} denotes a credential by the rule of the class comment. */
  static boolean denotesCredential(String name) {
    List<String> segments = segments(name);
    if (segments.isEmpty()) {
      return false;
    }
    int last = segments.size() - 1;
    if (LAST.contains(segments.get(last))) {
      return true;
    }
    return last > 0 && LAST_PAIR.contains(segments.get(last - 1) + " " + segments.get(last));
  }

  /** The name's segments, in lower case. */
  static List<String> segments(String name) {
    List<String> segments = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    int[] points = name.codePoints().toArray();
    for (int i = 0; i < points.length; i++) {
      int point = points[i];
      if (!Character.isLetterOrDigit(point)) {
        flush(current, segments);
        continue;
      }
      if (Character.isUpperCase(point) && i > 0 && !current.isEmpty()) {
        int previous = points[i - 1];
        boolean afterLowerOrDigit = Character.isLowerCase(previous) || Character.isDigit(previous);
        boolean endsUpperRun = Character.isUpperCase(previous) && i + 1 < points.length && Character.isLowerCase(points[i + 1]);
        if (afterLowerOrDigit || endsUpperRun) {
          flush(current, segments);
        }
      }
      current.appendCodePoint(point);
    }
    flush(current, segments);
    return segments;
  }

  private static void flush(StringBuilder current, List<String> segments) {
    if (!current.isEmpty()) {
      segments.add(current.toString().toLowerCase(Locale.ROOT));
      current.setLength(0);
    }
  }
}
