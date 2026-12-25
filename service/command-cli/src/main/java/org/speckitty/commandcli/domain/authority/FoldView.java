package org.speckitty.commandcli.domain.authority;

import java.util.Map;

/** Immutable read view of a folded status log, per work package that has a transition row. */
public record FoldView(Map<String, WpWriteState> all) {
  public FoldView {
    all = Map.copyOf(all);
  }

  /** What the record holds for {@code wpId}; {@link WpWriteState#none()} when it holds no transition row for it. */
  public WpWriteState of(String wpId) {
    return all.getOrDefault(wpId, WpWriteState.none());
  }
}
