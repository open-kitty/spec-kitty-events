package org.speckitty.launcher.filesystem;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The in-process guard of {@link ServiceLock}, in one process, so it also runs in command-cli's native test image: the guard is kept per
 * state directory, so the locks of different state directories are held at once, and each is refused again while it is held. The guard
 * across another path to the same directory, and the lock across processes, are {@link ServiceLockTest}'s (they need a second process to
 * see that the OS lock survived).
 */
@Tag("native")
class ServiceLockGuardTest {

  @TempDir Path base;

  @Test
  void theLocksOfTwoStateDirectoriesAreHeldAtOnceAndEachIsRefusedAgainUntilItCloses() throws Exception {
    StateDirectory first = StateDirectory.prepare(base.resolve("first"));
    StateDirectory second = StateDirectory.prepare(base.resolve("second"));

    try (ServiceLock one = ServiceLock.tryAcquire(first).orElseThrow()) {
      try (ServiceLock two = ServiceLock.tryAcquire(second).orElseThrow()) {
        assertThat(one.held()).isTrue();
        assertThat(two.held()).isTrue();
        assertThat(ServiceLock.tryAcquire(first)).as("the first, still held").isEmpty();
        assertThat(ServiceLock.tryAcquire(second)).as("the second, still held").isEmpty();
        assertThat(one.held()).as("a refused attempt leaves the held lock alone").isTrue();
      }
      assertThat(ServiceLock.tryAcquire(first)).as("closing the second does not release the first").isEmpty();
      reacquire(second);
    }
    reacquire(first);
  }

  private static void reacquire(StateDirectory directory) throws IOException {
    Optional<ServiceLock> again = ServiceLock.tryAcquire(directory);
    assertThat(again).isPresent();
    again.get().close();
  }
}
