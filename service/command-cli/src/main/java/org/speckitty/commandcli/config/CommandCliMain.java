package org.speckitty.commandcli.config;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Optional;
import org.speckitty.commandcli.adapter.out.filesystem.RepositoryIdentity;
import org.speckitty.commandcli.adapter.out.filesystem.ServiceLock;
import org.speckitty.commandcli.adapter.out.filesystem.StateBinding;
import org.speckitty.commandcli.adapter.out.filesystem.StateDirectory;
import org.speckitty.commandcli.adapter.out.filesystem.StorageDirectory;
import org.speckitty.commandcli.adapter.out.filesystem.StateDirectoryRefused;
import org.speckitty.commandcli.domain.service.InstanceId;
import org.speckitty.commandcli.domain.service.WriteToken;
import org.springframework.boot.SpringApplication;

/**
 * The process entry point: {@code command-cli serve --root <abs> --state-dir <abs> [--storage-dir <abs>] [--idle-timeout <seconds>]}
 * (contracts/mission-write/LAUNCHER.md). In order: the command line (a usage error exits 2), the storage directory and the state directory
 * (a storage directory that is a link, a state directory that cannot be prepared, a link, an unsafe directory or one inside the storage
 * directory exits 1), the state directory's binding (a
 * state directory bound to another root or storage directory exits 3, {@code STATE_DIR_ROOT_MISMATCH}), the single-instance lock (held by
 * another instance: exit 0, nothing published, nothing bound), then the binding is recorded, the instance, the token and the root's
 * identity, and only then the application, which publishes the endpoint file once its server is bound.
 */
public final class CommandCliMain {

  /** Set by Spring's AOT processor while it runs main() at build time: no command line is given and nothing is served then. */
  static final String AOT_PROCESSING = "spring.aot.processing";

  static final int EXIT_OK = 0;
  static final int EXIT_FAILURE = 1;
  static final int EXIT_USAGE = 2;
  /** The state directory serves another root or storage directory (LAUNCHER.md, {@code STATE_DIR_ROOT_MISMATCH}). */
  static final int EXIT_ROOT_MISMATCH = 3;

  /** The named error a mismatched start prints first on stderr. */
  static final String ROOT_MISMATCH = "STATE_DIR_ROOT_MISMATCH";

  static final String DEVELOPMENT_VERSION = "0.0.0-dev";

  private CommandCliMain() {}

  public static void main(String[] args) {
    if (Boolean.getBoolean(AOT_PROCESSING)) {
      SpringApplication.run(CommandCliApplication.class);
      return;
    }
    ServeOptions options;
    try {
      options = ServeOptions.parse(args);
    } catch (UsageException e) {
      System.err.println(e.getMessage());
      System.exit(EXIT_USAGE);
      return;
    }
    ServeRuntime runtime;
    try {
      Optional<ServeRuntime> prepared = prepare(options);
      if (prepared.isEmpty()) {
        System.err.println("command-cli: another write service holds the lock of this state directory; exiting without publishing");
        System.exit(EXIT_OK);
        return;
      }
      runtime = prepared.get();
    } catch (RootMismatch e) {
      System.err.println("command-cli: " + ROOT_MISMATCH + ": the state directory serves another root or storage directory;"
          + " start the service of a repository with the same --root, --storage-dir and --state-dir from every checkout (LAUNCHER.md)");
      System.exit(EXIT_ROOT_MISMATCH);
      return;
    } catch (StateDirectoryRefused e) {
      System.err.println("command-cli: " + e.getMessage());
      System.exit(EXIT_FAILURE);
      return;
    } catch (IOException e) {
      System.err.println("command-cli: the service cannot start (" + e.getClass().getSimpleName() + ")");
      System.exit(EXIT_FAILURE);
      return;
    }
    ServeRuntime.install(runtime);
    new SpringApplication(CommandCliApplication.class).run();
  }

  /** A state directory bound to another root or storage directory. */
  static final class RootMismatch extends Exception {
    private static final long serialVersionUID = 1L;
  }

  /**
   * The storage directory, the state directory, its binding, the lock and the identity; empty when another instance holds the lock. The
   * binding is checked before the lock, so a start with another root is refused by name even while the bound service runs, and recorded
   * once the lock is held.
   */
  static Optional<ServeRuntime> prepare(ServeOptions options) throws StateDirectoryRefused, RootMismatch, IOException {
    StorageDirectory.refuseLink(options.storageDirectory());
    java.nio.file.Path storage = StorageDirectory.locate(options.storageDirectory());
    StateDirectory directory = StateDirectory.prepare(options.stateDirectory(), storage);
    StateBinding binding = StateBinding.of(options.root().toRealPath(), storage);
    if (!binding.admittedBy(directory)) {
      throw new RootMismatch();
    }
    Optional<ServiceLock> lock = ServiceLock.tryAcquire(directory);
    if (lock.isEmpty()) {
      return Optional.empty();
    }
    try {
      StorageDirectory.prepare(options.storageDirectory());
      binding.recordIn(directory);
    } catch (StateDirectoryRefused | IOException | RuntimeException failure) {
      lock.get().close();
      throw failure;
    }
    SecureRandom random = new SecureRandom();
    return Optional.of(
        new ServeRuntime(
            options,
            directory,
            lock.get(),
            InstanceId.mint(System.currentTimeMillis(), random),
            WriteToken.mint(random),
            RepositoryIdentity.of(options.root()),
            serviceVersion(),
            ProcessExit.bounded(ProcessExit.HALT_AFTER, System::exit, Runtime.getRuntime()::halt)));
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
