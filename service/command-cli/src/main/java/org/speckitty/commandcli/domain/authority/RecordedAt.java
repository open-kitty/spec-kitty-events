package org.speckitty.commandcli.domain.authority;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.regex.Pattern;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.speckitty.missionstatus.domain.model.FactForm;

/**
 * The producer's gate on the {@code at} of a new transition row (spec-kitty-events#380). Continuity places the row after the work package's last row in
 * {@code (at, event_id)} order with {@code at} compared as text, so an {@code at} is accepted only in the one spelling whose text order is its
 * instant order: an RFC 3339 date-time, each field range-checked as an operational fact's {@code at} is ({@link FactForm#instant}), with an
 * upper-case {@code T} and the UTC offset written {@code +00:00}, which is what Core writes (an aware UTC {@code datetime.isoformat()}) and
 * what the package's goldens hold. A lower-case {@code t} or {@code z}, a {@code Z}, or another offset would each sort against the
 * {@code +00:00} rows by its spelling rather than its instant.
 *
 * <p>It must also be no more than {@link #TOLERANCE} ahead of the service's clock, read by the application and passed in as the write's
 * instant. A row with an {@code at} far in the future would sort after
 * every later row and refuse each later write to its work package as out of order for as long as it stays ahead, and no route of the service
 * removes a recorded row (the status-log repair completes or quarantines a torn tail only). The writer and the service share the host (the
 * service binds to loopback), so the tolerance covers the writer's batch stamps, not clock skew between machines; with it, a mistaken row
 * holds its work package for at most that long.
 *
 * <p>The package's reader accepts any non-empty text as {@code at}, so this is a gate on new rows only: a log that already holds another
 * spelling is read and folded as before.
 */
final class RecordedAt {
  /** How far ahead of the service's clock a new {@code at} may be. */
  static final Duration TOLERANCE = Duration.ofMinutes(5);
  /** The write instant of a judgement made without one (tests of the judgement only): no {@code at} is ahead of it. */
  static final Instant UNBOUNDED = Instant.MAX;

  private static final Pattern CANONICAL_UTC = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]{1,9})?\\+00:00");
  private static final String MESSAGE =
      "The row's at must be an RFC 3339 UTC date-time written with an upper-case T and the offset +00:00, no more than five minutes ahead"
          + " of the service clock: the record orders this work package's rows by at as text.";

  private static final String TIMESTAMP_MESSAGE =
      "The row's timestamp must be an RFC 3339 UTC date-time written with an upper-case T and the offset +00:00, no more than five minutes"
          + " ahead of the service clock.";

  /** The same refusal for a row of the decision envelope, which records its time in {@code at} (#427). */
  private static final String DECISION_AT_MESSAGE =
      "The row's at must be an RFC 3339 UTC date-time written with an upper-case T and the offset +00:00, no more than five minutes"
          + " ahead of the service clock.";

  private RecordedAt() {}

  /**
   * The same gate on the time of a new Mission-level row (spec-kitty-events#402), in the member its envelope records it in: {@code at} in
   * the decision envelope, {@code timestamp} otherwise, which the refusal names. One spelling of a time for every row the service writes,
   * and none far ahead of its clock.
   *
   * @param decisionEnvelope whether the row is of the decision envelope, whose time is its {@code at}
   */
  static Optional<Refusal> checkTimestamp(Object time, boolean decisionEnvelope, Instant now) {
    String message = decisionEnvelope ? DECISION_AT_MESSAGE : TIMESTAMP_MESSAGE;
    return check(time, now).map(refused -> new Refusal(RefusalCode.REQUEST_MALFORMED, null, message, message, null));
  }

  /** Whether {@code at} is written in the canonical UTC spelling, each field range-checked; the clock is not consulted. */
  static boolean form(Object at) {
    return FactForm.instant(at) && CANONICAL_UTC.matcher((String) at).matches();
  }

  /**
   * The refusal of a new row's {@code at} on a work package held by continuity, or empty when it is in form and not more than {@link
   * #TOLERANCE} ahead of {@code now}, the write's instant. The authority reads no clock: the application passes the instant in.
   */
  static Optional<Refusal> check(Object at, Instant now) {
    if (!form(at) || now.isBefore(instant((String) at).minus(TOLERANCE))) {
      return Optional.of(new Refusal(RefusalCode.REQUEST_MALFORMED, null, MESSAGE, MESSAGE, null));
    }
    return Optional.empty();
  }

  /**
   * The instant of a canonical {@code at}. {@link FactForm#instant} does not check the day against the month, so {@code 2026-02-30} is in
   * form but has no instant: it reads as unbounded, and so is refused.
   */
  private static Instant instant(String at) {
    try {
      return OffsetDateTime.parse(at).toInstant();
    } catch (DateTimeParseException impossible) {
      return Instant.MAX;
    }
  }
}
