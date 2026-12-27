package org.speckitty.missionstatus.adapter.in.http;

import java.util.Map;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/missions/{missionId}} ({@code getMission}: {@code MissionOverview} with its work packages, F14) and
 * {@code GET /api/v1/missions/{missionId}/work-packages/{wpId}} ({@code getWorkPackage}: {@code WorkPackageState}, FR-012). A refusal
 * leaves through the advice: 404 {@code not_found}, 409 {@code ledger_unparseable}, or 500 with its code.
 */
@RestController
class MissionController {

  private final MissionStatusQuery query;

  MissionController(MissionStatusQuery query) {
    this.query = query;
  }

  @GetMapping("/missions/{missionId}")
  ResponseEntity<Map<String, Object>> getMission(@PathVariable("missionId") String missionId) {
    return ResponseEntity.ok(ReadBodies.overview(query.mission(missionId), true));
  }

  @GetMapping("/missions/{missionId}/work-packages/{wpId}")
  ResponseEntity<Map<String, Object>> getWorkPackage(@PathVariable("missionId") String missionId, @PathVariable("wpId") String wpId) {
    return ResponseEntity.ok(ReadBodies.workPackage(query.workPackage(missionId, wpId)));
  }
}
