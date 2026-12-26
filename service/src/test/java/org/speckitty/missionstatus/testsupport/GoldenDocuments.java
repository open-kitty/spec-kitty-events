package org.speckitty.missionstatus.testsupport;

import java.util.LinkedHashMap;
import java.util.Map;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionPage;
import org.speckitty.missionstatus.domain.readmodel.overview.WorkPackageState;
import org.speckitty.missionstatus.testsupport.CanonicalJson.Num;

/**
 * The test-side serialiser: the application's result as a tree of the contract's member names, to be written by
 * {@link CanonicalJson#toBytes}. It is independent of the production mapper, so the golden suite and the HTTP run cannot agree by sharing
 * a bug. Every number is an integer.
 */
public final class GoldenDocuments {

  private GoldenDocuments() {}

  /** The contract's {@code MissionOverviewPage} document. */
  public static Map<String, Object> page(MissionPage page) {
    Map<String, Object> pageInfo = new LinkedHashMap<>();
    pageInfo.put("hasNextPage", page.nextPageCursor() != null);
    pageInfo.put("nextPageCursor", page.nextPageCursor());
    pageInfo.put("pageSize", number(page.pageSize()));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("items", page.items().stream().map(GoldenDocuments::overview).toList());
    out.put("pageInfo", pageInfo);
    return out;
  }

  /** The contract's {@code MissionOverview} document. */
  public static Map<String, Object> overview(MissionOverview item) {
    Map<String, Object> cursor = null;
    if (item.streamCursor() != null) {
      cursor = new LinkedHashMap<>();
      cursor.put("offset", new Num(Long.toString(item.streamCursor().offset())));
      cursor.put("invariant", item.streamCursor().invariant());
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("missionId", item.missionId().value());
    out.put("mid8", item.mid8());
    out.put("ledger", item.ledger().wire());
    out.put("workPackages", item.workPackages() == null ? null : item.workPackages().stream().map(GoldenDocuments::workPackage).toList());
    Map<String, Object> states = null;
    if (item.stateCounts() != null) {
      Map<String, Object> counts = new LinkedHashMap<>();
      item.stateCounts().forEach((state, count) -> counts.put(state, number(count)));
      states = counts;
    }
    out.put("stateCounts", states);
    out.put("wpTotal", item.wpTotal() == null ? null : number(item.wpTotal()));
    out.put("lastTransitionEventId", item.lastTransitionEventId());
    out.put("transitionCount", item.transitionCount() == null ? null : number(item.transitionCount()));
    out.put("streamCursor", cursor);
    out.put("missionLedger", item.missionLedger().wire());
    out.put("missionPosition", position(item.missionPosition()));
    return out;
  }

  /** The contract's {@code MissionPosition} document (spec-kitty-events#402), or null. */
  private static Map<String, Object> position(org.speckitty.missionstatus.domain.model.MissionPosition position) {
    if (position == null) {
      return null;
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("state", position.state().wire());
    out.put("step", position.step());
    out.put("event", position.event());
    out.put("eventId", position.eventId());
    out.put("at", position.at());
    return out;
  }

  /** The contract's {@code WorkPackageSummary} document. */
  private static Map<String, Object> workPackage(WorkPackageState wp) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("wpId", wp.wpId());
    out.put("state", wp.state());
    Map<String, Object> definition = null;
    if (wp.definition() != null) {
      definition = new LinkedHashMap<>();
      definition.put("lifecycleId", wp.definition().lifecycleId());
      definition.put("definitionRef", wp.definition().definitionRef());
      definition.put("revision", wp.definition().revision());
    }
    out.put("definition", definition);
    out.put("lastEventId", wp.lastEventId());
    out.put("lastTransitionAt", wp.lastTransitionAt());
    return out;
  }

  private static Num number(long value) {
    return new Num(Long.toString(value));
  }
}
