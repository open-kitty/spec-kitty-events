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
import org.speckitty.commandcli.domain.authority.LogLine;
import org.speckitty.commandcli.domain.service.IdempotencyKey;

/**
 * The one place where the rows of a write get their ledger identity: the service mints every row's {@code event_id}, and a client's optional
 * idempotency key, stored with every row the write appends, lets a retry record each row exactly once (FR-037). It runs under the ledger
 * lock, over the ledger as it stands, and keeps no state between writes, so a restart or a clone of the storage changes nothing.
 *
 * <p><b>Minting.</b> Each id is a ULID (26 characters of Crockford's base 32: a 48-bit millisecond time, then 80 random bits) strictly
 * greater, as text and as a number, than every ULID-shaped {@code event_id} the ledger holds and than the ids minted before it in the same
 * write: the service clock's millisecond and new random bits, or the last id plus one when that would not be greater. So a ledger's ids
 * increase in append order, and ascending {@code event_id} is the record order (FR-020). The id's time part is the service's clock, never a
 * row's {@code at}.
 *
 * <p><b>Retries (FR-037), on the work-package ledger.</b> A keyed write is recognised from the ledger. Request equivalence compares the stored
 * rows under the key with the request's rows as JCS; service-minted members never take part. Equal: no append, the first ids. Prefix: the
 * remainder is appended once. Otherwise: 422. The stored rows under the key are read in record order ({@code event_id}); JCS-equal
 * duplicates of one are one. A request without a key is always new.
 *
 * <p><b>The Mission's own ledger</b> keeps its flat rows (spec-kitty-events#402) until #436's WP08 re-specifies them: there, the key is a
 * member of every row, a retry is recognised when the request's rows, given the stored ids and the key, encode to exactly the stored lines,
 * and a write cut short is refused ({@link KeyReused#partial}).
 */
public final class LedgerAppend {

  /** The row member the service mints. */
  public static final String EVENT_ID = "event_id";

  /** The member that stores a write's idempotency key. */
  public static final String IDEMPOTENCY_KEY = "idempotency_key";

  /** The form of an idempotency key: 1 to 128 of the characters {@code A-Z a-z 0-9 . _ : -}. */
  public static final Pattern KEY = IdempotencyKey.FORM;

  private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
  /** A ULID as text: 26 of the alphabet, the first at most {@code 7}, so it is below 2^128. Any other {@code event_id} is no ULID to mint after. */
  private static final Pattern ULID_TEXT = Pattern.compile("[0-7][0-9A-HJKMNP-TV-Z]{25}");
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

  /**
   * The ledger holds rows under the request's key that are not this request's rows (nor, on the work-package ledger, a strict prefix of them).
   * {@code partial}: on the Mission's own ledger, they are the request's first rows, exactly, and the rest are missing.
   */
  public record KeyReused(boolean partial) implements Plan {}

