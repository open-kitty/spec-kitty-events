package org.speckitty.missionstatus.domain.fold;

import static org.assertj.core.api.Assertions.assertThat;
import static org.speckitty.missionstatus.domain.fold.Rows.annotation;
import static org.speckitty.missionstatus.domain.fold.Rows.fact;
import static org.speckitty.missionstatus.domain.fold.Rows.fold;
import static org.speckitty.missionstatus.domain.fold.Rows.id;
import static org.speckitty.missionstatus.domain.fold.Rows.line;
import static org.speckitty.missionstatus.domain.fold.Rows.permutations;
import static org.speckitty.missionstatus.domain.fold.Rows.transition;
import static org.speckitty.missionstatus.domain.fold.Rows.with;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * The one fold's rules (FR-010, F0 to F14), each pinned by a ledger whose expected projection follows from the rule as the spec states it.
 * Where a rule claims independence of line order (FR-010, FR-016, SC-011), every order of the lines is folded and the whole folded ledgers
 * compared: no member of them names a line position (Q-4), so every order gives an equal result.
 */
class LedgerFoldTest {

  @Test
  void f1RowsFoldInEventIdOrderNotLineOrderAndNotAtOrder() {
    // the second move is written first, and its at is the earlier one: event_id order decides, so WP01 ends in_progress
    StoredLine claim = line(id(1), with(transition("WP01", null, "claimed"), "at", "2026-12-26T12:00:00+00:00"));
    StoredLine start = line(id(2), with(transition("WP01", "claimed", "in_progress"), "at", "2026-12-26T09:00:00+00:00"));
    for (List<StoredLine> order : permutations(List.of(claim, start))) {
      FoldedLedger ledger = fold(order);
      assertThat(ledger.workPackage("WP01").orElseThrow().state()).isEqualTo("in_progress");
      assertThat(ledger.anomalies()).isEmpty();
      assertThat(ledger.items()).extracting(HistoryItem::eventId).containsExactly(id(1), id(2));
    }
  }

  @Test
  void f2JcsEqualDuplicatesFoldOnceAndAreOneRecord() {
    StoredLine claim = line(id(1), transition("WP01", null, "claimed"));
    // the same row written by hand with its members in another order: JCS-equal, so one row
    StoredLine again = Rows.raw("{\"row\":" + new String(org.speckitty.missionstatus.domain.wire.WireValues.jcs(transition("WP01", null, "claimed")),
        java.nio.charset.StandardCharsets.UTF_8) + ",\"sent_at\":\"" + Rows.SENT_AT + "\",\"event_id\":\"" + id(1) + "\"}");
    StoredLine start = line(id(2), with(transition("WP01", "claimed", "in_progress"), "force", true));
    for (List<StoredLine> order : permutations(List.of(claim, again, start))) {
      FoldedLedger ledger = fold(order);
      WorkPackageProjection wp = ledger.workPackage("WP01").orElseThrow();
      assertThat(wp.state()).isEqualTo("in_progress");
      assertThat(wp.forceCount()).isEqualTo(1);
      assertThat(ledger.transitionCount()).isEqualTo(2);
      assertThat(ledger.anomalies()).isEmpty();
      assertThat(ledger.items()).as("JCS-equal duplicates are one record").extracting(HistoryItem::eventId).containsExactly(id(1), id(2));
    }
  }

