package org.speckitty.missionstatus.adapter.in.http;

import java.util.List;
import java.util.Map;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.speckitty.missionstatus.application.query.port.in.dto.HistoryRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Work-package history (FR-021): {@code GET /api/v1/missions/{missionId}/work-packages/{wpId}/history} ({@code getWorkPackageHistory}) and
 * {@code GET /api/v1/missions/{missionId}/work-packages/history} ({@code getWorkPackagesHistory}, every work package in one record order, or
 * those the repeatable {@code wpId} names). Each page is the stored rows as written plus their {@code seq}, in record order, with its
 * anomalies and the full-position cursor of the next page. A refusal leaves through the advice.
 */
@RestController
class WorkPackageHistoryController {

  private final MissionStatusQuery query;

  WorkPackageHistoryController(MissionStatusQuery query) {
    this.query = query;
  }

  @GetMapping("/missions/{missionId}/work-packages/{wpId}/history")
  ResponseEntity<Map<String, Object>> getWorkPackageHistory(
      @PathVariable("missionId") String missionId,
      @PathVariable("wpId") String wpId,
      @RequestParam(name = "after", required = false) String after,
      @RequestParam(name = "limit", required = false) Integer limit) {
    return ResponseEntity.ok(ReadBodies.historyPage(missionId,
        query.workPackageHistory(missionId, wpId, new HistoryRequest(List.of(), false, after, limit))));
  }

  @GetMapping("/missions/{missionId}/work-packages/history")
  ResponseEntity<Map<String, Object>> getWorkPackagesHistory(
      @PathVariable("missionId") String missionId,
      @RequestParam(name = "wpId", required = false) List<String> wpIds,
      @RequestParam(name = "after", required = false) String after,
      @RequestParam(name = "limit", required = false) Integer limit) {
    return ResponseEntity.ok(ReadBodies.historyPage(missionId,
        query.workPackageHistory(missionId, null, new HistoryRequest(wpIds, false, after, limit))));
  }
}
