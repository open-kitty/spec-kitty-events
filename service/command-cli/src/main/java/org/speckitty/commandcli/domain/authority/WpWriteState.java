package org.speckitty.commandcli.domain.authority;

/**
 * What the record holds for one work package after its ledger is folded in {@code event_id} order: the state held, as written (null: none
 * held). It is all a new transition row is checked against (FR-008).
 */
public record WpWriteState(String heldState) {
  /** A work package the record holds no applied transition for. */
  public static WpWriteState none() {
    return new WpWriteState(null);
  }
}
