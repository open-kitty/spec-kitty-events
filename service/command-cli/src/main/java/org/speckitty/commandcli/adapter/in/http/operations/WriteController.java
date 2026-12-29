package org.speckitty.commandcli.adapter.in.http.operations;

import java.util.function.Supplier;
import org.speckitty.commandcli.adapter.in.http.edge.RefusalBody;
import org.speckitty.commandcli.application.diagnostics.FailureRecord;
import org.speckitty.launcher.lifecycle.ServiceLifecycle;
import org.speckitty.commandcli.application.write.WriteOutcome;
import org.speckitty.commandcli.application.write.WriteRequest;
import org.speckitty.commandcli.application.write.WriteService;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/** The write edge: the body checked against the contract (WriteBodies), then the authoritative write service; a defect is SERVICE_FAULT. */
@RestController
class WriteController {
  private static final System.Logger LOG = System.getLogger(WriteController.class.getName());
  /** Fixed, and never the message of the failure: no write answers a Problem without a contract code, or with a value of the request. */
  /** The optional request header naming a write for its retries (spec-kitty-events#418). */
  static final String IDEMPOTENCY_KEY = "Idempotency-Key";
  static final String SENT_AT = "Sent-At";
  /** The optional request header naming the writer's project by its activation (spec-kitty-events#461). */
  static final String ACTIVATION_ID = "Activation-Id";
  private static final String UNEXPECTED_DETAIL = "The service met a defect of its own; nothing was acknowledged.";

  private final ServiceLifecycle lifecycle;
  private final WriteService writes;
  private final WriteBodies bodies;
  private final JsonMapper mapper;

  WriteController(ServiceLifecycle lifecycle, WriteService writes, WriteBodies bodies, JsonMapper mapper) {
    this.lifecycle = lifecycle;
    this.writes = writes;
    this.bodies = bodies;
    this.mapper = mapper;
  }

  @PostMapping(path = "/api/v1/missions/{missionId}/work-package-transitions")
  ResponseEntity<byte[]> recordWorkPackageTransition(@PathVariable("missionId") String missionId,
      @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
      @RequestHeader(name = SENT_AT, required = false) String sentAt,
      @RequestHeader(name = ACTIVATION_ID, required = false) String activationId, @RequestBody(required = false) byte[] body) {
    return write("recordWorkPackageTransition", missionId, new Headers(idempotencyKey, sentAt, activationId), () -> bodies.parseUnit(missionId, body));
  }

  @PostMapping(path = "/api/v1/missions/{missionId}/work-package-transitions/batch")
  ResponseEntity<byte[]> recordWorkPackageTransitionBatch(@PathVariable("missionId") String missionId,
      @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
      @RequestHeader(name = SENT_AT, required = false) String sentAt,
      @RequestHeader(name = ACTIVATION_ID, required = false) String activationId, @RequestBody(required = false) byte[] body) {
    return write("recordWorkPackageTransitionBatch", missionId, new Headers(idempotencyKey, sentAt, activationId), () -> bodies.parseBatch(missionId, body));
  }

  @PostMapping(path = "/api/v1/missions/{missionId}/inner-state-annotations")
  ResponseEntity<byte[]> recordInnerStateAnnotation(@PathVariable("missionId") String missionId,
      @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
      @RequestHeader(name = SENT_AT, required = false) String sentAt,
      @RequestHeader(name = ACTIVATION_ID, required = false) String activationId, @RequestBody(required = false) byte[] body) {
    return write("recordInnerStateAnnotation", missionId, new Headers(idempotencyKey, sentAt, activationId), () -> bodies.parseAnnotation(missionId, body));
  }

  @PostMapping(path = "/api/v1/missions/{missionId}/operational-facts")
  ResponseEntity<byte[]> recordOperationalFact(@PathVariable("missionId") String missionId,
      @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
      @RequestHeader(name = SENT_AT, required = false) String sentAt,
      @RequestHeader(name = ACTIVATION_ID, required = false) String activationId, @RequestBody(required = false) byte[] body) {
    return write("recordOperationalFact", missionId, new Headers(idempotencyKey, sentAt, activationId), () -> bodies.parseFact(missionId, body));
  }

