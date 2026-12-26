package org.speckitty.commandcli.domain.authority;

import java.util.Optional;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.speckitty.missionstatus.domain.wire.OccurrenceTime;

/**
 * The form of the time of a new Mission-level row (spec-kitty-events#402), in the member its envelope records it in: {@code at} in the
 * decision envelope, {@code timestamp} otherwise. It must be of the {@code at} profile ({@link OccurrenceTime}): an RFC 3339 date-time with
 * an upper-case {@code T} and the offset {@code +00:00}, each field range-checked. It is the occurrence time the writer asserts, never
 * compared with the service's clock or with other rows' (FR-026).
 */
final class RecordedAt {

  private static final String TIMESTAMP_MESSAGE =
      "The row's timestamp must be an RFC 3339 UTC date-time written with an upper-case T and the offset +00:00.";

  /** The same refusal for a row of the decision envelope, which records its time in {@code at} (#427). */
  private static final String DECISION_AT_MESSAGE =
      "The row's at must be an RFC 3339 UTC date-time written with an upper-case T and the offset +00:00.";

  private RecordedAt() {}

  /** The refusal of a Mission-level row's time, or empty when it is of the profile. */
  static Optional<Refusal> checkTimestamp(Object time, boolean decisionEnvelope) {
    if (time instanceof String text && OccurrenceTime.valid(text)) return Optional.empty();
    String message = decisionEnvelope ? DECISION_AT_MESSAGE : TIMESTAMP_MESSAGE;
    return Optional.of(new Refusal(RefusalCode.REQUEST_MALFORMED, null, message, message, null));
  }
}
