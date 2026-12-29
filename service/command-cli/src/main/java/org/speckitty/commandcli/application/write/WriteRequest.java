package org.speckitty.commandcli.application.write;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One validated write request, its rows as plain JSON values ({@code WireValues}). All containers are deeply immutable. Its rows carry
 * no {@code event_id}: the service mints them ({@link LedgerAppend}, spec-kitty-events#418). {@code context} is the caller of a
 * Mission-level write (null on the work-package routes, whose rows name their actor). {@code idempotencyKey} is the
 * client's {@code Idempotency-Key}, or null when it sent none. {@code expectedPreviousEventId} is the optional expected tail of a
 * Mission-level write (spec-kitty-events#402), or null. Every kind is appended in one write: a refusal appends nothing and an acknowledgement
 * means all its rows are stored, but a write cut short between its rows (the service stopped before it answered) may leave only its first
 * rows, and only a keyed retry completes it; an unkeyed retry is a new write. {@code sentAt} is the client's {@code Sent-At}, the time it says it sent the
 * write (Q-5), stored beside each line this write appends; null only until the transport sets it. {@code activationId} is the client's
 * {@code Activation-Id}, which identifies its project (spec-kitty-events#461), stored the same way and never resolved, or null when it sent
 * none.
 */
public record WriteRequest(String missionId, Kind kind, List<UnitRequest> units, Context context, String idempotencyKey,
    String expectedPreviousEventId, String sentAt, String activationId) {

  public WriteRequest {
    Objects.requireNonNull(missionId, "missionId");
    Objects.requireNonNull(kind, "kind");
    units = List.copyOf(Objects.requireNonNull(units, "units"));
  }

  /** A request as its body gives it: no {@code Sent-At} yet (the transport adds it, {@link #withSentAt}). */
  public WriteRequest(String missionId, Kind kind, List<UnitRequest> units, Context context, String idempotencyKey,
      String expectedPreviousEventId) {
    this(missionId, kind, units, context, idempotencyKey, expectedPreviousEventId, null, null);
  }

  /** A request without an expected tail (every request but a Mission-level one, spec-kitty-events#402). */
  public WriteRequest(String missionId, Kind kind, List<UnitRequest> units, Context context, String idempotencyKey) {
    this(missionId, kind, units, context, idempotencyKey, null, null, null);
  }

  /** A request without an idempotency key. */
  public WriteRequest(String missionId, Kind kind, List<UnitRequest> units, Context context) {
    this(missionId, kind, units, context, null);
  }

  /** The same request under the client's idempotency key (null: none). */
  public WriteRequest withIdempotencyKey(String key) {
    return new WriteRequest(missionId, kind, units, context, key, expectedPreviousEventId, sentAt, activationId);
  }

  /** The same request with the client's {@code Sent-At}. */
  public WriteRequest withSentAt(String sent) {
    return new WriteRequest(missionId, kind, units, context, idempotencyKey, expectedPreviousEventId, sent, activationId);
  }

  /** The same request with the client's {@code Activation-Id} (null: none). */
  public WriteRequest withActivationId(String activation) {
    return new WriteRequest(missionId, kind, units, context, idempotencyKey, expectedPreviousEventId, sentAt, activation);
  }

  public enum Kind {
    UNIT,
    BATCH,
    ANNOTATION,
    /** One operational fact (spec-kitty-events#379): recorded with structure checks only, never judged. */
    FACT,
    /**
     * The Mission-level rows of one write to the Mission's own ledger (spec-kitty-events#402): one unit, of no work package, judged by
     * Mission continuity and appended in one write. A refused write appends none of them and an acknowledged one holds all of them; a
     * write cut short before its answer may hold only its first rows, and only a retry under the same idempotency key completes it
     * ({@link LedgerAppend}). A key names one logical write: reusing it for a longer request whose first rows are the stored ones is the
     * client's error, which the service completes as a retry and cannot tell apart.
     */
    MISSION_ROWS
  }

  /**
   * One work package's rows: a transition and its annotations, a standalone annotation, or an operational fact. The Mission-level rows of a
   * {@link Kind#MISSION_ROWS} request are one unit of no work package: {@code wpId} is null for it, and for no other.
   */
  public record UnitRequest(String wpId, List<Row> rows) {
    public UnitRequest {
      rows = List.copyOf(Objects.requireNonNull(rows, "rows"));
    }
  }

  /** One row as the client sent it, without an {@code event_id}: an insertion-ordered tree of String, BigInteger, Double, Boolean, null, List and Map values. */
  public record Row(Object value) {
    public Row {
      Objects.requireNonNull(value, "value");
      if (!(value instanceof Map<?, ?>)) {
        throw new IllegalArgumentException("A row value must be a JSON object");
      }
      value = immutableJson(value);
    }

    private static Object immutableJson(Object value) {
      if (value instanceof Map<?, ?> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
          if (!(entry.getKey() instanceof String key)) {
            throw new IllegalArgumentException("JSON object keys must be strings");
          }
          copy.put(key, immutableJson(entry.getValue()));
        }
        return Collections.unmodifiableMap(copy);
      }
      if (value instanceof List<?> source) {
        List<Object> copy = new ArrayList<>(source.size());
        for (Object item : source) {
          copy.add(immutableJson(item));
        }
        return Collections.unmodifiableList(copy);
      }
      return value;
    }
  }

  /**
   * Who asks (spec-kitty-events#418: the context is the actor only). The Mission is the request path's {@code missionId}, and where its
   * ledger is stored is the service's: no path travels, and the service models no checkout, write surface or destination branch.
   */
  public record Context(String actor) {
    public Context {
      Objects.requireNonNull(actor, "actor");
    }
  }

}
