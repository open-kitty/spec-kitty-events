package org.speckitty.missionstatus.domain.fold;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.speckitty.missionstatus.domain.model.CodePoints;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import org.speckitty.missionstatus.domain.wire.StoredLine;
import org.speckitty.missionstatus.domain.wire.WireValues;

/**
 * The one fold (FR-010): F0 to F14 over a ledger's terminated lines, serving the write service's continuity and every read projection. It
 * is pure (no clock, no I/O, no framework) and no rule of it depends on line position: the result is the same for every order of the same
 * lines (FR-010, SC-011), exactly.
 *
 * <ul>
 *   <li>F0: each line is read by {@link LineDecoder}; an unparseable line makes the ledger {@link Unparseable}, which counts them (a
 *       result: no exception leaves here for a ledger's content).
 *   <li>F1: rows fold in ascending {@code event_id} (the record order, FR-020); {@code at} is occurrence time and orders nothing (FR-026).
 *   <li>F2 (FR-016): lines that share an {@code event_id} and are JCS-equal (FR-025) are one row and fold once; lines that share one and
 *       are not are a conflicting identity: none of them folds, {@code duplicate_event_id_disagrees} names the {@code event_id}, and
 *       each work package they name carries it in its {@code conflicts}. No rule chooses by line position.
 *   <li>F3: a transition applies when its {@code from_lane} is the state held ({@code null}: none); otherwise {@code discontinuous}, with
 *       the state held.
 *   <li>F4 to F6: an applied transition sets {@code state}, {@code definition} and {@link LastTransition}; {@code forceCount} counts the
 *       applied ones with {@code force: true}; {@code reviewResult} is the {@code review_result} of the latest applied transition that
 *       carried one, with its provenance, never cleared by a later transition.
 *   <li>F7 to F9: an annotation sets each slot its delta carries (an absent member changes nothing, {@code null} clears), merges
 *       {@code subtasks} by id and sets {@code review} ({@code null} clears). The claim slots come from annotations only (FR-038): no rule
 *       reads a claim from a transition or its {@code policy_metadata}.
 *   <li>F10: transitions, annotations and facts fold in one pass in record order; a work package with only annotations or facts holds no
 *       state.
 *   <li>F11 to F13: facts are counted per work package and served as written; {@code lane_event_id} must name a transition of the same
 *       work package earlier in record order (F12, FR-011), else {@code lane_event_id_unknown}; a {@code taken} progression without one and a
 *       {@code refused} one with one are reported; a fact sharing its {@code event_id} with a transition is reported beside the conflict; a
 *       {@code fact_type} or closed value this reader does not know is reported once (F13) and never refuses anything.
 *   <li>F14: the Mission aggregates ({@link FoldedLedger}).
 * </ul>
 */
public final class LedgerFold {

  /** What folding a work-package ledger gives: the ledger read, or the first line that is unparseable. */
  public sealed interface Result permits Read, Unparseable {}

  /** What folding a Mission's own ledger gives: the ledger read, the first line that is unparseable, or a row of another Mission. */
  public sealed interface MissionResult permits MissionRead, Unparseable, OtherMission {}

  /** A work-package ledger folded. */
  public record Read(FoldedLedger ledger) implements Result {}

  /** A Mission's own ledger folded. */
  public record MissionRead(MissionLedger ledger) implements MissionResult {}

  /**
   * F0: the ledger holds {@code count} unparseable lines; {@code firstLine} is the line number of the first, for the operator's log only
   * (no contract member names a line position, Q-4), and the reason names no value of it.
   */
  public record Unparseable(long firstLine, long count, String reason) implements Result, MissionResult {}

  /** The Mission's own ledger holds a stored row naming another Mission (its identity, spec-kitty-events#402). */
  public record OtherMission() implements MissionResult {}

  /**
   * A Mission's own ledger folded: its history items in record order, the position its last moving row records (null: none, F2 applied:
   * a conflicting identity moves nothing), the conflicting {@code event_id}s (FR-016, the marker of the position) and the anomalies.
   */
  public record MissionLedger(List<HistoryItem> items, MissionPosition position, List<String> conflicts, List<FoldAnomaly> anomalies) {
    public MissionLedger {
      items = List.copyOf(items);
      conflicts = List.copyOf(conflicts);
      anomalies = List.copyOf(anomalies);
    }
  }

  private static final String TRANSITION = "transition";
  private static final String ANNOTATION = "annotation";
  private static final String PROGRESSION = "progression_outcome";
  private static final Set<String> KNOWN_FACT_TYPES = Set.of("admission", "contribution_boundary", "emission", "landing", PROGRESSION);

