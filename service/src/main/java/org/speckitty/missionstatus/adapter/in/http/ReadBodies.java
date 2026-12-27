package org.speckitty.missionstatus.adapter.in.http;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.speckitty.missionstatus.application.query.port.in.dto.Change;
import org.speckitty.missionstatus.domain.fold.FoldAnomaly;
import org.speckitty.missionstatus.domain.fold.FoldedLedger;
import org.speckitty.missionstatus.domain.fold.HistoryItem;
import org.speckitty.missionstatus.domain.fold.LastTransition;
import org.speckitty.missionstatus.domain.fold.RecordedReviewResult;
import org.speckitty.missionstatus.domain.fold.WorkPackageProjection;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionPage;
import org.speckitty.missionstatus.domain.readmodel.paging.HistoryPage;
import org.speckitty.missionstatus.domain.wire.StoredLine;

/**
 * The bodies of the read routes and the change feed, as the contract ({@code mission-status} 13.0.0) writes them: plain maps, written by the
 * service's mapper in member-name order with explicit nulls, so an optional member ({@code idempotency_key}, {@code authority}) is absent
 * exactly when the row has none. Hand-written from the domain: a stored row is served as written, unredacted (FR-027), member names as the
 * writer wrote them; a projection's members are the contract's. Nothing here judges anything.
 */
final class ReadBodies {

  private static final Map<String, String> SLOT_NAMES = slotNames();

  private ReadBodies() {}

  private static Map<String, String> slotNames() {
    Map<String, String> names = new LinkedHashMap<>();
    names.put("agent", "agent");
    names.put("shell_pid", "shellPid");
    names.put("shell_pid_created_at", "shellPidCreatedAt");
    names.put("assignee", "assignee");
    names.put("role", "role");
    names.put("agent_profile", "agentProfile");
    names.put("agent_profile_version", "agentProfileVersion");
    names.put("model", "model");
    names.put("provider", "provider");
    names.put("implementer", "implementer");
    return names;
  }

  /** {@code MissionOverviewPage}: each item without its work packages, which {@code GET /missions/{missionId}} serves. */
  static Map<String, Object> page(MissionPage page) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("items", page.items().stream().map(item -> overview(item, false)).toList());
    Map<String, Object> info = new LinkedHashMap<>();
    info.put("hasNextPage", page.nextPageCursor() != null);
    info.put("nextPageCursor", page.nextPageCursor());
    info.put("pageSize", page.pageSize());
    body.put("pageInfo", info);
    return body;
  }

  /** {@code MissionOverview} (F14); {@code workPackages} only when asked for and the ledger was read. */
  static Map<String, Object> overview(MissionOverview overview, boolean withWorkPackages) {
    FoldedLedger fold = overview.ledgerFold();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("missionId", overview.missionId().value());
    body.put("mid8", overview.mid8());
    body.put("ledger", overview.ledger().wire());
    body.put("stateCounts", fold == null ? null : fold.stateCounts());
    body.put("wpTotal", fold == null ? null : fold.wpTotal());
    body.put("transitionCount", fold == null ? null : fold.transitionCount());
    body.put("lastTransition", fold == null ? null : lastTransition(fold.lastTransition()));
    body.put("lastSeq", fold == null ? null : fold.lastSeq());
    body.put("streamCursor", cursor(overview.streamCursor()));
    body.put("conflicts", fold == null ? null : fold.conflicts());
    body.put("workPackages", fold == null || !withWorkPackages ? null : fold.workPackages().stream().map(ReadBodies::workPackage).toList());
    body.put("missionLedger", overview.missionLedger().wire());
    body.put("missionPosition", position(overview.missionPosition()));
    body.put("missionPositionConflicts", overview.missionPositionConflicts());
    return body;
  }

  /** {@code WorkPackageState} (F4 to F11). */
  static Map<String, Object> workPackage(WorkPackageProjection wp) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("wpId", wp.wpId());
    body.put("state", wp.state());
    body.put("lastTransition", lastTransition(wp.lastTransition()));
    body.put("forceCount", wp.forceCount());
    body.put("reviewResult", reviewResult(wp.reviewResult()));
    Map<String, Object> slots = new LinkedHashMap<>();
    SLOT_NAMES.forEach((member, name) -> slots.put(name, wp.slots().get(member)));
    body.put("slots", slots);
    body.put("subtasks", wp.subtasks());
    body.put("review", wp.review());
    body.put("factCount", wp.factCount());
    body.put("anomalyCount", wp.anomalyCount());
    body.put("conflicts", wp.conflicts());
    return body;
  }

  /** {@code LastTransition}: the row's members as written; {@code authority} only when the row has one. */
  static Map<String, Object> lastTransition(LastTransition last) {
    if (last == null) return null;
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("wpId", last.wpId());
    body.put("eventId", last.eventId());
    body.put("seq", last.seq());
    body.put("at", last.at());
    body.put("actor", last.actor());
    body.put("force", last.force());
    body.put("reason", last.reason());
    body.put("reasonSource", last.reasonSource());
    body.put("reviewRef", last.reviewRef());
    body.put("executionMode", last.executionMode());
    body.put("definition", last.definition());
    if (last.authority() != null) body.put("authority", last.authority());
    return body;
  }

  private static Map<String, Object> reviewResult(RecordedReviewResult result) {
    if (result == null) return null;
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("value", result.value());
    body.put("eventId", result.eventId());
    body.put("seq", result.seq());
    body.put("at", result.at());
    return body;
  }

  static Map<String, Object> position(MissionPosition position) {
    if (position == null) return null;
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("state", position.state().wire());
    body.put("step", position.step());
    body.put("event", position.event());
    body.put("eventId", position.eventId());
    body.put("at", position.at());
    return body;
  }

  static Map<String, Object> cursor(StreamCursor cursor) {
    if (cursor == null) return null;
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("offset", cursor.offset());
    body.put("invariant", cursor.invariant());
    return body;
  }

  /** {@code WorkPackageHistoryPage} and {@code MissionHistoryPage}: one form. */
  static Map<String, Object> historyPage(String missionId, HistoryPage page) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("missionId", missionId);
    List<Map<String, Object>> rows = new ArrayList<>();
    for (HistoryItem item : page.items()) {
      rows.add(stored(item.seq(), item.stored()));
    }
    body.put("rows", rows);
    body.put("lastSeq", page.lastSeq());
    body.put("anomalies", page.anomalies().stream().map(ReadBodies::anomaly).toList());
    body.put("next", page.next());
    return body;
  }

  /** A history item (FR-021): the stored row as written plus its {@code seq}, with no further wrapper. */
  static Map<String, Object> stored(long seq, StoredLine.Stored stored) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("seq", seq);
    body.put("event_id", stored.eventId());
    if (stored.idempotencyKey() != null) body.put("idempotency_key", stored.idempotencyKey());
    body.put("row", stored.row());
    return body;
  }

  static Map<String, Object> anomaly(FoldAnomaly anomaly) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("reason", anomaly.reason().wire());
    body.put("eventId", anomaly.eventId());
    body.put("seqs", anomaly.seqs());
    body.put("wpId", anomaly.wpId());
    body.put("stateHeld", anomaly.stateHeld());
    body.put("path", anomaly.path());
    body.put("value", anomaly.value());
    return body;
  }

  /** {@code RowEvent} (FR-014): the stored row as written, with the Mission and the line's {@code seq}. */
  static Map<String, Object> rowEvent(Change change) {
    Map<String, Object> body = stored(change.seq(), change.stored());
    body.put("missionId", change.missionId().value());
    return body;
  }
}
