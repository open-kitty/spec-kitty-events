package org.speckitty.commandcli.application.write;

import java.math.BigInteger;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;
import org.speckitty.commandcli.application.write.port.RowCodec;
import org.speckitty.missionstatus.domain.wire.EventIds;
import org.speckitty.missionstatus.domain.wire.StoredLine;
import org.speckitty.commandcli.domain.service.IdempotencyKey;

/**
 * The one place where the rows of a write get their ledger identity: the service mints every row's {@code event_id}, and a client's optional
 * idempotency key, stored with every row the write appends, lets a retry record each row exactly once (FR-037). It runs under the ledger
 * lock, over the ledger as it stands, and keeps no state between writes, so a restart or a clone of the storage changes nothing.
 *
 * <p><b>Minting.</b> Each id is a ULID (26 characters of Crockford's base 32: a 48-bit millisecond time, then 80 random bits) strictly
 * greater, as text and as a number, than every ULID-shaped {@code event_id} the ledger holds and than the ids minted before it in the same
 * write, and than the all-zero ULID, which is never a row's (Q-7): the service clock's millisecond and new random bits, or the last id
 * plus one when that would not be greater. So a ledger's ids increase in append order, and ascending {@code event_id} is the record order
 * (FR-020). The id's time part is the service's clock, never a row's {@code at}.
 *
 * <p><b>Retries (FR-037), on either ledger.</b> A keyed write is recognised from the ledger. Request equivalence compares the stored
 * rows under the key with the request's rows as JCS; service-minted members never take part. Equal: no append, the first ids. Prefix: the
 * remainder is appended once. Otherwise: 422. The stored rows under the key are read in record order ({@code event_id}); JCS-equal
 * duplicates of one are one. A request without a key is always new. A key names one logical write: the prefix rule cannot tell a retry of
 * a write cut short from a different, longer request whose first rows are the stored ones, so reusing a key for one is the client's error,
 * and it is completed as a retry. The work-package ledger and the Mission's own ledger (spec-kitty-events#402)
 * store their rows alike, {@code {event_id, idempotency_key?, sent_at, activation_id?, row}} (FR-006), so one rule serves both; a key is scoped to its ledger.
 */
public final class LedgerAppend {

  /** The row member the service mints. */
  public static final String EVENT_ID = "event_id";

  /** The member that stores a write's idempotency key. */
  public static final String IDEMPOTENCY_KEY = "idempotency_key";

  /** The form of an idempotency key: 1 to 128 of the characters {@code A-Z a-z 0-9 . _ : -}. */
  public static final Pattern KEY = IdempotencyKey.FORM;

  private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
  /** One past the greatest ULID: a ULID is 128 bits, so its first character is at most {@code 7}. */
  private static final BigInteger LIMIT = BigInteger.ONE.shiftLeft(128);
  private static final int RANDOM_BITS = 80;

  /** What the append of one request is. */
  public sealed interface Plan permits Append, KeyReused {}

  /**
   * The units of the request, each with the ids of all its rows, and the lines to append (none for a retry of a complete write). {@code
   * appendedLines} is the number of lines to append.
   */
  public record Append(List<Unit> units) implements Plan {
    public Append {
      units = List.copyOf(units);
    }

    public int appendedLines() {
      return units.stream().mapToInt(unit -> unit.encodedRows().size()).sum();
    }
  }

  /** The ledger holds rows under the request's key that are neither this request's rows nor a strict prefix of them. */
  public record KeyReused() implements Plan {}

  /**
   * One unit of the request: its position, its work package (null for Mission-level rows), its rows as the request makes them, the ids of all its rows ({@code eventIds}), and the lines this write appends for it, the last
   * {@code encodedRows.size()} of its rows (all of them for a new unit, none when they are all stored already).
   */
  public record Unit(int index, String wpId, List<Map<String, Object>> rows, List<String> eventIds, List<byte[]> encodedRows) {
    public Unit {
      rows = List.copyOf(rows);
      eventIds = List.copyOf(eventIds);
      encodedRows = List.copyOf(encodedRows);
    }

    /** Whether every row of the unit is appended by this write, so its transition, if any, is new and judged. */
    public boolean whollyNew() {
      return encodedRows.size() == rows.size();
    }
  }

  private final InstantSource clock;
  private final RandomGenerator random;

  public LedgerAppend(InstantSource clock, RandomGenerator random) {
    this.clock = Objects.requireNonNull(clock, "clock");
    this.random = Objects.requireNonNull(random, "random");
  }