  private LedgerFold() {}

  /**
   * Folds a Mission's work-package ledger. {@code lines} are its terminated lines in file order, blank ones included (the line at index
   * {@code i} is line {@code i + 1}, for the operator's log); an unterminated last line is not yet written and is never among them.
   */
  public static Result workPackages(List<StoredLine> lines) {
    List<HistoryItem> items = new ArrayList<>();
    Unparseable unparseable = null;
    for (int index = 0; index < lines.size(); index++) {
      switch (LineDecoder.workPackage(lines.get(index))) {
        case StoredLine.Blank ignored -> { }
        case StoredLine.Unparseable bad -> unparseable = counted(unparseable, index + 1L, bad.reason());
        case StoredLine.Stored stored -> items.add(new HistoryItem(stored));
      }
    }
    if (unparseable != null) return unparseable;
    items.sort(HistoryItem::compare);
    return new Read(new WorkPackageFolder(items).fold());
  }

  /** One more unparseable line: the count grows, the first line and its reason stay. */
  private static Unparseable counted(Unparseable before, long line, String reason) {
    return before == null ? new Unparseable(line, 1, reason) : new Unparseable(before.firstLine(), before.count() + 1, before.reason());
  }

  /**
   * Folds a Mission's own ledger of Mission-level rows for the Mission {@code missionId}. A stored row naming another Mission anywhere in it
   * outranks a line that is unparseable ({@link OtherMission}: the Mission is unknown on every route); then F0 and F2 as for a work-package
   * ledger, and the position the last moving row records in record order ({@link MissionPosition}).
   */
  public static MissionResult mission(List<StoredLine> lines, String missionId) {
    for (StoredLine line : lines) {
      if (line instanceof StoredLine.Stored stored && stored.row().get("mission_id") instanceof String named && !named.equals(missionId)) {
        return new OtherMission();
      }
    }
    List<HistoryItem> items = new ArrayList<>();
    Unparseable unparseable = null;
    for (int index = 0; index < lines.size(); index++) {
      switch (LineDecoder.mission(lines.get(index))) {
        case StoredLine.Blank ignored -> { }
        case StoredLine.Unparseable bad -> unparseable = counted(unparseable, index + 1L, bad.reason());
        case StoredLine.Stored stored -> items.add(new HistoryItem(stored));
      }
    }
    if (unparseable != null) return unparseable;
    items.sort(HistoryItem::compare);
    MissionPosition position = null;
    List<HistoryItem> records = new ArrayList<>();
    List<String> conflicts = new ArrayList<>();
    List<FoldAnomaly> anomalies = new ArrayList<>();
    for (List<HistoryItem> group : groups(items)) {
      HistoryItem first = group.getFirst();
      if (!jcsEqual(group)) {
        conflicts.add(first.eventId());
        anomalies.add(new FoldAnomaly(FoldAnomaly.Reason.DUPLICATE_EVENT_ID_DISAGREES, first.eventId(), null, null, null, null));
        continue;
      }
      records.add(first);
      MissionPosition moved = MissionPosition.of(first.eventId(), first.row()).orElse(null);
      if (moved != null) position = moved;
    }
    return new MissionRead(new MissionLedger(records, position, conflicts, anomalies));
  }

  /** The runs of items sharing an {@code event_id}, in record order; {@code items} are in record order already. */
  static List<List<HistoryItem>> groups(List<HistoryItem> items) {
    List<List<HistoryItem>> groups = new ArrayList<>();
    for (HistoryItem item : items) {
      if (groups.isEmpty() || !groups.getLast().getFirst().eventId().equals(item.eventId())) groups.add(new ArrayList<>());
      groups.getLast().add(item);
    }
    return groups;
  }

  private static boolean jcsEqual(List<HistoryItem> group) {
    byte[] first = group.getFirst().stored().canonical();
    return group.stream().allMatch(item -> Arrays.equals(first, item.stored().canonical()));
  }

