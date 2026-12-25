package org.speckitty.missionstatus.adapter.in.http;

import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/missions/{missionId}/history} ({@code getMissionHistory}): the Mission-level rows of one Mission's status log, as
 * recorded, over the inbound port, the Mission found by its id in the storage (spec-kitty-events#418). Hand-written, like the work package history route. A refusal leaves through the advice: 404
 * {@code not_found}, or the 500 of the overview's codes.
 */
@RestController
class MissionHistoryController {

  private final MissionStatusQuery query;

  MissionHistoryController(MissionStatusQuery query) {
    this.query = query;
  }

  @GetMapping("/missions/{missionId}/history")
  ResponseEntity<HistoryBodies.MissionHistory> getMissionHistory(@PathVariable("missionId") String missionId) {
    return ResponseEntity.ok(new HistoryBodies.MissionHistory(missionId, query.missionHistory(missionId).stream().map(HistoryBodies::missionRecord).toList()));
  }
}
