package org.speckitty.commandcli.application.write;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** One validated write request, with JSON values in the shape Python's {@code json.loads} produces. All containers are deeply immutable. */
public record WriteRequest(String missionId, Kind kind, List<UnitRequest> units, Context context) {

  public WriteRequest {
    Objects.requireNonNull(missionId, "missionId");
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(context, "context");
    units = List.copyOf(Objects.requireNonNull(units, "units"));
  }

  public enum Kind {
    UNIT,
    BATCH,
    ANNOTATION,
    /** One operational fact (spec-kitty-events#379): recorded with structure checks only, never judged. */
    FACT
  }

  /** One work package's rows: a transition and its annotations, a standalone annotation, or an operational fact. */
  public record UnitRequest(String wpId, List<Row> rows) {
    public UnitRequest {
      Objects.requireNonNull(wpId, "wpId");
      rows = List.copyOf(Objects.requireNonNull(rows, "rows"));
    }
  }

  /** One event id and its insertion-ordered tree of String, BigInteger, Double, Boolean, null, List and Map values. */
  public record Row(String eventId, Object value) {
    public Row {
      Objects.requireNonNull(eventId, "eventId");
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
