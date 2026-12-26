package org.speckitty.launcher.process;

/**
 * The command line is not {@code serve --root <abs> --state-dir <abs> [--storage-dir <abs>] [--idle-timeout <seconds>]}: the process prints
 * the reason and its own usage line ({@link ServiceName#usage()}) and exits 2.
 */
public final class UsageException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  static final String USAGE = "usage: <service> serve --root <absolute directory> --state-dir <absolute path> [--storage-dir <absolute path>] [--idle-timeout <seconds>]";

  private final String reason;

  UsageException(String reason) {
    super(reason + "\n" + USAGE);
    this.reason = reason;
  }

  /** Why the command line was refused; never a value it was given. */
  public String reason() {
    return reason;
  }
}
