package org.speckitty.commandcli.adapter.in.http.operations;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.speckitty.commandcli.application.write.LedgerAppend;
import org.speckitty.commandcli.application.write.WriteRequest;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.domain.service.ActivationId;
import org.speckitty.missionstatus.adapter.out.statuslog.LedgerLayout;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import org.speckitty.missionstatus.domain.wire.OccurrenceTime;
import org.speckitty.missionstatus.domain.wire.WireJson;
import org.speckitty.missionstatus.domain.wire.WireValues;
import tools.jackson.databind.JsonNode;

/**
 * The body check of the write routes, fifth in the contract's order (400 {@code REQUEST_MALFORMED}). A body must be I-JSON ({@link WireJson}:
 * no duplicate member name, no non-finite number, no unpaired surrogate, no integer beyond +/-(2^53-1) and no number JCS would write as
 * one), then valid against the schema the contract names for its route ({@link WriteSchemas}: TransitionUnitRequest, TransitionBatch,
 * AnnotationRow, OperationalFactRow, MissionRowsRequest; every form closed, so an undeclared member, {@code event_id} and {@code idempotency_key} in a row among them, is
 * refused whatever its name), then name the Mission of the path in every row's {@code mission_id}, and carry an {@code at} the calendar has
 * (FR-026: the profile is the schema's; its {@code at} is never compared with the service clock). A refused batch unit is named by its JSON
 * pointer ({@code #/units/<index>}), a refused Mission-level row by its own ({@code #/rows/<index>}). The check never echoes a value it was
 * given.
 */
public final class WriteBodies {

  /** A malformed body: the fixed detail and, for a batch, the pointer of the failing unit. */
  public record Malformed(String detail, String instance) {}

  /** Either the deeply immutable typed request or the shape refusal. */
  public sealed interface Parsed {
    record Success(WriteRequest request) implements Parsed {}

    record Failure(Malformed malformed) implements Parsed {}
  }

  /** Either the caller context of a status-log repair or the shape refusal. */
  public sealed interface ParsedRepair {
    /** {@code ledger}: the ledger the repair names (spec-kitty-events#402), the status ledger when the request names none. */
    record Success(WriteRequest.Context context, MissionRef.Ledger ledger) implements ParsedRepair {
      public Success(WriteRequest.Context context) {
        this(context, MissionRef.Ledger.STATUS);
      }
    }

    record Failure(Malformed malformed) implements ParsedRepair {}
  }

  static final String NOT_I_JSON = "The body is not one I-JSON object (RFC 7493): a duplicate member name, a non-finite number, an unpaired"
      + " surrogate, an integer beyond +/-(2^53-1), a number JCS would write as one (magnitude above 2^53-1 and below 1e21) or a"
      + " non-zero number that binary64 rounds to zero (such as 1e-400) is refused.";
  static final String NOT_OF_FORM = "The body does not validate against the contract's schema for this route (a member a closed form does not"
      + " declare, event_id and idempotency_key in a row among them, is refused).";
  static final String AT_NOT_A_DATE = "A row's at names a date or time the calendar does not have.";

  private static final Set<String> REPAIR_FIELDS = Set.of("context");
  /** The members a repair may name: its context, and which of the Mission's ledgers it repairs (spec-kitty-events#402). */
  private static final Set<String> REPAIR_ALLOWED = Set.of("context", "ledger");

  /** The request context is the actor only (spec-kitty-events#418): the Mission is the path's, and no location travels. */
  private static final Set<String> CONTEXT_FIELDS = Set.of("actor");

  private final WriteSchemas schemas;

  public WriteBodies() {
    this(new WriteSchemas());
  }

  WriteBodies(WriteSchemas schemas) {
    this.schemas = schemas;
  }

  /**
   * The path's {@code missionId}, under the storage layout's strict grammar: it becomes the name of the Mission's folder in the storage
   * directory, so nothing but an upper-case ULID is accepted (spec-kitty-events#418).
   */
  public Optional<Malformed> missionId(String missionId) {
    return LedgerLayout.isMissionId(missionId) ? Optional.empty() : bad("The missionId is not a ULID.");
  }

  /** A {@code TransitionUnitRequest}: the transition and, optionally, its annotation's delta (FR-038). */
  public Parsed parseUnit(String missionId, byte[] body) {
    Optional<JsonNode> root = validated(body, "TransitionUnitRequest");
    if (root.isEmpty()) return failure(lastRefusal(body, "TransitionUnitRequest"));
    return unit(missionId, root.get()).<Parsed>map(Parsed.Failure::new)
        .orElseGet(() -> new Parsed.Success(new WriteRequest(missionId, WriteRequest.Kind.UNIT, List.of(typedUnit(root.get())), null)));
  }

