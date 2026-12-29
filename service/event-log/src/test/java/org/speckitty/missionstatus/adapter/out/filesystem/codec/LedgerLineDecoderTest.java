package org.speckitty.missionstatus.adapter.out.filesystem.codec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.fold.LedgerLine;
import org.speckitty.missionstatus.domain.model.TailClassification;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * Framing, hashing and tail classification of the read service's ledger lines, each line read by the rule both services share
 * ({@link StoredLine#read}, #436): blank, a stored row {@code {event_id, idempotency_key?, sent_at, activation_id?, row}}, or unparseable. Which stored rows a ledger
 * reads is the one fold's rule ({@code LineDecoder}, tested with the fold). Synthetic ULIDs only.
 */
class LedgerLineDecoderTest {

  private static final String TRANSITION =
      "{\"kind\":\"transition\",\"mission_id\":\"01HXYZ0000000000000000000M\",\"actor\":\"claude\",\"at\":\"2026-02-08T12:00:00+00:00\","
          + "\"definition\":{\"lifecycle_id\":\"software-dev\",\"definition_ref\":\"charter:software-dev\",\"revision\":\"1\"},\"evidence\":null,"
          + "\"execution_mode\":\"worktree\",\"force\":false,\"from_lane\":\"planned\",\"reason\":null,\"review_ref\":null,\"to_lane\":\"claimed\",\"wp_id\":\"WP01\"}";
  /** A stored work-package line (FR-006): the row nested under its event_id. */
  private static final String STATUS = "{\"event_id\":\"01HXYZ0000000000000000000B\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":" + TRANSITION + "}";
  /** A stored Mission-level row (FR-006). */
  private static final String LIFECYCLE = "{\"event_id\":\"01HXYZ0000000000000000000C\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{\"event_type\":\"MissionCreated\","
      + "\"mission_id\":\"01HXYZ0000000000000000000M\",\"at\":\"2026-02-08T11:00:00+00:00\",\"payload\":{}}}";
  private static final String IGNORED = "{\"event_type\":\"DecisionPointOpened\"}";

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static String sha256(byte[] data) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
  }

  private static StoredLine kindOf(String line) {
    return LedgerLineDecoder.decodeLine(1, bytes(line + "\n")).line();
  }

  // ---- framing, numbering, digest ---------------------------------------------------------------------------------------

  @Test
  void anEmptyLedgerHasNoLinesAndNoTail() {
    LedgerLineDecoder.Decoded decoded = LedgerLineDecoder.decode(new byte[0]);
    assertThat(decoded.lines()).isEmpty();
    assertThat(decoded.tail()).isEqualTo(TailClassification.NONE);
  }

  @Test
  void linesAreNumberedFromOneAndCarryTheDigestAndLengthOfTheirRawBytesIncludingTheNewline() throws Exception {
    byte[] first = bytes(STATUS + "\n");
    byte[] second = bytes(LIFECYCLE + "\n");
    byte[] all = concat(first, second);
    LedgerLineDecoder.Decoded decoded = LedgerLineDecoder.decode(all);
    assertThat(decoded.tail()).isEqualTo(TailClassification.NONE);
    assertThat(decoded.lines()).hasSize(2);
    LedgerLine one = decoded.lines().get(0);
    LedgerLine two = decoded.lines().get(1);
    assertThat(one.lineNumber()).isEqualTo(1);
    assertThat(two.lineNumber()).isEqualTo(2);
    // The tail reader's invariant is sha256(chunk + b"\n"): the newline is part of the hashed line.
    assertThat(one.rawLineSha256()).isEqualTo(sha256(first));
    assertThat(two.rawLineSha256()).isEqualTo(sha256(second));
    assertThat(one.byteLength()).isEqualTo(first.length);
    assertThat(two.byteLength()).isEqualTo(second.length);
    assertThat(one.line()).isInstanceOf(StoredLine.Stored.class);
    assertThat(two.line()).isInstanceOf(StoredLine.Stored.class);
    assertThat(one.missionId()).isEqualTo("01HXYZ0000000000000000000M");
  }

  @Test
  void aWindowStartsAtTheLineNumberTheCallerGives() {
    LedgerLineDecoder.Decoded decoded = LedgerLineDecoder.decode(bytes(STATUS + "\n" + IGNORED + "\n"), 41);
    assertThat(decoded.lines()).extracting(LedgerLine::lineNumber).containsExactly(41L, 42L);
    assertThatThrownBy(() -> LedgerLineDecoder.decode(new byte[0], 0)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aCrlfLedgerDiffersFromItsLfTwinInDigestAndLengthButNotInKindOrCount() throws Exception {
    byte[] lf = bytes(STATUS + "\n" + LIFECYCLE + "\n");
    byte[] crlf = bytes(STATUS + "\r\n" + LIFECYCLE + "\r\n");
    LedgerLineDecoder.Decoded lfDecoded = LedgerLineDecoder.decode(lf);
    LedgerLineDecoder.Decoded crlfDecoded = LedgerLineDecoder.decode(crlf);
    assertThat(crlfDecoded.lines()).hasSameSizeAs(lfDecoded.lines());
    for (int i = 0; i < lfDecoded.lines().size(); i++) {
      LedgerLine plain = lfDecoded.lines().get(i);
      LedgerLine windows = crlfDecoded.lines().get(i);
      assertThat(windows.line().getClass()).isEqualTo(plain.line().getClass());
      assertThat(windows.rawLineSha256()).isNotEqualTo(plain.rawLineSha256());
      assertThat(windows.byteLength()).isEqualTo(plain.byteLength() + 1);
    }
    // The digest is over the raw bytes including the carriage return.
    assertThat(crlfDecoded.lines().get(0).rawLineSha256()).isEqualTo(sha256(bytes(STATUS + "\r\n")));
  }

  @Test
  void aLoneCarriageReturnIsNotALineBreakHerePythonsUniversalNewlinesSplitAtIt() {
    // Python (read_text + splitlines) reads '{...}\r{...}\n' as two rows. A physical line is delimited by the newline byte only, which
    // is the stream cursor's definition, so this is one line that is not one JSON value. Decision D6, a known divergence.
    LedgerLineDecoder.Decoded decoded = LedgerLineDecoder.decode(bytes(IGNORED + "\r" + IGNORED + "\n"));
    assertThat(decoded.lines()).hasSize(1);
    assertThat(decoded.lines().get(0).line()).isInstanceOf(StoredLine.Unparseable.class);
  }

  @Test
  void aLineIsDecodedOnItsOwnWithItsGivenNumber() throws Exception {
    byte[] raw = bytes(STATUS + "\n");
    LedgerLine line = LedgerLineDecoder.decodeLine(7, raw);
    assertThat(line.lineNumber()).isEqualTo(7);
    assertThat(line.rawLineSha256()).isEqualTo(sha256(raw));
    assertThat(line.byteLength()).isEqualTo(raw.length);
    assertThatThrownBy(() -> LedgerLineDecoder.decodeLine(0, raw)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> LedgerLineDecoder.decodeLine(1, bytes(STATUS))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> LedgerLineDecoder.decodeLine(1, bytes(STATUS + "\n" + STATUS + "\n"))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> LedgerLineDecoder.decodeLine(1, new byte[0])).isInstanceOf(IllegalArgumentException.class);
  }

  // ---- the unterminated tail ---------------------------------------------------------------------------------------------

  @Test
  void anUnterminatedLastLineIsNotALineAndIsClassifiedByWhatItHolds() {
    // L4 (does not parse) and L4b (valid JSON) are both a non-whitespace tail: the application refuses both with ledger_torn_tail.
    LedgerLineDecoder.Decoded torn = LedgerLineDecoder.decode(bytes(STATUS + "\n{\"event_id\":"));
    assertThat(torn.lines()).hasSize(1);
    assertThat(torn.tail()).isEqualTo(TailClassification.NON_WHITESPACE);
    LedgerLineDecoder.Decoded complete = LedgerLineDecoder.decode(bytes(STATUS + "\n" + LIFECYCLE));
    assertThat(complete.lines()).hasSize(1);
    assertThat(complete.tail()).isEqualTo(TailClassification.NON_WHITESPACE);
  }

  @Test
  void aWhitespaceOnlyTailIsNeitherAnEventNorATear() {
    for (String tail : List.of(" ", "   ", "\t", "\r", " \r", "\u00a0", "\u3000", "\u0085", "\u001c")) {
      LedgerLineDecoder.Decoded decoded = LedgerLineDecoder.decode(bytes(STATUS + "\n" + tail));
      assertThat(decoded.lines()).as(tail).hasSize(1);
      assertThat(decoded.tail()).as(tail).isEqualTo(TailClassification.WHITESPACE);
    }
  }

  @Test
  void aTailThatIsNotValidUtf8IsNonWhitespace() {
    byte[] data = concat(bytes(STATUS + "\n"), new byte[] {(byte) 0xff, (byte) 0xfe});
    assertThat(LedgerLineDecoder.decode(data).tail()).isEqualTo(TailClassification.NON_WHITESPACE);
  }

  @Test
  void aZeroWidthSpaceTailIsNotWhitespaceToPython() {
    assertThat(LedgerLineDecoder.decode(bytes(STATUS + "\n\u200b")).tail()).isEqualTo(TailClassification.NON_WHITESPACE);
  }

  // ---- blanks ------------------------------------------------------------------------------------------------------------

  @Test
  void aBlankTerminatedLineHoldsJsonWhitespaceOnly() {
    LedgerLine plain = LedgerLineDecoder.decodeLine(3, bytes("\n"));
    assertThat(plain.line()).isEqualTo(new StoredLine.Blank());
    assertThat(plain.byteLength()).isEqualTo(1);
    for (String blank : List.of("   ", "\t\r")) {
      assertThat(kindOf(blank)).as(blank).isEqualTo(new StoredLine.Blank());
    }
    for (String other : List.of("\u00a0", "\u3000", "\u0085", "\u001c")) {
      assertThat(kindOf(other)).as("RFC 8259 whitespace only; %s is no JSON", other).isInstanceOf(StoredLine.Unparseable.class);
    }
  }

  // ---- non-UTF-8 ---------------------------------------------------------------------------------------------------------

  @Test
  void invalidUtf8IsMalformedPerLineAndTheNextLinesStillDecode() {
    for (byte[] bad :
        List.of(
            new byte[] {(byte) 0xff},
            new byte[] {(byte) 0xc3, (byte) 0x28},
            new byte[] {(byte) 0xc0, (byte) 0xaf},
            new byte[] {(byte) 0xed, (byte) 0xa0, (byte) 0x80},
            new byte[] {(byte) 0xe2, (byte) 0x82},
            new byte[] {(byte) 0xf8, (byte) 0x88, (byte) 0x80, (byte) 0x80, (byte) 0x80})) {
      byte[] ledger = concat(bytes(STATUS + "\n"), bad, bytes("\n" + LIFECYCLE + "\n"));
      LedgerLineDecoder.Decoded decoded = LedgerLineDecoder.decode(ledger);
      assertThat(decoded.lines()).hasSize(3);
      assertThat(decoded.lines().get(0).line()).isInstanceOf(StoredLine.Stored.class);
      assertThat(decoded.lines().get(1).line()).isEqualTo(new StoredLine.Unparseable("not UTF-8"));
      assertThat(decoded.lines().get(1).lineNumber()).isEqualTo(2);
      assertThat(decoded.lines().get(2).line()).isInstanceOf(StoredLine.Stored.class);
    }
  }

  @Test
  void invalidUtf8InsideAnOtherwiseValidObjectIsStillNotUtf8() {
    byte[] raw = concat(bytes("{\"event_type\":\"X\",\"a\":\""), new byte[] {(byte) 0xff}, bytes("\"}\n"));
    assertThat(LedgerLineDecoder.decodeLine(1, raw).line()).isEqualTo(new StoredLine.Unparseable("not UTF-8"));
  }

  @Test
  void validMultiByteTextIsFineAndHashedAsBytes() throws Exception {
    byte[] raw = bytes("{\"event_id\":\"01HXYZ0000000000000000000C\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{\"a\":\"\u00e9\u20ac\ud83d\ude00\"}}\n");
    LedgerLine line = LedgerLineDecoder.decodeLine(1, raw);
    assertThat(line.line()).isInstanceOfSatisfying(StoredLine.Stored.class, stored -> assertThat(stored.row()).containsEntry("a", "\u00e9\u20ac\ud83d\ude00"));
    assertThat(line.byteLength()).isEqualTo(raw.length);
    assertThat(line.rawLineSha256()).isEqualTo(sha256(raw));
  }

  // ---- decisions read from Python's json.loads --------------------------------------------------------------------------

  @Test
  void aLineThatIsNoIJsonIsNotJson() {
    for (String line : List.of("{\"a\":1,\"a\":2}", "{\"x\":NaN}", "{\"x\":1e400}", "[\"\\ud800\"]", "{\"x\":9007199254740992}", "{} {}", "{")) {
      assertThat(kindOf(line)).as(line).isInstanceOf(StoredLine.Unparseable.class);
    }
    assertThat(kindOf("42")).isEqualTo(new StoredLine.Unparseable(StoredLine.NOT_AN_OBJECT));
    assertThat(kindOf(IGNORED)).as("a flat row of an earlier release").isEqualTo(new StoredLine.Unparseable(StoredLine.NOT_A_STORED_ROW));
  }

  @Test
  void aValidLineThatIsNotInJcsFormIsReadAsItsStoredRow() {
    StoredLine read = kindOf("{ \"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\" : " + TRANSITION + " , \"idempotency_key\": \"k-1\", \"event_id\": \"01HXYZ0000000000000000000B\" }");
    assertThat(read).isInstanceOfSatisfying(StoredLine.Stored.class, stored -> {
      assertThat(stored.eventId()).isEqualTo("01HXYZ0000000000000000000B");
      assertThat(stored.idempotencyKey()).isEqualTo("k-1");
      assertThat(stored.row()).containsEntry("to_lane", "claimed");
    });
  }

  @Test
  void theDecoderIsAUtilityClass() throws Exception {
    java.lang.reflect.Constructor<LedgerLineDecoder> constructor = LedgerLineDecoder.class.getDeclaredConstructor();
    assertThat(java.lang.reflect.Modifier.isPrivate(constructor.getModifiers())).isTrue();
    assertThat(LedgerLineDecoder.Decoded.class).isNotNull();
    assertThatThrownBy(() -> new LedgerLineDecoder.Decoded(null, TailClassification.NONE)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new LedgerLineDecoder.Decoded(List.of(), null)).isInstanceOf(NullPointerException.class);
  }

  /** The row with extra members written right after its opening brace. */
  private static String withFirst(String row, String members) {
    return "{" + members + row.substring(1);
  }

  private static byte[] concat(byte[]... parts) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      out.writeBytes(part);
    }
    return out.toByteArray();
  }
}
