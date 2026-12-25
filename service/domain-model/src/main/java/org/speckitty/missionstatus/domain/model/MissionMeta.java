package org.speckitty.missionstatus.domain.model;

import java.util.Objects;

/**
 * The members of a Mission's {@code meta.json} the overview serves: the Mission's identity as created (the same members Core's
 * {@code MissionCreated} row records). The text members are served as stored. Nothing else of {@code meta.json} is served: the dates and the
 * merge baseline Core writes there later are Core's files, not rows of the record (Operator ruling of 25 December 2026, "Records + factual
 * views").
 */
public record MissionMeta(
    MissionId missionId, String slug, String friendlyName, Integer displayNumber, String missionType, String targetBranch, String createdAt) {

  public MissionMeta {
    Objects.requireNonNull(missionId, "missionId");
    Objects.requireNonNull(slug, "slug");
    Objects.requireNonNull(targetBranch, "targetBranch");
    Objects.requireNonNull(createdAt, "createdAt");
  }
}
