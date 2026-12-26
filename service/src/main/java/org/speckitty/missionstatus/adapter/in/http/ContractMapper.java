package org.speckitty.missionstatus.adapter.in.http;

import java.util.List;
import org.speckitty.missionstatus.adapter.in.http.model.DefinitionReference;
import org.speckitty.missionstatus.adapter.in.http.model.MissionOverviewPage;
import org.speckitty.missionstatus.adapter.in.http.model.PageInfo;
import org.speckitty.missionstatus.adapter.in.http.model.StreamCursor;
import org.speckitty.missionstatus.adapter.in.http.model.WorkPackageSummary;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionPage;
import org.speckitty.missionstatus.domain.readmodel.overview.WorkPackageState;

/**
 * Domain values to the generated contract models. The timestamps stay the text the domain holds (the models type them as text). The record
 * members of a Mission whose log was not read are null, and are written as explicit nulls.
 */
final class ContractMapper {

  private ContractMapper() {}

  static MissionOverviewPage page(MissionPage page) {
    List<org.speckitty.missionstatus.adapter.in.http.model.MissionOverview> items = page.items().stream().map(ContractMapper::overview).toList();
    return new MissionOverviewPage(items, new PageInfo(page.nextPageCursor() != null, page.nextPageCursor(), page.pageSize()));
  }

  static org.speckitty.missionstatus.adapter.in.http.model.MissionOverview overview(MissionOverview item) {
    return new org.speckitty.missionstatus.adapter.in.http.model.MissionOverview(
        // MissionHead's members only: nothing is read from meta.json (#418)
        item.missionId().value(),
        item.mid8(),
        org.speckitty.missionstatus.adapter.in.http.model.MissionOverview.LedgerEnum.fromValue(item.ledger().wire()),
        item.workPackages() == null ? null : item.workPackages().stream().map(ContractMapper::workPackage).toList(),
        item.stateCounts(),
        item.wpTotal(),
        item.lastTransitionEventId(),
        item.transitionCount(),
        item.streamCursor() == null ? null : new StreamCursor(item.streamCursor().offset(), item.streamCursor().invariant()),
        org.speckitty.missionstatus.adapter.in.http.model.MissionOverview.MissionLedgerEnum.fromValue(item.missionLedger().wire()),
        position(item.missionPosition()));
  }

  /** The position the Mission's own ledger records (spec-kitty-events#402), or null. */
  static org.speckitty.missionstatus.adapter.in.http.model.MissionPosition position(MissionPosition position) {
    return position == null ? null : new org.speckitty.missionstatus.adapter.in.http.model.MissionPosition(
        org.speckitty.missionstatus.adapter.in.http.model.MissionPosition.StateEnum.fromValue(position.state().wire()), position.step(),
        position.event(), position.eventId(), position.at());
  }

  static WorkPackageSummary workPackage(WorkPackageState wp) {
    DefinitionReference definition =
        wp.definition() == null ? null : new DefinitionReference(wp.definition().lifecycleId(), wp.definition().definitionRef(), wp.definition().revision());
    return new WorkPackageSummary(wp.wpId(), wp.state(), definition, wp.lastEventId(), wp.lastTransitionAt());
  }
}
