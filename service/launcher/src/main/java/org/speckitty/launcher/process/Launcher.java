package org.speckitty.launcher.process;

import java.io.IOException;
import java.io.PrintStream;
import java.util.Optional;
import java.util.function.IntConsumer;
import org.speckitty.launcher.filesystem.StateBinding;
import org.speckitty.launcher.filesystem.StateDirectoryRefused;

/**
 * The start of a service's process before its application runs, and its exit codes (contracts/service-launch/LAUNCHER.md,
 * one table for both services): {@value #EXIT_USAGE} for a command line that is not the launcher's,
 * {@value #EXIT_FAILURE} for a storage or state directory that cannot be prepared or is refused, {@value #EXIT_ROOT_MISMATCH}
 * ({@value #ROOT_MISMATCH}) for a state directory bound to the other service or to another root or storage directory, and {@value #EXIT_OK} when another instance
 * holds the lock (nothing published). The first line on stderr names the case; it never carries a value the command line gave.
 */
public final class Launcher {

  public static final int EXIT_OK = 0;
  public static final int EXIT_FAILURE = 1;
  public static final int EXIT_USAGE = 2;
  /** The state directory serves the other service, or another root or storage directory. */
  public static final int EXIT_ROOT_MISMATCH = 3;

  /** The named error a mismatched start prints first on stderr. */
  public static final String ROOT_MISMATCH = "STATE_DIR_ROOT_MISMATCH";

  private Launcher() {}

  /**
   * Parses {@code argv} and prepares the start; on any refusal prints the case to {@code err} and calls {@code exit} with its code, then
   * answers empty (a test's {@code exit} returns).
   */
  public static Optional<Launch> start(String[] argv, ServiceName name, StorageRole role, IntConsumer exit, PrintStream err) {
    ServeOptions options;
    try {
      options = ServeOptions.parse(argv);
    } catch (UsageException e) {
      err.println(e.reason() + "\n" + name.usage());
      exit.accept(EXIT_USAGE);
      return Optional.empty();
    }
    try {
      Optional<Launch> prepared = Launch.prepare(options, name, role);
      if (prepared.isEmpty()) {
        err.println(name.program() + ": another " + name.noun() + " holds the lock of this state directory; exiting without publishing");
        exit.accept(EXIT_OK);
      }
      return prepared;
    } catch (Launch.RootMismatch e) {
      if (e.kind() == StateBinding.Mismatch.SERVICE) {
        err.println(name.program() + ": " + ROOT_MISMATCH + ": the state directory belongs to the other service;"
            + " give each service its own --state-dir (LAUNCHER.md)");
      } else if (e.kind() == StateBinding.Mismatch.OLDER_BUILD) {
        err.println(name.program() + ": " + ROOT_MISMATCH + ": the state directory was bound by an older build of the service"
            + " (its " + StateBinding.NAME + " names no service), so starting again with the same flags cannot help;"
            + " remove the stale state directory, or point --state-dir at a new one (LAUNCHER.md)");
      } else {
        err.println(name.program() + ": " + ROOT_MISMATCH + ": the state directory serves another root or storage directory;"
            + " start the service of a repository with the same --root, --storage-dir and --state-dir from every checkout (LAUNCHER.md)");
      }
      exit.accept(EXIT_ROOT_MISMATCH);
    } catch (StateDirectoryRefused e) {
      err.println(name.program() + ": " + e.getMessage());
      exit.accept(EXIT_FAILURE);
    } catch (IOException e) {
      err.println(name.program() + ": the service cannot start (" + e.getClass().getSimpleName() + ")");
      exit.accept(EXIT_FAILURE);
    }
    return Optional.empty();
  }
}
