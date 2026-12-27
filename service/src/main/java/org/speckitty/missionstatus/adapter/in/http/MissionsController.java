package org.speckitty.missionstatus.adapter.in.http;

import java.util.Map;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/missions} ({@code listMissions}) over the inbound port. The page size is clamped by the application, and a refused page
 * cursor is mapped to the Problem by the advice. Each item is a {@code MissionOverview} without its work packages.
 */
@RestController
class MissionsController {

  private final MissionStatusQuery query;

  MissionsController(MissionStatusQuery query) {
    this.query = query;
  }

  @GetMapping("/missions")
  ResponseEntity<Map<String, Object>> listMissions(
      @RequestParam(name = "pageSize", required = false) Integer pageSize,
      @RequestParam(name = "pageCursor", required = false) String pageCursor) {
    return ResponseEntity.ok(ReadBodies.page(query.missions(new PageRequest(pageSize, pageCursor))));
  }
}
