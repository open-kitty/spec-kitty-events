package org.speckitty.missionstatus.domain.wire;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A row's {@code at} (FR-026): the time the writer asserts the recorded occurrence happened, written
 * {@code YYYY-MM-DDTHH:MM:SS[.f{1,9}]+00:00} with every field range-checked, and compared as an instant wherever it is compared. It does not
 * order records ({@code event_id} does, FR-020) and is never compared with the service clock: a delayed observation is legitimate.
 */
public final class OccurrenceTime {

  /** The profile; the contract's {@code Instant} pattern states the same text. */
  public static final Pattern FORM =
      Pattern.compile("^([0-9]{4})-([0-9]{2})-([0-9]{2})T([0-9]{2}):([0-9]{2}):([0-9]{2})(?:\\.([0-9]{1,9}))?\\+00:00$");

  private OccurrenceTime() {}

  /** The instant {@code text} names, or empty when it is not of the profile or a field is out of range (a 30 February, an hour 24). */
  public static Optional<Instant> parse(String text) {
    if (text == null) return Optional.empty();
    Matcher m = FORM.matcher(text);
    if (!m.matches()) return Optional.empty();
    try {
      LocalDate date = LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
      String fraction = m.group(7) == null ? "" : m.group(7);
      int nanos = fraction.isEmpty() ? 0 : Integer.parseInt(fraction + "0".repeat(9 - fraction.length()));
      LocalTime time = LocalTime.of(Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)), nanos);
      return Optional.of(LocalDateTime.of(date, time).toInstant(ZoneOffset.UTC));
    } catch (DateTimeException outOfRange) {
      return Optional.empty();
    }
  }

  /** Whether {@code text} is an {@code at} of the profile. */
  public static boolean valid(String text) {
    return parse(text).isPresent();
  }
}
