package org.speckitty.missionstatus.domain.wire;

import java.util.regex.Pattern;

/**
 * The form of an {@code event_id} (FR-026): a ULID, exactly 26 characters of Crockford's base 32, upper case, nothing before or after, the
 * first of them {@code 0} to {@code 7}. Twenty-six characters of base 32 hold 130 bits; a ULID is 128, so a first character above {@code 7}
 * names no ULID. Such an id would sort after every id the service can mint and fix the record order and the Mission position for good, so a
 * line carrying one is unparseable, like any other damaged line, and is corrected by hand.
 */
public final class EventIds {

  public static final Pattern FORM = Pattern.compile("^[0-7][0-9A-HJKMNP-TV-Z]{25}$");

  /**
   * The all-zero ULID (Q-7): the event stream's point before every row. A read ledger holding no row serves it as its overview's {@code
   * streamCursor}, and a resume from it delivers every row of the ledger from the start, whatever the ledger holds. It is a valid {@code
   * event_id} but never a row's: the service mints every id above it.
   */
  public static final String ZERO = "00000000000000000000000000";

  private EventIds() {}

  public static boolean valid(String text) {
    return text != null && FORM.matcher(text).matches();
  }
}
