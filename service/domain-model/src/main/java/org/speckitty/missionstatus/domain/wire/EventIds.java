package org.speckitty.missionstatus.domain.wire;

import java.util.regex.Pattern;

/** The form of an {@code event_id} (FR-026): exactly 26 characters of Crockford's base 32, upper case, nothing before or after. */
public final class EventIds {

  public static final Pattern FORM = Pattern.compile("^[0-9A-HJKMNP-TV-Z]{26}$");

  private EventIds() {}

  public static boolean valid(String text) {
    return text != null && FORM.matcher(text).matches();
  }
}
