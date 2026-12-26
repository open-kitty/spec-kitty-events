package org.speckitty.missionstatus.domain.wire;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The one JSON reader of the Events wire (FR-023): RFC 8259 text that is also I-JSON (RFC 7493). The request parser of the write service
 * and the ledger line reader of both services use it, so a request and a stored line are accepted and refused by the same rule.
 *
 * <p>Refused: text that is not UTF-8; anything but exactly one JSON value (trailing tokens); a duplicate member name in any object; a
 * number that is not finite (the {@code NaN} family is no JSON, and a literal such as {@code 1e400} overflows binary64); an integer literal
 * outside ±(2^53−1), which binary64 cannot hold exactly, so its JCS form would change the value; and an unpaired surrogate, in a member name
 * or a string, which the strict Jackson tree accepts as an escape (a backslash, {@code u}, then {@code d800}) and I-JSON does not. A refusal carries no text of the
 * input.
 *
 * <p>Numbers other than integers are read as binary64, the value JCS writes ({@link Jcs}).
 */
public final class WireJson {

  /** The largest integer binary64 holds exactly, 2^53−1 (RFC 7493 section 2.2). */
  public static final long MAX_SAFE_INTEGER = 9_007_199_254_740_991L;

  private static final BigInteger MAX = BigInteger.valueOf(MAX_SAFE_INTEGER);
  private static final BigInteger MIN = MAX.negate();

  private static final JsonMapper MAPPER = JsonMapper.builder()
      .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .build();

  /** The text is no I-JSON document. Carries no text of the input. */
  public static final class Refused extends RuntimeException {
    private static final long serialVersionUID = 1L;

    Refused(String reason) {
      super(reason, null, false, false);
    }
  }

  private WireJson() {}

  /** Parses UTF-8 bytes holding exactly one I-JSON value. */
  public static JsonNode parse(byte[] utf8) {
    String text;
    try {
      text = StandardCharsets.UTF_8.newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(utf8))
          .toString();
    } catch (CharacterCodingException notUtf8) {
      throw new Refused("not UTF-8");
    }
    return parse(text);
  }

  /** Parses text holding exactly one I-JSON value; whitespace around it is allowed, as RFC 8259 allows it. */
  public static JsonNode parse(String text) {
    JsonNode root;
    try {
      root = MAPPER.readTree(text);
    } catch (JacksonException notJson) {
      throw new Refused("not JSON");
    }
    if (root == null || root.isMissingNode()) {
      throw new Refused("no JSON value");
    }
    check(root);
    return root;
  }

  /** The mapper behind the reader: for building trees (never for reading text, which goes through {@link #parse}). */
  public static JsonMapper mapper() {
    return MAPPER;
  }

  private static void check(JsonNode node) {
    if (node.isObject()) {
      for (Map.Entry<String, JsonNode> member : node.properties()) {
        requirePairedSurrogates(member.getKey());
        check(member.getValue());
      }
    } else if (node.isArray()) {
      for (JsonNode item : node) {
        check(item);
      }
    } else if (node.isString()) {
      requirePairedSurrogates(node.asString());
    } else if (node.isIntegralNumber()) {
      BigInteger value = node.bigIntegerValue();
      if (value.compareTo(MIN) < 0 || value.compareTo(MAX) > 0) {
        throw new Refused("an integer outside +/-(2^53-1)");
      }
    } else if (node.isNumber() && !Double.isFinite(node.doubleValue())) {
      throw new Refused("a number that is not finite");
    }
  }

  /** Throws unless every surrogate code unit of {@code text} is half of a high-low pair. */
  static void requirePairedSurrogates(String text) {
    for (int index = 0; index < text.length(); index++) {
      char unit = text.charAt(index);
      if (Character.isHighSurrogate(unit) && index + 1 < text.length() && Character.isLowSurrogate(text.charAt(index + 1))) {
        index++;
      } else if (Character.isSurrogate(unit)) {
        throw new Refused("an unpaired surrogate");
      }
    }
  }
}
