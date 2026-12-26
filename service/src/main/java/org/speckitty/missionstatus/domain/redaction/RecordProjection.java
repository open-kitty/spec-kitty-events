package org.speckitty.missionstatus.domain.redaction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.speckitty.missionstatus.domain.model.Actor;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.HistoryAnomaly;
import org.speckitty.missionstatus.domain.model.HistoryRecord;
import org.speckitty.missionstatus.domain.model.MissionEvent;
import org.speckitty.missionstatus.domain.model.OperationalFact;
import org.speckitty.missionstatus.domain.model.WorkPackageHistory;

/**
 * The served form of recorded rows, through the same {@link Projector} as the overview: the work package history (spec-kitty-events#380),
 * the Mission-level rows, and the rows of the change feed, which carry the same record shapes. Identifiers, state names, definition members
 * and the verdict of a lane row or a fact are strict: an event id, a state name or a definition member that is not clean, and an event id
 * longer than the contract's 64 characters, refuse the read ({@link ProjectionError}), because nulling one would change what the record
 * says; the verdict, the execution mode and the actor handles are nullable and are nulled. The id, type and time read from a Mission-level
 * row are nullable and are nulled. Free text is human: the {@code reason} and {@code review_ref} of a lane row, and every text value inside
 * a row's {@code policy_metadata}, {@code evidence} and {@code review_result}, a fact's payload, an annotation's delta and a Mission-level
 * row, has each host path replaced by {@code [path]} and each address by {@code [email]}. A secret left over in such a value is redacted
 * value by value: the value is served as null and the rest of the row is served (Operator ruling of 25 December 2026, "Redact the value";
 * spec-kitty-events#411). Work-package rows follow the same rule as Mission-level rows; no row is refused for a leftover secret. A
 * non-finite number inside the decoded JSON is served as null (JSON has no spelling for it). Member names are never changed; inside a lane
 * row's {@code evidence} and {@code review_result}, which Core populates, a member whose name holds a secret or denotes a credential
 * ({@link CredentialNames}) is left out, at any depth (Operator decisions of 25 December 2026, "Drop secret-named members", and of 26
 * December 2026, "Also drop secret-ish names"; spec-kitty-events#411), and every other member name is served as written, as are the member names of every other recorded object (a fact's payload, {@code policy_metadata}, a row). What tolerant
 * reading reported is human too: the {@code fact_type} and the {@code value} a later producer wrote, and every text value of a row not
 * recorded ({@code row}); the {@code path} is made of member names and indices.
 */
public final class RecordProjection {

  /** The contract's bound of an {@code eventId}. */
  private static final int MAX_ID_LENGTH = 64;

  private final Projector projector;

  public RecordProjection(Projector projector) {
    this.projector = projector;
  }

  public WorkPackageHistory history(WorkPackageHistory history) {
    List<HistoryRecord> records = new ArrayList<>();
    for (HistoryRecord record : history.records()) {
      records.add(
          switch (record) {
            case HistoryRecord.Transition transition -> transition(transition);
            case HistoryRecord.Fact fact -> new HistoryRecord.Fact(fact(fact.fact()));
          });
    }
    List<HistoryAnomaly> anomalies = new ArrayList<>();
    for (HistoryAnomaly anomaly : history.anomalies()) {
      anomalies.add(
          switch (anomaly) {
            case HistoryAnomaly.Transition transition ->
                new HistoryAnomaly.Transition(
                    transition.reason(),
                    eventId(transition.eventId()),
                    transition.wpId(),
                    name(transition.fromState(), "fromState"),
                    name(transition.toState(), "toState"),
                    name(transition.stateInForce(), "stateInForce"));
            case HistoryAnomaly.Fact fact -> new HistoryAnomaly.Fact(fact.reason(), fact(fact.fact()));
            case HistoryAnomaly.FactReading reading -> factReading(reading);
          });
    }
    return new WorkPackageHistory(records, anomalies);
  }

