package org.speckitty.commandcli.adapter.in.http.operations;

import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * The one place a write row's subject is checked against the request (spec-kitty-events#418): the Mission is the request path's
 * {@code missionId}, and every row must name it in {@code mission_id}, so no row can land in another Mission's ledger; the work package is
 * the request's {@code wpId}, and every row must name it in {@code wp_id}. A row without {@code mission_id}, or naming another Mission or
 * work package, is malformed ({@code REQUEST_MALFORMED}, 400): the caller built it wrongly, and nothing it can do later makes it right.
 *
 * <p>Every subject the write routes take today is a work package of a Mission. A row of another subject (the Mission itself, #402) adds
 * its rule here, beside these, so the Mission identity check stays in one place.
 */
final class RowSubject {

  static final String MISSING_MISSION = "A row's mission_id is missing or not a string; every row must name the Mission of the request path.";
  static final String OTHER_MISSION = "A row names another Mission than the request path.";
  static final String OTHER_WORK_PACKAGE = "A row names another work package than the request.";

  private RowSubject() {}

  /** The refusal of a work-package row whose subject is not the request's Mission and work package; empty when it is. */
  static Optional<WriteBodies.Malformed> workPackage(JsonNode row, String missionId, String wpId) {
    Optional<WriteBodies.Malformed> mission = mission(row, missionId);
    if (mission.isPresent()) {
      return mission;
    }
    JsonNode rowWp = row.get("wp_id");
    if (rowWp == null || !rowWp.isString() || !rowWp.asString().equals(wpId)) {
      return malformed(OTHER_WORK_PACKAGE);
    }
    return Optional.empty();
  }

  /** The refusal of a row that does not name the request path's Mission; empty when it does. */
  static Optional<WriteBodies.Malformed> mission(JsonNode row, String missionId) {
    JsonNode rowMission = row.get("mission_id");
    if (rowMission == null || !rowMission.isString()) {
      return malformed(MISSING_MISSION);
    }
    if (!rowMission.asString().equals(missionId)) {
      return malformed(OTHER_MISSION);
    }
    return Optional.empty();
  }

  private static Optional<WriteBodies.Malformed> malformed(String detail) {
    return Optional.of(new WriteBodies.Malformed(detail, null));
  }
}
