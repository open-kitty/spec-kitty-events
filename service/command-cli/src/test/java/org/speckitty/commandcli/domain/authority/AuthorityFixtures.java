package org.speckitty.commandcli.domain.authority;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class AuthorityFixtures {
  /** The definition reference of the fixtures' rows (a research-inquiry lifecycle). */
  static final Map<String, Object> DEFINITION = Map.of("lifecycle_id", "research-inquiry",
      "definition_ref", "kitty-specs/044-crossroads/mission-type/", "revision", "sha256:1f0c6e0d");

  private AuthorityFixtures() {}

  /** A referenced (Events 13) transition row of WP01; {@code from} null for no state held. */
  static Map<String, Object> row(String from, String to) {
    Map<String, Object> row = events12Row(from, to);
    row.put("definition", DEFINITION);
    return row;
  }

  /** A transition row without a definition: an Events 12 row. */
  static Map<String, Object> events12Row(String from, String to) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("event_id", "01J00000000000000000000000");
    row.put("wp_id", "WP01");
    row.put("from_lane", from);
    row.put("to_lane", to);
    row.put("at", "2026-01-01T00:00:00+00:00");
    row.put("actor", "implementer-a");
    row.put("force", false);
    row.put("execution_mode", "worktree");
    row.put("reason", null);
    row.put("review_ref", null);
    row.put("evidence", null);
    row.put("policy_metadata", null);
    return row;
  }

  /** Referenced rows of WP01 for the state pairs, with ids 1, 2, ... and one shared {@code at}, so they are ordered by id. */
  static List<Map<String, Object>> rows(String[][] statePairs) {
    List<Map<String, Object>> rows = new ArrayList<>();
    int id = 1;
    for (String[] pair : statePairs) {
      Map<String, Object> row = row(pair[0], pair[1]);
      row.put("event_id", String.format("%026d", id++));
      rows.add(row);
    }
    return rows;
  }
}
