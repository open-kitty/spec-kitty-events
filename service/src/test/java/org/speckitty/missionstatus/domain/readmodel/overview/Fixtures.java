package org.speckitty.missionstatus.domain.readmodel.overview;

import java.util.ArrayList;
import java.util.List;
import org.speckitty.missionstatus.domain.fold.LedgerFold;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;

/** Overviews for the listing's tests: Missions with synthetic ULIDs and an empty work-package ledger. */
public final class Fixtures {

  private Fixtures() {}

  /** A synthetic ULID whose order follows {@code number}. */
  public static String ulid(int number) {
    return String.format("01J0000000000000000000%04d", number);
  }

  /** The overview of Mission {@code number}: its ledgers read, with no line. */
  public static MissionOverview overview(int number) {
    LedgerFold.Read read = (LedgerFold.Read) LedgerFold.workPackages(List.of());
    return new MissionOverview(new MissionId(ulid(number)), LedgerState.READ, read.ledger(), StreamCursor.start(), MissionLedgerState.READ, null,
        List.of());
  }

  /** The overviews of Missions 1 to {@code count}. */
  public static List<MissionOverview> overviews(int count) {
    List<MissionOverview> out = new ArrayList<>();
    for (int number = 1; number <= count; number++) {
      out.add(overview(number));
    }
    return out;
  }
}
