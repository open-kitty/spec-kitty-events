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
import org.speckitty.commandcli.adapter.out.statuslog.EventLogRowCodec;
import org.speckitty.commandcli.application.write.port.RowCodec;

/**
 * The service's ids and the idempotency key (spec-kitty-events#418): every id is a ULID greater than every id of the ledger and than the
 * ids minted before it, so ids increase in append order whatever the clock does; a key replays the rows it names and nothing else.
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
  void aFreshPlanMintsAfterTheLedgersGreatestIdAndStoresTheKeyInEveryRow() {
    RowCodec.DecodedLog log = CODEC.decode(lines(row("7ZZZZZZZZZZZZZZZZZZZZZZZZA", null), row("01J0000000000000000000000Z", null)));

    LedgerAppend.Fresh fresh = (LedgerAppend.Fresh) append.plan(request("k", sent(), sent()), log, CODEC);

    List<String> ids = fresh.units().getFirst().eventIds();
    assertThat(ids).hasSize(2).isSorted();
    assertThat(ids.getFirst()).isGreaterThan("7ZZZZZZZZZZZZZZZZZZZZZZZZA");
    assertThat(fresh.units().getFirst().rows()).allSatisfy(row -> assertThat(row).containsEntry("idempotency_key", "k"));
    assertThat(new String(fresh.units().getFirst().encodedRows().getFirst(), StandardCharsets.UTF_8)).contains("\"idempotency_key\": \"k\"");
  }

  /**
   * An id of 26 characters whose first is above {@code 7} is 2^128 or more, no ULID (a hand-edited ledger): it is ignored like any other id
   * that is no ULID, so the Mission is not blocked and the ids still follow the ledger's greatest ULID.
   */
  @Test
  void anIdOfTwoToThe128OrMoreIsIgnoredAndDoesNotBlockTheMission() {
    for (String outOfRange : List.of("80000000000000000000000000", "ZZZZZZZZZZZZZZZZZZZZZZZZZZ")) {
      RowCodec.DecodedLog log = CODEC.decode(lines(row("01J0000000000000000000000Z", null), row(outOfRange, null)));

      LedgerAppend.Fresh fresh = (LedgerAppend.Fresh) append.plan(request(null, sent()), log, CODEC);

      String minted = fresh.units().getFirst().eventIds().getFirst();
      assertThat(minted).as(outOfRange).isGreaterThan("01J0000000000000000000000Z").isLessThan("8");
      assertThat(decodeTime(minted)).isEqualTo(T0);
    }
  }

  @Test
  void aKeyReplaysOnlyTheRowsItNamesInTheirOrder() {
    LedgerAppend.Fresh first = (LedgerAppend.Fresh) append.plan(request("k", sent(), sent()), CODEC.decode(new byte[0]), CODEC);
    byte[] ledger = concat(first.units().getFirst().encodedRows());
    RowCodec.DecodedLog log = CODEC.decode(ledger);

    assertThat(append.plan(request("k", sent(), sent()), log, CODEC))
        .isEqualTo(new LedgerAppend.Replay(List.of(first.units().getFirst().eventIds())));
    assertThat(append.plan(request("k", sent()), log, CODEC)).as("fewer rows").isEqualTo(new LedgerAppend.KeyReused(false));
    Map<String, Object> other = sent();
    other.put("to_lane", "in_review");
    assertThat(append.plan(request("k", sent(), other), log, CODEC)).as("other content").isEqualTo(new LedgerAppend.KeyReused(false));
    assertThat(append.plan(request("other-key", sent(), sent()), log, CODEC)).isInstanceOf(LedgerAppend.Fresh.class);
    assertThat(append.plan(request(null, sent(), sent()), log, CODEC)).isInstanceOf(LedgerAppend.Fresh.class);
  }

  /** A keyed write cut short by a crash leaves its first rows: its retry is refused, and the refusal says the write is partly there. */
  @Test
  void aRetryOfAKeyedWriteOfWhichOnlyTheFirstRowsAreInTheLedgerIsRefusedAsPartlyWritten() {
    LedgerAppend.Fresh first = (LedgerAppend.Fresh) append.plan(request("k", sent(), sent(), sent()), CODEC.decode(new byte[0]), CODEC);
    RowCodec.DecodedLog cutShort = CODEC.decode(concat(first.units().getFirst().encodedRows().subList(0, 2)));

    assertThat(append.plan(request("k", sent(), sent(), sent()), cutShort, CODEC)).isEqualTo(new LedgerAppend.KeyReused(true));
    Map<String, Object> other = sent();
    other.put("to_lane", "in_review");
    assertThat(append.plan(request("k", other, sent(), sent()), cutShort, CODEC)).as("not its first rows")
        .isEqualTo(new LedgerAppend.KeyReused(false));
  }

  @SafeVarargs
  private static WriteRequest request(String key, Map<String, Object>... rows) {
    List<WriteRequest.Row> typed = new ArrayList<>();
    for (Map<String, Object> row : rows) typed.add(new WriteRequest.Row(row));
    return new WriteRequest(MISSION, WriteRequest.Kind.UNIT, List.of(new WriteRequest.UnitRequest("WP01", typed)), new WriteRequest.Context("a"), key);
  }

  private static Map<String, Object> sent() {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("mission_id", MISSION);
    row.put("wp_id", "WP01");
    row.put("from_lane", null);
    row.put("to_lane", "claimed");
    row.put("at", "2026-12-25T12:00:00+00:00");
    row.put("actor", "a");
    row.put("force", false);
    row.put("execution_mode", "worktree");
    row.put("definition", Map.of("lifecycle_id", "l", "definition_ref", "d", "revision", "1"));
    return row;
  }

  private static Map<String, Object> row(String id, String key) {
    Map<String, Object> row = sent();
    row.put("event_id", id);
    if (key != null) row.put("idempotency_key", key);
    return row;
  }

  @SafeVarargs
  private static byte[] lines(Map<String, Object>... rows) {
    List<byte[]> encoded = new ArrayList<>();
    for (Map<String, Object> row : rows) encoded.add(CODEC.encodeLine(row));
    return concat(encoded);
  }

  private static byte[] concat(List<byte[]> parts) {
    int size = parts.stream().mapToInt(part -> part.length).sum();
    byte[] out = new byte[size];
    int offset = 0;
    for (byte[] part : parts) {
      System.arraycopy(part, 0, out, offset, part.length);
      offset += part.length;
    }
    return out;
  }

  private static long decodeTime(String ulid) {
    String alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    long time = 0;
    for (int i = 0; i < 10; i++) time = (time << 5) | alphabet.indexOf(ulid.charAt(i));
    return time;
  }
}
