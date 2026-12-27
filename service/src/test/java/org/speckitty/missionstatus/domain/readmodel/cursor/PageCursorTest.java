package org.speckitty.missionstatus.domain.readmodel.cursor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** The page cursor (#418): {@code v2.} and the URL-safe base64, unpadded, of the last listed Mission's id. */
class PageCursorTest {

  private static final String ID = "01J01000000000000000000001";
  private static final String PINNED = "v2.MDFKMDEwMDAwMDAwMDAwMDAwMDAwMDAwMDE";

  private static void assertRefused(String cursor, InvalidPageCursor.Reason reason) {
    assertThatThrownBy(() -> PageCursor.decode(cursor)).isInstanceOfSatisfying(InvalidPageCursor.class, e -> assertThat(e.reason()).isEqualTo(reason));
  }

  private static String forged(String text) {
    return "v2." + Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void encodingIsStatelessAndPinnedToTheSpecifiedFormAndRoundTrips() {
    assertThat(PageCursor.encode(ID)).isEqualTo(PINNED);
    assertThat(PageCursor.decode(PINNED).missionId()).isEqualTo(ID);
  }

  @Test
  void anEmptyCursorAndOneOfAnotherVersionAreRefused() {
    assertRefused("", InvalidPageCursor.Reason.EMPTY);
    assertRefused(null, InvalidPageCursor.Reason.EMPTY);
    assertRefused("abc", InvalidPageCursor.Reason.WRONG_VERSION);
    assertRefused("v1." + PINNED.substring(3), InvalidPageCursor.Reason.WRONG_VERSION);
  }

  @Test
  void textThatIsNotCanonicalBase64OrNotUtf8IsRefused() {
    assertRefused("v2.!!!not-base64!!!", InvalidPageCursor.Reason.NOT_BASE64);
    assertRefused(PINNED + "=", InvalidPageCursor.Reason.NOT_BASE64);
    assertRefused("v2." + Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[] {(byte) 0xC3, (byte) 0x28}), InvalidPageCursor.Reason.NOT_UTF8);
  }

  @Test
  void aPositionThatIsNoMissionIdIsRefused() {
    assertRefused("v2.", InvalidPageCursor.Reason.UNLISTED);
    assertRefused(forged(ID.toLowerCase(java.util.Locale.ROOT)), InvalidPageCursor.Reason.UNLISTED);
    assertRefused(forged("2026-09-01T10:00:00+00:00\n" + ID + "\nkitty-specs/x"), InvalidPageCursor.Reason.UNLISTED);
  }

  @Test
  void aValueOverFiveHundredAndTwelveCharactersIsRefused() {
    assertRefused("v2." + "A".repeat(597), InvalidPageCursor.Reason.TOO_LONG);
  }
}
