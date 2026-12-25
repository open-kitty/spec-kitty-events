package org.speckitty.missionstatus.adapter.in.http;

import java.util.ArrayList;
import java.util.List;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.speckitty.missionstatus.application.query.port.in.dto.MissionDirectory;
import org.speckitty.missionstatus.domain.model.HistoryAnomaly;
import org.speckitty.missionstatus.domain.model.HistoryRecord;
import org.speckitty.missionstatus.domain.model.WorkPackageHistory;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/missions/{missionId}/work-packages/{wpId}/history} ({@code getWorkPackageHistory}, spec-kitty-events#380): the recorded
 * history of one work package over the inbound port, read from the Mission directory the caller names ({@code missionDirectory}). Hand-written: the generator is limited to {@code listMissions}, and the body is a {@code oneOf} of records. The application has already projected every value; this maps member
 * names only. A refusal leaves through the advice: 404 {@code not_found}, or the 500 of the overview's codes.
 */
@RestController
// The records and anomalies are a List<Object> of these records, so the native image cannot infer them from the return type (#387).
@RegisterReflectionForBinding({
  HistoryBodies.Transition.class,
  HistoryBodies.Fact.class,
  HistoryBodies.TransitionAnomaly.class,
  HistoryBodies.FactAnomaly.class,
  HistoryBodies.FactReadingAnomaly.class,
  HistoryBodies.Definition.class,
  HistoryBodies.ActorBody.class
})
class WorkPackageHistoryController {

  private final MissionStatusQuery query;

  WorkPackageHistoryController(MissionStatusQuery query) {
    this.query = query;
  }

  @GetMapping("/missions/{missionId}/work-packages/{wpId}/history")
  ResponseEntity<HistoryBodies.History> getWorkPackageHistory(
      @PathVariable("missionId") String missionId,
      @PathVariable("wpId") String wpId,
      @RequestParam(name = "missionDirectory", required = false) String missionDirectory) {
    MissionDirectory directory = MissionDirectory.of(missionDirectory);
    return ResponseEntity.ok(body(missionId, wpId, query.workPackageHistory(missionId, directory, wpId)));
  }

  static HistoryBodies.History body(String missionId, String wpId, WorkPackageHistory history) {
    List<Object> records = new ArrayList<>();
    for (HistoryRecord record : history.records()) {
      records.add(
          switch (record) {
            case HistoryRecord.Transition transition -> HistoryBodies.transition(transition);
            case HistoryRecord.Fact fact -> HistoryBodies.fact(fact.fact());
          });
    }
    List<Object> anomalies = new ArrayList<>();
    for (HistoryAnomaly anomaly : history.anomalies()) {
      anomalies.add(
          switch (anomaly) {
            case HistoryAnomaly.Transition transition ->
                new HistoryBodies.TransitionAnomaly(
                    HistoryBodies.TRANSITION, transition.reason().wire(), transition.eventId(), transition.fromState(), transition.toState(), transition.stateInForce());
            case HistoryAnomaly.Fact fact ->
                new HistoryBodies.FactAnomaly(
                    HistoryBodies.FACT,
                    fact.reason().wire(),
                    fact.fact().eventId(),
                    fact.fact().factType(),
                    fact.fact().laneEventId(),
                    fact.reason() == HistoryAnomaly.Reason.DUPLICATE_EVENT_ID_DISAGREES ? HistoryBodies.fact(fact.fact()) : null);
            case HistoryAnomaly.FactReading reading -> HistoryBodies.factReading(reading);
          });
    }
    return new HistoryBodies.History(missionId, wpId, records, anomalies);
  }
}
