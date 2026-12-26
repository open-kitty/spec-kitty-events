package org.speckitty.commandcli.application.write;

import java.math.BigInteger;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Arrays;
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
 * The one place where the rows of a write get their ledger identity (spec-kitty-events#418): the service mints every row's
 * {@code event_id}, and a client's optional idempotency key, stored in every row the write appends, makes a retry answer with the first
 * acknowledgement instead of appending again. It runs under the ledger lock, over the ledger as it stands, so the ids it mints and the
 * replay it recognises are the ledger's own; it keeps no state between writes, so a restart or a clone of the storage changes nothing.
 * Every route that appends rows plans its append here (spec-kitty-events#402 reuses it for its subjects).
 *
 * <p><b>Minting.</b> Each id is a ULID (26 characters of Crockford's base 32: a 48-bit millisecond time, then 80 random bits) that is
 * strictly greater, as text and as a number, than every ULID-shaped {@code event_id} the ledger already holds and than the ids minted
 * before it in the same write. A fresh id takes the service clock's millisecond and new random bits; when that id would not be greater
 * than the last one (the same millisecond, a clock that went back, or an id a client minted ahead of the clock before #418), the id is the
 * last one plus one. So the ids of one ledger increase in append order, and a reader that orders rows by {@code (at, event_id)} as text
 * orders rows of equal {@code at} in the order they were appended. The id's time part is the service's clock, never the row's {@code at}:
 * rows of different {@code at} are ordered by their {@code at}.
 *
 * <p><b>Idempotency key.</b> A key names one write in one ledger of one Mission, and is scoped to that ledger: a Mission's status ledger
 * and its own ledger of Mission-level rows (spec-kitty-events#402) are planned separately, so a key sent to the Mission-level route never
 * replays, or is refused as reused by, a write of the work-package routes, and the reverse. When the ledger holds no row with the key, the write is new and
 * each of its rows carries the key as {@code idempotency_key}. When it does, the rows with the key are that earlier write: if the request's
 * rows, given those rows' ids and the key, encode to exactly those rows' bytes, in order, the request is a replay and is acknowledged with
 * their ids and nothing is appended; any other request with the key is refused. A request without a key is always new. A refusal says
 * when the ledger holds only the first rows of the request under its key, as a batch cut short by a crash leaves it once its torn tail is
 * repaired ({@link KeyReused#partial}): the client then sends the missing rows under a new key.
 */
public final class LedgerAppend {

  /** The row member the service mints. */
  public static final String EVENT_ID = "event_id";

  /**
   * The row member that stores a write's idempotency key: a top-level member of every row the write appends, beside {@code event_id}, in
   * the package's persisted forms of the lane, annotation and fact rows and of the seven Mission-level rows (their {@code legacy.data_members}).
   */
  public static final String IDEMPOTENCY_KEY = "idempotency_key";

  /** The form of an idempotency key: 1 to 128 of the characters {@code A-Z a-z 0-9 . _ : -}, the package's {@code IDEMPOTENCY_KEY_PATTERN}. */
  public static final Pattern KEY = IdempotencyKey.FORM;

  /** The {@code event_id} a request row is checked with before its id is minted: a ULID that is never minted (the smallest one). */
  public static final String PLACEHOLDER_ID = "00000000000000000000000000";

  private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
  /** A ULID as text: 26 of the alphabet, the first at most {@code 7}, so it is below 2^128. Any other {@code event_id} is no ULID to mint after. */
  private static final Pattern ULID_TEXT = Pattern.compile("[0-7][0-9A-HJKMNP-TV-Z]{25}");
  /** One past the greatest ULID: a ULID is 128 bits, so its first character is at most {@code 7}. */
  private static final BigInteger LIMIT = BigInteger.ONE.shiftLeft(128);
  private static final int RANDOM_BITS = 80;

  /** What the append of one request is. */
  public sealed interface Plan permits Fresh, Replay, KeyReused {}

  /** New rows: each unit's rows with their minted ids (and the key), encoded as the lines to append. */
  public record Fresh(List<Unit> units) implements Plan {
    public Fresh {
      units = List.copyOf(units);
    }
  }

  /** The ledger already holds this request's rows under its key: the ids each unit's rows were given when they were appended. */
  public record Replay(List<List<String>> eventIds) implements Plan {
    public Replay {
      eventIds = eventIds.stream().map(List::copyOf).toList();
    }
  }

  /**
   * The ledger holds rows under the request's key that are not this request's rows. {@code partial}: they are the request's first rows,
   * exactly, and the rest are missing (a keyed write cut short by a crash).
   */
  public record KeyReused(boolean partial) implements Plan {}

  /** One unit of a fresh append: its position in the request, its work package, its rows as appended and their encoded lines. */
  public record Unit(int index, String wpId, List<Map<String, Object>> rows, List<byte[]> encodedRows) {
    public Unit {
      rows = List.copyOf(rows);
      encodedRows = List.copyOf(encodedRows);
    }

    public List<String> eventIds() {
      return rows.stream().map(row -> (String) row.get(EVENT_ID)).toList();
    }
  }

  private final InstantSource clock;
  private final RandomGenerator random;

  public LedgerAppend(InstantSource clock, RandomGenerator random) {
    this.clock = Objects.requireNonNull(clock, "clock");
    this.random = Objects.requireNonNull(random, "random");
  }

  /** A request row as the edge checks it: the row with the placeholder {@code event_id} its minted id will replace. */
  public static Map<String, Object> checkedForm(Map<String, Object> row) {
    Map<String, Object> checked = new LinkedHashMap<>(row);
    checked.put(EVENT_ID, PLACEHOLDER_ID);
    return checked;
  }

  /** The append of {@code request} to the ledger {@code log}: a fresh append, a replay, or a key reused for other rows. */
  public Plan plan(WriteRequest request, RowCodec.DecodedLog log, RowCodec codec) {
    String key = request.idempotencyKey();
    if (key != null) {
      List<RowCodec.Line> keyed = rowsWithKey(log, key);
      if (!keyed.isEmpty()) return replayOf(request, keyed, key, codec);
    }
    String last = lastId(log);
    List<Unit> units = new ArrayList<>(request.units().size());
    for (int index = 0; index < request.units().size(); index++) {
      WriteRequest.UnitRequest unit = request.units().get(index);
      List<Map<String, Object>> rows = new ArrayList<>(unit.rows().size());
      List<byte[]> encoded = new ArrayList<>(unit.rows().size());
      for (WriteRequest.Row row : unit.rows()) {
        last = next(last);
        Map<String, Object> stamped = stamped(row, last, key);
        rows.add(stamped);
        encoded.add(codec.encodeLine(stamped));
      }
      units.add(new Unit(index, unit.wpId(), rows, encoded));
    }
    return new Fresh(units);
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

  private Plan replayOf(WriteRequest request, List<RowCodec.Line> keyed, String key, RowCodec codec) {
    int total = request.units().stream().mapToInt(unit -> unit.rows().size()).sum();
    if (keyed.size() > total) return new KeyReused(false);
    List<List<String>> ids = new ArrayList<>(request.units().size());
    int position = 0;
    for (WriteRequest.UnitRequest unit : request.units()) {
      List<String> unitIds = new ArrayList<>(unit.rows().size());
      for (WriteRequest.Row row : unit.rows()) {
        if (position == keyed.size()) return new KeyReused(true);
        RowCodec.Line logged = keyed.get(position++);
        if (!(((LogLine.Value) logged.value()).row().get(EVENT_ID) instanceof String id)) return new KeyReused(false);
        byte[] expected = codec.encodeLine(stamped(row, id, key));
        if (!Arrays.equals(Arrays.copyOf(expected, expected.length - 1), logged.bytesWithoutLfOrCr())) return new KeyReused(false);
        unitIds.add(id);
      }
      ids.add(unitIds);
    }
    return new Replay(ids);
  }

  private static Map<String, Object> stamped(WriteRequest.Row row, String id, String key) {
    @SuppressWarnings("unchecked")
    Map<String, Object> value = new LinkedHashMap<>((Map<String, Object>) row.value());
    value.put(EVENT_ID, id);
    if (key != null) value.put(IDEMPOTENCY_KEY, key);
    return value;
  }

  private static List<RowCodec.Line> rowsWithKey(RowCodec.DecodedLog log, String key) {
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
      if (line.value() instanceof LogLine.Value value && value.row().get(EVENT_ID) instanceof String id && ULID_TEXT.matcher(id).matches()
          && (last == null || id.compareTo(last) > 0)) {
        last = id;
      }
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
