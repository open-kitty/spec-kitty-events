package org.speckitty.missionstatus.domain.model;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The package's {@code diary._canonical_key} of a lane-transition row: {@code json.dumps(StatusEvent.from_dict(row).to_dict(),
 * sort_keys=True, default=str)}, the one key both services pick a canonical-minimum row by (the read fold's {@code _dedup_referenced} and
 * seed dedup in {@code event-log}, the write fold in {@code command-cli}; spec-kitty-events#377, #380). It is built from the decoded row
 * ({@code Map}, {@code List}, {@code String}, {@code BigInteger}, {@code Double}, {@code Boolean}, null), as {@code to_dict} rebuilds it:
 * a member {@code from_dict} does not read is dropped, a member it defaults is filled, {@code DoneEvidence} and {@code ReviewResult} are
 * normalised ({@code to_dict} drops empty lists and a null {@code feedback_path}), a scalar actor is {@code str()}-coerced, a referenced
 * row carries its {@code definition}, and the text is Python's {@code ensure_ascii} JSON (every non-ASCII character escaped). The
 * keys are compared as text by code point, as Python's {@code min} compares them. A list or object actor is kept as it is (Python's
 * {@code str()} of one is its {@code repr}).
 *
 * <p>The row must already be one the package's reader accepts; the key of any other row is not defined.
 */
public final class CanonicalKey {

  private CanonicalKey() {}

  /** {@code _canonical_key} of an accepted lane-transition row. */
  public static String of(Map<String, Object> row) {
    Map<String, Object> dict = new LinkedHashMap<>();
    dict.put("event_id", row.get("event_id"));
    Object slug = row.get("mission_slug");
    dict.put("mission_slug", truthy(slug) ? slug : row.containsKey("feature_slug") ? row.get("feature_slug") : "");
    dict.put("wp_id", row.get("wp_id"));
    dict.put("from_lane", row.get("from_lane"));
    dict.put("to_lane", row.get("to_lane"));
    dict.put("at", row.get("at"));
    dict.put("actor", actor(row.get("actor")));
    dict.put("force", row.get("force"));
    dict.put("execution_mode", row.get("execution_mode"));
    dict.put("reason", row.get("reason"));
    dict.put("review_ref", row.get("review_ref"));
    dict.put("evidence", truthy(row.get("evidence")) ? evidence((Map<?, ?>) row.get("evidence")) : null);
    dict.put("policy_metadata", row.get("policy_metadata"));
    if (truthy(row.get("review_result"))) {
      dict.put("review_result", reviewResult((Map<?, ?>) row.get("review_result")));
    }
    if (row.get("mission_id") != null) {
      dict.put("mission_id", row.get("mission_id"));
    }
    // A referenced row's to_dict carries its definition (spec-kitty-events#377), already checked to be exactly its three text members.
    if (row.get("definition") != null) {
      dict.put("definition", row.get("definition"));
    }
    return dumps(dict);
  }

  /** {@code json.dumps(value, sort_keys=True)} of decoded JSON, with Python's default separators and {@code ensure_ascii}. */
  public static String dumps(Object value) {
    StringBuilder out = new StringBuilder();
    dump(value, out);
    return out.toString();
  }

  /** {@code decode_actor}: a structured actor is copied with its key set; any other value is {@code str()}-coerced. */
  private static Object actor(Object value) {
    if (value instanceof Map<?, ?> record) {
      Map<String, Object> decoded = new LinkedHashMap<>();
      for (String field : List.of("role", "profile", "tool", "model")) {
        decoded.put(field, record.get(field));
      }
      // decode_actor keeps the optional fifth key when it is present (spec-kitty-events 11.5.0, #263), so to_dict carries it.
      if (record.containsKey("profile_source")) {
        decoded.put("profile_source", record.get("profile_source"));
      }
      return decoded;
    }
    return switch (value) {
      case null -> "None";
      case Boolean flag -> flag ? "True" : "False";
      case BigInteger integer -> integer.toString();
      case Double number -> pyFloat(number);
      default -> value;
    };
  }

