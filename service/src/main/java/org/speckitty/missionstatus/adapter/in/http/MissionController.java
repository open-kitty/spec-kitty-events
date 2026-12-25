package org.speckitty.missionstatus.adapter.in.http;

import org.speckitty.missionstatus.adapter.in.http.model.MissionOverview;
import org.speckitty.missionstatus.adapter.in.http.model.WorkPackageSummary;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/missions/{missionId}} ({@code getMission}) and {@code GET /api/v1/missions/{missionId}/work-packages/{wpId}}
 * ({@code getWorkPackage}), served since spec-kitty-events#418 (the routes #385 left unserved; Operator ruling of 25 December 2026): the
 * overview of one Mission, the same members as its item of the listing, and the latest recorded state of one work package, its entry in
 * that overview. Hand-written over the inbound port with the generated models; a refusal leaves through the advice: 404 {@code not_found},
 * 422 {@code EVENTS_12_LOG}, or the 500 of the overview's codes.
 */
@RestController
class MissionController {

  private final MissionStatusQuery query;

  MissionController(MissionStatusQuery query) {
    this.query = query;
  }

  @GetMapping("/missions/{missionId}")
  ResponseEntity<MissionOverview> getMission(@PathVariable("missionId") String missionId) {
    return ResponseEntity.ok(ContractMapper.overview(query.mission(missionId)));
  }

  @GetMapping("/missions/{missionId}/work-packages/{wpId}")
  ResponseEntity<WorkPackageSummary> getWorkPackage(@PathVariable("missionId") String missionId, @PathVariable("wpId") String wpId) {
    return ResponseEntity.ok(ContractMapper.workPackage(query.workPackage(missionId, wpId)));
  }
}