  /** The append of {@code request} to the ledger {@code log}. */
  public Plan plan(WriteRequest request, RowCodec.DecodedLog log, RowCodec codec) {
    String key = request.idempotencyKey();
    List<StoredLine.Stored> stored = key == null ? List.of() : storedUnder(log, key);
    if (stored == null) return new KeyReused();
    List<Map<String, Object>> requested = new ArrayList<>();
    request.units().forEach(unit -> unit.rows().forEach(row -> requested.add(rowValue(row))));
    if (stored.size() > requested.size()) return new KeyReused();
    for (int position = 0; position < stored.size(); position++) {
      if (!Arrays.equals(stored.get(position).rowCanonical(), codec.canonical(requested.get(position)))) return new KeyReused();
    }
    String last = lastId(log);
    List<Unit> units = new ArrayList<>(request.units().size());
    int position = 0;
    for (int index = 0; index < request.units().size(); index++) {
      WriteRequest.UnitRequest unit = request.units().get(index);
      List<Map<String, Object>> rows = new ArrayList<>(unit.rows().size());
      List<String> ids = new ArrayList<>(unit.rows().size());
      List<byte[]> encoded = new ArrayList<>();
      for (WriteRequest.Row row : unit.rows()) {
        Map<String, Object> value = rowValue(row);
        rows.add(value);
        if (position < stored.size()) {
          ids.add(stored.get(position).eventId());
        } else {
          last = next(last);
          ids.add(last);
          // a line appended by this write carries this write's Sent-At and Activation-Id; lines a retry finds stored keep the first
          // attempt's (Q-5, spec-kitty-events#461)
          encoded.add(codec.encodeStored(last, key, request.sentAt(), request.activationId(), value));
        }
        position++;
      }
      units.add(new Unit(index, unit.wpId(), rows, ids, encoded));
    }
    return new Append(units);
  }

  /**
   * The stored rows under {@code key}, in record order, JCS-equal duplicates of one row once; null when two lines share an {@code event_id}
   * under the key and differ (a conflicting identity is never resolved by line position, FR-016).
   */
  private static List<StoredLine.Stored> storedUnder(RowCodec.DecodedLog log, String key) {
    Map<String, StoredLine.Stored> byId = new LinkedHashMap<>();
    for (RowCodec.Line line : log.lines()) {
      if (!(line.value() instanceof StoredLine.Stored stored) || !key.equals(stored.idempotencyKey())) continue;
      StoredLine.Stored seen = byId.putIfAbsent(stored.eventId(), stored);
      if (seen != null && !Arrays.equals(seen.canonical(), stored.canonical())) return null;
    }
    List<StoredLine.Stored> ordered = new ArrayList<>(byId.values());
    ordered.sort(Comparator.comparing(StoredLine.Stored::eventId));
    return ordered;
  }

  /**
   * The id after {@code last} (null: none yet), by the rule of the class comment. With none yet it is the id after the all-zero ULID
   * ({@link EventIds#ZERO}, the event stream's point before every row, Q-7), so no id minted is ever that one: a clock at a multiple of
   * 2^48 ms drawing 80 zero bits gets {@code ...0001}.
   */
  String next(String last) {
    BigInteger fresh = BigInteger.valueOf(clock.millis() & 0xFFFF_FFFF_FFFFL).shiftLeft(RANDOM_BITS).or(randomBits());
    BigInteger after = decode(last == null ? EventIds.ZERO : last);
    if (fresh.compareTo(after) > 0) return encode(fresh);
    BigInteger incremented = after.add(BigInteger.ONE);
    if (incremented.compareTo(LIMIT) >= 0) {
      throw new IllegalStateException("The ledger's last event id leaves no id after it.");
    }
    return encode(incremented);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> rowValue(WriteRequest.Row row) {
    return (Map<String, Object>) row.value();
  }

  /**
   * The greatest {@code event_id} of the ledger, or null when it holds none. Every stored line's id is a ULID ({@link EventIds#FORM}, below
   * 2^128): a line with any other id is unparseable, and the write is refused before minting.
   */
  private static String lastId(RowCodec.DecodedLog log) {
    String last = null;
    for (RowCodec.Line line : log.lines()) {
      String id = line.value() instanceof StoredLine.Stored stored ? stored.eventId() : null;
      if (id != null && EventIds.valid(id) && (last == null || id.compareTo(last) > 0)) last = id;
    }
    return last;
  }

  private BigInteger randomBits() {
    byte[] bytes = new byte[RANDOM_BITS / 8];
    random.nextBytes(bytes);
    return new BigInteger(1, bytes);
  }

  private static BigInteger decode(String ulid) {
    BigInteger value = BigInteger.ZERO;
    for (int i = 0; i < ulid.length(); i++) {
      value = value.shiftLeft(5).or(BigInteger.valueOf(ALPHABET.indexOf(ulid.charAt(i))));
    }
    return value;
  }

  private static String encode(BigInteger value) {
    char[] text = new char[26];
    BigInteger rest = value;
    for (int i = 25; i >= 0; i--) {
      text[i] = ALPHABET.charAt(rest.intValue() & 31);
      rest = rest.shiftRight(5);
    }
    return new String(text);
  }
}
