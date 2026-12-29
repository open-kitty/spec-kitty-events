package org.speckitty.commandcli.application.write;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.wire.StoredLine;
import org.speckitty.commandcli.adapter.out.statuslog.EventLogRowCodec;
import org.speckitty.commandcli.application.write.port.RowCodec;

/**
 * The service's ids and the idempotency key (spec-kitty-events#418, FR-037): every id is a ULID greater than every id of the ledger and
 * than the ids minted before it, so ids increase in append order whatever the clock does; a keyed write is recognised from the ledger:
 * equal rows append nothing, a strict prefix is completed once, anything else is a reused key.
 */
class LedgerAppendTest {

  private static final String MISSION = "01J6XW9KQT7M0YB3N4R5CQZ2EX";
  private static final RowCodec CODEC = new EventLogRowCodec();
  private static final long T0 = Instant.parse("2026-12-25T12:00:00Z").toEpochMilli();

  private final AtomicLong now = new AtomicLong(T0);
  private final LedgerAppend append = new LedgerAppend(clock(), RandomGenerator.of("L64X128MixRandom"));

  private InstantSource clock() {
    return () -> Instant.ofEpochMilli(now.get());
  }

  @Test
  void aFreshIdCarriesTheClocksMillisecondAndIdsOfOneMillisecondIncreaseByOne() {
    String first = append.next(null);
    String second = append.next(first);

    assertThat(first).matches("[0-9A-HJKMNP-TV-Z]{26}");
    assertThat(decodeTime(first)).isEqualTo(T0);
    assertThat(second).isGreaterThan(first);
    assertThat(second.substring(0, 10)).isEqualTo(first.substring(0, 10));
  }

  @Test
  void aClockThatGoesBackOrAnIdAheadOfTheClockStillGivesAGreaterId() {
    String later = append.next(null);
    now.set(T0 - 60_000);
    String afterClockWentBack = append.next(later);
    assertThat(afterClockWentBack).isGreaterThan(later);

    String clientMintedAhead = "7ZZZZZZZZZZZZZZZZZZZZZZZZY";
    assertThat(append.next(clientMintedAhead)).isEqualTo("7ZZZZZZZZZZZZZZZZZZZZZZZZZ");
    assertThatThrownBy(() -> append.next("7ZZZZZZZZZZZZZZZZZZZZZZZZZ")).as("the greatest ULID, 2^128 - 1, has no id after it")
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> append.next("ZZZZZZZZZZZZZZZZZZZZZZZZZZ")).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void theAllZeroUlidIsNeverMintedEvenAtTimeZeroWithZeroRandomBits() {
    // The all-zero ULID is the event stream's point before every row (Q-7), never a row's id. The only draw that could give it is a
    // clock at a multiple of 2^48 ms (the epoch, or 2^48 ms past it, which the 48-bit time wraps to) with 80 zero random bits.
    RandomGenerator zeros = () -> 0L;
    for (long millis : new long[] {0L, 1L << 48}) {
      LedgerAppend atZero = new LedgerAppend(() -> Instant.ofEpochMilli(millis), zeros);
      assertThat(atZero.next(null)).isEqualTo("00000000000000000000000001");
    }
    assertThat(new LedgerAppend(() -> Instant.ofEpochMilli(0L), zeros).next("00000000000000000000000000"))
        .as("a ledger edited to hold the zero id still gets an id above it").isEqualTo("00000000000000000000000001");
  }

  @Test
  void textOrderIsMintingOrderAcrossAThousandIdsAndAClockThatJumps() {
    List<String> ids = new ArrayList<>();
    String last = null;
    for (int i = 0; i < 1000; i++) {
      if (i % 100 == 0) now.addAndGet(i % 200 == 0 ? 5 : -7);
      last = append.next(last);
      ids.add(last);
    }
    assertThat(ids).isSorted().doesNotHaveDuplicates();
  }

