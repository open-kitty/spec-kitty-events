package org.speckitty.commandcli.config;

import org.speckitty.launcher.process.ServeOptions;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.speckitty.launcher.filesystem.RepositoryIdentity;
import org.speckitty.commandcli.application.write.WriteService;
import org.speckitty.commandcli.application.write.WriteTurn;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.launcher.filesystem.ServiceLock;
import org.speckitty.launcher.filesystem.StateDirectory;
import org.speckitty.launcher.domain.InstanceId;
import org.speckitty.launcher.domain.ServiceToken;

/** Production composition uses the contract's one shared ten-second write budget (R7). */
class ServiceWiringTest {
  @TempDir Path repository;

  @Test
  void writeServiceBudgetIsExactlyTenSeconds() throws Exception {
    Path stateDirectory = repository.resolve("spec-kitty-write-service");
    StateDirectory state = StateDirectory.prepare(stateDirectory);
    try (ServiceLock lock = ServiceLock.tryAcquire(state).orElseThrow()) {
      SecureRandom random = new SecureRandom();
      ServeRuntime runtime = new ServeRuntime(new ServeOptions(repository, stateDirectory, repository.resolve("kitty-events"), Duration.ofMinutes(1)), state, lock,
          InstanceId.mint(System.currentTimeMillis(), random), ServiceToken.mint(random), RepositoryIdentity.of(repository),
          "test", ignored -> { });
      ServiceWiring wiring = new ServiceWiring();
      Duration budget = wiring.defaultWriteBudget();
      assertThat(budget).isEqualTo(Duration.ofSeconds(10));
      java.nio.file.Files.createDirectories(runtime.options().storageDirectory());
      WriteTurn turn = wiring.writeTurn();
      LongSupplier clock = wiring.nanoClock();
      StatusLog statusLog = wiring.statusLog(runtime, clock);
      WriteService writes = wiring.writeService(statusLog, wiring.rowCodec(), turn, budget, clock,
          new org.speckitty.launcher.lifecycle.ServiceLifecycle(java.time.Clock.systemUTC(), () -> { }), wiring.clock());
      assertThat(writes.budget()).isEqualTo(Duration.ofSeconds(10));
    }
  }
}
