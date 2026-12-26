package org.speckitty.missionstatus.domain.wire;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A JSON value as plain Java data, and back: {@code Map} (members in document order), {@code List}, {@code String}, {@code BigInteger}
 * (an integer), {@code Double} (any other number), {@code Boolean} and {@code null}. The services' row checks read rows in this form; the
 * JCS form of such a value is {@link #jcs}.
 */
public final class WireValues {

  private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

  private WireValues() {}

  /** The plain value of {@code node}. */
  public static Object value(JsonNode node) {
    if (node.isObject()) {
      Map<String, Object> value = new LinkedHashMap<>();
      for (Map.Entry<String, JsonNode> member : node.properties()) {
        value.put(member.getKey(), value(member.getValue()));
      }
      return value;
    }
    if (node.isArray()) {
      List<Object> value = new ArrayList<>(node.size());
      for (JsonNode item : node) {
        value.add(value(item));
      }
      return value;
    }
    if (node.isString()) return node.asString();
    if (node.isIntegralNumber()) return node.bigIntegerValue();
    if (node.isNumber()) return node.doubleValue();
    if (node.isBoolean()) return node.booleanValue();
    if (node.isNull()) return null;
    throw new IllegalArgumentException("not a JSON value: " + node.getNodeType());
  }

  /** The tree of a plain value. */
  public static JsonNode node(Object value) {
    return switch (value) {
      case null -> NODES.nullNode();
      case Map<?, ?> map -> {
        ObjectNode object = NODES.objectNode();
        for (Map.Entry<?, ?> member : map.entrySet()) {
          object.set((String) member.getKey(), node(member.getValue()));
        }
        yield object;
      }
      case List<?> list -> {
        ArrayNode array = NODES.arrayNode();
        for (Object item : list) {
          array.add(node(item));
        }
        yield array;
      }
      case String text -> NODES.stringNode(text);
      case BigInteger integer -> NODES.numberNode(integer);
      case Long integer -> NODES.numberNode(integer);
      case Integer integer -> NODES.numberNode(integer);
      case Double number -> NODES.numberNode(number);
      case BigDecimal number -> NODES.numberNode(number.doubleValue());
      case Boolean flag -> NODES.booleanNode(flag);
      default -> throw new IllegalArgumentException("not a JSON value: " + value.getClass().getName());
    };
  }

  /** The JCS bytes (RFC 8785) of a plain value. */
  public static byte[] jcs(Object value) {
    return Jcs.bytes(node(value));
  }

  /** The JCS bytes of a plain value followed by one newline: a ledger line. */
  public static byte[] line(Object value) {
    byte[] canonical = jcs(value);
    byte[] line = new byte[canonical.length + 1];
    System.arraycopy(canonical, 0, line, 0, canonical.length);
    line[canonical.length] = '\n';
    return line;
  }

  /** The JCS text of a plain value. */
  public static String text(Object value) {
    return new String(jcs(value), StandardCharsets.UTF_8);
  }
}