  @Test
  void aFreshPlanMintsAfterTheLedgersGreatestIdAndStoresTheKeyBesideEveryRow() {
    RowCodec.DecodedLog log = CODEC.decode(line(PRIOR, null, transition("WP01", null, "planned")).getBytes(StandardCharsets.UTF_8));

    LedgerAppend.Append plan = (LedgerAppend.Append) append.plan(unitRequest("k-1", transition("WP01", "planned", "claimed"), claim()), log, CODEC);

    LedgerAppend.Unit unit = plan.units().getFirst();
    assertThat(unit.eventIds()).hasSize(2).allSatisfy(id -> assertThat(id).isGreaterThan(PRIOR));
    assertThat(unit.eventIds().get(1)).isGreaterThan(unit.eventIds().get(0));
    assertThat(unit.whollyNew()).isTrue();
    assertThat(new String(unit.encodedRows().get(0), StandardCharsets.UTF_8))
        .isEqualTo(line(unit.eventIds().get(0), "k-1", transition("WP01", "planned", "claimed")));
    assertThat(plan.appendedLines()).isEqualTo(2);
  }

  @Test
  void anUnkeyedRetryIsANewWrite() {
    RowCodec.DecodedLog log = CODEC.decode(new byte[0]);
    LedgerAppend.Append first = (LedgerAppend.Append) append.plan(unitRequest(null, transition("WP01", null, "planned")), log, CODEC);
    RowCodec.DecodedLog after = CODEC.decode(first.units().getFirst().encodedRows().getFirst());

    LedgerAppend.Append retry = (LedgerAppend.Append) append.plan(unitRequest(null, transition("WP01", null, "planned")), after, CODEC);

    assertThat(retry.appendedLines()).isEqualTo(1);
    assertThat(retry.units().getFirst().eventIds()).doesNotContainAnyElementsOf(first.units().getFirst().eventIds());
  }

  @Test
  void aRetryOfACompleteKeyedWriteAppendsNothingAndAnswersTheFirstIds() {
    LedgerAppend.Append first = (LedgerAppend.Append) append.plan(unitRequest("k-1", transition("WP01", null, "planned"), claim()),
        CODEC.decode(new byte[0]), CODEC);
    RowCodec.DecodedLog log = CODEC.decode(join(first.units().getFirst().encodedRows()));

    LedgerAppend.Append retry = (LedgerAppend.Append) append.plan(unitRequest("k-1", transition("WP01", null, "planned"), claim()), log, CODEC);

    assertThat(retry.appendedLines()).isZero();
    assertThat(retry.units().getFirst().eventIds()).isEqualTo(first.units().getFirst().eventIds());
    assertThat(retry.units().getFirst().whollyNew()).isFalse();
  }

  @Test
  void aRetryOfAWriteCutShortAppendsOnlyTheRemainder() {
    LedgerAppend.Append first = (LedgerAppend.Append) append.plan(unitRequest("k-1", transition("WP01", null, "planned"), claim()),
        CODEC.decode(new byte[0]), CODEC);
    // the service stopped after the transition's line: the annotation never reached the ledger
    RowCodec.DecodedLog cut = CODEC.decode(first.units().getFirst().encodedRows().getFirst());

    LedgerAppend.Append retry = (LedgerAppend.Append) append.plan(unitRequest("k-1", transition("WP01", null, "planned"), claim()), cut, CODEC);

    LedgerAppend.Unit unit = retry.units().getFirst();
    assertThat(retry.appendedLines()).isOne();
    assertThat(unit.eventIds().getFirst()).isEqualTo(first.units().getFirst().eventIds().getFirst());
    assertThat(unit.eventIds().get(1)).isGreaterThan(unit.eventIds().getFirst());
    assertThat(unit.whollyNew()).as("its transition is stored already, so it is not judged again").isFalse();
  }

  /** spec-kitty-events#461: a line says what the write that appended it said, so the completing line carries the retry's own id. */
  @Test
  void theLineThatCompletesAPrefixCarriesTheRetrysActivationIdAndNotTheFirstAttempts() {
    String first = new String(CODEC.encodeStored(PRIOR, "k-1", "2026-12-26T10:00:01+00:00", "first", transition("WP01", null, "planned")),
        StandardCharsets.UTF_8);
    WriteRequest retry = unitRequest("k-1", transition("WP01", null, "planned"), claim()).withActivationId("second");

    LedgerAppend.Append plan = (LedgerAppend.Append) append.plan(retry, CODEC.decode(first.getBytes(StandardCharsets.UTF_8)), CODEC);

    assertThat(plan.appendedLines()).isEqualTo(1);
    StoredLine.Stored completing = (StoredLine.Stored) CODEC.decode(plan.units().getFirst().encodedRows().getFirst()).values().getFirst();
    assertThat(completing.activationId()).isEqualTo("second");
  }

