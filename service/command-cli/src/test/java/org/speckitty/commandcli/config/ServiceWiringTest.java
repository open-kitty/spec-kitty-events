package org.speckitty.commandcli.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.speckitty.commandcli.adapter.out.filesystem.RepositoryIdentity;
import org.speckitty.commandcli.adapter.out.mission.RootMissionDirectories;
import org.speckitty.commandcli.application.write.WriteService;
import org.speckitty.commandcli.application.write.WriteTurn;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.commandcli.adapter.out.filesystem.ServiceLock;
import org.speckitty.commandcli.adapter.out.filesystem.StateDirectory;
import org.speckitty.commandcli.domain.service.InstanceId;
import org.speckitty.commandcli.domain.service.WriteToken;

/** Production composition uses the contract's one shared ten-second write budget (R7). */
class ServiceWiringTest {
  @TempDir Path repository;

  @Test
  void writeServiceBudgetIsExactlyTenSeconds() throws Exception {
    Path stateDirectory = repository.resolve("spec-kitty-write-service");
    StateDirectory state = StateDirectory.prepare(stateDirectory);
    try (ServiceLock lock = ServiceLock.tryAcquire(state).orElseThrow()) {
      SecureRandom random = new SecureRandom();
      ServeRuntime runtime = new ServeRuntime(new ServeOptions(repository, stateDirectory, Duration.ofMinutes(1)), state, lock,
          InstanceId.mint(System.currentTimeMillis(), random), WriteToken.mint(random), RepositoryIdentity.of(repository),
          "test", ignored -> { });
      ServiceWiring wiring = new ServiceWiring();
      Duration budget = wiring.defaultWriteBudget();
      assertThat(budget).isEqualTo(Duration.ofSeconds(10));
      RootMissionDirectories missions = wiring.missionDirectories(runtime);
      WriteTurn turn = wiring.writeTurn();
      LongSupplier clock = wiring.nanoClock();
      StatusLog statusLog = wiring.statusLog(missions, clock);
      WriteService writes = wiring.writeService(missions, statusLog, wiring.rowCodec(), turn, budget, clock,
          new org.speckitty.commandcli.application.lifecycle.ServiceLifecycle(java.time.Clock.systemUTC(), () -> { }), wiring.clock());
      assertThat(writes.budget()).isEqualTo(Duration.ofSeconds(10));
    }
  }
}