  @Test
  void f2AConflictingIdentityFoldsNoLineIsServedAsNoRecordIsReportedAndMarkedWhateverTheOrder() {
    StoredLine claim = line(id(1), transition("WP01", null, "claimed"));
    StoredLine start = line(id(2), transition("WP01", "claimed", "in_progress"));
    StoredLine other = line(id(2), transition("WP01", "claimed", "blocked"));
    StoredLine review = line(id(3), transition("WP01", "in_progress", "for_review"));
    FoldedLedger first = null;
    for (List<StoredLine> order : permutations(List.of(claim, start, other, review))) {
      FoldedLedger ledger = fold(order);
      WorkPackageProjection wp = ledger.workPackage("WP01").orElseThrow();
      // neither id(2) line folds, so WP01 stays claimed and id(3) is discontinuous from it
      assertThat(wp.state()).isEqualTo("claimed");
      assertThat(wp.conflicts()).containsExactly(id(2));
      assertThat(ledger.conflicts()).containsExactly(id(2));
      FoldAnomaly conflict = ledger.anomalies().get(0);
      assertThat(conflict.reason()).isEqualTo(FoldAnomaly.Reason.DUPLICATE_EVENT_ID_DISAGREES);
      assertThat(conflict.eventId()).isEqualTo(id(2));
      assertThat(ledger.items()).as("a conflicting identity is no record").extracting(HistoryItem::eventId).containsExactly(id(1), id(3));
      assertThat(ledger.anomalies().get(1).reason()).isEqualTo(FoldAnomaly.Reason.DISCONTINUOUS);
      assertThat(ledger.anomalies().get(1).stateHeld()).isEqualTo("claimed");
      assertThat(ledger.transitionCount()).isEqualTo(3);
      if (first == null) first = ledger;
      assertThat(ledger).as("FR-010: an equal fold for every order").isEqualTo(first);
    }
  }

  @Test
  void f3ADiscontinuousTransitionIsReportedWithTheStateHeldAndNotApplied() {
    FoldedLedger ledger = fold(List.of(line(id(1), transition("WP01", null, "claimed")), line(id(2), transition("WP01", "planned", "done"))));
    assertThat(ledger.workPackage("WP01").orElseThrow().state()).isEqualTo("claimed");
    assertThat(ledger.anomalies()).singleElement().satisfies(anomaly -> {
      assertThat(anomaly.reason()).isEqualTo(FoldAnomaly.Reason.DISCONTINUOUS);
      assertThat(anomaly.stateHeld()).isEqualTo("claimed");
      assertThat(anomaly.eventId()).isEqualTo(id(2));
    });
    assertThat(ledger.lastTransition().eventId()).isEqualTo(id(1));
  }

  @Test
  void f4ToF6TheAppliedTransitionItsForceCountAndTheRecordedReviewResultWithProvenance() {
    Map<String, Object> verdict = Map.of("verdict", "approved", "reviewer", "renata");
    Map<String, Object> authority = Map.of("kind", "operator", "basis", "asserted");
    Map<String, Object> structured = new LinkedHashMap<>();
    structured.put("role", "reviewer");
    structured.put("profile", "renata");
    structured.put("tool", "claude");
    structured.put("model", null);
    List<StoredLine> lines = List.of(
        line(id(1), transition("WP01", null, "for_review")),
        line(id(2), with(with(with(transition("WP01", "for_review", "approved"), "review_result", verdict), "actor", structured), "authority", authority)),
        line(id(3), with(with(with(transition("WP01", "approved", "canceled"), "force", true), "reason", "superseded"), "reason_source", "operator")));
    FoldedLedger ledger = fold(lines);
    WorkPackageProjection wp = ledger.workPackage("WP01").orElseThrow();
    assertThat(wp.state()).isEqualTo("canceled");
    assertThat(wp.forceCount()).isEqualTo(1);
    // a later transition without a review_result never clears it
    assertThat(wp.reviewResult().value()).isEqualTo(verdict);
    assertThat(wp.reviewResult().eventId()).isEqualTo(id(2));
    LastTransition last = wp.lastTransition();
    assertThat(last.reason()).isEqualTo("superseded");
    assertThat(last.reasonSource()).isEqualTo("operator");
    assertThat(last.force()).isTrue();
    assertThat(last.authority()).isNull();
    assertThat(last.definition()).isEqualTo(Rows.DEFINITION);
    FoldedLedger before = fold(lines.subList(0, 2));
    assertThat(before.workPackage("WP01").orElseThrow().lastTransition().actor()).isEqualTo(structured);
    assertThat(before.workPackage("WP01").orElseThrow().lastTransition().authority()).isEqualTo(authority);
  }

