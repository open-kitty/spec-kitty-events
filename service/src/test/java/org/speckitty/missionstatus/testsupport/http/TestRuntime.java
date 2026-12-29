package org.speckitty.missionstatus.testsupport.http;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import org.speckitty.launcher.process.Launch;
import org.speckitty.launcher.process.ServeOptions;
import org.speckitty.launcher.process.StorageRole;
import org.speckitty.missionstatus.config.MissionStatusApplication;
import org.speckitty.missionstatus.config.ServeRuntime;
import org.speckitty.launcher.domain.InstanceId;
import org.speckitty.launcher.domain.ServiceToken;

/**
 * The runtime {@code MissionStatusApplication.main} installs (spec-kitty-events#434), for a read service a test starts in its own JVM over
 * {@code root}: a fresh owner-only state directory outside the root, its binding and lock, an instance, a token, and an exit that is
 * recorded instead of ending the test JVM. {@link #install} makes it the runtime of the next application start; {@link #close} releases the
 * lock and removes the state directory.
 */
public final class TestRuntime implements AutoCloseable {

  public final Path stateDirectory;
  public final ServeRuntime runtime;
  public final List<Integer> exits = new CopyOnWriteArrayList<>();

  private TestRuntime(Path root, Duration idleTimeout) throws IOException {
    stateDirectory = Files.createTempDirectory("mission-status-state").resolve("spec-kitty-read-service");
    Launch launch;
    try {
      launch = Launch.prepare(new ServeOptions(root, stateDirectory, root.resolve("kitty-events"), idleTimeout), MissionStatusApplication.NAME, StorageRole.READ_ONLY).orElseThrow(() -> new IOException("the state directory's lock is held"));
    } catch (org.speckitty.launcher.filesystem.StateDirectoryRefused | Launch.RootMismatch refused) {
      throw new IOException("the test state directory was refused: " + refused);
    }
    SecureRandom random = new SecureRandom();
    runtime = new ServeRuntime(launch, InstanceId.mint(System.currentTimeMillis(), random), ServiceToken.mint(random), "0.0.0-dev", exits::add);
  }

  /** A runtime over {@code root} with the default idle timeout, installed for the next application start. */
  public static TestRuntime install(Path root) {
    return install(root, ServeOptions.DEFAULT_IDLE_TIMEOUT);
  }

  /** A runtime over {@code root} with {@code idleTimeout}, installed for the next application start. */
  public static TestRuntime install(Path root, Duration idleTimeout) {
    try {
      TestRuntime test = new TestRuntime(root, idleTimeout);
      ServeRuntime.install(test.runtime);
      return test;
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  public String token() {
    return runtime.token().reveal();
  }

  public Path endpointFile() {
    return stateDirectory.resolve("endpoint.json");
  }

  @Override
  public void close() {
    try {
      runtime.launch().releaseLock();
    } catch (IOException ignored) {
      // the directory is removed next
    }
    try (Stream<Path> files = Files.walk(stateDirectory.getParent())) {
      files.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
    } catch (IOException ignored) {
      // best effort
    }
  }
}
