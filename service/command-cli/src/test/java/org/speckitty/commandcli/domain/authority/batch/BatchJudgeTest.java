package org.speckitty.commandcli.domain.authority.batch;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.domain.authority.Judgement;
import org.speckitty.commandcli.domain.authority.LogLine;
import org.speckitty.commandcli.domain.authority.Refusal;
import org.speckitty.commandcli.domain.authority.UnitInput;
import org.speckitty.commandcli.domain.authority.UnitJudge;
import org.speckitty.commandcli.domain.service.RefusalReason;

class BatchJudgeTest {
  private final BatchJudge judge = new BatchJudge(new UnitJudge());

  @Test
  void secondUnitIsJudgedAfterTheFirstAndSingleRefusalsHaveNoIndex() {
    List<LogLine> log = log(seed("WP01"));
    UnitInput claim = unit("WP01", row("WP01", "planned", "claimed", 2));
    UnitInput implement = unit("WP01", row("WP01", "claimed", "in_progress", 3));
    assertThat(judge.judge(log, List.of(claim, implement), true)).isInstanceOf(Judgement.Accepted.class);
    // Core decides which lane may follow which: a move that continues the record is recorded, whatever its edge (#380).
    assertThat(judge.judge(log, List.of(unit("WP01", row("WP01", "planned", "done", 4))), false)).isInstanceOf(Judgement.Accepted.class);
    Judgement single = judge.judge(log, List.of(unit("WP01", row("WP01", "claimed", "done", 4))), false);
    assertThat(((Judgement.Refused) single).refusal().reason()).isEqualTo(RefusalReason.STALE_FROM_LANE);
    assertThat(((Judgement.Refused) single).refusal().unitIndex()).isNull();
  }

  @Test
  void firstRefusalStopsAtItsOriginalBatchIndex() {
    List<LogLine> log = log(seed("WP01"));
    List<UnitInput> units = List.of(
        unit("WP01", row("WP01", "planned", "claimed", 2)),
        unit("WP01", row("WP01", "claimed", "in_progress", 3)),
        unit("WP01", row("WP01", "claimed", "done", 4)));
    Refusal refusal = ((Judgement.Refused) judge.judge(log, units, true)).refusal();
    assertThat(refusal.unitIndex()).isEqualTo(2);
    assertThat(refusal.reason()).isEqualTo(RefusalReason.STALE_FROM_LANE);
  }

  @Test
  void twoUnitsOfOneBatchCannotBothLeaveTheSameState() {
    List<LogLine> log = log(seed("WP01"));
    List<UnitInput> units = List.of(
        unit("WP01", row("WP01", "planned", "claimed", 2)),
        unit("WP01", row("WP01", "planned", "blocked", 3)));
    Refusal refusal = ((Judgement.Refused) judge.judge(log, units, true)).refusal();
    assertThat(refusal.unitIndex()).isEqualTo(1);
    assertThat(refusal.reason()).isEqualTo(RefusalReason.STALE_FROM_LANE);
  }

  @Test
  void annotationRowsOfAUnitMoveNoState() {
    List<LogLine> claimed = log(seed("WP01"), row("WP01", "planned", "claimed", 2));
    Map<String, Object> annotation = annotation(4, Map.of("subtasks", Map.of("T001", "done")));
    UnitInput withAnnotation = new UnitInput("WP01", List.of(row("WP01", "claimed", "in_progress", 3), annotation));
    UnitInput review = unit("WP01", row("WP01", "in_progress", "for_review", 5));
    assertThat(judge.judge(claimed, List.of(withAnnotation, review), true)).isInstanceOf(Judgement.Accepted.class);
  }

  @Test
  void acceptsSixtyFourUnitsWithinTheSequentialFoldBudget() {
    List<LogLine> log = new ArrayList<>();
    List<UnitInput> units = new ArrayList<>();
    for (int index = 1; index <= 64; index++) {
      String wp = String.format("WP%03d", index);
      log.add(new LogLine.Value(row(wp, null, "planned", index * 2 - 1)));
      units.add(unit(wp, row(wp, "planned", "claimed", index * 2)));
    }
    org.assertj.core.api.Assertions.assertThatCode(() ->
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
            assertThat(judge.judge(log, units, true)).isInstanceOf(Judgement.Accepted.class)))
        .doesNotThrowAnyException();
  }

  private static Map<String, Object> seed(String wp) {
    return row(wp, null, "planned", 1);
  }

  private static Map<String, Object> row(String wp, String from, String to, int id) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("event_id", String.format("%026d", id));
    row.put("wp_id", wp);
    row.put("from_lane", from);
    row.put("to_lane", to);
    row.put("at", String.format("2026-01-01T00:%02d:%02d+00:00", id / 60, id % 60));
    row.put("actor", "implementer-a");
    row.put("force", false);
    row.put("execution_mode", "worktree");
    row.put("reason", null);
    row.put("definition", Map.of("lifecycle_id", "research-inquiry", "definition_ref", "kitty-specs/x/", "revision", "1"));
    return row;
  }

  private static Map<String, Object> annotation(int id, Map<String, Object> delta) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("event_id", String.format("%026d", id));
    row.put("wp_id", "WP01");
    row.put("kind", "annotation");
    row.put("at", String.format("2026-01-01T00:%02d:%02d+00:00", id / 60, id % 60));
    row.put("actor", "implementer-a");
    row.put("delta", delta);
    return row;
  }

  private static UnitInput unit(String wp, Map<String, Object> row) {
    return new UnitInput(wp, List.of(row));
  }

  private static List<LogLine> log(Map<String, Object>... rows) {
    List<LogLine> result = new ArrayList<>();
    for (Map<String, Object> row : rows) result.add(new LogLine.Value(row));
    return result;
  }
}
