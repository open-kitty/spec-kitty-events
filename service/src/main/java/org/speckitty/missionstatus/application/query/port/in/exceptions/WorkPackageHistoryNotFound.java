package org.speckitty.missionstatus.application.query.port.in.exceptions;

/**
 * A work package read (its latest state or its history) refused with 404 {@code not_found}: the Mission id is ill-formed or unknown, the work package id is
 * ill-formed, or the log holds no lane row and no operational fact of the work package. It carries nothing of the request.
 */
public final class WorkPackageHistoryNotFound extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public WorkPackageHistoryNotFound() {
    super("not_found", null, false, false);
  }
}
