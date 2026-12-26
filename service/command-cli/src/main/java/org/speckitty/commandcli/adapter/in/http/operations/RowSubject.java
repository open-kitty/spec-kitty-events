package org.speckitty.commandcli.adapter.in.http.operations;

import java.util.Optional;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * The one place a write row's subject is checked against the request (spec-kitty-events#418): the Mission is the request path's
 * {@code missionId}, and every row must name it in {@code mission_id}, so no row can land in another Mission's ledger; the work package is
 * the request's {@code wpId}, and every row must name it in {@code wp_id}. A row without {@code mission_id}, or naming another Mission or
 * work package, is malformed ({@code REQUEST_MALFORMED}, 400): the caller built it wrongly, and nothing it can do later makes it right.
 *
 * <p>Two subjects: a work package of a Mission, and the Mission itself (spec-kitty-events#402), whose Mission-level rows name it in their
 * {@code payload}'s {@code mission_id} (and the rows of the lifecycle envelope in their {@code aggregate_id} too, except the two whose
 * subject is a work package, {@code WPCreated} and {@code ReviewerSelfApproval}: their {@code aggregate_id} is that work package, the
 * package's subject rule for them, #427). The Mission identity check of both stays here.
 */
final class RowSubject {

  /**
   * The Mission-level row types whose {@code aggregate_id} is the work package, not the Mission: the package's {@code wp_id} subject of
   * {@code wp.created.v2} and {@code wp.reviewer.selfapproved.v2}, whose {@code aggregate_id} becomes the CloudEvent's {@code subject}.
   */
  static final Set<String> WORK_PACKAGE_AGGREGATE = Set.of("WPCreated", "ReviewerSelfApproval");

  static final String MISSING_MISSION = "A row's mission_id is missing or not a string; every row must name the Mission of the request path.";
  static final String OTHER_MISSION = "A row names another Mission than the request path.";
  static final String OTHER_WORK_PACKAGE = "A row names another work package than the request.";
  static final String MISSING_MISSION_LEVEL =
      "A Mission-level row's payload.mission_id is missing or not a string; every row must name the Mission of the request path.";
  static final String OTHER_AGGREGATE = "A Mission-level row's aggregate_id names another Mission than the request path.";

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

  /**
   * The refusal of a Mission-level row (spec-kitty-events#402) that does not name the request path's Mission: its {@code payload}'s
   * {@code mission_id} must be the path's, and so must an {@code aggregate_id} it carries, unless its type's aggregate is a work package
   * ({@link #WORK_PACKAGE_AGGREGATE}); empty when it names it.
   */
  static Optional<WriteBodies.Malformed> missionLevel(JsonNode row, String missionId) {
    JsonNode payloadMission = row.path("payload").get("mission_id");
    if (payloadMission == null || !payloadMission.isString()) {
      return malformed(MISSING_MISSION_LEVEL);
    }
    if (!payloadMission.asString().equals(missionId)) {
      return malformed(OTHER_MISSION);
    }
    JsonNode type = row.get("event_type");
    if (type != null && type.isString() && WORK_PACKAGE_AGGREGATE.contains(type.asString())) {
      return Optional.empty();
    }
    JsonNode aggregate = row.get("aggregate_id");
    if (aggregate != null && !(aggregate.isString() && aggregate.asString().equals(missionId))) {
      return malformed(OTHER_AGGREGATE);
    }
    return Optional.empty();
  }

  private static Optional<WriteBodies.Malformed> malformed(String detail) {
    return Optional.of(new WriteBodies.Malformed(detail, null));
  }
}