  /**
   * A {@code TransitionBatch}: up to 64 units in one append, refused as a whole (a refused unit is named {@code #/units/<index>}); a batch
   * cut short before its answer is completed only by a keyed retry ({@link WriteRequest}).
   */
  public Parsed parseBatch(String missionId, byte[] body) {
    Optional<JsonNode> parsed = parse(body);
    if (parsed.isEmpty()) return failure(NOT_I_JSON);
    List<String> violations = schemas.violations("TransitionBatch", parsed.get());
    if (!violations.isEmpty()) return new Parsed.Failure(new Malformed(NOT_OF_FORM, unitPointer(violations.getFirst())));
    JsonNode units = parsed.get().get("units");
    List<WriteRequest.UnitRequest> typedUnits = new ArrayList<>(units.size());
    for (int i = 0; i < units.size(); i++) {
      Optional<Malformed> refused = unit(missionId, units.get(i));
      if (refused.isPresent()) return new Parsed.Failure(new Malformed(refused.get().detail(), "#/units/" + i));
      typedUnits.add(typedUnit(units.get(i)));
    }
    return new Parsed.Success(new WriteRequest(missionId, WriteRequest.Kind.BATCH, typedUnits, null));
  }

  /** The pointer of the batch unit a violation lies in, or null when it lies outside every unit. */
  private static String unitPointer(String violation) {
    java.util.regex.Matcher unit = Pattern.compile("^#/units/([0-9]+)").matcher(violation);
    return unit.find() ? "#/units/" + unit.group(1) : null;
  }

  /** The identity and the calendar of one validated unit: the transition names the path's Mission, and its at is a real instant. */
  private static Optional<Malformed> unit(String missionId, JsonNode unit) {
    return rowChecks(missionId, unit.get("transition"));
  }

  /**
   * The rows one unit makes: the transition, then, when the unit carries one, the annotation row with the transition's {@code mission_id},
   * {@code wp_id}, {@code at} and {@code actor} and the unit's delta (FR-038). Members in the contract's order of the row form.
   */
  private static WriteRequest.UnitRequest typedUnit(JsonNode unit) {
    JsonNode transition = unit.get("transition");
    List<WriteRequest.Row> rows = new ArrayList<>(2);
    rows.add(new WriteRequest.Row(WireValues.value(transition)));
    JsonNode delta = unit.get("annotation");
    if (delta != null) {
      Map<String, Object> annotation = new LinkedHashMap<>();
      annotation.put("kind", "annotation");
      annotation.put("mission_id", WireValues.value(transition.get("mission_id")));
      annotation.put("wp_id", WireValues.value(transition.get("wp_id")));
      annotation.put("at", WireValues.value(transition.get("at")));
      annotation.put("actor", WireValues.value(transition.get("actor")));
      annotation.put("delta", WireValues.value(delta));
      rows.add(new WriteRequest.Row(annotation));
    }
    return new WriteRequest.UnitRequest(transition.get("wp_id").asString(), rows);
  }

  /**
   * The body of a Mission-level write (spec-kitty-events#402), a {@code MissionRowsRequest}: 1 to 64 {@code MissionRow}s (FR-004),
   * appended in one write and refused as a whole (a write cut short is completed only by a keyed retry), the context and the optional
   * {@code expectedPreviousEventId}. A refused row is named by its JSON pointer,
   * {@code #/rows/<index>}; a row whose {@code event_type} is none of the Mission-level types ({@code MissionNextInvoked}, retired, FR-047;
   * {@code ProjectInitialized}, FR-045; a work-package row) says so.
   */
  public Parsed parseMissionRows(String missionId, byte[] body) {
    Optional<JsonNode> parsed = parse(body);
    if (parsed.isEmpty()) return failure(NOT_I_JSON);
    JsonNode root = parsed.get();
    List<String> violations = schemas.violations("MissionRowsRequest", root);
    if (!violations.isEmpty()) {
      String row = rowPointer(violations.getFirst());
      return new Parsed.Failure(new Malformed(row != null && !missionLevelType(root.at(row.substring(1))) ? NOT_MISSION_LEVEL : NOT_OF_FORM, row));
    }
    JsonNode rows = root.get("rows");
    List<WriteRequest.Row> typedRows = new ArrayList<>(rows.size());
    for (int i = 0; i < rows.size(); i++) {
      Optional<Malformed> refused = rowChecks(missionId, rows.get(i));
      if (refused.isPresent()) return new Parsed.Failure(new Malformed(refused.get().detail(), "#/rows/" + i));
      typedRows.add(new WriteRequest.Row(WireValues.value(rows.get(i))));
    }
    JsonNode expected = root.get("expectedPreviousEventId");
    WriteRequest.UnitRequest unit = new WriteRequest.UnitRequest(null, typedRows);
    return new Parsed.Success(new WriteRequest(missionId, WriteRequest.Kind.MISSION_ROWS, List.of(unit), typedContext(root.get("context")),
        null, expected == null ? null : expected.asString()));
  }

