package org.speckitty.missionstatus.domain.readmodel.reducer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.speckitty.missionstatus.domain.model.CodePoints;
import org.speckitty.missionstatus.domain.model.HistoryAnomaly;
import org.speckitty.missionstatus.domain.model.HistoryRecord;
import org.speckitty.missionstatus.domain.model.LedgerLine;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MalformedReason;
import org.speckitty.missionstatus.domain.model.OperationalFact;
import org.speckitty.missionstatus.domain.model.ReferencedEvent;
import org.speckitty.missionstatus.domain.model.StatusSnapshot;
import org.speckitty.missionstatus.domain.model.WorkPackageHistory;
import org.speckitty.missionstatus.domain.model.WpState;

/**
 * The reconstruction of the recorded state of each work package, as the package's {@code spec_kitty_events.diary.reduce_parsed} 13.0.0
 * folds a log whose lane rows all carry a {@code definition} (the authority this class must agree with): (1) deduplicate by {@code event_id},
 * the canonical-minimum row of a group kept and every disagreeing row reported ({@link ReferencedFold#dedup}); (2) sort by {@code (at,
 * event_id)}; (3) fold by record-level continuity only ({@link ReferencedFold#fold}); (4) a separate annotation pass, which gives a work
 * package with annotations and no lane row an entry with no state; (5) the operational facts and their consistency ({@link FactFold}). It is
 * pure: no clock, no I/O, no framework.
 *
 * <p>Events 13 reads no 12.x row (Operator ruling of 25 December 2026, "Require definition, we will not support 12.x versions anymore"): a
 * lane row without a {@code definition} is decoded as {@code Malformed(EVENTS_12)} and makes the whole log unreducible, like any malformed
 * line, in the package's precedence ({@link #refusal}). The 12.x lane fold, its seed and force rules, the approved-departure ordering lift, the implicit 12.x definition and the bridge
 * between a 12.x prefix and a referenced suffix of one work package are removed, not kept as a compatibility path. Nothing here judges a
 * move: a row that does not continue the state held is reported, never refused.
 */
public final class StatusReducer {

  /**
   * The {@code spec-kitty-events} release whose {@code diary.reduce_parsed} this class follows for logs of referenced rows. {@code
   * ManifestCouplingTest} holds it equal to the version the conformance manifest names; {@code tests/test_read_service_goldens.py} checks
   * every served golden against the package's {@code diary.reduce} directly.
   */
  public static final String PORTED_EVENTS_VERSION = "13.0.0";

  private final EventOrdering ordering;

  public StatusReducer(EventOrdering ordering) {
    this.ordering = Objects.requireNonNull(ordering, "ordering");
  }

  /**
   * The one public path to the snapshot. Mission-level and blank lines are skipped in place, a malformed line (a 12.x row included) is fatal,
   * an annotation line feeds the annotation pass, and an operational fact moves no state.
   */
  public StatusSnapshot reduceLines(List<LedgerLine> lines) {
    return reduction(lines).snapshot();
  }

  /**
   * The history of one work package (spec-kitty-events#380): the lane rows the record keeps for it, applied or not, and its kept operational
   * facts, in {@code (at, event_id)} order (a lane row before a fact of the same key), with the anomalies reported for it in the package's
   * order (disagreeing duplicates, then rows not applied, then what reading the fact rows reported, then the facts' anomalies). The lines are
   * read as {@link #reduceLines} reads them, so a malformed line is fatal here too.
   */
  public WorkPackageHistory historyOf(List<LedgerLine> lines, String wpId) {
    Reduction reduction = reduction(lines);
    List<HistoryRecord> records = new ArrayList<>();
    reduction.unique().stream().filter(row -> row.wpId().equals(wpId)).sorted(ordering).map(HistoryRecord.Transition::of).forEach(records::add);
    reduction.facts().stream().filter(fact -> fact.wpId().equals(wpId)).map(HistoryRecord.Fact::new).forEach(records::add);
    // stable: a lane row stays before a fact of the same (at, event_id)
    records.sort(Comparator.comparing(HistoryRecord::at, CodePoints::compare).thenComparing(HistoryRecord::eventId, CodePoints::compare));
    List<HistoryAnomaly> anomalies = reduction.anomalies().stream().filter(anomaly -> anomaly.wpId().equals(wpId)).toList();
    return new WorkPackageHistory(records, anomalies);
  }