  @Test
  void aKeyWhoseRowsAreNeitherTheRequestsNorAPrefixOfThemIsReused() {
    RowCodec.DecodedLog log = CODEC.decode(line(PRIOR, "k-1", transition("WP01", null, "planned")).getBytes(StandardCharsets.UTF_8));

    assertThat(append.plan(unitRequest("k-1", transition("WP01", null, "blocked")), log, CODEC)).isEqualTo(new LedgerAppend.KeyReused());
    assertThat(append.plan(new WriteRequest(MISSION, WriteRequest.Kind.ANNOTATION, List.of(), null, "k-1").withSentAt("2026-12-26T10:00:01+00:00"), log, CODEC))
        .as("more rows stored under the key than the request makes").isEqualTo(new LedgerAppend.KeyReused());
    assertThat(append.plan(unitRequest("k-2", transition("WP01", null, "blocked")), log, CODEC)).isInstanceOf(LedgerAppend.Append.class);
  }

  @Test
  void twoDifferentLinesOfOneIdUnderTheKeyAreNeverChosenBetween() {
    String one = line(PRIOR, "k-1", transition("WP01", null, "planned"));
    String other = line(PRIOR, "k-1", transition("WP01", null, "blocked"));
    RowCodec.DecodedLog log = CODEC.decode((one + other).getBytes(StandardCharsets.UTF_8));

    assertThat(append.plan(unitRequest("k-1", transition("WP01", null, "planned")), log, CODEC)).isEqualTo(new LedgerAppend.KeyReused());
  }

  /**
   * An id of 2^128 or more names no ULID and would sort after every id the service can mint, fixing the record order for good: the line
   * holding it is unparseable, like any other damaged line, and is corrected by hand (#443 review).
   */
  @Test
  void anIdOfTwoToThe128OrMoreMakesItsLineUnparseable() {
    RowCodec.DecodedLog log = CODEC.decode(line("ZZZZZZZZZZZZZZZZZZZZZZZZZZ", null, transition("WP01", null, "planned")).getBytes(StandardCharsets.UTF_8));

    assertThat(log.values()).singleElement().isInstanceOf(StoredLine.Unparseable.class);
  }

  // ---- helpers ----

  private static final String PRIOR = "01J6XW9KQT7M0YB3N4R5CQZ2E1";

  private static Map<String, Object> transition(String wp, String from, String to) {
    return org.speckitty.commandcli.domain.authority.Lines.transition(wp, from, to);
  }

  private static Map<String, Object> claim() {
    Map<String, Object> row = new LinkedHashMap<>(org.speckitty.commandcli.domain.authority.Lines.annotation("WP01", "x"));
    row.put("delta", Map.of("agent", "claude"));
    return row;
  }

  @SafeVarargs
  private static WriteRequest unitRequest(String key, Map<String, Object>... rows) {
    List<WriteRequest.Row> typed = new ArrayList<>();
    for (Map<String, Object> row : rows) typed.add(new WriteRequest.Row(row));
    return new WriteRequest(MISSION, WriteRequest.Kind.UNIT, List.of(new WriteRequest.UnitRequest("WP01", typed)), null, key).withSentAt("2026-12-26T10:00:01+00:00");
  }

  private static String line(String id, String key, Map<String, Object> row) {
    return new String(CODEC.encodeStored(id, key, "2026-12-26T10:00:01+00:00", null, row), StandardCharsets.UTF_8);
  }

  private static byte[] join(List<byte[]> lines) {
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    lines.forEach(out::writeBytes);
    return out.toByteArray();
  }

  private static long decodeTime(String ulid) {
    String alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    long time = 0;
    for (int i = 0; i < 10; i++) time = (time << 5) | alphabet.indexOf(ulid.charAt(i));
    return time;
  }
}