  /** What tolerant reading of a fact row reported: the {@code fact_type}, the {@code value} and every text of the {@code row} are human. */
  public HistoryAnomaly.FactReading factReading(HistoryAnomaly.FactReading reading) {
    return new HistoryAnomaly.FactReading(
        reading.reason(),
        eventId(reading.eventId()),
        reading.wpId(),
        projector.humanOrNull(reading.factType(), "factType"),
        reading.path(),
        reading.value() == null ? null : projector.humanOrNull(reading.value(), "value"),
        reading.row() == null ? null : object(reading.row(), "row"),
        reading.canonicalKey());
  }

  /** A lane-transition record. */
  public HistoryRecord.Transition transition(HistoryRecord.Transition record) {
    return new HistoryRecord.Transition(
        eventId(record.eventId()),
        projector.strict(record.at(), "at", false),
        name(record.fromState(), "fromState"),
        name(record.toState(), "toState"),
        definition(record.definition()),
        actor(record.actor()),
        record.force(),
        record.reason() == null ? null : projector.humanOrNull(record.reason(), "reason"),
        projector.strict(record.reviewVerdict(), "reviewVerdict", true),
        record.policyMetadata() == null ? null : object(record.policyMetadata(), "policyMetadata"),
        record.evidence() == null ? null : coreObject(record.evidence(), "evidence"),
        record.reviewRef() == null ? null : projector.humanOrNull(record.reviewRef(), "reviewRef"),
        record.reviewResult() == null ? null : coreObject(record.reviewResult(), "reviewResult"),
        projector.strict(record.executionMode(), "executionMode", true));
  }

  /** An operational-fact record. */
  public OperationalFact fact(OperationalFact fact) {
    return new OperationalFact(
        eventId(fact.eventId()),
        fact.at(),
        fact.wpId(),
        fact.factType(),
        actor(fact.actor()),
        definition(fact.definition()),
        object(fact.payload(), "payload"),
        fact.canonicalKey());
  }

  /**
   * The open objects of Mission-level rows, by {@code event_type}: the payload members whose content the row's persisted form leaves open
   * and Core populates (spec-kitty-events#402, #428), {@code MissionReopened}'s {@code cleared_merge}, the {@code significance_score} of
   * {@code SignificanceEvaluated} and {@code DecisionTimeoutExpired}, and the items of {@code DecisionPointResolved}'s
   * {@code actual_participants} ({@code ParticipantIdentity}, whose form declares three members and takes any other). Inside them a
   * credential-named member is left out, as inside a lane row's {@code evidence} and {@code review_result}; every member the forms declare
   * keeps its name.
   */
  private static final Map<String, String> CORE_OBJECTS = Map.of("MissionReopened", "cleared_merge", "SignificanceEvaluated",
      "significance_score", "DecisionTimeoutExpired", "significance_score", "DecisionPointResolved", "actual_participants");

