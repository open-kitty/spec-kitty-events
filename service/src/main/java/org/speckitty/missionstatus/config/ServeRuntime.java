package org.speckitty.missionstatus.config;

import java.util.Objects;
import java.util.function.IntConsumer;
import org.speckitty.launcher.domain.InstanceId;
import org.speckitty.launcher.domain.ServiceToken;
import org.speckitty.launcher.process.Launch;

/**
 * What {@link MissionStatusApplication#main} establishes before the application starts (contracts/service-launch/LAUNCHER.md; the write
 * service's {@code ServeRuntime}, spec-kitty-events#434): the prepared start of the shared launcher (options, state directory, held lock, storage, the root's
 * identity), the instance, the token, the version and the way the process exits. The application's bean definitions are fixed at build
 * time for the native image (Spring AOT), so the per-process values reach them through this holder, installed once before the run.
 */
public record ServeRuntime(Launch launch, InstanceId instance, ServiceToken token, String serviceVersion, IntConsumer exit) {

  /** One per process; tests that start the application install their own before each start. */
  private static volatile ServeRuntime current;

  public ServeRuntime {
    Objects.requireNonNull(launch, "launch");
    Objects.requireNonNull(instance, "instance");
    Objects.requireNonNull(token, "token");
    Objects.requireNonNull(serviceVersion, "serviceVersion");
    Objects.requireNonNull(exit, "exit");
  }

  /** Installs the runtime of this process (tests install their own). */
  public static void install(ServeRuntime runtime) {
    current = Objects.requireNonNull(runtime, "runtime");
  }

  /** The installed runtime; the application cannot start without one. */
  public static ServeRuntime current() {
    ServeRuntime runtime = current;
    if (runtime == null) {
      throw new IllegalStateException(
          "mission-status-api: no serve runtime is installed (start the service with `serve --root <abs> --state-dir <abs>`)");
    }
    return runtime;
  }

  @Override
  public String toString() {
    return "ServeRuntime[instance=" + instance + ", token=redacted]";
  }
}