  /** The pointer of the Mission-level row a violation lies in, or null when it lies outside every row. */
  private static String rowPointer(String violation) {
    java.util.regex.Matcher row = Pattern.compile("^#/rows/([0-9]+)").matcher(violation);
    return row.find() ? "#/rows/" + row.group(1) : null;
  }

  /** Whether {@code row} names one of the Mission-level types in its {@code event_type}. */
  private static boolean missionLevelType(JsonNode row) {
    JsonNode type = row.get("event_type");
    return type != null && type.isString() && MissionPosition.LEDGER_TYPES.contains(type.asString());
  }

  static final String NOT_MISSION_LEVEL = "A row on the Mission-level route must be one of the Mission-level row types (its event_type, one"
      + " of the 32 variants of MissionRow; MissionNextInvoked and ProjectInitialized are none).";

  /** The ledgers a repair names (StatusLogRepairRequest.ledger): the status ledger, or the Mission's own ledger (spec-kitty-events#402). */
  private static final Map<String, MissionRef.Ledger> LEDGERS = Map.of("status", MissionRef.Ledger.STATUS, "mission", MissionRef.Ledger.MISSION);

  /**
   * The body of a status-log repair: the member context, and optionally ledger ({@code status}, the default, or {@code mission}), parsed with
   * the strictness and the context rules of a write.
   */
  public ParsedRepair parseRepair(byte[] body) {
    Optional<JsonNode> root = parse(body);
    if (root.isEmpty()) {
      return new ParsedRepair.Failure(new Malformed("The body is not one JSON object.", null));
    }
    if (!onlyFields(root.get(), REPAIR_FIELDS, REPAIR_ALLOWED)) {
      return new ParsedRepair.Failure(new Malformed("The repair request must have the member context and may have the member ledger, and no other.",
          null));
    }
    Optional<Malformed> invalid = context(root.get().get("context"));
    if (invalid.isPresent()) {
      return new ParsedRepair.Failure(invalid.get());
    }
    JsonNode ledger = root.get().get("ledger");
    if (ledger != null && !(ledger.isString() && LEDGERS.containsKey(ledger.asString()))) {
      return new ParsedRepair.Failure(new Malformed("The ledger of a repair must be \"status\" or \"mission\".", null));
    }
    return new ParsedRepair.Success(typedContext(root.get().get("context")),
        ledger == null ? MissionRef.Ledger.STATUS : LEDGERS.get(ledger.asString()));
  }

  /** An {@code AnnotationRow}, persisted alone. */
  public Parsed parseAnnotation(String missionId, byte[] body) {
    return parseSingleRow(missionId, body, WriteRequest.Kind.ANNOTATION, "AnnotationRow");
  }

  /** An {@code OperationalFactRow} (spec-kitty-events#379), persisted alone. */
  public Parsed parseFact(String missionId, byte[] body) {
    return parseSingleRow(missionId, body, WriteRequest.Kind.FACT, "OperationalFactRow");
  }

  /** A body that is exactly one row of the given form. */
  private Parsed parseSingleRow(String missionId, byte[] body, WriteRequest.Kind kind, String form) {
    Optional<JsonNode> row = validated(body, form);
    if (row.isEmpty()) return failure(lastRefusal(body, form));
    Optional<Malformed> refused = rowChecks(missionId, row.get());
    if (refused.isPresent()) return new Parsed.Failure(refused.get());
    WriteRequest.UnitRequest unit = new WriteRequest.UnitRequest(row.get().get("wp_id").asString(),
        List.of(new WriteRequest.Row(WireValues.value(row.get()))));
    return new Parsed.Success(new WriteRequest(missionId, kind, List.of(unit), null));
  }

