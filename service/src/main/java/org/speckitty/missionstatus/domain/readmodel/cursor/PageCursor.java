package org.speckitty.missionstatus.domain.readmodel.cursor;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * The position after the last returned item of a listing: {@code v2.} plus the URL-safe base64, without padding, of the UTF-8 text of
 * that item's {@code missionId}. The listing is ordered by {@code missionId} alone (spec-kitty-events#418: the ledgers of the storage, one
 * per Mission id), so the id is the whole position, and a walk resumes after it even when that Mission is gone. Stateless and
 * deterministic; at most 512 characters. A {@code v1.} cursor (the listing ordered by {@code createdAt}, read from {@code meta.json}) is
 * refused.
 */
public record PageCursor(String missionId) {

  private static final String PREFIX = "v2.";
  private static final int MAX_LENGTH = 512;
  private static final Pattern MISSION_ID = Pattern.compile("[0-9A-HJKMNP-TV-Z]{26}");

  public static String encode(String missionId) {
    return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(missionId.getBytes(StandardCharsets.UTF_8));
  }

  public static PageCursor decode(String cursor) {
    if (cursor == null || cursor.isEmpty()) {
      throw new InvalidPageCursor(InvalidPageCursor.Reason.EMPTY);
    }
    if (!cursor.startsWith(PREFIX)) {
      throw new InvalidPageCursor(InvalidPageCursor.Reason.WRONG_VERSION);
    }
    if (cursor.length() > MAX_LENGTH) {
      throw new InvalidPageCursor(InvalidPageCursor.Reason.TOO_LONG);
    }
    String text = utf8(base64(cursor.substring(PREFIX.length())));
    if (!MISSION_ID.matcher(text).matches()) {
      throw new InvalidPageCursor(InvalidPageCursor.Reason.UNLISTED);
    }
    return new PageCursor(text);
  }

  /** Decode, then require the canonical form: one text has exactly one cursor. */
  private static byte[] base64(String body) {
    try {
      byte[] bytes = Base64.getUrlDecoder().decode(body);
      if (!Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(body)) {
        throw new InvalidPageCursor(InvalidPageCursor.Reason.NOT_BASE64);
      }
      return bytes;
    } catch (IllegalArgumentException notBase64) {
      throw new InvalidPageCursor(InvalidPageCursor.Reason.NOT_BASE64);
    }
  }

  /** Strict UTF-8: a decode that substitutes anything does not round-trip to the same bytes. */
  private static String utf8(byte[] bytes) {
    String text = new String(bytes, StandardCharsets.UTF_8);
    if (!Arrays.equals(text.getBytes(StandardCharsets.UTF_8), bytes)) {
      throw new InvalidPageCursor(InvalidPageCursor.Reason.NOT_UTF8);
    }
    return text;
  }
}