  /**
   * One unit of the request: its position, its work package, its rows ({@code rows}: as the request makes them on the work-package ledger, the
   * stamped flat rows on the Mission's own), the ids of all its rows ({@code eventIds}), and the lines this write appends for it, the last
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
    return request.kind() == WriteRequest.Kind.MISSION_ROWS ? planMission(request, log, codec) : planWorkPackage(request, log, codec);
  }

  private Plan planWorkPackage(WriteRequest request, RowCodec.DecodedLog log, RowCodec codec) {
    String key = request.idempotencyKey();
    List<LogLine.Stored> stored = key == null ? List.of() : storedUnder(log, key);
    if (stored == null) return new KeyReused(false);
    List<Map<String, Object>> requested = new ArrayList<>();
    request.units().forEach(unit -> unit.rows().forEach(row -> requested.add(rowValue(row))));
    if (stored.size() > requested.size()) return new KeyReused(false);
    for (int position = 0; position < stored.size(); position++) {
      if (!Arrays.equals(stored.get(position).rowCanonical(), codec.canonical(requested.get(position)))) return new KeyReused(false);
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
          encoded.add(codec.encodeStored(last, key, value));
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
  private static List<LogLine.Stored> storedUnder(RowCodec.DecodedLog log, String key) {
    Map<String, LogLine.Stored> byId = new LinkedHashMap<>();
    for (RowCodec.Line line : log.lines()) {
      if (!(line.value() instanceof LogLine.Stored stored) || !key.equals(stored.idempotencyKey())) continue;
      LogLine.Stored seen = byId.putIfAbsent(stored.eventId(), stored);
      if (seen != null && !seen.sameAs(stored)) return null;
    }
    List<LogLine.Stored> ordered = new ArrayList<>(byId.values());
    ordered.sort(Comparator.comparing(LogLine.Stored::eventId));
    return ordered;
  }

  private Plan planMission(WriteRequest request, RowCodec.DecodedLog log, RowCodec codec) {
    String key = request.idempotencyKey();
    if (key != null) {
      List<RowCodec.Line> keyed = missionRowsWithKey(log, key);
      if (!keyed.isEmpty()) return missionReplay(request, keyed, key, codec);
    }
    String last = lastId(log);
    List<Unit> units = new ArrayList<>(request.units().size());
    for (int index = 0; index < request.units().size(); index++) {
      WriteRequest.UnitRequest unit = request.units().get(index);
      List<Map<String, Object>> rows = new ArrayList<>(unit.rows().size());
      List<String> ids = new ArrayList<>(unit.rows().size());
      List<byte[]> encoded = new ArrayList<>(unit.rows().size());
      for (WriteRequest.Row row : unit.rows()) {
        last = next(last);
        Map<String, Object> stamped = stamped(row, last, key);
        rows.add(stamped);
        ids.add(last);
        encoded.add(codec.encodeLine(stamped));
      }
      units.add(new Unit(index, unit.wpId(), rows, ids, encoded));
    }
    return new Append(units);
  }

  private static Plan missionReplay(WriteRequest request, List<RowCodec.Line> keyed, String key, RowCodec codec) {
    int total = request.units().stream().mapToInt(unit -> unit.rows().size()).sum();
    if (keyed.size() > total) return new KeyReused(false);
    List<Unit> units = new ArrayList<>(request.units().size());
    int position = 0;
    for (int index = 0; index < request.units().size(); index++) {
      WriteRequest.UnitRequest unit = request.units().get(index);
      List<Map<String, Object>> rows = new ArrayList<>(unit.rows().size());
      List<String> ids = new ArrayList<>(unit.rows().size());
      for (WriteRequest.Row row : unit.rows()) {
        if (position == keyed.size()) return new KeyReused(true);
        RowCodec.Line logged = keyed.get(position++);
        if (!(((LogLine.Value) logged.value()).row().get(EVENT_ID) instanceof String id)) return new KeyReused(false);
        Map<String, Object> stamped = stamped(row, id, key);
        byte[] expected = codec.encodeLine(stamped);
        if (!Arrays.equals(Arrays.copyOf(expected, expected.length - 1), logged.bytesWithoutLfOrCr())) return new KeyReused(false);
        rows.add(stamped);
        ids.add(id);
      }
      units.add(new Unit(index, unit.wpId(), rows, ids, List.of()));
    }
    return new Append(units);
  }

  /** The id after {@code last} (null: none yet), by the rule of the class comment. */
  String next(String last) {
    BigInteger fresh = BigInteger.valueOf(clock.millis() & 0xFFFF_FFFF_FFFFL).shiftLeft(RANDOM_BITS).or(randomBits());
    if (last == null) return encode(fresh);
    BigInteger after = decode(last);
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

  private static Map<String, Object> stamped(WriteRequest.Row row, String id, String key) {
    Map<String, Object> value = new LinkedHashMap<>(rowValue(row));
    value.put(EVENT_ID, id);
    if (key != null) value.put(IDEMPOTENCY_KEY, key);
    return value;
  }

  private static List<RowCodec.Line> missionRowsWithKey(RowCodec.DecodedLog log, String key) {
    List<RowCodec.Line> keyed = new ArrayList<>();
    for (RowCodec.Line line : log.lines()) {
      if (line.value() instanceof LogLine.Value value && key.equals(value.row().get(IDEMPOTENCY_KEY))) keyed.add(line);
    }
    return keyed;
  }

  /**
   * The greatest ULID-shaped {@code event_id} of the ledger, or null when it holds none. An id of 26 characters whose first is above
   * {@code 7} is 2^128 or more, no ULID: it is ignored like any other id that is not one, so a hand-edited row cannot block the Mission.
   */
  private static String lastId(RowCodec.DecodedLog log) {
    String last = null;
    for (RowCodec.Line line : log.lines()) {
      String id = switch (line.value()) {
        case LogLine.Stored stored -> stored.eventId();
        case LogLine.Value value -> value.row().get(EVENT_ID) instanceof String text ? text : null;
        default -> null;
      };
      if (id != null && ULID_TEXT.matcher(id).matches() && (last == null || id.compareTo(last) > 0)) last = id;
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
