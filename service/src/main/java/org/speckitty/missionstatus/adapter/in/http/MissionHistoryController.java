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
 * {@code GET /api/v1/missions/{missionId}/history} ({@code getMissionHistory}, FR-022): the stored rows of the Mission's own ledger as
 * written plus their {@code seq}, in record order or its reverse ({@code order=desc}), filtered by the repeatable {@code eventType}, paged by
 * the full-position cursor in either direction. The work-package ledger's rows are not served here. A refusal leaves through the advice.
 */
@RestController
class MissionHistoryController {

  /** The values of the contract's {@code order} parameter. */
  enum Order {
    asc,
    desc
  }

  private final MissionStatusQuery query;

  MissionHistoryController(MissionStatusQuery query) {
    this.query = query;
  }

  @GetMapping("/missions/{missionId}/history")
  ResponseEntity<Map<String, Object>> getMissionHistory(
      @PathVariable("missionId") String missionId,
      @RequestParam(name = "eventType", required = false) List<String> eventTypes,
      @RequestParam(name = "order", required = false) Order order,
      @RequestParam(name = "after", required = false) String after,
      @RequestParam(name = "limit", required = false) Integer limit) {
    return ResponseEntity.ok(ReadBodies.historyPage(missionId,
        query.missionHistory(missionId, new HistoryRequest(eventTypes, order == Order.desc, after, limit))));
  }
}
