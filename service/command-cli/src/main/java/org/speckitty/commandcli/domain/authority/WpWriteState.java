package org.speckitty.commandcli.domain.authority;

/**
 * What the record holds for one work package after its status log is folded, as the package's reader folds it: the facts a new transition
 * row is checked against, and nothing a lifecycle would read. {@code heldState} is the state the record holds, as written (null: none
 * held); {@code lastRow} is the record position of the work package's last transition row (null: none).
 */
public record WpWriteState(String heldState, RecordKey lastRow) {
  /** A work package the record holds no transition row for. */
  public static WpWriteState none() {
    return new WpWriteState(null, null);
  }
}