  private static String text(Object value) {
    return value instanceof String text ? text : null;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> object(Object value) {
    return value instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
  }

  /** The state of one work package while the ledger folds. */
  private static final class Builder {
    final String wpId;
    String state;
    Map<String, Object> definition;
    LastTransition last;
    int forceCount;
    RecordedReviewResult reviewResult;
    final Map<String, Object> slots = new LinkedHashMap<>();
    final Map<String, String> subtasks = new TreeMap<>(CodePoints::compare);
    Map<String, Object> review;
    int factCount;
    final Set<String> conflicts = new TreeSet<>();
    /** The {@code event_id}s of this work package's transitions folded so far: those earlier in record order (F12). */
    final Set<String> transitions = new HashSet<>();

    Builder(String wpId) {
      this.wpId = wpId;
      LineDecoder.SLOTS.forEach(slot -> slots.put(slot, null));
    }
  }

  /** One pass over a work-package ledger's items in record order (F10). */
  private static final class WorkPackageFolder {
    private final List<HistoryItem> items;
    private final List<HistoryItem> records = new ArrayList<>();
    private final Map<String, Builder> builders = new TreeMap<>(CodePoints::compare);
    private final List<FoldAnomaly> anomalies = new ArrayList<>();
    private final Set<String> transitionIds = new HashSet<>();
    private final Set<String> conflicts = new LinkedHashSet<>();
    private LastTransition lastApplied;

    WorkPackageFolder(List<HistoryItem> items) {
      this.items = items;
    }

    FoldedLedger fold() {
      for (HistoryItem item : items) builder((String) item.row().get("wp_id"));
      for (List<HistoryItem> group : groups(items)) {
        if (jcsEqual(group)) {
          records.add(group.getFirst());
          one(group);
        } else {
          conflict(group);
        }
      }
      // an anomaly counts once for each work package its lines name (a conflicting identity may name several)
      Map<String, Set<String>> wpsOfId = new HashMap<>();
      items.forEach(item -> wpsOfId.computeIfAbsent(item.eventId(), id -> new TreeSet<>()).add((String) item.row().get("wp_id")));
      Map<String, Integer> anomalyCounts = new HashMap<>();
      for (FoldAnomaly anomaly : anomalies) {
        wpsOfId.get(anomaly.eventId()).forEach(wpId -> anomalyCounts.merge(wpId, 1, Integer::sum));
      }
      List<WorkPackageProjection> projections = new ArrayList<>();
      Map<String, Integer> stateCounts = new TreeMap<>(CodePoints::compare);
      for (Builder wp : builders.values()) {
        projections.add(new WorkPackageProjection(wp.wpId, wp.state, wp.definition, wp.last, wp.forceCount, wp.reviewResult, wp.slots,
            wp.subtasks, wp.review, wp.factCount, anomalyCounts.getOrDefault(wp.wpId, 0), List.copyOf(wp.conflicts)));
        if (wp.state != null) stateCounts.merge(wp.state, 1, Integer::sum);
      }
      return new FoldedLedger(records, projections, anomalies, stateCounts, transitionIds.size(), lastApplied, List.copyOf(conflicts));
    }

    private Builder builder(String wpId) {
      return builders.computeIfAbsent(wpId, Builder::new);
    }

    /** F2: a conflicting identity: none of its lines folds; it is reported and marked on each work package its lines name. */
    private void conflict(List<HistoryItem> group) {
      String eventId = group.getFirst().eventId();
      Set<String> wps = new TreeSet<>();
      Set<String> kinds = new HashSet<>();
      for (HistoryItem item : group) {
        wps.add((String) item.row().get("wp_id"));
        kinds.add((String) item.row().get("kind"));
      }
      String wpId = wps.size() == 1 ? wps.iterator().next() : null;
      anomalies.add(new FoldAnomaly(FoldAnomaly.Reason.DUPLICATE_EVENT_ID_DISAGREES, eventId, wpId, null, null, null));
      if (kinds.contains(TRANSITION) && kinds.contains("operational_fact")) {
        anomalies.add(new FoldAnomaly(FoldAnomaly.Reason.EVENT_ID_SHARED_WITH_LANE_ROW, eventId, wpId, null, null, null));
      }
      if (kinds.contains(TRANSITION)) transitionIds.add(eventId);
      conflicts.add(eventId);
      wps.forEach(wp -> builder(wp).conflicts.add(eventId));
    }

    /** One row (a group of JCS-equal lines), folded once. */
    private void one(List<HistoryItem> group) {
      HistoryItem first = group.getFirst();
      Map<String, Object> row = first.row();
      Builder wp = builder((String) row.get("wp_id"));
      switch ((String) row.get("kind")) {
        case TRANSITION -> transition(wp, first, group);
        case ANNOTATION -> annotation(wp, object(row.get("delta")));
        default -> fact(wp, first, group);
      }
    }

    private void transition(Builder wp, HistoryItem first, List<HistoryItem> group) {
      Map<String, Object> row = first.row();
      transitionIds.add(first.eventId());
      wp.transitions.add(first.eventId());
      if (!Objects.equals(wp.state, row.get("from_lane"))) {
        anomalies.add(new FoldAnomaly(FoldAnomaly.Reason.DISCONTINUOUS, first.eventId(), wp.wpId, wp.state, null, null));
        return;
      }
      wp.state = (String) row.get("to_lane");
      wp.definition = object(row.get("definition"));
      boolean force = Boolean.TRUE.equals(row.get("force"));
      wp.last = new LastTransition(wp.wpId, first.eventId(), text(row.get("at")), row.get("actor"), force,
          text(row.get("reason")), text(row.get("reason_source")), text(row.get("review_ref")), text(row.get("execution_mode")),
          object(row.get("authority")), wp.definition);
      if (force) wp.forceCount++;
      Map<String, Object> reviewResult = object(row.get("review_result"));
      if (reviewResult != null) wp.reviewResult = new RecordedReviewResult(reviewResult, first.eventId(), text(row.get("at")));
      lastApplied = wp.last;
    }

    private void annotation(Builder wp, Map<String, Object> delta) {
      for (String slot : LineDecoder.SLOTS) {
        if (delta.containsKey(slot)) wp.slots.put(slot, delta.get(slot));
      }
      Map<String, Object> subtasks = object(delta.get("subtasks"));
      if (subtasks != null) subtasks.forEach((id, status) -> wp.subtasks.put(id, (String) status));
      if (delta.containsKey("review")) wp.review = object(delta.get("review"));
    }

    private void fact(Builder wp, HistoryItem first, List<HistoryItem> group) {
      wp.factCount++;
      String eventId = first.eventId();
      Map<String, Object> payload = object(first.row().get("payload"));
      String factType = (String) payload.get("fact_type");
      if (!KNOWN_FACT_TYPES.contains(factType)) {
        anomalies.add(new FoldAnomaly(FoldAnomaly.Reason.FACT_TYPE_UNKNOWN, eventId, wp.wpId, null, "payload.fact_type", factType));
      } else {
        closedValues(factType, payload).forEach((path, value) ->
            anomalies.add(new FoldAnomaly(FoldAnomaly.Reason.VALUE_UNKNOWN, eventId, wp.wpId, null, path, value)));
      }
      String laneEventId = text(payload.get("lane_event_id"));
      if (laneEventId != null && !wp.transitions.contains(laneEventId)) {
        anomalies.add(new FoldAnomaly(FoldAnomaly.Reason.LANE_EVENT_ID_UNKNOWN, eventId, wp.wpId, null, null, null));
      }
      if (PROGRESSION.equals(factType)) {
        if ("taken".equals(payload.get("result")) && laneEventId == null) {
          anomalies.add(new FoldAnomaly(FoldAnomaly.Reason.TAKEN_WITHOUT_LANE_EVENT_ID, eventId, wp.wpId, null, null, null));
        }
        if ("refused".equals(payload.get("result")) && laneEventId != null) {
          anomalies.add(new FoldAnomaly(FoldAnomaly.Reason.REFUSED_WITH_LANE_EVENT_ID, eventId, wp.wpId, null, null, null));
        }
      }
    }

    /** F13: each closed value of a known fact this reader does not know, by its dotted path, the value as written (JCS text if no text). */
    private static Map<String, String> closedValues(String factType, Map<String, Object> payload) {
      Map<String, String> unknown = new LinkedHashMap<>();
      switch (factType) {
        case "admission" -> closed(payload.get("decision"), "payload.decision", unknown, "admit", "exclude");
        case PROGRESSION -> {
          closed(payload.get("result"), "payload.result", unknown, "taken", "refused");
          if (payload.get("guard_outcomes") instanceof List<?> outcomes) {
            for (int index = 0; index < outcomes.size(); index++) {
              if (outcomes.get(index) instanceof Map<?, ?> outcome) {
                closed(outcome.get("result"), "payload.guard_outcomes." + index + ".result", unknown, "pass", "fail", "indeterminate");
              }
            }
          }
        }
        default -> { }
      }
      return unknown;
    }

    private static void closed(Object value, String path, Map<String, String> unknown, String... known) {
      if (value instanceof String text && List.of(known).contains(text)) return;
      if (value == null) return;
      unknown.put(path, value instanceof String text ? text : WireValues.text(value));
    }
  }
}
