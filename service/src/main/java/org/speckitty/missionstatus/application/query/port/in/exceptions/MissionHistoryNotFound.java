package org.speckitty.missionstatus.application.query.port.in.exceptions;

/**
 * A per-Mission read (the Mission overview or its history) refused with 404 {@code not_found}: the Mission id is ill-formed or names no Mission whose ledger the storage holds. A known Mission whose log
 * holds no Mission-level row is answered with an empty history, not with this. It carries nothing of the request.
 */
public final class MissionHistoryNotFound extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public MissionHistoryNotFound() {
    super("not_found", null, false, false);
  }
}
