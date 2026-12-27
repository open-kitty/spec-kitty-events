package org.speckitty.missionstatus.domain.readmodel.overview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.fold.LedgerFold;
import org.speckitty.missionstatus.domain.model.MissionId;

/** An overview serves a ledger's members exactly when that ledger was read (F14, FR-030): nothing stands in for what was not read. */
class MissionOverviewTest {

  private static final MissionId ID = new MissionId("01J01000000000000000000001");

  @Test
  void aLedgerThatWasNotReadServesNoneOfItsMembers() {
    MissionOverview unparseable = new MissionOverview(ID, LedgerState.UNPARSEABLE, null, null, MissionLedgerState.UNREADABLE, null, null);

    assertThat(unparseable.workPackages()).isNull();
    assertThat(unparseable.stateCounts()).isNull();
    assertThat(unparseable.wpTotal()).isNull();
    assertThat(unparseable.transitionCount()).isNull();
    assertThat(unparseable.lastTransitionEventId()).isNull();
  }

  @Test
  void membersOfALedgerThatWasNotReadAreRefused() {
    assertThatThrownBy(() -> new MissionOverview(ID, LedgerState.READ, null, null, MissionLedgerState.READ, null, List.of()))
        .as("a read ledger without its fold").isInstanceOf(IllegalArgumentException.class);
    LedgerFold.Read empty = (LedgerFold.Read) LedgerFold.workPackages(List.of());
    assertThatThrownBy(() -> new MissionOverview(ID, LedgerState.READ, empty.ledger(), null, MissionLedgerState.READ, null, List.of()))
        .as("a read ledger without a streamCursor: one with no row serves the all-zero ULID (Q-7)").isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new MissionOverview(ID, LedgerState.UNREADABLE, null, null, MissionLedgerState.READ, null, null))
        .as("a read Mission ledger without its conflicts").isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new MissionOverview(ID, LedgerState.UNREADABLE, null, null, MissionLedgerState.UNPARSEABLE, null, List.of()))
        .as("conflicts of a Mission ledger that was not read").isInstanceOf(IllegalArgumentException.class);
  }
}
