package org.speckitty.missionstatus.domain.wire;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * The JSON Canonicalization Scheme (RFC 8785) over a tree {@link WireJson} read (FR-024): the form of every ledger line the service writes,
 * and the form two values are compared in. Members are sorted by their names as UTF-16 code units ({@link String#compareTo}); strings are
 * written as UTF-8 with only {@code "}, {@code \} and the control characters escaped ({@code \b \f \n \r \t}, the rest as
 * a backslash, {@code u00} and two lower-case hex digits); numbers are written in the ECMAScript shortest round-trip form of their binary64 value ({@link Es6Numbers}); there is
 * no whitespace.
 */
public final class Jcs {

  private static final char[] HEX = "0123456789abcdef".toCharArray();

  private Jcs() {}

  /** The canonical UTF-8 bytes of {@code value}. */
  public static byte[] bytes(JsonNode value) {
    return text(value).getBytes(StandardCharsets.UTF_8);
  }

  /** The canonical text of {@code value}. */
  public static String text(JsonNode value) {
    StringBuilder out = new StringBuilder();
    write(value, out);
    return out.toString();
  }

  private static void write(JsonNode node, StringBuilder out) {
    if (node.isObject()) {
      List<Map.Entry<String, JsonNode>> members = new ArrayList<>(node.properties());
      members.sort(Map.Entry.comparingByKey());
      out.append('{');
      for (int index = 0; index < members.size(); index++) {
        if (index > 0) out.append(',');
        string(members.get(index).getKey(), out);
        out.append(':');
        write(members.get(index).getValue(), out);
      }
      out.append('}');
    } else if (node.isArray()) {
      out.append('[');
      for (int index = 0; index < node.size(); index++) {
        if (index > 0) out.append(',');
        write(node.get(index), out);
      }
      out.append(']');
    } else if (node.isString()) {
      string(node.asString(), out);
    } else if (node.isIntegralNumber() && node.canConvertToExactIntegral() && node.canConvertToLong()
        && Math.abs(node.longValue()) <= WireJson.MAX_SAFE_INTEGER) {
      out.append(node.longValue());
    } else if (node.isNumber()) {
      out.append(Es6Numbers.format(node.doubleValue()));
    } else if (node.isBoolean()) {
      out.append(node.booleanValue());
    } else if (node.isNull()) {
      out.append("null");
    } else {
      throw new IllegalArgumentException("not a JSON value: " + node.getNodeType());
    }
  }

  private static void string(String value, StringBuilder out) {
    out.append('"');
    for (int index = 0; index < value.length(); index++) {
      char unit = value.charAt(index);
      switch (unit) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\b' -> out.append("\\b");
        case '\f' -> out.append("\\f");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> {
          if (unit < 0x20) {
            out.append("\\u00").append(HEX[unit >> 4]).append(HEX[unit & 0xf]);
          } else {
            out.append(unit);
          }
        }
      }
    }
    out.append('"');
  }
}
