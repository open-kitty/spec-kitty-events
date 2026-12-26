package org.speckitty.missionstatus.domain.wire;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleFunction;

/**
 * The JCS conformance data (resources {@code jcs/}, see its README) and the checks over it, shared by domain-model's JVM tests and
 * command-cli's native test image, so the writer is held to the same vectors on the JVM and in the image (FR-024, SC-005).
 */
public final class JcsConformance {

  /** The RFC 8785 vectors (cyberphone testdata). */
  public static final List<String> VECTORS = List.of("arrays", "french", "structures", "unicode", "values", "weird");

  private JcsConformance() {}

  public static byte[] resource(String name) {
    try (InputStream in = JcsConformance.class.getResourceAsStream("/jcs/" + name)) {
      if (in == null) throw new IllegalStateException("missing resource /jcs/" + name);
      return in.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The vectors whose input does not canonicalise to their output byte for byte; empty when all pass. */
  public static List<String> vectorMismatches() {
    List<String> mismatches = new ArrayList<>();
    for (String vector : VECTORS) {
      byte[] canonical = Jcs.bytes(WireJson.parse(resource("in-" + vector + ".json")));
      String expected = new String(resource("out-" + vector + ".json"), StandardCharsets.UTF_8);
      String actual = new String(canonical, StandardCharsets.UTF_8);
      if (!actual.equals(expected)) mismatches.add(vector + ": " + actual + " != " + expected);
    }
    return mismatches;
  }

  /** The sample values {@code formatter} writes otherwise than ECMAScript's {@code Number::toString}; empty when all agree. */
  public static List<String> es6Mismatches(DoubleFunction<String> formatter) {
    List<String> mismatches = new ArrayList<>();
    for (String line : new String(resource("es6-sample.csv"), StandardCharsets.UTF_8).split("\n")) {
      if (line.isEmpty()) continue;
      int comma = line.indexOf(',');
      double value = Double.longBitsToDouble(Long.parseUnsignedLong(line.substring(0, comma), 16));
      String expected = line.substring(comma + 1);
      String actual = formatter.apply(value);
      if (!actual.equals(expected)) mismatches.add(line + " -> " + actual);
    }
    return mismatches;
  }

  /** How many values the ES6 sample holds. */
  public static long es6SampleSize() {
    return new String(resource("es6-sample.csv"), StandardCharsets.UTF_8).lines().filter(line -> !line.isEmpty()).count();
  }
}
