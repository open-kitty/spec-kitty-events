package org.speckitty.missionstatus.domain.readmodel.cursor;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Pattern;
import org.speckitty.missionstatus.domain.fold.HistoryItem;

/**
 * The cursor of a history page (FR-021, FR-022, SC-011): the {@code event_id} of the last record served, which is unique among the
 * records (Q-4), so the next page continues right after it in the request's order. Opaque to clients: base64url without padding of the
 * {@code event_id}.
 */
public record HistoryCursor(String eventId) {

  private static final Pattern FORM = Pattern.compile("^[0-9A-HJKMNP-TV-Z]{26}$");

  /** The cursor naming {@code item}. */
  public static HistoryCursor of(HistoryItem item) {
    return new HistoryCursor(item.eventId());
  }

  public String encode() {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(eventId.getBytes(StandardCharsets.US_ASCII));
  }

  /**
   * The cursor {@code text} names.
   *
   * @throws InvalidHistoryCursor a text this service did not issue
   */
  public static HistoryCursor decode(String text) {
    if (text == null || text.isEmpty() || text.length() > 128) throw new InvalidHistoryCursor();
    String decoded;
    try {
      decoded = new String(Base64.getUrlDecoder().decode(text), StandardCharsets.US_ASCII);
    } catch (IllegalArgumentException notBase64) {
      throw new InvalidHistoryCursor();
    }
    if (!FORM.matcher(decoded).matches()) throw new InvalidHistoryCursor();
    return new HistoryCursor(decoded);
  }

  /** Where {@code item} lies against this position in record order: negative before it, zero at it, positive after it. */
  public int compareTo(HistoryItem item) {
    return item.eventId().compareTo(eventId);
  }
}