  private static Map<String, Object> evidence(Map<?, ?> evidence) {
    Map<String, Object> out = new LinkedHashMap<>();
    Map<?, ?> review = (Map<?, ?>) evidence.get("review");
    out.put("review", fields(review, "reviewer", "verdict", "reference"));
    List<Object> repos = elements(evidence.get("repos"));
    if (!repos.isEmpty()) {
      List<Object> normalised = new ArrayList<>();
      for (Object element : repos) {
        Map<?, ?> repo = (Map<?, ?>) element;
        Map<String, Object> entry = fields(repo, "repo", "branch", "commit");
        List<Object> files = elements(repo.get("files_touched"));
        if (!files.isEmpty()) {
          entry.put("files_touched", files);
        }
        normalised.add(entry);
      }
      out.put("repos", normalised);
    }
    List<Object> verification = elements(evidence.get("verification"));
    if (!verification.isEmpty()) {
      List<Object> normalised = new ArrayList<>();
      for (Object element : verification) {
        normalised.add(fields((Map<?, ?>) element, "command", "result", "summary"));
      }
      out.put("verification", normalised);
    }
    return out;
  }

  private static Map<String, Object> reviewResult(Map<?, ?> result) {
    Map<String, Object> out = fields(result, "reviewer", "verdict", "reference");
    if (result.get("feedback_path") != null) {
      out.put("feedback_path", result.get("feedback_path"));
    }
    return out;
  }

  private static Map<String, Object> fields(Map<?, ?> source, String... names) {
    Map<String, Object> out = new LinkedHashMap<>();
    for (String name : names) {
      out.put(name, source.get(name));
    }
    return out;
  }

  /** {@code list(value)} of an absent, list, string or object value, as the decoders iterate it. */
  private static List<Object> elements(Object value) {
    List<Object> out = new ArrayList<>();
    switch (value) {
      case List<?> list -> out.addAll(list);
      case String string -> string.codePoints().forEach(cp -> out.add(new String(Character.toChars(cp))));
      case Map<?, ?> map -> out.addAll(map.keySet());
      case null, default -> {}
    }
    return out;
  }

  // ---- json.dumps(sort_keys=True), default separators, ensure_ascii ----------------------------------------------------------

  @SuppressWarnings("unchecked")
  private static void dump(Object value, StringBuilder out) {
    switch (value) {
      case null -> out.append("null");
      case Boolean flag -> out.append(flag ? "true" : "false");
      case BigInteger integer -> out.append(integer);
      case Double number -> out.append(pyFloat(number));
      case String string -> quote(string, out);
      case List<?> list -> {
        out.append('[');
        for (int i = 0; i < list.size(); i++) {
          if (i > 0) {
            out.append(", ");
          }
          dump(list.get(i), out);
        }
        out.append(']');
      }
      case Map<?, ?> map -> {
        List<String> keys = new ArrayList<>((java.util.Set<String>) map.keySet());
        keys.sort(CodePoints::compare);
        out.append('{');
        for (int i = 0; i < keys.size(); i++) {
          if (i > 0) {
            out.append(", ");
          }
          quote(keys.get(i), out);
          out.append(": ");
          dump(map.get(keys.get(i)), out);
        }
        out.append('}');
      }
      default -> quote(String.valueOf(value), out);
    }
  }

  private static void quote(String text, StringBuilder out) {
    out.append(PyText.jsonQuote(text));
  }

  /** Python's {@code float.__repr__}: the shortest digits, scientific below 1e-4 and from 1e16. */
  public static String pyFloat(double number) {
    if (Double.isNaN(number)) {
      return "NaN";
    }
    if (Double.isInfinite(number)) {
      return number > 0 ? "Infinity" : "-Infinity";
    }
    if (number == 0.0) {
      return 1 / number < 0 ? "-0.0" : "0.0";
    }
    BigDecimal decimal = new BigDecimal(Double.toString(Math.abs(number))).stripTrailingZeros();
    String digits = decimal.unscaledValue().toString();
    int exponent = digits.length() - decimal.scale() - 1;
    String sign = number < 0 ? "-" : "";
    if (exponent < -4 || exponent >= 16) {
      String mantissa = digits.length() == 1 ? digits : digits.charAt(0) + "." + digits.substring(1);
      return sign + mantissa + "e" + (exponent < 0 ? "-" : "+") + String.format("%02d", Math.abs(exponent));
    }
    String plain = decimal.toPlainString();
    return sign + (plain.contains(".") ? plain : plain + ".0");
  }

  /** Python truthiness of a decoded JSON value. */
  private static boolean truthy(Object value) {
    return switch (value) {
      case null -> false;
      case Boolean flag -> flag;
      case BigInteger integer -> integer.signum() != 0;
      case Double number -> number != 0.0;
      case String string -> !string.isEmpty();
      case List<?> list -> !list.isEmpty();
      case Map<?, ?> map -> !map.isEmpty();
      default -> true;
    };
  }
}
