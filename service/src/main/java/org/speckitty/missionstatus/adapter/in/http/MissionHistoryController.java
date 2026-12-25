package org.speckitty.missionstatus.adapter.in.http;

import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.speckitty.missionstatus.application.query.port.in.dto.MissionDirectory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/missions/{missionId}/history} ({@code getMissionHistory}): the Mission-level rows of one Mission's status log, as
 * recorded, over the inbound port, read from the Mission directory the caller names ({@code missionDirectory}). Hand-written, like the work package history route. A refusal leaves through the advice: 404
 * {@code not_found}, or the 500 of the overview's codes.
 */
@RestController
class MissionHistoryController {

  private final MissionStatusQuery query;

  MissionHistoryController(MissionStatusQuery query) {
    this.query = query;
  }

  @GetMapping("/missions/{missionId}/history")
  ResponseEntity<HistoryBodies.MissionHistory> getMissionHistory(
      @PathVariable("missionId") String missionId, @RequestParam(name = "missionDirectory", required = false) String missionDirectory) {
    MissionDirectory directory = MissionDirectory.of(missionDirectory);
    return ResponseEntity.ok(new HistoryBodies.MissionHistory(missionId, query.missionHistory(missionId, directory).stream().map(HistoryBodies::missionRecord).toList()));
  }
}
