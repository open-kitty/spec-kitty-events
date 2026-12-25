package org.speckitty.missionstatus.adapter.out.filesystem.codec;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.speckitty.missionstatus.domain.model.LedgerLine;
import org.speckitty.missionstatus.domain.model.LineKind;

/**
 * The codec against live Python, line shape by line shape. {@link OracleCases} holds the verdict the CLI's event-stream partition gave
 * for each line. The Java verdict must equal it, except for the shapes in {@link #DIVERGENCES}, each with the reason and the decision.
 *
 * <p>Python's two classes of "not an event object" stay apart: a JSON value that is not an object is {@code NOT_OBJECT}, and an object that
 * is no usable row (a missing key, an unknown lane or kind, a bad nested value, or a shape on which Python crashes) is
 * {@code UNUSABLE_ROW}. A stream stops on the first and skips the second (Python's {@code poll_once} raises only on the first); a request
 * route refuses both.
 */
class LedgerLineOracleParityTest {

  /** Case name to the Java verdict where it differs from the oracle, on purpose. */
  private static final Map<String, String> DIVERGENCES = divergences();

  private static Map<String, String> divergences() {
    java.util.HashMap<String, String> map = new java.util.HashMap<>();
    // D1 and D6 are retired (#380, Operator ruling of 25 December 2026): they were lane rows without a definition, which 13.0.0 reads
    // as written for Events 12 whatever their members ({@link #lane12}).
    // D7. materialize_snapshot reads the ledger with two readers that frame lines differently (str.splitlines() splits at a lone CR, at
    // U+0085 and at U+2028 and U+2029; a text-mode reader does not), so one of those characters inside an otherwise valid row makes it fail
    // there. A physical line here ends at the newline byte only, so the line is read whole and, having no definition, was written for
    // Events 12. Live count: 0.
    for (String name : List.of("status-lone-cr-between-tokens", "status-nel-in-string", "status-line-separator-in-string")) {
      map.put(name, "malformed:events_12");
    }
    // D2 is retired (#328): Python no longer str()-coerces an annotation's wp_id, so the codec and the oracle both refuse a non-string one.
    // D3 is retired (#380): a Mission-level row without a text event_id or timestamp is recorded like any other, with those members null.
    // D4 is not listed: Python CRASHES (AttributeError, not a StoreError) on an annotation delta or subtasks value that is not an object;
    // the oracle verdict "crash:*" is read as a refused line, which is what the codec answers.
    // D5. Python's str.splitlines() also splits at U+2028 and similar separators, so a ledger holding one inside a string reads as
    // two lines there; a physical line here ends at the newline byte only (the stream cursor's definition). The line is valid JSON, an
    // object with no kind and no definition, so 13.0.0 sets it aside as an Events 12 row.
    map.put("not-json-raw-newline-in-string", "malformed:events_12");
    // D8. An annotation's subtask statuses are open names in 13.0.0 (#382, open_state_name): the 12.x oracle refused a status outside the
    // closed lane vocabulary; the package now reads it, and so does the codec.
    map.put("annotation-delta-subtasks-bad-status", "annotation:WP09");
    return Map.copyOf(map);
  }

  @TestFactory
  List<DynamicTest> everyLineShapeGetsTheVerdictOfLivePython() {
    return OracleCases.all().stream()
        .map(
            testCase ->
                DynamicTest.dynamicTest(
                    testCase.name(),
                    () -> {
                      String expected = DIVERGENCES.getOrDefault(testCase.name(), expected(testCase));
                      assertThat(verdict(testCase.line())).as(testCase.name()).isEqualTo(expected);
                    }))
        .toList();
  }

  @Test
  void everyDivergenceReallyDiffersFromTheOracleSoNoneIsStale() {
    for (OracleCases.Case testCase : OracleCases.all()) {
      String decision = DIVERGENCES.get(testCase.name());
      if (decision != null) {
        assertThat(decision).as(testCase.name()).isNotEqualTo(expected(testCase));
      }
    }
  }

