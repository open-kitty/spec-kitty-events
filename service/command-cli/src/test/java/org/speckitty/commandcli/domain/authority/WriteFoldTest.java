package org.speckitty.commandcli.domain.authority;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.speckitty.commandcli.domain.authority.Lines.annotation;
import static org.speckitty.commandcli.domain.authority.Lines.id;
import static org.speckitty.commandcli.domain.authority.Lines.stored;
import static org.speckitty.commandcli.domain.authority.Lines.transition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The write fold (FR-008, FR-016, FR-020, FR-025): record order is ascending event_id, never line position; JCS-equal duplicates fold once;
 * a conflicting identity folds no line; every line must be a stored work-package row.
 */
class WriteFoldTest {

  @Test
  void transitionsFoldInEventIdOrderWhateverTheLineOrder() {
    List<LogLine> lines = new ArrayList<>(List.of(
        stored(id(1), transition("WP01", null, "planned")),
        stored(id(2), transition("WP01", "planned", "claimed")),
        stored(id(3), transition("WP01", "claimed", "in_progress"))));
    Collections.reverse(lines);

    assertThat(WriteFold.fold(lines).of("WP01").heldState()).isEqualTo("in_progress");
  }

  @Test
  void atTakesNoPartInTheOrder() {
    // the second transition occurred earlier than the first (a delayed observation): it still folds after it, by its event_id
    FoldView view = WriteFold.fold(List.of(
        stored(id(1), transition("WP01", null, "planned", "2026-12-26T12:00:00+00:00")),
        stored(id(2), transition("WP01", "planned", "claimed", "2026-12-26T08:00:00+00:00"))));

    assertThat(view.of("WP01").heldState()).isEqualTo("claimed");
  }

  @Test
  void aTransitionThatDoesNotContinueTheRecordMovesNothing() {
    FoldView view = WriteFold.fold(List.of(
        stored(id(1), transition("WP01", null, "planned")),
        stored(id(2), transition("WP01", "in_review", "done"))));

    assertThat(view.of("WP01").heldState()).isEqualTo("planned");
    assertThat(view.of("WP02")).isEqualTo(WpWriteState.none());
  }

  @Test
  void jcsEqualDuplicatesFoldOnce() {
    LogLine claim = stored(id(2), transition("WP01", "planned", "claimed"));
    LogLine nonCanonical = Lines.decode(
        "{ \"row\": " + new String(org.speckitty.missionstatus.domain.wire.WireValues.jcs(transition("WP01", "planned", "claimed")),
            java.nio.charset.StandardCharsets.UTF_8) + ", \"event_id\": \"" + id(2) + "\" }");
    FoldView view = WriteFold.fold(List.of(stored(id(1), transition("WP01", null, "planned")), claim, nonCanonical));

    assertThat(view.of("WP01").heldState()).isEqualTo("claimed");
    assertThat(view.conflicts()).isEmpty();
  }

  @Test
  void aConflictingIdentityFoldsNoLineInEitherOrder() {
    LogLine claimed = stored(id(2), transition("WP01", "planned", "claimed"));
    LogLine blocked = stored(id(2), transition("WP01", "planned", "blocked"));
    LogLine planned = stored(id(1), transition("WP01", null, "planned"));

    FoldView one = WriteFold.fold(List.of(planned, claimed, blocked));
    FoldView other = WriteFold.fold(List.of(blocked, planned, claimed));

    assertThat(one.of("WP01").heldState()).isEqualTo("planned");
    assertThat(other).isEqualTo(one);
    assertThat(one.conflicts()).containsExactly(id(2));
  }

  @Test
  void theOldCanonicalKeyWouldMergeRowsThatJcsTellsApart() {
    // #438: equal under the old key (which ignored the key member and normalised the actor) but unequal as JCS
    LogLine keyed = stored(id(2), "retry-1", transition("WP01", "planned", "claimed"));
    LogLine unkeyed = stored(id(2), transition("WP01", "planned", "claimed"));

    assertThat(WriteFold.fold(List.of(stored(id(1), transition("WP01", null, "planned")), keyed, unkeyed)).conflicts()).containsExactly(id(2));
  }

  @Test
  void annotationsAndFactsMoveNothing() {
    Map<String, Object> fact = new java.util.LinkedHashMap<>(annotation("WP01", "x"));
    fact.put("kind", "operational_fact");
    fact.remove("delta");
    fact.put("payload", Map.of("fact_type", "contribution_boundary", "contribution_id", "c-1"));
    FoldView view = WriteFold.fold(List.of(stored(id(1), annotation("WP01", "note")), stored(id(2), fact), new LogLine.Blank()));

    assertThat(view.of("WP01")).isEqualTo(WpWriteState.none());
  }

  @Test
  void aFlatRowIsNoStoredRow() {
    // an Events 12 row, or a pre-#436 line: a JSON object that is not {event_id, idempotency_key?, row}
    assertThatThrownBy(() -> WriteFold.fold(List.of(Lines.decode("{\"event_id\":\"" + id(1) + "\",\"wp_id\":\"WP01\",\"to_lane\":\"planned\"}"))))
        .isInstanceOf(UnreducibleLog.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"not json", "{\"a\":1,\"a\":1}", "[\"\\ud800\"]", "{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQ0001\",\"row\":{},\"seq\":1}",
      "{\"event_id\":\"nope\",\"row\":{}}", "{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQ0001\",\"row\":[]}"})
  void anUnparseableLineMakesTheLedgerUnreadable(String line) {
    assertThatThrownBy(() -> WriteFold.fold(List.of(Lines.decode(line)))).isInstanceOf(UnreducibleLog.class);
  }

  @Test
  void aRowOfNoKnownKindOrWithoutItsStateNamesIsUnreadable() {
    Map<String, Object> unknown = new java.util.LinkedHashMap<>(transition("WP01", null, "planned"));
    unknown.put("kind", "comment");
    Map<String, Object> noTo = new java.util.LinkedHashMap<>(transition("WP01", null, "planned"));
    noTo.remove("to_lane");
    Map<String, Object> noFrom = new java.util.LinkedHashMap<>(transition("WP01", null, "planned"));
    noFrom.remove("from_lane");

    for (Map<String, Object> row : List.of(unknown, noTo, noFrom)) {
      assertThatThrownBy(() -> WriteFold.fold(List.of(stored(id(1), row)))).isInstanceOf(UnreducibleLog.class);
    }
  }
}
