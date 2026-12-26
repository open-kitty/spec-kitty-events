package org.speckitty.missionstatus.adapter.in.http;

/** The refusal of a request without this instance's bearer token (contracts/mission-status responses/TokenInvalid.yaml; spec-kitty-events#434). */
public final class TokenRefusal {

  public static final int STATUS = 401;

  /** The Problem {@code code} of the refusal. */
  public static final String CODE = "token_invalid";

  /** The Problem {@code title} of the refusal. */
  public static final String TITLE = "Unauthorized";

  private TokenRefusal() {}
}
