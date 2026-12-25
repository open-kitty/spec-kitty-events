package org.speckitty.commandcli.domain.service;

/**
 * The reason of WriteRefusalReason, bound to TRANSITION_REJECTED: record continuity, the ledger's own refusal of a transition row
 * (Operator ruling "Ledger checks only", 25 December 2026). No reason judges a lifecycle.
 */
public enum RefusalReason {
  STALE_FROM_LANE("stale_from_lane", RefusalCode.TRANSITION_REJECTED);

  private static final String URN_PREFIX = "urn:spec-kitty:write-refusal:";

  private final String urn;
  private final RefusalCode code;

  RefusalReason(String suffix, RefusalCode code) {
    this.urn = URN_PREFIX + suffix;
    this.code = code;
  }

  public String urn() {
    return urn;
  }

  public RefusalCode code() {
    return code;
  }
}