  /**
   * A Mission-level row: its id, type and time are nullable strict, the row itself human, and redacted value by value: a text value that a
   * secret is left in after the host paths and addresses are replaced is served as null, so one such value never refuses the whole
   * history or drops the row. The rows of a work package follow the same rule (Operator ruling of 25 December 2026, "Redact the value").
   * The open object a row's form leaves to Core ({@link #CORE_OBJECTS}; for a list, each object in it) is served as {@link #coreObject}: a
   * member whose name holds a secret or denotes a credential is left out, at any depth (the rule of #411, applied to the Mission's own
   * ledger by #402).
   */
  public MissionEvent missionEvent(MissionEvent event) {
    String eventId = projector.strict(event.eventId(), "eventId", true);
    return new MissionEvent(
        eventId != null && eventId.length() > MAX_ID_LENGTH ? null : eventId,
        projector.strict(event.eventType(), "eventType", true),
        projector.strict(event.at(), "at", true),
        missionRow(event.row()));
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> missionRow(Map<String, Object> row) {
    // a stored Mission-level row (#436) nests the row under row: its open object is the nested row's (redaction goes with WP04)
    if (row.get("row") instanceof Map<?, ?> nested && row.containsKey("event_id")) {
      Map<String, Object> out = new LinkedHashMap<>(object(row, "row", true, false));
      out.put("row", missionRow((Map<String, Object>) nested));
      return Collections.unmodifiableMap(out);
    }
    String open = row.get("event_type") instanceof String type ? CORE_OBJECTS.get(type) : null;
    if (open == null || !(row.get("payload") instanceof Map<?, ?> payload)
        || !(payload.get(open) instanceof Map<?, ?> || payload.get(open) instanceof List<?>)) {
      return object(row, "row", true, false);
    }
    Map<String, Object> out = new LinkedHashMap<>(object(row, "row", true, false));
    Map<String, Object> served = new LinkedHashMap<>((Map<String, Object>) out.get("payload"));
    served.put(open, json(payload.get(open), "row", true, true));
    out.put("payload", Collections.unmodifiableMap(served));
    return Collections.unmodifiableMap(out);
  }

  /** A served event id: strict, and at most the contract's 64 characters. */
  public String eventId(String value) {
    return bounded(projector.strict(value, "eventId", false), "eventId");
  }

  /** A served work package id as written: strict, and at most 64 characters. */
  public String wpId(String value) {
    return bounded(projector.strict(value, "wpId", false), "wpId");
  }

  private static String bounded(String value, String field) {
    if (value.length() > MAX_ID_LENGTH) {
      throw new ProjectionError(field, ProjectionError.Reason.NOT_REPRESENTABLE);
    }
    return value;
  }

  /** A state name: null stays null (no state held); any other value is served clean or refuses the read. */
  public String name(String value, String field) {
    return value == null ? null : projector.strict(value, field, false);
  }

  /** A definition: every member strict; null stays null. */
  public DefinitionRef definition(DefinitionRef definition) {
    if (definition == null) {
      return null;
    }
    return new DefinitionRef(
        projector.strict(definition.lifecycleId(), "definition.lifecycleId", false),
        projector.strict(definition.definitionRef(), "definition.definitionRef", false),
        projector.strict(definition.revision(), "definition.revision", false));
  }

  /** The three handles, each nullable strict: a token-, path- or e-mail-shaped handle is served as null. */
  public Actor actor(Actor actor) {
    return new Actor(projector.strict(actor.tool(), "actor.tool", true), projector.strict(actor.role(), "actor.role", true), projector.strict(actor.profile(), "actor.profile", true));
  }

  /**
   * A recorded JSON object: every text value inside it is human text, redacted value by value (a secret left over nulls that value). Member
   * names are kept as written and are not redacted: a name shaped like a host path, an address or a secret is served as it is. That is an
   * accepted risk, the same the Operator accepted for the members of a fact row (a member name is the writer's vocabulary, not a value it
   * records).
   */
  public Map<String, Object> object(Map<String, Object> value, String field) {
    return object(value, field, true, false);
  }

  /**
   * A lane row's {@code evidence} or {@code review_result}, which Core populates (spec-kitty-events#411): as {@link #object}, except that a
   * member whose name holds a secret or denotes a credential ({@link CredentialNames}) is left out, at any depth (Operator decisions of 25
   * December 2026, "Drop secret-named members", and of 26 December 2026, "Also drop secret-ish names"). A Mission-level row keeps every
   * member name its form declares; the open object its form leaves to Core is served by this rule ({@link #missionEvent}).
   */
  public Map<String, Object> coreObject(Map<String, Object> value, String field) {
    return object(value, field, true, true);
  }

  private Map<String, Object> object(Map<String, Object> value, String field, boolean perValue, boolean dropSecretNames) {
    Map<String, Object> out = new LinkedHashMap<>();
    for (Map.Entry<String, Object> entry : value.entrySet()) {
      if (dropSecretNames && projector.secretName(entry.getKey(), field)) {
        continue;
      }
      out.put(entry.getKey(), json(entry.getValue(), field, perValue, dropSecretNames));
    }
    return Collections.unmodifiableMap(out);
  }

  @SuppressWarnings("unchecked")
  private Object json(Object value, String field, boolean perValue, boolean dropSecretNames) {
    return switch (value) {
      case String text -> perValue ? projector.humanOrNull(text, field) : projector.human(text, field);
      case Map<?, ?> map -> object((Map<String, Object>) map, field, perValue, dropSecretNames);
      case List<?> list ->
          Collections.unmodifiableList(list.stream().map(element -> json(element, field, perValue, dropSecretNames)).toList());
      case Double number -> number.isNaN() || number.isInfinite() ? null : number;
      case null, default -> value;
    };
  }
}
