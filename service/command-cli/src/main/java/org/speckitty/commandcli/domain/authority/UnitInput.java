package org.speckitty.commandcli.domain.authority;

import java.util.List;
import java.util.Map;

/** One decoded write unit: the rows of one work package, the transition row first when the unit moves it. */
public record UnitInput(String wpId, List<Map<String, Object>> rows) {
  public UnitInput {
    rows = List.copyOf(rows);
  }

  public Map<String, Object> transitionRow() {
    return rows.getFirst();
  }
}