  @Test
  void f7TheLatestAnnotationWinsAndNullClearsWhateverTheLineOrder() {
    Map<String, Object> claim = new LinkedHashMap<>();
    claim.put("agent", "claude");
    claim.put("shell_pid", java.math.BigInteger.valueOf(4242));
    claim.put("implementer", "claude");
    Map<String, Object> release = new LinkedHashMap<>();
    release.put("agent", null);
    release.put("shell_pid", null);
    StoredLine a = line(id(1), annotation("WP01", claim));
    StoredLine b = line(id(2), annotation("WP01", release));
    StoredLine c = line(id(3), annotation("WP01", Map.of("assignee", "renata")));
    for (List<StoredLine> order : permutations(List.of(a, b, c))) {
      WorkPackageProjection wp = fold(order).workPackage("WP01").orElseThrow();
      assertThat(wp.slots()).containsEntry("agent", null).containsEntry("shell_pid", null).containsEntry("implementer", "claude")
          .containsEntry("assignee", "renata").containsEntry("model", null);
      // a work package known from annotations only holds no state (F10)
      assertThat(wp.state()).isNull();
      assertThat(wp.lastTransition()).isNull();
    }
  }

  @Test
  void fr038ClaimSlotsComeFromAnnotationsOnlyNeverFromATransitionsPolicyMetadata() {
    Map<String, Object> claimLike = Map.of("agent", "intruder", "shell_pid", 1, "implementer", "intruder");
    FoldedLedger ledger = fold(List.of(line(id(1), with(transition("WP01", null, "claimed"), "policy_metadata", claimLike)),
        line(id(2), annotation("WP01", Map.of("agent", "claude")))));
    WorkPackageProjection wp = ledger.workPackage("WP01").orElseThrow();
    assertThat(wp.slots()).containsEntry("agent", "claude").containsEntry("shell_pid", null).containsEntry("implementer", null);
  }

  @Test
  void f8AndF9SubtasksMergeByIdAndReviewIsLatestWithNullClearing() {
    FoldedLedger ledger = fold(List.of(
        line(id(1), annotation("WP01", Map.of("subtasks", Map.of("T001", "done", "T002", "planned"), "review", Map.of("decision", "rework")))),
        line(id(2), annotation("WP01", Map.of("subtasks", Map.of("T002", "done", "T003", "planned")))),
        line(id(3), annotation("WP02", Map.of("review", Map.of("decision", "accept")))),
        line(id(4), annotation("WP02", nullReview()))));
    assertThat(ledger.workPackage("WP01").orElseThrow().subtasks()).containsExactly(Map.entry("T001", "done"), Map.entry("T002", "done"),
        Map.entry("T003", "planned"));
    assertThat(ledger.workPackage("WP01").orElseThrow().review()).isEqualTo(Map.of("decision", "rework"));
    assertThat(ledger.workPackage("WP02").orElseThrow().review()).isNull();
  }

  private static Map<String, Object> nullReview() {
    Map<String, Object> delta = new HashMap<>();
    delta.put("review", null);
    return delta;
  }

