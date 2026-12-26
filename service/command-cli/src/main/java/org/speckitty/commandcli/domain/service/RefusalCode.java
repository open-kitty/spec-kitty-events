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
  /** The Mission's status log holds a transition row without a definition: an Events 12 log, which Events 13 does not read or append to. */
  EVENTS_12_LOG(409, "Events 12 log"),
  /**
   * A Mission's own ledger holds a complete line that is no Mission-level row of the Mission (spec-kitty-events#402): the read service
   * refuses to serve it ({@code ledger_unparseable}) by the same rule, and the write service appends nothing to it.
   */
  LEDGER_UNPARSEABLE(409, "Ledger unparseable"),
  MISSION_NOT_FOUND(404, "Mission not found"),
  STATUS_LOCK_HELD(409, "Status lock held"),
  /**
   * The request's {@code Idempotency-Key} names an earlier write of the Mission whose rows are not this request's rows (spec-kitty-events#418).
   */
  IDEMPOTENCY_KEY_REUSED(422, "Idempotency key reused"),
  SERVICE_BUSY(503, "Service busy");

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
