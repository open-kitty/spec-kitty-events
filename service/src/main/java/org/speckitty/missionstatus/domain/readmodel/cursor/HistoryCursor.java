package org.speckitty.missionstatus.domain.readmodel.cursor;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.speckitty.missionstatus.domain.fold.HistoryItem;

/**
 * The cursor of a history page (FR-021, FR-022, SC-011): the full position of the last item served, its {@code event_id} and its
 * {@code seq}, so the next page continues right after it in the request's order and a page boundary inside lines that share an
 * {@code event_id} loses none. Opaque to clients: base64url without padding of {@code <event_id>.<seq>}.
 */
public record HistoryCursor(String eventId, long seq) {

  private static final Pattern FORM = Pattern.compile("^([0-9A-HJKMNP-TV-Z]{26})\\.([1-9][0-9]{0,15})$");

  /** The cursor naming {@code item}. */
  public static HistoryCursor of(HistoryItem item) {
    return new HistoryCursor(item.eventId(), item.seq());
  }

  public String encode() {
    return Base64.getUrlEncoder().withoutPadding().encodeToString((eventId + "." + seq).getBytes(StandardCharsets.US_ASCII));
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
    Matcher matcher = FORM.matcher(decoded);
    if (!matcher.matches()) throw new InvalidHistoryCursor();
    return new HistoryCursor(matcher.group(1), Long.parseLong(matcher.group(2)));
  }

  /** Where {@code item} lies against this position in record order: negative before it, zero at it, positive after it. */
  public int compareTo(HistoryItem item) {
    int byId = item.eventId().compareTo(eventId);
    return byId != 0 ? byId : Long.compare(item.seq(), seq);
  }
}