  @Test
  void f11ToF13FactsAreCountedAndTheirInconsistenciesReportedNeverRefused() {
    Map<String, Object> taken = Map.of("fact_type", "progression_outcome", "occurrence", "o1", "transition", Map.of("to", "done", "event", "e"),
        "result", "taken", "definition", Rows.DEFINITION);
    Map<String, Object> refusedWithLane = new LinkedHashMap<>(taken);
    refusedWithLane.put("result", "refused");
    refusedWithLane.put("lane_event_id", id(1));
    Map<String, Object> laterLane = Map.of("fact_type", "landing", "consolidation_id", "c1", "content_revision", "r1", "target", "main",
        "lane_event_id", id(9));
    Map<String, Object> unknownType = Map.of("fact_type", "audit", "note", "a later writer's fact");
    Map<String, Object> unknownValue = Map.of("fact_type", "admission", "decision", "defer", "content_revision", "r1", "basis", Map.of("kind", "k"));
    FoldedLedger ledger = fold(List.of(
        line(id(1), transition("WP01", null, "claimed")),
        line(id(2), fact("WP01", taken)),
        line(id(3), fact("WP01", refusedWithLane)),
        // names a transition that comes later in record order: unknown (F12, FR-011)
        line(id(4), fact("WP01", laterLane)),
        line(id(5), fact("WP01", unknownType)),
        line(id(6), fact("WP01", unknownValue)),
        line(id(9), transition("WP01", "claimed", "in_progress"))));
    assertThat(ledger.anomalies()).extracting(FoldAnomaly::reason).containsExactly(
        FoldAnomaly.Reason.TAKEN_WITHOUT_LANE_EVENT_ID, FoldAnomaly.Reason.REFUSED_WITH_LANE_EVENT_ID, FoldAnomaly.Reason.LANE_EVENT_ID_UNKNOWN,
        FoldAnomaly.Reason.FACT_TYPE_UNKNOWN, FoldAnomaly.Reason.VALUE_UNKNOWN);
    assertThat(ledger.anomalies().get(3).value()).isEqualTo("audit");
    assertThat(ledger.anomalies().get(4).path()).isEqualTo("payload.decision");
    assertThat(ledger.anomalies().get(4).value()).isEqualTo("defer");
    WorkPackageProjection wp = ledger.workPackage("WP01").orElseThrow();
    assertThat(wp.factCount()).isEqualTo(5);
    assertThat(wp.anomalyCount()).isEqualTo(5);
    assertThat(wp.state()).isEqualTo("in_progress");
    // facts and annotations are not transitions (F14)
    assertThat(ledger.transitionCount()).isEqualTo(2);
  }

  @Test
  void f11ToF13AnEmissionIsAKnownFactWhoseTransitionMustComeEarlier() {
    Map<String, Object> emission = Map.of("fact_type", "emission", "event", Map.of("namespace", "com.acme", "type", "review.requested.v1"),
        "transition", Map.of("from", "for_review", "to", "in_review", "event", "start_review"), "action_index", 0,
        "definition", Rows.DEFINITION, "lane_event_id", id(1));
    Map<String, Object> early = new LinkedHashMap<>(emission);
    early.put("lane_event_id", id(9));
    FoldedLedger ledger = fold(List.of(
        line(id(1), transition("WP01", null, "claimed")),
        line(id(2), fact("WP01", emission)),
        // emitted for a transition recorded only later: unknown (F12), recorded all the same
        line(id(3), fact("WP01", early)),
        line(id(9), transition("WP01", "claimed", "in_progress"))));
    assertThat(ledger.anomalies()).extracting(FoldAnomaly::reason).containsExactly(FoldAnomaly.Reason.LANE_EVENT_ID_UNKNOWN);
    assertThat(ledger.anomalies().get(0).eventId()).isEqualTo(id(3));
    WorkPackageProjection wp = ledger.workPackage("WP01").orElseThrow();
    assertThat(wp.factCount()).isEqualTo(2);
    assertThat(wp.state()).isEqualTo("in_progress");
  }

  @Test
  void f12AFactSharingItsEventIdWithATransitionIsAConflictReportedBothWays() {
    StoredLine move = line(id(1), transition("WP01", null, "claimed"));
    StoredLine fact = line(id(1), fact("WP01", Map.of("fact_type", "contribution_boundary", "contribution_id", "c1")));
    FoldedLedger ledger = fold(List.of(move, fact));
    assertThat(ledger.anomalies()).extracting(FoldAnomaly::reason)
        .containsExactly(FoldAnomaly.Reason.DUPLICATE_EVENT_ID_DISAGREES, FoldAnomaly.Reason.EVENT_ID_SHARED_WITH_LANE_ROW);
    assertThat(ledger.workPackage("WP01").orElseThrow().state()).isNull();
  }

  @Test
  void f14TheMissionAggregates() {
    FoldedLedger ledger = fold(List.of(
        line(id(1), transition("WP02", null, "claimed")),
        new StoredLine.Blank(),
        line(id(2), transition("WP01", null, "claimed")),
        line(id(3), transition("WP01", "claimed", "done")),
        line(id(4), annotation("WP03", Map.of("note", "planned later")))));
    assertThat(ledger.stateCounts()).containsExactly(Map.entry("claimed", 1), Map.entry("done", 1));
    assertThat(ledger.wpTotal()).isEqualTo(3);
    assertThat(ledger.transitionCount()).isEqualTo(3);
    assertThat(ledger.lastTransition().eventId()).isEqualTo(id(3));
    assertThat(ledger.workPackages()).extracting(WorkPackageProjection::wpId).containsExactly("WP01", "WP02", "WP03");
  }

