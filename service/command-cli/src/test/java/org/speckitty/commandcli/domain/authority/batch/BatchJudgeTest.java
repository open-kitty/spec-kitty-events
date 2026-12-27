package org.speckitty.commandcli.domain.authority.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.speckitty.commandcli.domain.authority.Lines.annotation;
import static org.speckitty.commandcli.domain.authority.Lines.id;
import static org.speckitty.commandcli.domain.authority.Lines.stored;
import static org.speckitty.commandcli.domain.authority.Lines.transition;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.domain.authority.Authority;
import org.speckitty.commandcli.domain.authority.Judgement;
import org.speckitty.commandcli.domain.authority.Lines;
import org.speckitty.missionstatus.domain.wire.StoredLine;
import org.speckitty.commandcli.domain.authority.UnitInput;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.speckitty.commandcli.domain.service.RefusalReason;

/** Continuity of new units against the ledger and the request's earlier units (FR-008); no time check (FR-026). */
class BatchJudgeTest {
  private final Authority authority = new Authority();
  private final List<StoredLine> ledger = List.of(stored(id(1), transition("WP01", null, "planned")));

  @Test
  void aTransitionFromTheHeldStateIsAccepted() {
    assertThat(authority.judge(Lines.view(ledger), List.of(new UnitInput("WP01", List.of(transition("WP01", "planned", "claimed")))), false))
        .isInstanceOf(Judgement.Accepted.class);
  }

  @Test
  void aTransitionFromAnotherStateIsStale() {
    Judgement judgement = authority.judge(Lines.view(ledger), List.of(new UnitInput("WP01", List.of(transition("WP01", "claimed", "done")))), false);

    assertThat(judgement).isInstanceOfSatisfying(Judgement.Refused.class, refused -> {
      assertThat(refused.refusal().code()).isEqualTo(RefusalCode.TRANSITION_REJECTED);
      assertThat(refused.refusal().reason()).isEqualTo(RefusalReason.STALE_FROM_LANE);
      assertThat(refused.refusal().unitIndex()).isNull();
    });
  }

  @Test
  void aDelayedObservationIsAccepted() {
    UnitInput delayed = new UnitInput("WP01", List.of(transition("WP01", "planned", "claimed", "1999-01-01T00:00:00+00:00")));

    assertThat(authority.judge(Lines.view(ledger), List.of(delayed), false)).isInstanceOf(Judgement.Accepted.class);
  }

  @Test
  void aFutureOccurrenceIsAcceptedToo() {
    UnitInput ahead = new UnitInput("WP01", List.of(transition("WP01", "planned", "claimed", "9999-12-31T23:59:59+00:00")));

    assertThat(authority.judge(Lines.view(ledger), List.of(ahead), false)).isInstanceOf(Judgement.Accepted.class);
  }

  @Test
  void aBatchIsJudgedAsTheSequenceOfItsUnits() {
    UnitInput claim = new UnitInput("WP01", List.of(transition("WP01", "planned", "claimed"), annotation("WP01", "claim")));
    UnitInput start = new UnitInput("WP01", List.of(transition("WP01", "claimed", "in_progress")));
    UnitInput stale = new UnitInput("WP01", List.of(transition("WP01", "planned", "claimed")));

    assertThat(authority.judge(Lines.view(ledger), List.of(claim, start), true)).isInstanceOf(Judgement.Accepted.class);
    assertThat(authority.judge(Lines.view(ledger), List.of(claim, stale), true)).isInstanceOfSatisfying(Judgement.Refused.class,
        refused -> assertThat(refused.refusal().unitIndex()).isEqualTo(1));
  }

  @Test
  void anAnnotationIsNotCheckedForContinuity() {
    assertThat(authority.judge(Lines.view(ledger), List.of(new UnitInput("WP09", List.of(annotation("WP09", "any state")))), false))
        .isInstanceOf(Judgement.Accepted.class);
  }
}
