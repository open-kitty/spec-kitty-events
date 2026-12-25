package org.speckitty.commandcli.domain.authority;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.domain.service.RefusalReason;

class DetailPolicyTest {
  @Test
  void theContinuityRefusalAnswersWithItsFixedMessage() {
    assertThat(DetailPolicy.detail(RefusalReason.STALE_FROM_LANE, RecordContinuity.STALE_MESSAGE))
        .isEqualTo(RecordContinuity.STALE_MESSAGE);
    assertThat(DetailPolicy.detail(null, "A fixed detail.")).isEqualTo("A fixed detail.");
  }
}