  @Test
  void f0UnparseableLinesMakeTheLedgerUnparseableAsAResultThatCountsThem() {
    List<StoredLine> lines = new ArrayList<>(List.of(line(id(1), transition("WP01", null, "claimed"))));
    lines.add(Rows.raw("{\"event_id\":\"" + id(2) + "\",\"sent_at\":\"2026-12-26T10:00:01+00:00\",\"row\":{\"kind\":\"lane\",\"wp_id\":\"WP01\"}}"));
    lines.add(Rows.raw("not json"));
    // a read reports how many (Q-4); the first line and its reason are for the operator's log
    assertThat(LedgerFold.workPackages(lines)).isEqualTo(new LedgerFold.Unparseable(2, 2, "a stored row of no known kind"));
    // a flat row of an earlier release, a stored Mission-level row, a transition without a definition: each unparseable
    Map<String, Object> noDefinition = transition("WP01", null, "claimed");
    noDefinition.remove("definition");
    Map<String, Object> missionRow = new LinkedHashMap<>(Map.of("event_type", "MissionCreated", "mission_id", Rows.MISSION));
    for (StoredLine bad : List.of(Rows.raw("{\"event_id\":\"" + id(1) + "\",\"kind\":\"transition\"}"), line(id(1), missionRow),
        line(id(1), noDefinition))) {
      assertThat(LedgerFold.workPackages(List.of(bad))).isInstanceOf(LedgerFold.Unparseable.class);
    }
  }

  @Test
  void theMissionLedgerFoldsItsPositionInEventIdOrderAndMarksAConflictingIdentity() {
    Map<String, Object> first = move(null, "assess", id(1));
    Map<String, Object> second = move("assess", "report", id(2));
    StoredLine a = line(id(1), first);
    StoredLine b = line(id(2), second);
    StoredLine conflicting = line(id(2), move("assess", "elsewhere", id(2)));
    for (List<StoredLine> order : permutations(List.of(a, b))) {
      LedgerFold.MissionLedger ledger = ((LedgerFold.MissionRead) LedgerFold.mission(order, Rows.MISSION)).ledger();
      assertThat(ledger.position().step()).isEqualTo("report");
      assertThat(ledger.conflicts()).isEmpty();
    }
    for (List<StoredLine> order : permutations(List.of(a, b, conflicting))) {
      LedgerFold.MissionLedger ledger = ((LedgerFold.MissionRead) LedgerFold.mission(order, Rows.MISSION)).ledger();
      assertThat(ledger.position().step()).isEqualTo("assess");
      assertThat(ledger.conflicts()).containsExactly(id(2));
      assertThat(ledger.anomalies()).singleElement().extracting(FoldAnomaly::reason).isEqualTo(FoldAnomaly.Reason.DUPLICATE_EVENT_ID_DISAGREES);
    }
    Map<String, Object> foreign = new LinkedHashMap<>(first);
    foreign.put("mission_id", "01J0000000000000000000MSN2");
    // a row of another Mission outranks an unparseable line
    assertThat(LedgerFold.mission(List.of(Rows.raw("[]"), line(id(3), foreign)), Rows.MISSION)).isEqualTo(new LedgerFold.OtherMission());
    assertThat(LedgerFold.mission(List.of(Rows.raw("[]")), Rows.MISSION)).isInstanceOf(LedgerFold.Unparseable.class);
  }

  private static Map<String, Object> move(String from, String step, String runEventId) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("run_id", runEventId);
    payload.put("step_id", step);
    payload.put("from_step", from);
    payload.put("event", "next");
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("event_type", "NextStepIssued");
    row.put("mission_id", Rows.MISSION);
    row.put("at", "2026-12-26T10:00:00+00:00");
    row.put("payload", payload);
    return row;
  }

}
