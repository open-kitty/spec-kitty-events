package org.speckitty.commandcli.domain.authority;

import static org.assertj.core.api.Assertions.assertThat;
import static org.speckitty.commandcli.domain.authority.Lines.annotation;
import static org.speckitty.commandcli.domain.authority.Lines.id;
import static org.speckitty.commandcli.domain.authority.Lines.stored;
import static org.speckitty.commandcli.domain.authority.Lines.transition;

import java.util.List;
import org.junit.jupiter.api.Test;

/** What continuity reads of the one fold (FR-010, F3, F7): the state a transition applied, never a claim or a note. */
class FoldViewTest {

  @Test
  void aWorkPackageRecordedOnlyByAnnotationsHoldsNoStateForContinuity() {
    // a claim is recorded by an annotation alone (FR-038): it names the work package, and no transition of it has applied
    FoldView view = Lines.view(List.of(stored(id(1), annotation("WP01", "claimed by codex")), stored(id(2), transition("WP02", null, "planned"))));

    assertThat(view.of("WP01")).isEqualTo(WpWriteState.none());
    assertThat(view.all()).containsOnlyKeys("WP02");
    assertThat(view.of("WP02")).isEqualTo(new WpWriteState("planned"));
  }
}
