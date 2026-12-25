package org.speckitty.missionstatus.adapter.out.statuslog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LedgerLockPathTest {

  @TempDir Path mission;

  @Test
  void theLockSitsBesideTheLedgerItGuards() {
    Path ledger = mission.resolve("status.events.jsonl");
    assertThat(LedgerLockPath.of(ledger)).isEqualTo(mission.resolve("status.events.jsonl.lock"));
  }

  @Test
  void twoLedgersNeverShareALock() {
    assertThat(LedgerLockPath.of(mission.resolve("a/status.events.jsonl")))
        .isNotEqualTo(LedgerLockPath.of(mission.resolve("b/status.events.jsonl")));
  }

  @Test
  void refusesARelativeLedger() {
    assertThatIllegalArgumentException().isThrownBy(() -> LedgerLockPath.of(Path.of("kitty-specs/m/status.events.jsonl")));
  }
}
