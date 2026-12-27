package org.speckitty.missionstatus.domain.fold;

import static org.assertj.core.api.Assertions.assertThat;
import static org.speckitty.missionstatus.domain.fold.Rows.annotation;
import static org.speckitty.missionstatus.domain.fold.Rows.fact;
import static org.speckitty.missionstatus.domain.fold.Rows.id;
import static org.speckitty.missionstatus.domain.fold.Rows.line;
import static org.speckitty.missionstatus.domain.fold.Rows.transition;
import static org.speckitty.missionstatus.domain.fold.Rows.with;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * F0 (FR-030): a stored row whose members the fold or the identity check reads are not of their contract form is no row of the ledger
 * (unparseable, one rule on both services); a member the contract keeps open, or a fact the reader does not know, is read (FR-039, F13).
 */
class LineDecoderTest {

  private static Map<String, Object> without(Map<String, Object> row, String member) {
    Map<String, Object> copy = new LinkedHashMap<>(row);
    copy.remove(member);
    return copy;
  }

  private static Map<String, Object> nulled(Map<String, Object> row, String member) {
    Map<String, Object> copy = new HashMap<>(row);
    copy.put(member, null);
    return copy;
  }

  static Stream<Arguments> notAWorkPackageRow() {
    Map<String, Object> move = transition("WP01", null, "planned");
    Map<String, Object> note = annotation("WP01", Map.of("note", "n"));
    Map<String, Object> boundary = fact("WP01", Map.of("fact_type", "contribution_boundary", "contribution_id", "c"));
    return Stream.of(
        Arguments.of("no kind", without(move, "kind")),
        Arguments.of("a kind of no known row", with(move, "kind", "future_kind")),
        Arguments.of("a mission_id that is no MissionId", with(move, "mission_id", "mission-1")),
        Arguments.of("no wp_id", without(move, "wp_id")),
        Arguments.of("a wp_id that is no WpId", with(move, "wp_id", "T001")),
        Arguments.of("a wp_id over 64 characters", with(move, "wp_id", "WP" + "1".repeat(63))),
        Arguments.of("an at that is no Instant", with(move, "at", "2026-12-26T10:00:00Z")),
        Arguments.of("an actor that is neither a handle nor a record", with(move, "actor", 7)),
        Arguments.of("no from_lane", without(move, "from_lane")),
        Arguments.of("a from_lane that is no StateName", with(move, "from_lane", "in review")),
        Arguments.of("a to_lane that is no StateName", with(move, "to_lane", "")),
        Arguments.of("a to_lane over 64 code points", with(move, "to_lane", "s".repeat(65))),
        Arguments.of("a from_lane over 64 code points", with(move, "from_lane", "\uD83D\uDE00".repeat(65))),
        // the read side's own checks match the whole text, so a trailing line break is no part of the form (#386 item (b), Q-15)
        Arguments.of("a to_lane with a trailing line break", with(move, "to_lane", "in_progress\n")),
        Arguments.of("a wp_id with a trailing line break", with(move, "wp_id", "WP01\n")),
        Arguments.of("a force that is no boolean", with(move, "force", "false")),
        Arguments.of("a definition without its revision", with(move, "definition", Map.of("lifecycle_id", "l", "definition_ref", "d"))),
        Arguments.of("a reason that is no text", with(move, "reason", 1)),
        Arguments.of("a review_result that is no object", with(move, "review_result", "approved")),
        Arguments.of("an authority that is no object", with(move, "authority", "operator")),
        Arguments.of("an annotation without its delta", without(note, "delta")),
        Arguments.of("a slot of another form", annotation("WP01", Map.of("shell_pid", "4242"))),
        Arguments.of("a subtask status that is no StateName", annotation("WP01", Map.of("subtasks", Map.of("T001", "not done")))),
        Arguments.of("a review that is no object", annotation("WP01", Map.of("review", "changes"))),
        Arguments.of("a fact without its payload", without(boundary, "payload")),
        Arguments.of("a payload without its fact_type", fact("WP01", Map.of("contribution_id", "c"))),
        Arguments.of("a lane_event_id that is no text", fact("WP01", Map.of("fact_type", "landing", "lane_event_id", 3))));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("notAWorkPackageRow")
  void aStoredRowWhoseReadMemberIsNotOfItsFormIsUnparseable(String name, Map<String, Object> row) {
    assertThat(LineDecoder.workPackage(line(id(1), row))).as(name).isInstanceOf(StoredLine.Unparseable.class);
  }

  @Test
  void controlTheFormsTheContractAllowsAreRead() {
    List<Map<String, Object>> rows = List.of(
        transition("WP01", null, "planned"),
        with(with(with(transition("WP01", "planned", "a-later-state"), "actor", Map.of("role", "implementer", "tool", "codex")), "reason", null),
            "review_result", Map.of("any", List.of(1, 2))),
        // a StateName of 64 code points is read, astral ones included (128 UTF-16 units)
        transition("WP01", "s".repeat(64), "\uD83D\uDE00".repeat(64)),
        annotation("WP01", nulled(Map.of("agent", "a"), "agent")),
        annotation("WP01", Map.of("shell_pid", BigInteger.valueOf(4242), "subtasks", Map.of("T001", "drafted"), "review", Map.of("x", 1))),
        // a fact this reader does not know is read and reported (F13), never refused
        fact("WP01", Map.of("fact_type", "a_later_fact", "x", "y")),
        fact("WP01", Map.of("fact_type", "landing", "lane_event_id", id(9))));
    for (Map<String, Object> row : rows) {
      assertThat(LineDecoder.workPackage(line(id(1), row))).as(row.toString()).isInstanceOf(StoredLine.Stored.class);
    }
  }

  @Test
  void aBlankOrBrokenRawLineIsJudgedByTheSameRuleOnEitherLedger() {
    assertThat(LineDecoder.workPackage(" \r".getBytes(StandardCharsets.UTF_8))).isInstanceOf(StoredLine.Blank.class);
    assertThat(LineDecoder.workPackage("[1]".getBytes(StandardCharsets.UTF_8))).isInstanceOf(StoredLine.Unparseable.class);
    assertThat(LineDecoder.mission("not json".getBytes(StandardCharsets.UTF_8))).isInstanceOf(StoredLine.Unparseable.class);
    // a work-package row is no Mission-level row, and a stored row without its Mission is none either
    assertThat(LineDecoder.mission(line(id(1), transition("WP01", null, "planned")))).isInstanceOf(StoredLine.Unparseable.class);
    assertThat(LineDecoder.mission(line(id(1), Map.of("event_type", "MissionCreated")))).isInstanceOf(StoredLine.Unparseable.class);
  }
}
