package org.speckitty.missionstatus.spike.lockinterop;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a log appended to by several writers under one lock must show, whatever the rows say: the guarantees of the lock and of the append,
 * not the shape of a row. Each writer's rows are named by their {@code event_id}s in the order the writer appended them, and the Java
 * writer's rows also by their exact text (the Java side wrote them, so their bytes are known here; a Python writer's bytes are the
 * pinned Core's to choose, and are not compared).
 *
 * <ul>
 *   <li><b>Whole lines:</b> the file ends with LF and holds no CR, and every line is one complete JSON object with a string {@code event_id}:
 *       no torn, merged or interleaved line.
 *   <li><b>Every append present, once:</b> the lines are exactly the acknowledged appends, each once, and nothing else.
 *   <li><b>Writer order:</b> each writer's rows appear in the order it appended them (each append is one locked call, after the last).
 *   <li><b>Java rows intact:</b> every Java row is byte for byte what the Java writer wrote.
 * </ul>
 */
final class AppendedLog {

  /** Strict about trailing tokens: two objects merged into one line are not one complete object. */
  private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

  /** The four guarantees, each as observed, and the line count. */
  record Check(long lines, boolean wholeLines, boolean everyAppendOnce, boolean writerOrderKept, boolean javaRowsIntact) {
    boolean holds() {
      return wholeLines && everyAppendOnce && writerOrderKept && javaRowsIntact;
    }
  }

  private AppendedLog() {}

  /**
   * Checks {@code bytes} against the appends that were acknowledged: {@code appended} maps each writer to its rows' event ids in append
   * order, and {@code javaRows} holds the Java writer's rows, without terminators, in append order ({@code javaWriter} names it).
   */
  static Check check(byte[] bytes, Map<Integer, List<String>> appended, int javaWriter, List<String> javaRows) {
    String text = new String(bytes, StandardCharsets.UTF_8);
    List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
    boolean endsWithLf = lines.removeLast().isEmpty();
    Map<String, Integer> writerOf = new HashMap<>();
    appended.forEach((writer, ids) -> ids.forEach(id -> writerOf.put(id, writer)));

    boolean whole = endsWithLf && text.indexOf('\r') < 0;
    List<String> ids = new ArrayList<>();
    Map<Integer, List<String>> seenByWriter = new LinkedHashMap<>();
    List<String> javaSeen = new ArrayList<>();
    for (String line : lines) {
      String id = eventId(line);
      if (id == null) {
        whole = false;
        continue;
      }
      ids.add(id);
      Integer writer = writerOf.get(id);
      if (writer != null) {
        seenByWriter.computeIfAbsent(writer, w -> new ArrayList<>()).add(id);
        if (writer == javaWriter) {
          javaSeen.add(line);
        }
      }
    }
    Set<String> distinct = new HashSet<>(ids);
    boolean once = ids.size() == lines.size() && distinct.size() == ids.size() && distinct.equals(writerOf.keySet());
    boolean ordered = true;
    for (Map.Entry<Integer, List<String>> writer : appended.entrySet()) {
      ordered &= writer.getValue().equals(seenByWriter.getOrDefault(writer.getKey(), List.of()));
    }
    return new Check(lines.size(), whole, once, ordered, javaSeen.equals(javaRows));
  }

  /** The line's {@code event_id} when the line is one complete JSON object carrying a string one; otherwise null. */
  private static String eventId(String line) {
    JsonNode node;
    try {
      node = JSON.readTree(line);
    } catch (JacksonException e) {
      return null;
    }
    if (node == null || !node.isObject() || !node.path("event_id").isString()) {
      return null;
    }
    return node.get("event_id").asString();
  }
}
