package org.speckitty.missionstatus.config;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Optional;
import org.speckitty.launcher.domain.InstanceId;
import org.speckitty.launcher.domain.ServiceToken;
import org.speckitty.launcher.process.Launch;
import org.speckitty.launcher.process.Launcher;
import org.speckitty.launcher.process.ProcessExit;
import org.speckitty.launcher.process.ServiceName;
import org.speckitty.launcher.process.StorageRole;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ImportRuntimeHints;

/**
 * Entry point of the Mission Status API service, started by core's launcher as
 * {@code mission-status-api serve --root <abs> --state-dir <abs> [--storage-dir <abs>] [--idle-timeout <seconds>]}
 * (contracts/service-launch/LAUNCHER.md; spec-kitty-events#434). The start before the application, its order and its exit codes are the
 * write service's, run by the shared launcher ({@link Launcher}, service-launcher): the command line (exit 2), the storage directory and
 * the state directory (exit 1), the binding (exit 3, {@code STATE_DIR_ROOT_MISMATCH}) and the single-instance lock (held: exit 0, nothing
 * published). The read service never creates the storage directory ({@link StorageRole#READ_ONLY}). Then the instance and the token are
 * minted and the application runs, which publishes the endpoint file once its server is bound. It takes no command-line properties.
 */
@SpringBootApplication(scanBasePackages = {"org.speckitty.missionstatus.config", "org.speckitty.missionstatus.adapter.in.http"})
@ImportRuntimeHints(MissionStatusApplicationHints.class)
public class MissionStatusApplication {

  /** Set by Spring's AOT processor while it runs main() at build time: no command line is given and nothing is served then. */
  private static final String AOT_PROCESSING = "spring.aot.processing";

  static final String DEVELOPMENT_VERSION = "0.0.0-dev";

  /** How the read service names itself on stderr and in its threads. */
  public static final ServiceName NAME =
      new ServiceName(
          "mission-status-api",
          "read service",
          "usage: mission-status-api serve --root <absolute directory> --state-dir <absolute path> [--storage-dir <absolute path>] [--idle-timeout <seconds>]");

  public static void main(String[] args) {
    if (Boolean.getBoolean(AOT_PROCESSING)) {
      SpringApplication.run(MissionStatusApplication.class);
      return;
    }
    Optional<Launch> launch = Launcher.start(args, NAME, StorageRole.READ_ONLY, System::exit, System.err);
    if (launch.isEmpty()) {
      return;
    }
    SecureRandom random = new SecureRandom();
    ServeRuntime.install(
        new ServeRuntime(
            launch.get(),
            InstanceId.mint(System.currentTimeMillis(), random),
            ServiceToken.mint(random),
            serviceVersion(),
            ProcessExit.bounded(NAME.program(), ProcessExit.HALT_AFTER, System::exit, Runtime.getRuntime()::halt)));
    new SpringApplication(MissionStatusApplication.class).run();
  }

  /** The build's version from META-INF/build-info.properties (the release passes -PreleaseVersion), or 0.0.0-dev when it has none. */
  static String serviceVersion() {
    try (java.io.InputStream in = MissionStatusApplication.class.getClassLoader().getResourceAsStream(MissionStatusApplicationHints.BUILD_INFO)) {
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
