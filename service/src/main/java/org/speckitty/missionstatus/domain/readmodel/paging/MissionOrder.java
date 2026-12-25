package org.speckitty.missionstatus.domain.readmodel.paging;

import java.util.Comparator;
import org.speckitty.missionstatus.domain.model.CodePoints;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;

/**
 * The listing order: {@code missionId} descending as text (spec-kitty-events#418). A ULID begins with its creation time, so the newest
 * Mission comes first; the id is unique in the storage, so the order is total. {@code createdAt} was read from {@code meta.json} and is no
 * longer served.
 */
public final class MissionOrder {

  public static final Comparator<MissionOverview> COMPARATOR = Comparator.comparing((MissionOverview o) -> o.missionId().value(), CodePoints::compare).reversed();

  private MissionOrder() {}
}
