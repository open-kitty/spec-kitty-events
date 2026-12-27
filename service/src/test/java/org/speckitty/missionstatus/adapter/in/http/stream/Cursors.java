package org.speckitty.missionstatus.adapter.in.http.stream;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The resume point a ledger text has after a number of its terminated lines (Q-6): the {@code event_id} of the last of them that holds
 * one, read from the raw text, so no expected id is read back from the code under test. It is what the contract says an event's id is.
 */
final class Cursors {

  private static final Pattern EVENT_ID = Pattern.compile("\"event_id\"\\s*:\\s*\"([0-9A-HJKMNP-TV-Z]{26})\"");

  private Cursors() {}

  static String after(String ledger, int lines) {
    String[] parts = ledger.split("(?<=\n)");
    String last = null;
    for (int i = 0; i < lines; i++) {
      Matcher matcher = EVENT_ID.matcher(parts[i]);
      if (matcher.find()) {
        last = matcher.group(1);
      }
    }
    return last;
  }

  static String text(String ledger, int lines) {
    return after(ledger, lines);
  }
}