  @Test
  void theOracleTableCoversEveryShapeGroupAndEveryDivergenceNamesARealCase() {
    List<String> names = OracleCases.all().stream().map(OracleCases.Case::name).toList();
    assertThat(names).hasSizeGreaterThan(250).doesNotHaveDuplicates();
    assertThat(names).containsAll(DIVERGENCES.keySet());
    for (String prefix : List.of("blank-", "not-json-", "not-object-", "json-", "status-", "annotation-", "lifecycle-", "retro-", "kind-")) {
      assertThat(names).as(prefix).anyMatch(name -> name.startsWith(prefix));
    }
    // Every verdict class of the oracle occurs, so the table is not vacuous.
    List<String> verdicts = OracleCases.all().stream().map(OracleCases.Case::oracle).toList();
    assertThat(verdicts).contains("status", "lifecycle", "ignored", "blank", "malformed:not_json", "malformed:not_object", "malformed:invalid_row");
    assertThat(verdicts).anyMatch(v -> v.startsWith("annotation:"));
  }

  /**
   * The verdict a lane row without a definition gets in 13.0.0 (Operator ruling of 25 December 2026, "Require definition, we will not
   * support 12.x versions anymore"): the 12.x oracle's verdict on such a row no longer applies. A row the JSON parser refuses stays as the
   * oracle says; any object without a definition was written for Events 12, whatever members it lacks ({@code parse_diary} decides on the
   * definition alone).
   */
  private static String lane12(OracleCases.Case testCase) {
    String oracle = testCase.oracle();
    if (oracle.equals("malformed:not_json") || oracle.equals("malformed:not_object")) {
      return oracle;
    }
    return "malformed:events_12";
  }

  private static String expected(OracleCases.Case testCase) {
    if (testCase.name().startsWith("status-")) {
      return lane12(testCase);
    }
    return withoutDefinition(testCase) ? "malformed:events_12" : normalised(testCase.oracle());
  }

  /**
   * Whether 13.0.0's {@code parse_diary} sets the line aside as an Events 12 row: an object with no {@code kind}, that is no Mission-level
   * row, and whose {@code definition} is absent or null, whatever else it holds or lacks (the 12.x oracle called the ones that lack a lane
   * row's members an invalid row). A line the oracle could not read as an object keeps the oracle's verdict.
   */
  private static boolean withoutDefinition(OracleCases.Case testCase) {
    String oracle = testCase.oracle();
    if (!oracle.equals("malformed:invalid_row")) {
      return false;
    }
    Object parsed;
    try {
      parsed = PythonJson.parse(testCase.line());
    } catch (RuntimeException notJson) {
      return false;
    }
    if (!(parsed instanceof Map<?, ?> row) || row.get("kind") != null || row.get("definition") != null || row.containsKey("event_type")) {
      return false;
    }
    boolean retrospective = (row.get("event_name") instanceof String name && name.startsWith("retrospective."))
        || (row.get("type") instanceof String type && List.of("RetrospectiveCaptured", "RetrospectiveCaptureFailed", "RetrospectiveSkipped").contains(type));
    return !retrospective;
  }

  /**
   * The oracle's verdict in the decoder's vocabulary. The oracle tells a lifecycle row of the seven forwarded types from any other non-lane
   * row; the decoder records both as one Mission-level row (#380, "Records + factual views"), and the package skips both alike.
   */
  private static String normalised(String oracle) {
    if (oracle.equals("lifecycle") || oracle.equals("ignored")) {
      return "mission";
    }
    return oracle.equals("malformed:invalid_row") || oracle.startsWith("crash:") ? "malformed:unusable_row" : oracle;
  }

  /** The verdict string of the decoder for one line, in the oracle's vocabulary. */
  static String verdict(String line) {
    LedgerLine decoded = LedgerLineDecoder.decodeLine(1, (line + "\n").getBytes(StandardCharsets.UTF_8));
    return switch (decoded.kind()) {
      case LineKind.Referenced referenced -> "referenced";
      case LineKind.Fact fact -> "fact";
      case LineKind.Mission mission -> "mission";
      case LineKind.Annotation annotation -> "annotation:" + annotation.wpId();
      case LineKind.Blank blank -> "blank";
      case LineKind.Malformed malformed -> "malformed:" + malformed.reason().name().toLowerCase(java.util.Locale.ROOT);
    };
  }
}
