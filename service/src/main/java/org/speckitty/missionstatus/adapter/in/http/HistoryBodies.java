package org.speckitty.missionstatus.adapter.in.http;

import java.util.List;
import java.util.Map;
import org.speckitty.missionstatus.domain.model.Actor;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.HistoryAnomaly;
import org.speckitty.missionstatus.domain.model.HistoryRecord;
import org.speckitty.missionstatus.domain.model.MissionEvent;
import org.speckitty.missionstatus.domain.model.OperationalFact;

/**
 * The record shapes of the two history routes and of the change feed, as the contract writes them ({@code WorkPackageHistory},
 * {@code MissionHistory}, their records and anomalies). Hand-written, like the problem bodies: the records are a {@code oneOf} and a fact's
 * payload or a recorded row keeps the row's own member names, which a generated model would rename. Members are written in sorted order with
 * explicit nulls; a payload or row is a map with the members the row sets. The values are already projected: this maps member names only.
 */
public final class HistoryBodies {

  static final String TRANSITION = "transition";
  static final String FACT = "operational_fact";

  private HistoryBodies() {}

  /** {@code WorkPackageHistory}. */
  public record History(String missionId, String wpId, List<Object> records, List<Object> anomalies) {}

  /** {@code MissionHistory}. */
  public record MissionHistory(String missionId, List<MissionRecord> records) {}

  /** {@code MissionEventRecord}. */
  public record MissionRecord(String eventId, String eventType, String at, Map<String, Object> row) {}

  /** {@code DefinitionReference}. */
  public record Definition(String lifecycleId, String definitionRef, String revision) {}

  /** {@code Actor}. */
  public record ActorBody(String tool, String role, String profile) {}

  /** {@code HistoryTransitionRecord}; {@code evidence}, {@code reviewRef}, {@code reviewResult} and {@code executionMode} since #411. */
  public record Transition(
      String kind,
      String eventId,
      String at,
      String fromState,
      String toState,
      Definition definition,
      ActorBody actor,
      boolean force,
      String reason,
      String reviewVerdict,
      Map<String, Object> policyMetadata,
      Map<String, Object> evidence,
      String reviewRef,
      Map<String, Object> reviewResult,
      String executionMode) {}

  /** One of the four operational-fact records. */
  public record Fact(String kind, String eventId, String at, String factType, ActorBody actor, Definition definition, Map<String, Object> payload) {}

  /** {@code HistoryTransitionAnomaly}. */
  public record TransitionAnomaly(String subject, String reason, String eventId, String fromState, String toState, String stateInForce) {}

  /** {@code HistoryFactAnomaly}. */
  public record FactAnomaly(String subject, String reason, String eventId, String factType, String laneEventId, Fact record) {}

  /** {@code HistoryFactReadingAnomaly}. */
  public record FactReadingAnomaly(String subject, String reason, String eventId, String factType, String path, String value, Map<String, Object> row) {}

  static Transition transition(HistoryRecord.Transition transition) {
    return new Transition(
        TRANSITION,
        transition.eventId(),
        transition.at(),
        transition.fromState(),
        transition.toState(),
        definition(transition.definition()),
        actor(transition.actor()),
        transition.force(),
        transition.reason(),
        transition.reviewVerdict(),
        transition.policyMetadata(),
        transition.evidence(),
        transition.reviewRef(),
        transition.reviewResult(),
        transition.executionMode());
  }

  static Fact fact(OperationalFact fact) {
    return new Fact(FACT, fact.eventId(), fact.at(), fact.factType(), actor(fact.actor()), definition(fact.definition()), fact.payload());
  }

  static FactReadingAnomaly factReading(HistoryAnomaly.FactReading reading) {
    return new FactReadingAnomaly(FACT, reading.reason().wire(), reading.eventId(), reading.factType(), reading.path(), reading.value(), reading.row());
  }

  static MissionRecord missionRecord(MissionEvent event) {
    return new MissionRecord(event.eventId(), event.eventType(), event.at(), event.row());
  }

  static Definition definition(DefinitionRef definition) {
    return definition == null ? null : new Definition(definition.lifecycleId(), definition.definitionRef(), definition.revision());
  }

  static ActorBody actor(Actor actor) {
    return new ActorBody(actor.tool(), actor.role(), actor.profile());
  }
}
