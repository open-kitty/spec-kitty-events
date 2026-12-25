package org.speckitty.commandcli.domain.authority;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WriteFoldTest {
  @Test
  void inputRulesSkipBlanksAndNonLaneRowsAndFailClosed() {
    FoldView folded = WriteFold.fold(List.of(new LogLine.Blank(), new LogLine.Value(Map.of("event_type", "DecisionPointRecorded"))));
    assertThat(folded.all()).isEmpty();
    assertThatThrownBy(() -> WriteFold.fold(List.of(new LogLine.Unparseable()))).isInstanceOf(UnreducibleLog.class);
    assertThatThrownBy(() -> WriteFold.fold(List.of(Map.of("kind", "future"))))
        .isInstanceOf(UnreducibleLog.class).hasMessageContaining("future");
    assertThatThrownBy(() -> WriteFold.fold(List.of(Map.of("event_id", "x")))).isInstanceOf(UnreducibleLog.class);
    Map<String, Object> missingId = AuthorityFixtures.row(null, "planned");
    missingId.remove("event_id");
    assertThatThrownBy(() -> WriteFold.fold(List.of(missingId))).isInstanceOf(UnreducibleLog.class);
  }

  @Test
  void transitionsMissingRequiredFieldsAreUnreducible() {
    for (String field : List.of("wp_id", "at", "actor", "force", "execution_mode")) {
      Map<String, Object> malformed = AuthorityFixtures.row(null, "planned");
      malformed.remove(field);
      assertThatThrownBy(() -> WriteFold.fold(List.of(malformed)))
          .as(field)
          .isInstanceOf(UnreducibleLog.class)
          .hasMessageContaining(field);
    }
  }

  @Test
  void structuredActorsRequireAnExactCoreKeySet() {
    Map<String, Object> subset = AuthorityFixtures.row(null, "planned");
    subset.put("actor", Map.of("tool", "codex"));
    assertThatThrownBy(() -> WriteFold.fold(List.of(subset))).isInstanceOf(UnreducibleLog.class);

    Map<String, Object> extra = AuthorityFixtures.row(null, "planned");
    Map<String, Object> actor = new LinkedHashMap<>();
    actor.put("role", "implementer");
    actor.put("profile", null);
    actor.put("tool", "codex");
    actor.put("model", null);
    actor.put("unexpected", null);
    extra.put("actor", actor);
    assertThatThrownBy(() -> WriteFold.fold(List.of(extra))).isInstanceOf(UnreducibleLog.class);
  }

  @Test
  void structuredActorValuesAndProfileSourceFollowCoreValidation() {
    Map<String, Object> wrongType = AuthorityFixtures.row(null, "planned");
    wrongType.put("actor", Map.of("role", "implementer", "profile", "p", "tool", 1, "model", "m"));
    assertThatThrownBy(() -> WriteFold.fold(List.of(wrongType))).isInstanceOf(UnreducibleLog.class);

    Map<String, Object> inconsistent = AuthorityFixtures.row(null, "planned");
    Map<String, Object> actor = new LinkedHashMap<>();
    actor.put("role", "implementer");
    actor.put("profile", null);
    actor.put("profile_source", "invocation");
    actor.put("tool", "codex");
    actor.put("model", null);
    inconsistent.put("actor", actor);
    assertThatThrownBy(() -> WriteFold.fold(List.of(inconsistent))).isInstanceOf(UnreducibleLog.class);

    actor.put("profile", "java-jenny");
    assertThat(WriteFold.fold(List.of(inconsistent)).of("WP01").heldState()).isEqualTo("planned");
  }

  @Test
  void skipsRetrospectiveEventNameRows() {
    assertSkipsRetrospectiveRow(Map.of("event_name", "retrospective.captured"));
  }

  @Test
  void skipsRetrospectiveCapturedTypeRows() {
    assertSkipsRetrospectiveRow(Map.of("type", "RetrospectiveCaptured"));
  }

  @Test
  void skipsRetrospectiveCaptureFailedTypeRows() {
    assertSkipsRetrospectiveRow(Map.of("type", "RetrospectiveCaptureFailed"));
  }

  @Test
  void skipsRetrospectiveSkippedTypeRows() {
    assertSkipsRetrospectiveRow(Map.of("type", "RetrospectiveSkipped"));
  }

  private static void assertSkipsRetrospectiveRow(Map<String, Object> retrospective) {
    FoldView folded = WriteFold.fold(List.of(retrospective, AuthorityFixtures.row(null, "planned")));
    assertThat(folded.of("WP01").heldState()).isEqualTo("planned");
  }

  // ---- claim-triple replant vs a later claim: a later claim owns the triple over any earlier annotation (#297) -----------------


  /**
   * #298 case 2 (operator re-ruling 2026-12-01): the contract types {@code wp_id} as a string, so a number, boolean, null, array or
   * object on a transition or an annotation makes the log unreducible, as it is to the package's reader.
   */
  @Test
  void aNonStringWpIdOnATransitionOrAnAnnotationIsUnreducible() {
    for (Object wpId : java.util.Arrays.asList(java.math.BigInteger.ONE, true, null, List.of("WP01"), Map.of("id", "WP01"))) {
      Map<String, Object> claim = AuthorityFixtures.row(null, "claimed");
      claim.put("wp_id", wpId);
      assertThatThrownBy(() -> WriteFold.fold(List.of(claim))).as("transition " + wpId)
          .isInstanceOf(UnreducibleLog.class).hasMessageContaining("wp_id");
      Map<String, Object> note = annotation("WP01", delta(Map.of("agent", "bob")));
      note.put("wp_id", wpId);
      assertThatThrownBy(() -> WriteFold.fold(List.of(AuthorityFixtures.row(null, "claimed"), note))).as("annotation " + wpId)
          .isInstanceOf(UnreducibleLog.class).hasMessageContaining("wp_id");
    }
  }

  /**
   * #298 case 1 (operator re-ruling 2026-12-01): the contract types {@code release_runtime_claim} as a boolean, so a non-boolean makes
   * the log unreducible instead of being read with Python truthiness; {@code true}, {@code false} and null (absent) are read.
   */
  @Test
  void aReleaseRuntimeClaimIsABooleanOrTheLogIsUnreducible() {
    for (Object flag : List.of(java.math.BigInteger.ONE, java.math.BigInteger.ZERO, "yes", "", 0.5, List.of(0), List.of(), Map.of("a", 1))) {
      assertThatThrownBy(() -> WriteFold.fold(List.of(release(flag)))).as("non-boolean " + flag)
          .isInstanceOf(UnreducibleLog.class).hasMessageContaining("delta.release_runtime_claim");
    }
    for (Object flag : java.util.Arrays.asList(true, false, null)) {
      assertThat(WriteFold.fold(List.of(release(flag))).all()).as("an annotation moves no state: " + flag).isEmpty();
    }
  }

  private static Map<String, Object> release(Object flag) {
    Map<String, Object> release = new LinkedHashMap<>();
    release.put("release_runtime_claim", flag);
    release.put("agent", "codex");
    return annotation("WP01", release);
  }

  @Test
  void aLogWithAnyTransitionRowWithoutADefinitionIsAnEvents12LogAndIsRefusedWhole() {
    Map<String, Object> referenced = AuthorityFixtures.row(null, "proposed");
    Map<String, Object> events12 = AuthorityFixtures.events12Row("genesis", "planned");
    events12.put("event_id", "01J00000000000000000000009");
    events12.put("wp_id", "WP02");
    for (List<Map<String, Object>> log : List.of(List.of(events12), List.of(referenced, events12), List.of(events12, referenced))) {
      assertThatThrownBy(() -> WriteFold.fold(log)).isInstanceOf(Events12Log.class).hasMessage(Events12Log.DETAIL);
    }
    events12.put("definition", null);
    assertThatThrownBy(() -> WriteFold.fold(List.of(referenced, events12))).as("a null definition is none").isInstanceOf(Events12Log.class);
    assertThat(WriteFold.holdsEvents12Rows(List.of(new LogLine.Value(referenced), new LogLine.Value(annotation("WP01", Map.of("note", "n"))))))
        .as("an annotation carries no definition and is no Events 12 row").isFalse();
  }

  /** An Events 12 log is reported as one even when another of its lines cannot be parsed, before or after the Events 12 row. */
  @Test
  void anEvents12LogWithAnUnparseableLineIsStillAnEvents12Log() {
    LogLine events12 = new LogLine.Value(AuthorityFixtures.events12Row("genesis", "planned"));
    LogLine referenced = new LogLine.Value(AuthorityFixtures.row(null, "proposed"));
    for (List<LogLine> log : List.of(List.of(new LogLine.Unparseable(), events12), List.of(events12, new LogLine.Unparseable()))) {
      assertThatThrownBy(() -> WriteFold.fold(log)).isInstanceOf(Events12Log.class).hasMessage(Events12Log.DETAIL);
    }
    // without an Events 12 row, the unparseable line is what is reported
    assertThatThrownBy(() -> WriteFold.fold(List.of(referenced, new LogLine.Unparseable())))
        .isInstanceOf(UnreducibleLog.class).isNotInstanceOf(Events12Log.class).hasMessageContaining("Invalid JSON");
  }

  @Test
  void rowsFoldByContinuityInRecordOrderAndAStaleRowIsReadAndNotApplied() {
    List<Map<String, Object>> rows = AuthorityFixtures.rows(new String[][] {{null, "proposed"}, {"proposed", "investigating"},
        {"proposed", "accepted"}});
    List<Map<String, Object>> shuffled = List.of(rows.get(2), rows.get(0), rows.get(1));
    WpWriteState state = WriteFold.fold(shuffled).of("WP01");
    assertThat(state.heldState()).as("the third row does not name the state held").isEqualTo("investigating");
    assertThat(state.lastRow()).isEqualTo(RecordKey.of(rows.get(2)));
    assertThat(WriteFold.fold(List.<Map<String, Object>>of()).of("WP99")).isEqualTo(WpWriteState.none());
    assertThat(WriteFold.fold(List.of(annotation("WP99", Map.of("role", "implementer")))).all()).as("annotations move no state").isEmpty();
  }

  @Test
  void rowsAreOrderedByAtAsTextThenEventId() {
    Map<String, Object> later = AuthorityFixtures.row("proposed", "accepted");
    later.put("event_id", "00000000000000000000000001");
    later.put("at", "2026-01-02T00:00:00+00:00");
    Map<String, Object> first = AuthorityFixtures.row(null, "proposed");
    first.put("event_id", "00000000000000000000000002");
    assertThat(WriteFold.fold(List.of(later, first)).of("WP01").heldState()).isEqualTo("accepted");
  }

  @Test
  void ofRowsSharingAnEventIdTheCanonicalMinimumIsKeptWhateverTheFileOrder() {
    Map<String, Object> a = AuthorityFixtures.row(null, "accepted");
    Map<String, Object> z = AuthorityFixtures.row(null, "rejected");
    assertThat(WriteFold.fold(List.of(z, a)).of("WP01").heldState()).isEqualTo("accepted");
    assertThat(WriteFold.fold(List.of(a, z)).of("WP01").heldState()).isEqualTo("accepted");
  }

  private static Map<String, Object> annotation(String wpId, Map<String, Object> delta) {
    Map<String, Object> annotation = new LinkedHashMap<>();
    annotation.put("kind", "annotation");
    annotation.put("event_id", "0000000000000000000000000A");
    annotation.put("wp_id", wpId);
    annotation.put("at", "2026-01-04T00:00:00+00:00");
    annotation.put("actor", "implementer-a");
    annotation.put("delta", delta);
    return annotation;
  }

  private static Map<String, Object> delta(Map<String, Object> values) {
    return new LinkedHashMap<>(values);
  }
}