  /**
   * The Mission-level rows of one write, appended to the Mission's own ledger (spec-kitty-events#402): all of them or none, judged by
   * Mission continuity and the optional expected tail. A refused row is named as {@code #/rows/<index>}.
   */
  @PostMapping(path = "/api/v1/missions/{missionId}/mission-rows")
  ResponseEntity<byte[]> recordMissionRows(@PathVariable("missionId") String missionId,
      @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
      @RequestHeader(name = SENT_AT, required = false) String sentAt,
      @RequestHeader(name = ACTIVATION_ID, required = false) String activationId, @RequestBody(required = false) byte[] body) {
    return write("recordMissionRows", missionId, new Headers(idempotencyKey, sentAt, activationId), () -> bodies.parseMissionRows(missionId, body), "#/rows/");
  }

  /** What a write says of itself beside its body, stored beside each row it appends: the values as sent, null when absent. */
  private record Headers(String idempotencyKey, String sentAt, String activationId) {}

  private ResponseEntity<byte[]> write(String operation, String missionId, Headers headers, Supplier<WriteBodies.Parsed> shape) {
    return write(operation, missionId, headers, shape, "#/units/");
  }

  private ResponseEntity<byte[]> write(String operation, String missionId, Headers headers, Supplier<WriteBodies.Parsed> shape,
      String pointer) {
    try {
      return checkedWrite(missionId, headers, shape, pointer);
    } catch (RuntimeException unexpected) {
      // Errors deliberately remain uncaught and propagate to Spring's default handling.
      LOG.log(System.Logger.Level.WARNING, FailureRecord.describe(operation, RefusalCode.SERVICE_FAULT.name(), unexpected));
      return refuse(RefusalBody.of(RefusalCode.SERVICE_FAULT, UNEXPECTED_DETAIL));
    }
  }

  private ResponseEntity<byte[]> checkedWrite(String missionId, Headers headers, Supplier<WriteBodies.Parsed> shape,
      String pointer) {
    if (lifecycle.draining()) return refuse(RefusalBody.of(RefusalCode.SERVICE_DRAINING));
    var invalidMission = bodies.missionId(missionId);
    if (invalidMission.isPresent()) return malformed(invalidMission.orElseThrow());
    var invalidKey = bodies.idempotencyKey(headers.idempotencyKey());
    if (invalidKey.isPresent()) return malformed(invalidKey.orElseThrow());
    var invalidSentAt = bodies.sentAt(headers.sentAt());
    if (invalidSentAt.isPresent()) return malformed(invalidSentAt.orElseThrow());
    var invalidActivation = bodies.activationId(headers.activationId());
    if (invalidActivation.isPresent()) return malformed(invalidActivation.orElseThrow());
    WriteBodies.Parsed parsed = shape.get();
    if (parsed instanceof WriteBodies.Parsed.Failure failure) return malformed(failure.malformed());
    WriteRequest request = ((WriteBodies.Parsed.Success) parsed).request().withIdempotencyKey(headers.idempotencyKey())
        .withSentAt(headers.sentAt()).withActivationId(headers.activationId());
    WriteOutcome outcome = writes.write(request);
    if (outcome instanceof WriteOutcome.Acked ack) {
      return ResponseEntity.status(201).contentType(MediaType.APPLICATION_JSON).body(AckBody.bytes(ack, mapper));
    }
    WriteOutcome.Refused refused = (WriteOutcome.Refused) outcome;
    RefusalBody body = RefusalBody.of(refused.code(), refused.detail());
    if (refused.reason() != null) body = body.withReason(refused.reason().value());
    if (refused.unitIndex() != null) body = body.withInstance(pointer + refused.unitIndex());
    return refuse(body);
  }

  private ResponseEntity<byte[]> malformed(WriteBodies.Malformed malformed) {
    RefusalBody refusal = RefusalBody.of(RefusalCode.REQUEST_MALFORMED, malformed.detail());
    return refuse(malformed.instance() == null ? refusal : refusal.withInstance(malformed.instance()));
  }

  private ResponseEntity<byte[]> refuse(RefusalBody refusal) {
    ResponseEntity.BodyBuilder response = ResponseEntity.status(refusal.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON);
    if (RefusalCode.SERVICE_BUSY.name().equals(refusal.code())) response.header(HttpHeaders.RETRY_AFTER, "1");
    return response.body(refusal.bytes(mapper));
  }
}
