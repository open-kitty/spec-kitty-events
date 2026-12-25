package org.speckitty.missionstatus.domain.readmodel.overview;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.model.MissionMeta;
import org.speckitty.missionstatus.domain.model.StatusSnapshot;
import org.speckitty.missionstatus.domain.model.WpState;

/** Test builders with synthetic ULIDs. */
public final class Fixtures {

  private Fixtures() {}

  public static String ulid(int number) {
    return "01J0" + String.format("%022d", number);
  }

  public static MissionMeta meta(int number, String createdAt) {
    return new MissionMeta(new MissionId(ulid(number)), "mission-" + number, "Mission " + number, null, "software-dev", "main", createdAt);
  }

  public static MissionMeta meta(String slug, String friendly) {
    return new MissionMeta(new MissionId(ulid(1)), slug, friendly, 12, "software-dev", "main", "2026-09-01T10:00:00Z");
  }

  public static final DefinitionRef DEFINITION = new DefinitionRef("research-inquiry", "charter:research-inquiry", "1");

  /** A snapshot of work packages WP01.. in the given states, all entered at the same instant under {@link #DEFINITION}. */
  public static StatusSnapshot snapshot(String... states) {
    Map<String, WpState> wps = new LinkedHashMap<>();
    for (int i = 0; i < states.length; i++) {
      wps.put(String.format("WP%02d", i + 1), WpState.of(states[i], DEFINITION, "2026-09-01T10:00:00Z", "E-" + states[i]));
    }
    return new StatusSnapshot(wps, states.length, states.length == 0 ? null : "LAST", states.length == 0 ? "" : "2026-09-01T10:00:00Z");
  }

  public static MissionOverview overview(int number, String createdAt) {
    return OverviewDeriver.derive(meta(number, createdAt), snapshot(), StreamCursor.start());
  }

  public static List<MissionOverview> overviews(String... createdAtByNumber) {
    return java.util.stream.IntStream.range(0, createdAtByNumber.length).mapToObj(i -> overview(i + 1, createdAtByNumber[i])).toList();
  }
}
