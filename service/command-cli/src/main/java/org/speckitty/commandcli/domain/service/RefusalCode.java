package org.speckitty.commandcli.domain.service;

/**
 * The refusal codes this service answers, each with the status the contract fixes for it (contracts/mission-write
 * WriteRefusalCode and the status bindings of WriteRefusal). The names are the contract's values verbatim.
 */
public enum RefusalCode {
  REQUEST_REFUSED(403, "Request refused"),
  WRITE_TOKEN_INVALID(401, "Write token invalid"),
  PROTOCOL_VERSION_UNSUPPORTED(400, "Protocol version unsupported"),
  REQUEST_TOO_LARGE(413, "Request too large"),
  REQUEST_MALFORMED(400, "Request malformed"),
  SERVICE_DRAINING(503, "Service draining"),
  STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED(500, "Status event persistence verification failed"),
  TRANSITION_REJECTED(409, "Transition rejected"),
  /**
   * The ledger written holds a complete line that is no row of it (#431, #436): the read service refuses to serve it
   * ({@code ledger_unparseable}), and the write service appends nothing to it. An Events 12 row is such a line.
   */
  LEDGER_UNPARSEABLE(409, "Ledger unparseable"),
  MISSION_NOT_FOUND(404, "Mission not found"),
  STATUS_LOCK_HELD(409, "Status lock held"),
  /**
   * The request's {@code Idempotency-Key} names an earlier write of the Mission whose rows are not this request's rows (spec-kitty-events#418).
   */
  IDEMPOTENCY_KEY_REUSED(422, "Idempotency key reused"),
  SERVICE_BUSY(503, "Service busy"),
  /** A defect of the service, not a refusal of the request (#440): nothing was acknowledged. */
  SERVICE_FAULT(500, "Service fault");

  private final int status;
  private final String title;

  RefusalCode(int status, String title) {
    this.status = status;
    this.title = title;
  }

  public int status() {
    return status;
  }

  public String title() {
    return title;
  }
}
