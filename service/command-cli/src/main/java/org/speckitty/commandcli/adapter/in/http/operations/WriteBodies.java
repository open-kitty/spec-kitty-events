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
import org.speckitty.missionstatus.adapter.out.filesystem.codec.StatusRowDecoder;
import org.speckitty.missionstatus.adapter.out.statuslog.LedgerLayout;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The shape check of the four write bodies, fifth in the contract's order (400 {@code REQUEST_MALFORMED}), written against
 * contracts/mission-write schemas TransitionUnit, TransitionBatch, AnnotationRequest, OperationalFactRequest, RequestContext,
 * EventRow, WpId and MissionId. Beyond the schemas it applies the contract's cross-field and row rules. A refused batch unit is named by its JSON pointer.
 * The check never echoes a value it was given.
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

  static final Pattern WP_ID = Pattern.compile("^WP[0-9]{2,}$");
  static final int MAX_BATCH_UNITS = 64;

  private static final Set<String> UNIT_REQUIRED = Set.of("wpId", "rows", "context");
  private static final Set<String> UNIT_FIELDS = Set.of("wpId", "rows", "context");
  private static final Set<String> BATCH_FIELDS = Set.of("units");
  private static final Set<String> REPAIR_FIELDS = Set.of("context");
  /** The members a repair may name: its context, and which of the Mission's ledgers it repairs (spec-kitty-events#402). */
  private static final Set<String> REPAIR_ALLOWED = Set.of("context", "ledger");
  /** The members of a single-row body: a standalone annotation or one operational fact. */
  private static final Set<String> SINGLE_ROW_FIELDS = Set.of("wpId", "row", "context");
  /** The members of a Mission-level write (spec-kitty-events#402): its rows, the context and the optional expected tail. */
  private static final Set<String> MISSION_ROWS_REQUIRED = Set.of("rows", "context");
  private static final Set<String> MISSION_ROWS_FIELDS = Set.of("rows", "context", "expectedPreviousEventId");
  static final int MAX_MISSION_ROWS = 64;
  private static final Pattern EVENT_ID = Pattern.compile("^[0-9A-HJKMNP-TV-Z]{26}$");

  /** The request context is the actor only (spec-kitty-events#418): the Mission is the path's, and no location travels. */
  private static final Set<String> CONTEXT_FIELDS = Set.of("actor");

  private final JsonMapper mapper;
  private final MissionRowForm missionRowForm;

  /**
   * The request parser takes exactly the limits of the log reader (nesting, integer length, unbounded floats), set explicitly on its own
   * token factory, so the edge never accepts, by those limits, a row the reader of the log would refuse. It can refuse one the reader
   * would read, and only at the nesting limit: the request wraps a row in its unit (two more levels, four in a batch) that the log line
   * does not have, so a row nested 255 or 256 deep in a unit's request is refused here (fail closed) although the reader takes it.
   */
  public WriteBodies() {
    JsonFactory factory = JsonFactory.builder().streamReadConstraints(StatusRowDecoder.readConstraints()).build();
    this.mapper = JsonMapper.builder(factory).enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    this.missionRowForm = MissionRowForm.load();
  }

  /**
   * The path's {@code missionId}, under the storage layout's strict grammar: it becomes the name of the Mission's folder in the storage
   * directory, so nothing but an upper-case ULID is accepted (spec-kitty-events#418).
   */
  public Optional<Malformed> missionId(String missionId) {
    return LedgerLayout.isMissionId(missionId) ? Optional.empty() : bad("The missionId is not a ULID.");
  }

  public Parsed parseUnit(String missionId, byte[] body) {
    Optional<JsonNode> root = parse(body);
    return root.isEmpty() ? failure("The body is not one JSON object.") : parseTypedUnit(missionId, root.get());
  }

  public Parsed parseBatch(String missionId, byte[] body) {
    Optional<JsonNode> parsed = parse(body);
    if (parsed.isEmpty()) {
      return failure("The body is not one JSON object.");
    }
    JsonNode root = parsed.get();
    if (!onlyFields(root, BATCH_FIELDS, BATCH_FIELDS)) {
      return failure("The batch must have exactly the member units.");
    }
    JsonNode units = root.get("units");
    if (!units.isArray() || units.isEmpty() || units.size() > MAX_BATCH_UNITS) {
      return failure("The batch must hold 1 to " + MAX_BATCH_UNITS + " units.");
    }
    List<WriteRequest.UnitRequest> typedUnits = new ArrayList<>(units.size());
    WriteRequest.Context firstContext = null;
    // every unit's rows name the path's Mission, so the batch is one append to one Mission's ledger
    for (int i = 0; i < units.size(); i++) {
      Parsed unit = parseTypedUnit(missionId, units.get(i));
      if (unit instanceof Parsed.Failure refused) {
        return new Parsed.Failure(new Malformed(refused.malformed().detail(), "#/units/" + i));
      }
      WriteRequest request = ((Parsed.Success) unit).request();
      typedUnits.add(request.units().get(0));
      if (i == 0) {
        firstContext = request.context();
      }
    }
    return new Parsed.Success(new WriteRequest(missionId, WriteRequest.Kind.BATCH, typedUnits, firstContext));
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

  public Parsed parseAnnotation(String missionId, byte[] body) {
    return parseSingleRow(missionId, body, WriteRequest.Kind.ANNOTATION, "The annotation must have exactly the members wpId, row and context.");
  }

  /** The body of one operational fact (spec-kitty-events#379): exactly wpId, row and context, the row an {@code OperationalFactRow}. */
  public Parsed parseFact(String missionId, byte[] body) {
    return parseSingleRow(missionId, body, WriteRequest.Kind.FACT, "The operational fact must have exactly the members wpId, row and context.");
  }

  /** A body of exactly one row of the work package, checked by the row rule of its kind: an annotation or an operational fact. */
  private Parsed parseSingleRow(String missionId, byte[] body, WriteRequest.Kind kind, String membersDetail) {
    Optional<JsonNode> parsed = parse(body);
    if (parsed.isEmpty()) {
      return failure("The body is not one JSON object.");
    }
    JsonNode root = parsed.get();
    if (!onlyFields(root, SINGLE_ROW_FIELDS, SINGLE_ROW_FIELDS)) {
      return failure(membersDetail);
    }
    Optional<String> wpId = wpId(root.get("wpId"));
    if (wpId.isEmpty()) {
      return failure("The wpId is not a work package identifier.");
    }
    JsonNode row = root.get("row");
    Optional<Malformed> invalid = row(row, wpId.get(), missionId);
    if (invalid.isEmpty()) {
      invalid = kind == WriteRequest.Kind.FACT ? RowRules.fact(checkedForm(row)) : RowRules.annotation(checkedForm(row));
    }
    if (invalid.isPresent()) {
      return new Parsed.Failure(invalid.get());
    }
    Optional<Malformed> context = context(root.get("context"));
    if (context.isPresent()) {
      return new Parsed.Failure(context.get());
    }
    WriteRequest.Row typedRow = typedRow(row);
    WriteRequest.UnitRequest unit = new WriteRequest.UnitRequest(wpId.get(), List.of(typedRow));
    return new Parsed.Success(new WriteRequest(missionId, kind, List.of(unit), typedContext(root.get("context"))));
  }

  private static Parsed parseTypedUnit(String missionId, JsonNode unit) {
    if (!onlyFields(unit, UNIT_REQUIRED, UNIT_FIELDS)) {
      return failure("A unit must have exactly the members wpId, rows and context.");
    }
    Optional<String> wpId = wpId(unit.get("wpId"));
    if (wpId.isEmpty()) {
      return failure("The wpId is not a work package identifier.");
    }
    JsonNode rows = unit.get("rows");
    if (!rows.isArray() || rows.isEmpty()) {
      return failure("A unit must hold at least one row.");
    }
    List<WriteRequest.Row> typedRows = new ArrayList<>(rows.size());
    for (int i = 0; i < rows.size(); i++) {
      JsonNode row = rows.get(i);
      Optional<Malformed> refused = row(row, wpId.get(), missionId);
      if (refused.isEmpty()) {
        refused = i == 0 ? RowRules.transition(checkedForm(row)) : RowRules.annotation(checkedForm(row));
      }
      if (refused.isPresent()) {
        return new Parsed.Failure(refused.get());
      }
      typedRows.add(typedRow(row));
    }
    Optional<Malformed> context = context(unit.get("context"));
    if (context.isPresent()) {
      return new Parsed.Failure(context.get());
    }
    WriteRequest.UnitRequest typedUnit = new WriteRequest.UnitRequest(wpId.get(), typedRows);
    return new Parsed.Success(new WriteRequest(missionId, WriteRequest.Kind.UNIT, List.of(typedUnit), typedContext(unit.get("context"))));
  }

  private static Optional<Malformed> row(JsonNode row, String wpId, String missionId) {
    Optional<Malformed> refused = identityFree(row);
    return refused.isPresent() ? refused : RowSubject.workPackage(row, missionId, wpId);
  }

  /** A request row is an object without the members the service stamps: its {@code event_id} and its {@code idempotency_key}. */
  private static Optional<Malformed> identityFree(JsonNode row) {
    if (row == null || !row.isObject()) {
      return bad("A row must be a JSON object.");
    }
    // the service mints every row's event_id and stores the request's key itself (spec-kitty-events#418)
    if (row.has(LedgerAppend.EVENT_ID)) {
      return bad("A row must not carry an event_id: the service mints it and returns it in the acknowledgement.");
    }
    if (row.has(LedgerAppend.IDEMPOTENCY_KEY)) {
      return bad("A row must not carry an idempotency_key: send the key in the Idempotency-Key header.");
    }
    return Optional.empty();
  }

  /** The row as the shape rules check it: with the placeholder {@code event_id} its minted id will replace. */
  private static JsonNode checkedForm(JsonNode row) {
    ObjectNode checked = ((ObjectNode) row).deepCopy();
    checked.put(LedgerAppend.EVENT_ID, LedgerAppend.PLACEHOLDER_ID);
    return checked;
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

  /** Objects retain document order; integers stay arbitrary precision and floating-point values stay doubles, including -0.0. */
  static Object jsonValue(JsonNode node) {
    if (node.isObject()) {
      Map<String, Object> value = new LinkedHashMap<>();
      for (Map.Entry<String, JsonNode> member : node.properties()) {
        value.put(member.getKey(), jsonValue(member.getValue()));
      }
      return value;
    }
    if (node.isArray()) {
      List<Object> value = new ArrayList<>(node.size());
      for (JsonNode item : node) {
        value.add(jsonValue(item));
      }
      return value;
    }
    if (node.isString()) {
      return node.asString();
    }
    if (node.isIntegralNumber()) {
      return node.bigIntegerValue();
    }
    if (node.isFloatingPointNumber()) {
      return node.doubleValue();
    }
    if (node.isBoolean()) {
      return node.booleanValue();
    }
    if (node.isNull()) {
      return null;
    }
    throw new IllegalArgumentException("Unsupported JSON value");
  }

  private static Optional<String> wpId(JsonNode wpId) {
    if (wpId == null || !wpId.isString()) {
      return Optional.empty();
    }
    String text = wpId.asString();
    return text.length() <= 64 && WP_ID.matcher(text).matches() ? Optional.of(text) : Optional.empty();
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

  private Optional<JsonNode> parse(byte[] body) {
    if (body == null || body.length == 0) {
      return Optional.empty();
    }
    try {
      JsonNode root = mapper.readTree(body);
      return root != null && root.isObject() ? Optional.of(root) : Optional.empty();
    } catch (JacksonException e) {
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