  /** The snapshot, the lane rows the record keeps, its kept facts and every anomaly of the log. */
  private record Reduction(StatusSnapshot snapshot, List<ReferencedEvent> unique, List<OperationalFact> facts, List<HistoryAnomaly> anomalies) {}

  /**
   * Why the log cannot be reduced, in the package's precedence ({@code parse_diary}): the first malformed line that is not an Events 12 row
   * raises at once ({@code DiaryError}), whatever comes before it; only a log with no such line is refused as an Events 12 log, named by its
   * first row without a {@code definition} ({@code Events12LogError}, raised after every row is read). Empty when the log can be reduced.
   * Blank, flat Mission-level and recorded rows never decide; a stored Mission-level row (#436) is an unusable row here.
   */
  public static Optional<UnreducibleLedgerException> refusal(List<LedgerLine> lines) {
    UnreducibleLedgerException events12 = null;
    for (LedgerLine line : lines) {
      // a stored Mission-level row (#436) is a row of the Mission's own ledger, never of this one: the write service refuses such a
      // work-package ledger as unreadable too (its WriteFold reads stored rows of a known kind only)
      if (line.kind() instanceof LineKind.Mission mission && mission.event().canonical() != null) {
        return Optional.of(new UnreducibleLedgerException(line.lineNumber(), MalformedReason.UNUSABLE_ROW));
      }
      if (line.kind() instanceof LineKind.Malformed malformed) {
        if (malformed.reason() != MalformedReason.EVENTS_12) {
          return Optional.of(new UnreducibleLedgerException(line.lineNumber(), malformed.reason()));
        }
        if (events12 == null) {
          events12 = new UnreducibleLedgerException(line.lineNumber(), malformed.reason());
        }
      }
    }
    return Optional.ofNullable(events12);
  }

  private Reduction reduction(List<LedgerLine> lines) {
    Optional<UnreducibleLedgerException> refused = refusal(lines);
    if (refused.isPresent()) {
      throw refused.get();
    }
    List<ReferencedEvent> rows = new ArrayList<>();
    List<String> annotatedWpIds = new ArrayList<>();
    List<OperationalFact> facts = new ArrayList<>();
    List<HistoryAnomaly.FactReading> readings = new ArrayList<>();
    for (LedgerLine line : lines) {
      switch (line.kind()) {
        case LineKind.Referenced reference -> rows.add(reference.event());
        case LineKind.Fact fact -> {
          if (fact.fact() != null) {
            facts.add(fact.fact());
          }
          readings.addAll(fact.reports());
        }
        case LineKind.Annotation annotation -> annotatedWpIds.add(annotation.wpId());
        case LineKind.Malformed malformed -> throw new IllegalStateException("refusal(lines) answers every malformed line");
        case LineKind.Mission ignored -> {}
        case LineKind.Blank ignored -> {}
      }
    }
    ReferencedFold.Dedup dedup = ReferencedFold.dedup(rows);
    List<ReferencedEvent> ordered = new ArrayList<>(dedup.unique());
    ordered.sort(ordering);
    Map<String, WpState> states = new LinkedHashMap<>();
    List<HistoryAnomaly> anomalies = new ArrayList<>(dedup.anomalies());
    ReferencedFold.fold(ordered, states, anomalies);
    annotate(annotatedWpIds, states);
    ReferencedEvent last = ordered.isEmpty() ? null : ordered.getLast();
    StatusSnapshot snapshot = new StatusSnapshot(states, ordered.size(), last == null ? null : last.eventId(), last == null ? "" : last.at());
    Set<String> laneEventIds = new HashSet<>();
    dedup.unique().forEach(row -> laneEventIds.add(row.eventId()));
    FactFold.Folded folded = FactFold.fold(facts, laneEventIds);
    // reading reports come before the fold's: deduplicated, by (event_id, content)
    anomalies.addAll(FactFold.readingOrder(readings));
    anomalies.addAll(folded.anomalies());
    return new Reduction(snapshot, dedup.unique(), folded.kept(), anomalies);
  }

  /** The annotation pass: a work package with annotations and no applied lane row is listed with no state. */
  private static void annotate(Collection<String> annotatedWpIds, Map<String, WpState> states) {
    for (String wpId : annotatedWpIds) {
      states.putIfAbsent(wpId, WpState.annotationsOnly());
    }
  }
}
