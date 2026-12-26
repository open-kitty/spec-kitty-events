package org.speckitty.missionstatus.adapter.out.filesystem.codec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.model.Actor;
import org.speckitty.missionstatus.domain.model.LedgerLine;
import org.speckitty.missionstatus.domain.model.MissionEvent;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MalformedReason;
import org.speckitty.missionstatus.domain.model.ReferencedEvent;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.TailClassification;

/**
 * Framing, hashing, tail classification, and the line rule both services share (#436, T022): a work-package line is a stored row
 * {@code {event_id, idempotency_key?, row}} read as I-JSON, and a valid line that is not in JCS form is read. Synthetic ULIDs only.
 */
class LedgerLineDecoderTest {

  private static final String TRANSITION =
      "{\"kind\":\"transition\",\"mission_id\":\"01HXYZ0000000000000000000M\",\"actor\":\"claude\",\"at\":\"2026-02-08T12:00:00+00:00\","
          + "\"definition\":{\"lifecycle_id\":\"software-dev\",\"definition_ref\":\"charter:software-dev\",\"revision\":\"1\"},\"evidence\":null,"
          + "\"execution_mode\":\"worktree\",\"force\":false,\"from_lane\":\"planned\",\"reason\":null,\"review_ref\":null,\"to_lane\":\"claimed\",\"wp_id\":\"WP01\"}";
  /** A stored work-package line (FR-006): the row nested under its event_id. */
  private static final String STATUS = "{\"event_id\":\"01HXYZ0000000000000000000B\",\"row\":" + TRANSITION + "}";
  private static final String LIFECYCLE =
      "{\"aggregate_id\":\"x\",\"event_id\":\"01HXYZ0000000000000000000C\",\"event_type\":\"MissionCreated\",\"timestamp\":\"2026-02-08T11:00:00+00:00\"}";
  private static final String IGNORED = "{\"event_type\":\"DecisionPointOpened\"}";

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static String sha256(byte[] data) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
  }

  private static LineKind kindOf(String line) {
    return LedgerLineDecoder.decodeLine(1, bytes(line + "\n")).kind();
  }

  private static java.util.function.Consumer<LineKind> annotationOf(String wpId) {
    return kind -> assertThat(kind).isInstanceOfSatisfying(LineKind.Annotation.class, annotation -> assertThat(annotation.wpId()).isEqualTo(wpId));
  }

  /** The Mission-level row a line decodes to. */
  private static MissionEvent missionOf(String line) {
    return ((LineKind.Mission) kindOf(line)).event();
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
    assertThat(one.kind()).isInstanceOf(LineKind.Referenced.class);
    assertThat(two.kind()).isInstanceOf(LineKind.Mission.class);
  }

  /**
   * A stored Mission-level row (#436, FR-006) is a Mission-level row: its id is the stored event_id, its type and time the row's event_type
   * and at, its row the stored document as served, and it keeps the line's JCS form, by which lines that share an id are compared. A stored
   * row with a kind is a work-package row, whatever else it carries.
   */
  @Test
  void aStoredMissionLevelRowIsAMissionLevelRowWithItsStoredDocument() {
    String line = "{\"event_id\":\"01J0000000000000000000G001\",\"idempotency_key\":\"k-1\",\"row\":{\"at\":\"2026-12-26T10:00:00+00:00\","
        + "\"event_type\":\"MissionRunStarted\",\"mission_id\":\"01J0000000000000000000MSN1\",\"payload\":{}}}";
    MissionEvent event = missionOf(line);
    assertThat(event.eventId()).isEqualTo("01J0000000000000000000G001");
    assertThat(event.eventType()).isEqualTo("MissionRunStarted");
    assertThat(event.at()).isEqualTo("2026-12-26T10:00:00+00:00");
    assertThat(event.row()).containsKeys("event_id", "idempotency_key", "row");
    assertThat(event.canonical()).isEqualTo(line);
    assertThat(LedgerLineDecoder.decodeLine(1, bytes(line + "\n")).missionId()).isEqualTo("01J0000000000000000000MSN1");
    assertThat(kindOf(line.replace("\"event_type\"", "\"kind\":\"annotation\",\"event_type\""))).isNotInstanceOf(LineKind.Mission.class);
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
      assertThat(windows.kind()).isEqualTo(plain.kind());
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
    assertThat(decoded.lines().get(0).kind()).isEqualTo(new LineKind.Malformed(MalformedReason.NOT_JSON));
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
    assertThat(plain.kind()).isEqualTo(new LineKind.Blank());
    assertThat(plain.byteLength()).isEqualTo(1);
    for (String blank : List.of("   ", "\t\r")) {
      assertThat(kindOf(blank)).as(blank).isEqualTo(new LineKind.Blank());
    }
    for (String other : List.of("\u00a0", "\u3000", "\u0085", "\u001c")) {
      assertThat(kindOf(other)).as("RFC 8259 whitespace only; %s is no JSON", other).isEqualTo(new LineKind.Malformed(MalformedReason.NOT_JSON));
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
      assertThat(decoded.lines().get(0).kind()).isInstanceOf(LineKind.Referenced.class);
      assertThat(decoded.lines().get(1).kind()).isEqualTo(new LineKind.Malformed(MalformedReason.NOT_UTF8));
      assertThat(decoded.lines().get(1).lineNumber()).isEqualTo(2);
      assertThat(decoded.lines().get(2).kind()).isInstanceOf(LineKind.Mission.class);
    }
  }

  @Test
  void invalidUtf8InsideAnOtherwiseValidObjectIsStillNotUtf8() {
    byte[] raw = concat(bytes("{\"event_type\":\"X\",\"a\":\""), new byte[] {(byte) 0xff}, bytes("\"}\n"));
    assertThat(LedgerLineDecoder.decodeLine(1, raw).kind()).isEqualTo(new LineKind.Malformed(MalformedReason.NOT_UTF8));
  }

  @Test
  void validMultiByteTextIsFineAndHashedAsBytes() throws Exception {
    byte[] raw = bytes("{\"event_type\":\"X\",\"a\":\"\u00e9\u20ac\ud83d\ude00\"}\n");
    LedgerLine line = LedgerLineDecoder.decodeLine(1, raw);
    assertThat(line.kind()).isInstanceOf(LineKind.Mission.class);
    assertThat(line.byteLength()).isEqualTo(raw.length);
    assertThat(line.rawLineSha256()).isEqualTo(sha256(raw));
  }

  // ---- decisions read from Python's json.loads --------------------------------------------------------------------------

  @Test
  void aLineThatIsNoIJsonIsNotJson() {
    for (String line : List.of("{\"a\":1,\"a\":2}", "{\"x\":NaN}", "{\"x\":1e400}", "[\"\\ud800\"]", "{\"x\":9007199254740992}", "{} {}", "{")) {
      assertThat(kindOf(line)).as(line).isEqualTo(new LineKind.Malformed(MalformedReason.NOT_JSON));
    }
    assertThat(kindOf("42")).isEqualTo(new LineKind.Malformed(MalformedReason.NOT_OBJECT));
  }

  @Test
  void aStoredTransitionIsReadWithItsEventIdAndAValidNonJcsLineIsRead() {
    LineKind kind = kindOf("{ \"row\" : " + TRANSITION + " , \"idempotency_key\": \"k-1\", \"event_id\": \"01HXYZ0000000000000000000B\" }");

    assertThat(kind).isInstanceOfSatisfying(LineKind.Referenced.class, referenced -> {
      assertThat(referenced.event().eventId()).isEqualTo("01HXYZ0000000000000000000B");
      assertThat(referenced.event().fromState()).isEqualTo("planned");
      assertThat(referenced.event().toState()).isEqualTo("claimed");
      assertThat(referenced.event().detail().canonicalKey()).as("the JCS form of the stored line (FR-025)")
          .startsWith("{\"event_id\":\"01HXYZ0000000000000000000B\",\"idempotency_key\":\"k-1\",\"row\":{\"actor\":\"claude\"");
    });
    assertThat(LedgerLineDecoder.decodeLine(1, bytes(STATUS + "\n")).missionId()).isEqualTo("01HXYZ0000000000000000000M");
  }

  @Test
  void aStoredAnnotationCarriesItsDeltaWithNullsAndItsNewMembers() {
    LineKind kind = kindOf("{\"event_id\":\"01HXYZ0000000000000000000C\",\"row\":{\"kind\":\"annotation\",\"mission_id\":\"m\",\"wp_id\":\"WP01\","
        + "\"at\":\"2026-02-08T12:00:00+00:00\",\"actor\":{\"role\":\"r\",\"profile\":\"p\",\"tool\":\"t\",\"model\":null,\"profile_source\":\"any\"},"
        + "\"delta\":{\"agent\":null,\"implementer\":\"claude\",\"shell_pid\":42},\"policy_metadata\":{\"x\":1},"
        + "\"authority\":{\"kind\":\"operator\",\"basis\":\"asserted\"}}}");

    assertThat(kind).isInstanceOfSatisfying(LineKind.Annotation.class, annotation -> {
      assertThat(annotation.eventId()).isEqualTo("01HXYZ0000000000000000000C");
      assertThat(annotation.delta()).containsEntry("agent", null).containsEntry("implementer", "claude");
    });
  }

  @Test
  void aStoredFactIsReadWithItsTypeAndDefinitionFromItsPayload() {
    LineKind kind = kindOf("{\"event_id\":\"01HXYZ0000000000000000000D\",\"row\":{\"kind\":\"operational_fact\",\"mission_id\":\"m\",\"wp_id\":\"WP01\","
        + "\"at\":\"2026-02-08T12:00:00+00:00\",\"actor\":\"claude\",\"payload\":{\"fact_type\":\"progression_outcome\",\"occurrence\":\"o\","
        + "\"transition\":{\"to\":\"x\",\"event\":\"e\"},\"result\":\"taken\",\"definition\":{\"lifecycle_id\":\"l\",\"definition_ref\":\"d\",\"revision\":\"r\"}}}}");

    assertThat(kind).isInstanceOfSatisfying(LineKind.Fact.class, fact -> {
      assertThat(fact.fact().factType()).isEqualTo("progression_outcome");
      assertThat(fact.fact().definition().lifecycleId()).isEqualTo("l");
      assertThat(fact.fact().payload()).doesNotContainKeys("fact_type", "definition");
    });
  }

  @Test
  void aStoredRowOfNoKnownKindOrAStoredLineOfAnotherFormIsUnusable() {
    assertThat(kindOf("{\"event_id\":\"01HXYZ0000000000000000000B\",\"row\":{\"kind\":\"verdict\"}}"))
        .isEqualTo(new LineKind.Malformed(MalformedReason.UNUSABLE_ROW));
    assertThat(kindOf("{\"event_id\":\"01HXYZ0000000000000000000B\",\"row\":" + TRANSITION.replace("\"force\":false,", "") + "}"))
        .isEqualTo(new LineKind.Malformed(MalformedReason.UNUSABLE_ROW));
    assertThat(kindOf("{\"event_id\":\"E1\",\"row\":" + TRANSITION + "}")).as("an event_id not of its form")
        .isEqualTo(new LineKind.Malformed(MalformedReason.NOT_JSON));
  }

  @Test
  void aFlatRowIsAMissionLevelRowOrARowOfAnEarlierRelease() {
    assertThat(missionOf(LIFECYCLE).eventType()).isEqualTo("MissionCreated");
    assertThat(kindOf(TRANSITION.replace(",\"definition\":{\"lifecycle_id\":\"software-dev\",\"definition_ref\":\"charter:software-dev\",\"revision\":\"1\"}", "")
        .replace("\"kind\":\"transition\",", ""))).as("a lane row without a definition: Events 12").isEqualTo(new LineKind.Malformed(MalformedReason.EVENTS_12));
    assertThat(kindOf(TRANSITION)).as("a flat transition, the form before #436").isEqualTo(new LineKind.Malformed(MalformedReason.UNUSABLE_ROW));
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
