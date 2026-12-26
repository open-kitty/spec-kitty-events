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
import org.speckitty.missionstatus.adapter.out.statuslog.LedgerLayout;
import org.speckitty.missionstatus.domain.wire.OccurrenceTime;
import org.speckitty.missionstatus.domain.wire.WireJson;
import org.speckitty.missionstatus.domain.wire.WireValues;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The body check of the write routes, fifth in the contract's order (400 {@code REQUEST_MALFORMED}). A body must be I-JSON ({@link WireJson}:
 * no duplicate member name, no non-finite number, no unpaired surrogate, no integer beyond +/-(2^53-1)), then valid against the schema the
 * contract names for its route ({@link WriteSchemas}: TransitionUnitRequest, TransitionBatch, AnnotationRow, OperationalFactRow; every form
 * closed, so an undeclared member, {@code event_id} and {@code idempotency_key} in a row among them, is refused whatever its name), then
 * name the Mission of the path in every row's {@code mission_id}, and carry an {@code at} the calendar has (FR-026: the profile is the
 * schema's; its {@code at} is never compared with the service clock). A refused batch unit is named by its JSON pointer
 * ({@code #/units/<index>}). The check never echoes a value it was given. The Mission-level route keeps its own row form until #436's WP08
 * re-specifies it.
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
      + " surrogate or an integer beyond +/-(2^53-1) is refused.";
  static final String NOT_OF_FORM = "The body does not validate against the contract's schema for this route (a member a closed form does not"
      + " declare, event_id and idempotency_key in a row among them, is refused).";
  static final String AT_NOT_A_DATE = "A row's at names a date or time the calendar does not have.";

  private static final Set<String> REPAIR_FIELDS = Set.of("context");
  /** The members a repair may name: its context, and which of the Mission's ledgers it repairs (spec-kitty-events#402). */
  private static final Set<String> REPAIR_ALLOWED = Set.of("context", "ledger");
  /** The members of a Mission-level write (spec-kitty-events#402): its rows, the context and the optional expected tail. */
  private static final Set<String> MISSION_ROWS_REQUIRED = Set.of("rows", "context");
  private static final Set<String> MISSION_ROWS_FIELDS = Set.of("rows", "context", "expectedPreviousEventId");
  static final int MAX_MISSION_ROWS = 64;
  private static final Pattern EVENT_ID = Pattern.compile("^[0-9A-HJKMNP-TV-Z]{26}$");

  /** The request context is the actor only (spec-kitty-events#418): the Mission is the path's, and no location travels. */
  private static final Set<String> CONTEXT_FIELDS = Set.of("actor");

  private final WriteSchemas schemas;
  private final MissionRowForm missionRowForm;

  public WriteBodies() {
    this(new WriteSchemas());
  }

  WriteBodies(WriteSchemas schemas) {
    this.schemas = schemas;
    this.missionRowForm = MissionRowForm.load();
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

  /** A {@code TransitionBatch}: up to 64 units, written together or not at all; a refused unit is named {@code #/units/<index>}. */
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
   * The body of a Mission-level write (spec-kitty-events#402): exactly {@code rows} (1 to {@value #MAX_MISSION_ROWS} Mission-level rows,
   * written together or not at all), {@code context}, and the optional {@code expectedPreviousEventId} (a ULID). A refused row is named by
   * its JSON pointer, {@code #/rows/<index>}.
   */
  public Parsed parseMissionRows(String missionId, byte[] body) {
    Optional<JsonNode> parsed = parse(body);
    if (parsed.isEmpty()) {
      return failure("The body is not one JSON object.");
    }
    JsonNode root = parsed.get();
    if (!onlyFields(root, MISSION_ROWS_REQUIRED, MISSION_ROWS_FIELDS)) {
      return failure("The Mission-level write must have the members rows and context, and may have expectedPreviousEventId.");
    }
    JsonNode rows = root.get("rows");
    if (!rows.isArray() || rows.isEmpty() || rows.size() > MAX_MISSION_ROWS) {
      return failure("The Mission-level write must hold 1 to " + MAX_MISSION_ROWS + " rows.");
    }
    JsonNode expected = root.get("expectedPreviousEventId");
    if (expected != null && !(expected.isString() && EVENT_ID.matcher(expected.asString()).matches())) {
      return failure("The expectedPreviousEventId is not a ULID.");
    }
    List<WriteRequest.Row> typedRows = new ArrayList<>(rows.size());
    for (int i = 0; i < rows.size(); i++) {
      Optional<Malformed> refused = missionLevelRow(rows.get(i), missionId);
      if (refused.isPresent()) {
        return new Parsed.Failure(new Malformed(refused.get().detail(), "#/rows/" + i));
      }
      typedRows.add(typedRow(rows.get(i)));
    }
    Optional<Malformed> context = context(root.get("context"));
    if (context.isPresent()) {
      return new Parsed.Failure(context.get());
    }
    WriteRequest.UnitRequest unit = new WriteRequest.UnitRequest(null, typedRows);
    return new Parsed.Success(new WriteRequest(missionId, WriteRequest.Kind.MISSION_ROWS, List.of(unit), typedContext(root.get("context")),
        null, expected == null ? null : expected.asString()));
  }

  /**
   * One row of a Mission-level write: an object without {@code event_id} or {@code idempotency_key}, of a Mission-level type (a
   * work-package row is refused here, as the work-package routes refuse a Mission-level row), naming the path's Mission, and of its type's
   * persisted-row form once the service's {@code event_id} is in place.
   */
  private Optional<Malformed> missionLevelRow(JsonNode row, String missionId) {
    Optional<Malformed> refused = identityFree(row);
    if (refused.isPresent()) {
      return refused;
    }
    if (!MissionRowForm.isMissionLevel(row.has("event_type") ? jsonValue(row.get("event_type")) : null)) {
      return bad(NOT_MISSION_LEVEL);
    }
    refused = RowSubject.missionLevel(row, missionId);
    if (refused.isPresent()) {
      return refused;
    }
    return missionRowForm.check(rowValue(checkedForm(row))).map(field -> new Malformed(MISSION_FORM_PREFIX + field + MISSION_FORM_SUFFIX, null));
  }

  /** A Mission-level row is an object without the members the service stamps: its {@code event_id} and its {@code idempotency_key}. */
  private static Optional<Malformed> identityFree(JsonNode row) {
    if (row == null || !row.isObject()) return bad("A row must be a JSON object.");
    if (row.has(LedgerAppend.EVENT_ID)) {
      return bad("A row must not carry an event_id: the service mints it and returns it in the acknowledgement.");
    }
    if (row.has(LedgerAppend.IDEMPOTENCY_KEY)) {
      return bad("A row must not carry an idempotency_key: send the key in the Idempotency-Key header.");
    }
    return Optional.empty();
  }

  /** The {@code event_id} a Mission-level row is checked with before its id is minted: a ULID that is never minted (the smallest one). */
  static final String PLACEHOLDER_ID = "00000000000000000000000000";

  /** The Mission-level row as its persisted form is checked: with the placeholder {@code event_id} its minted id will replace. */
  private static JsonNode checkedForm(JsonNode row) {
    ObjectNode checked = ((ObjectNode) row).deepCopy();
    checked.put(LedgerAppend.EVENT_ID, PLACEHOLDER_ID);
    return checked;
  }

  static final String NOT_MISSION_LEVEL = "A row on the Mission-level route must be one of the Mission-level row types (its event_type: MissionCreated, "
      + "MissionRunStarted, NextStepIssued, NextStepAutoCompleted, DecisionInputRequested, DecisionInputAnswered, MissionRunCompleted, "
      + "SpecifyStarted, SpecifyCompleted, PlanStarted, PlanCompleted, TasksStarted, TasksCompleted, WPCreated, ReviewerSelfApproval, "
      + "MissionReopened, FollowUpRecorded, DecisionPointOpened, DecisionPointResolved, DecisionPointDeferred, DecisionPointCanceled, "
      + "SignificanceEvaluated, DecisionTimeoutExpired, DecisionAuthorityDenied, MissionStarted, MissionClosed, MissionCompleted, "
      + "MissionCancelled or PhaseEntered).";
  private static final String MISSION_FORM_PREFIX = "A Mission-level row's member ";
  private static final String MISSION_FORM_SUFFIX = " does not have the form of the row type's persisted row.";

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

  private static WriteRequest.Row typedRow(JsonNode row) {
    return new WriteRequest.Row(jsonValue(row));
  }

  /** The row as decoded values: the form the shared row rule and the fold take. */
  static Map<String, Object> rowValue(JsonNode row) {
    @SuppressWarnings("unchecked")
    Map<String, Object> value = (Map<String, Object>) jsonValue(row);
    return value;
  }

  /** The plain value of a parsed node (objects in document order, integers as BigInteger, other numbers as Double). */
  static Object jsonValue(JsonNode node) {
    return WireValues.value(node);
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
