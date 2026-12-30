package org.speckitty.commandcli.config;

import java.io.IOException;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Optional;
import org.speckitty.commandcli.adapter.out.filesystem.StorageDirectory;
import org.speckitty.launcher.domain.InstanceId;
import org.speckitty.launcher.domain.ServiceToken;
import org.speckitty.launcher.filesystem.StateDirectoryRefused;
import org.speckitty.launcher.process.Launch;
import org.speckitty.launcher.process.Launcher;
import org.speckitty.launcher.process.ProcessExit;
import org.speckitty.launcher.process.ServiceName;
import org.speckitty.launcher.process.StorageRole;
import org.springframework.boot.SpringApplication;

/**
 * The process entry point: {@code command-cli serve --root <abs> --state-dir <abs> --storage-dir <abs> [--idle-timeout <seconds>]}
 * (contracts/service-launch/LAUNCHER.md). The start before the application, its order and its exit codes are the shared launcher's
 * ({@link Launcher}, service-launcher, spec-kitty-events#434): the command line (exit 2), the storage directory and the state directory
 * (exit 1), the state directory's binding (exit 3, {@code STATE_DIR_ROOT_MISMATCH}) and the single-instance lock (held: exit 0, nothing
 * published). The write service's own part is its storage: it creates the storage directory under the lock ({@link #STORAGE}). Then the
 * instance and the token are minted and the application runs, which publishes the endpoint file once its server is bound.
 */
public final class CommandCliMain {

  /** Set by Spring's AOT processor while it runs main() at build time: no command line is given and nothing is served then. */
  static final String AOT_PROCESSING = "spring.aot.processing";

  static final String DEVELOPMENT_VERSION = "0.0.0-dev";

  /** How the write service names itself on stderr and in its threads, and the usage line it prints. */
  public static final ServiceName NAME =
      new ServiceName(
          "command-cli",
          "write service",
          "usage: command-cli serve --root <absolute directory> --state-dir <absolute path> --storage-dir <absolute path> [--idle-timeout <seconds>]");

  /** The write service creates its storage directory under the lock, so a refused start creates nothing (spec-kitty-events#418). */
  static final StorageRole STORAGE =
      new StorageRole() {
        @Override
        public void check(Path storage) {
          // the link is refused by the launcher; a path that is no directory is refused when it is prepared
        }

        @Override
        public void prepare(Path storage) throws StateDirectoryRefused {
          StorageDirectory.prepare(storage);
        }
      };

  private CommandCliMain() {}

  public static void main(String[] args) {
    if (Boolean.getBoolean(AOT_PROCESSING)) {
      SpringApplication.run(CommandCliApplication.class);
      return;
    }
    Optional<Launch> launch = Launcher.start(args, NAME, STORAGE, System::exit, System.err);
    if (launch.isEmpty()) {
      return;
    }
    ServeRuntime.install(runtime(launch.get()));
    new SpringApplication(CommandCliApplication.class).run();
  }

  /** The runtime of a prepared start: the instance, the token, the root's identity, the version and the bounded exit. */
  static ServeRuntime runtime(Launch launch) {
    SecureRandom random = new SecureRandom();
    return new ServeRuntime(
        launch.options(),
        launch.directory(),
        launch.lock(),
        InstanceId.mint(System.currentTimeMillis(), random),
        ServiceToken.mint(random),
        launch.repository(),
        serviceVersion(),
        ProcessExit.bounded(NAME.program(), ProcessExit.HALT_AFTER, System::exit, Runtime.getRuntime()::halt));
  }

  /**
   * The {@code info.version} of contracts/mission-write the build recorded in META-INF/build-info.properties, which the endpoint file names
   * (spec-kitty-events#434). A build without it cannot say which contract it serves, so the start fails.
   */
  static String contractVersion() {
    try (java.io.InputStream in = CommandCliMain.class.getClassLoader().getResourceAsStream(CommandCliHints.BUILD_INFO)) {
      if (in != null) {
        java.util.Properties properties = new java.util.Properties();
        properties.load(in);
        String version = properties.getProperty("build.contract.version");
        if (version != null && !version.isBlank()) {
          return version.trim();
        }
      }
    } catch (IOException e) {
      // falls through to the refusal
    }
    throw new IllegalStateException("command-cli: the build records no contract version (META-INF/build-info.properties)");
  }

  /** The build's version from META-INF/build-info.properties (the release passes -PreleaseVersion), or 0.0.0-dev when it has none. */
  static String serviceVersion() {
    try (java.io.InputStream in = CommandCliMain.class.getClassLoader().getResourceAsStream(CommandCliHints.BUILD_INFO)) {
      if (in == null) {
        return DEVELOPMENT_VERSION;
      }
      java.util.Properties properties = new java.util.Properties();
      properties.load(in);
      String version = properties.getProperty("build.version");
      return version == null || version.isBlank() ? DEVELOPMENT_VERSION : version.trim();
    } catch (IOException e) {
      return DEVELOPMENT_VERSION;
    }
  }
}