  /** What the schema cannot say: the row names the path's Mission, and its at is a date and time the calendar has. */
  private static Optional<Malformed> rowChecks(String missionId, JsonNode row) {
    Optional<Malformed> refused = RowSubject.mission(row, missionId);
    if (refused.isPresent()) return refused;
    return OccurrenceTime.valid(row.get("at").asString()) ? Optional.empty() : bad(AT_NOT_A_DATE);
  }

  /** The body as a tree when it is I-JSON and valid against the schema {@code form}; empty otherwise. */
  private Optional<JsonNode> validated(byte[] body, String form) {
    Optional<JsonNode> parsed = parse(body);
    return parsed.filter(node -> schemas.violations(form, node).isEmpty());
  }

  /** The detail of a refused body: not I-JSON, or not of its form. */
  private static String lastRefusal(byte[] body, String form) {
    return parse(body).isEmpty() ? NOT_I_JSON : NOT_OF_FORM;
  }

  /**
   * The {@code Idempotency-Key} header (spec-kitty-events#418): absent, or 1 to 128 of the characters {@code A-Z a-z 0-9 . _ : -}. Sent more
   * than once it arrives joined by commas, which the form refuses.
   */
  public Optional<Malformed> idempotencyKey(String key) {
    return key == null || LedgerAppend.KEY.matcher(key).matches()
        ? Optional.empty()
        : bad("The Idempotency-Key header must be 1 to 128 of the characters A-Z a-z 0-9 . _ : - (sent once).");
  }

  /**
   * The {@code Sent-At} header (Q-5): required on every write, the client's claim of when it sent the write, an {@code Instant} of the form
   * {@code at} has. It is stored as sent and compared with nothing, neither the service clock nor {@code at}.
   */
  public Optional<Malformed> sentAt(String sentAt) {
    return sentAt != null && org.speckitty.missionstatus.domain.wire.OccurrenceTime.valid(sentAt)
        ? Optional.empty()
        : bad("The Sent-At header is required: the time the write was sent, RFC 3339 in UTC with +00:00, for example 2026-12-27T10:00:00+00:00.");
  }

  /**
   * The {@code Activation-Id} header (spec-kitty-events#461): absent, or 1 to 128 of the characters {@code A-Z a-z 0-9 . _ : -}. Sent more
   * than once it arrives joined by commas, which the form refuses. It is stored as sent and never resolved.
   */
  public Optional<Malformed> activationId(String activationId) {
    return activationId == null || ActivationId.FORM.matcher(activationId).matches()
        ? Optional.empty()
        : bad("The Activation-Id header must be 1 to 128 of the characters A-Z a-z 0-9 . _ : - (sent once).");
  }

  private static Optional<Malformed> context(JsonNode context) {
    if (!onlyFields(context, CONTEXT_FIELDS, CONTEXT_FIELDS)) {
      return bad("The context must have exactly the member actor.");
    }
    JsonNode actor = context.get("actor");
    if (!actor.isString() || actor.asString().isEmpty()) {
      return bad("The context's actor must be a non-empty string.");
    }
    return Optional.empty();
  }

  private static WriteRequest.Context typedContext(JsonNode context) {
    return new WriteRequest.Context(context.get("actor").asString());
  }

  /** True when {@code node} is an object holding every required member and no other. */
  private static boolean onlyFields(JsonNode node, Set<String> required, Set<String> allowed) {
    if (node == null || !node.isObject()) {
      return false;
    }
    for (String name : required) {
      if (!node.has(name)) {
        return false;
      }
    }
    Iterator<Map.Entry<String, JsonNode>> fields = node.properties().iterator();
    while (fields.hasNext()) {
      if (!allowed.contains(fields.next().getKey())) {
        return false;
      }
    }
    return true;
  }

  /** The body as a tree when it is one I-JSON object; empty otherwise. */
  private static Optional<JsonNode> parse(byte[] body) {
    if (body == null || body.length == 0) return Optional.empty();
    try {
      JsonNode root = WireJson.parse(body);
      return root.isObject() ? Optional.of(root) : Optional.empty();
    } catch (WireJson.Refused e) {
      return Optional.empty();
    }
  }

  private static Parsed failure(String detail) {
    return new Parsed.Failure(new Malformed(detail, null));
  }

  private static Optional<Malformed> bad(String detail) {
    return Optional.of(new Malformed(detail, null));
  }
}
