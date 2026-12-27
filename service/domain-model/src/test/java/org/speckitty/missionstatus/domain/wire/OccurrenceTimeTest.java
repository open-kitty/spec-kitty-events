package org.speckitty.missionstatus.domain.wire;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The {@code at} profile of FR-026 and the {@code event_id} form. */
class OccurrenceTimeTest {

  @ParameterizedTest
  @ValueSource(strings = {"2026-12-26T10:00:00+00:00", "2026-12-26T10:00:00.1+00:00", "2026-12-26T10:00:00.123456789+00:00",
      "2024-02-29T23:59:59+00:00", "0001-01-01T00:00:00+00:00", "9999-12-31T23:59:59.999999999+00:00"})
  void acceptsTheProfile(String text) {
    assertThat(OccurrenceTime.valid(text)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"2026-12-26T10:00:00Z", "2026-12-26t10:00:00+00:00", "2026-12-26T10:00:00+01:00", "2026-12-26T10:00:00-00:00",
      "2026-12-26T10:00:00.+00:00", "2026-12-26T10:00:00.1234567890+00:00", "2026-12-26 10:00:00+00:00", "2026-12-26T10:00+00:00",
      "2025-02-29T00:00:00+00:00", "2026-13-01T00:00:00+00:00", "2026-12-26T24:00:00+00:00", "2026-12-26T10:60:00+00:00",
      "2026-12-26T10:00:60+00:00", "2026-12-26T10:00:00+00:00\n", "\uff12026-12-26T10:00:00+00:00", ""})
  void refusesAnythingElse(String text) {
    assertThat(OccurrenceTime.valid(text)).isFalse();
  }

  @Test
  void comparesAsAnInstantNotAsText() {
    Instant early = OccurrenceTime.parse("2026-12-26T10:00:00.5+00:00").orElseThrow();
    Instant late = OccurrenceTime.parse("2026-12-26T10:00:00.10+00:00").orElseThrow();

    assertThat("2026-12-26T10:00:00.5+00:00").isGreaterThan("2026-12-26T10:00:00.10+00:00");
    assertThat(early).isAfter(late);
    assertThat(OccurrenceTime.parse(null)).isEmpty();
  }

  @Test
  void anEventIdIsExactlyTwentySixCrockfordCharactersThatNameAUlid() {
    assertThat(EventIds.valid("01KQZ3Y5V9W8X7Y6Z5A4B3C2D1")).isTrue();
    assertThat(EventIds.valid("7ZZZZZZZZZZZZZZZZZZZZZZZZZ")).as("the greatest ULID").isTrue();
    // above 2^128: no ULID, and it would sort after every id the service mints
    assertThat(EventIds.valid("8000000000000000000000000Z")).isFalse();
    assertThat(EventIds.valid("ZZZZZZZZZZZZZZZZZZZZZZZZZZ")).isFalse();
    assertThat(EventIds.valid("01KQZ3Y5V9W8X7Y6Z5A4B3C2D")).isFalse();
    assertThat(EventIds.valid("01KQZ3Y5V9W8X7Y6Z5A4B3C2DI")).isFalse();
    assertThat(EventIds.valid("01kqz3y5v9w8x7y6z5a4b3c2d1")).isFalse();
    assertThat(EventIds.valid("01KQZ3Y5V9W8X7Y6Z5A4B3C2D1\n")).isFalse();
    assertThat(EventIds.valid(null)).isFalse();
  }
}
