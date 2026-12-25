package org.speckitty.commandcli.config;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;

/**
 * The command line core's launcher runs (contracts/mission-write/LAUNCHER.md):
 * {@code serve --root <absolute directory> --state-dir <absolute path> [--idle-timeout <seconds>]}. Flags take their value as the next
 * argument or after {@code =}; each flag may appear once; nothing else is accepted. A refusal never echoes a value it was given (the
 * value may be a path).
 *
 * @param root the storage boundary: every ledger the service writes is under its real path (spec-kitty-events#404, Operator ruling of
 *     25 December 2026, "Configured root"); the service runs no git and reads no Core layout to verify it
 * @param stateDirectory the service's own directory, which holds its single-instance lock and its endpoint file; one service per state
 *     directory (the launcher names it, so the launcher keeps finding the endpoint where it looks)
 * @param idleTimeout how long the service stays up without a request before it drains and exits
 */
public record ServeOptions(Path root, Path stateDirectory, Duration idleTimeout) {

  /** The default idle timeout (operator ruling of 2026-10-31 on #156). */
  public static final Duration DEFAULT_IDLE_TIMEOUT = Duration.ofSeconds(1800);

  private static final String SUBCOMMAND = "serve";
  private static final String ROOT = "--root";
  private static final String STATE_DIR = "--state-dir";
  private static final String IDLE_TIMEOUT = "--idle-timeout";

  /** Parses the launcher's command line or throws {@link UsageException}. */
  public static ServeOptions parse(String[] argv) {
    if (argv.length == 0 || !SUBCOMMAND.equals(argv[0])) {
      throw new UsageException("the first argument must be the subcommand serve");
    }
    String root = null;
    String stateDirectory = null;
    String idleTimeout = null;
    for (int i = 1; i < argv.length; i++) {
      String argument = argv[i];
      String flag;
      String value;
      int equals = argument.indexOf('=');
      if (argument.startsWith("--") && equals > 0) {
        flag = argument.substring(0, equals);
        value = argument.substring(equals + 1);
      } else {
        flag = argument;
        if (!flag.equals(ROOT) && !flag.equals(STATE_DIR) && !flag.equals(IDLE_TIMEOUT)) {
          throw new UsageException("unknown argument");
        }
        if (i + 1 >= argv.length) {
          throw new UsageException(flag + " needs a value");
        }
        value = argv[++i];
      }
      switch (flag) {
        case ROOT -> {
          if (root != null) {
            throw new UsageException(ROOT + " is given more than once");
          }
          root = value;
        }
        case STATE_DIR -> {
          if (stateDirectory != null) {
            throw new UsageException(STATE_DIR + " is given more than once");
          }
          stateDirectory = value;
        }
        case IDLE_TIMEOUT -> {
          if (idleTimeout != null) {
            throw new UsageException(IDLE_TIMEOUT + " is given more than once");
          }
          idleTimeout = value;
        }
        default -> throw new UsageException("unknown argument");
      }
    }
    if (root == null) {
      throw new UsageException(ROOT + " is required");
    }
    if (stateDirectory == null) {
      throw new UsageException(STATE_DIR + " is required");
    }
    Path rootPath = absolute(ROOT, root);
    if (!Files.isDirectory(rootPath)) {
      throw new UsageException(ROOT + " is not a directory");
    }
    return new ServeOptions(rootPath, absolute(STATE_DIR, stateDirectory), idleTimeout(idleTimeout));
  }

  private static Path absolute(String flag, String value) {
    if (value.isEmpty()) {
      throw new UsageException(flag + " needs a value");
    }
    Path path;
    try {
      path = Path.of(value);
    } catch (InvalidPathException e) {
      throw new UsageException(flag + " is not a valid path");
    }
    if (!path.isAbsolute()) {
      throw new UsageException(flag + " must be an absolute path");
    }
    return path.toAbsolutePath();
  }

  private static Duration idleTimeout(String value) {
    if (value == null) {
      return DEFAULT_IDLE_TIMEOUT;
    }
    if (value.isEmpty() || !value.chars().allMatch(c -> c >= '0' && c <= '9')) {
      throw new UsageException(IDLE_TIMEOUT + " must be a positive whole number of seconds");
    }
    long seconds;
    try {
      seconds = Long.parseLong(value);
    } catch (NumberFormatException e) {
      throw new UsageException(IDLE_TIMEOUT + " must be a positive whole number of seconds");
    }
    if (seconds <= 0) {
      throw new UsageException(IDLE_TIMEOUT + " must be a positive whole number of seconds");
    }
    return Duration.ofSeconds(seconds);
  }
}
