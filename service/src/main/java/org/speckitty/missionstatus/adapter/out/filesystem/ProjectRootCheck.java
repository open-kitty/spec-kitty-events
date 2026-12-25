package org.speckitty.missionstatus.adapter.out.filesystem;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;
import org.speckitty.missionstatus.adapter.out.statuslog.LedgerLayout;

/**
 * Validates the configured project root. The directory check is a file-API call, so it lives in the filesystem adapter and
 * {@code config} only calls it (ArchUnit rule 7 holds from the first work package on).
 */
public final class ProjectRootCheck {

  /** The configuration key naming the project root. */
  public static final String KEY = "mission-status.project-root";

  /**
   * The configuration key naming the storage directory the ledgers are read from (spec-kitty-events#418): the write service's
   * {@code --storage-dir}. Optional; without it the storage directory is {@code <project root>/kitty-events}, the write service's default.
   */
  public static final String STORAGE_KEY = "mission-status.storage-dir";

  private ProjectRootCheck() {}

  /**
   * The reason the value is unusable, or empty when it names an existing directory. The messages name the key and never carry an
   * operating-system message.
   */
  public static Optional<String> refusal(String value) {
    if (value == null || value.isBlank()) {
      return Optional.of(KEY + ": project root unset (pass --" + KEY + "=<directory>)");
    }
    try {
      if (Files.isDirectory(Path.of(value))) {
        return Optional.empty();
      }
    } catch (InvalidPathException notAPath) {
      // falls through to the same refusal as any other value that is not a directory
    }
    return Optional.of(KEY + ": not a directory");
  }

  /**
   * The reason a configured storage directory is unusable, or empty when it is unset (the default applies) or an absolute path. It need not
   * exist yet: until the write service writes a first ledger there, the listing is empty.
   */
  public static Optional<String> storageRefusal(String value) {
    if (value == null) {
      return Optional.empty();
    }
    try {
      if (!value.isBlank() && Path.of(value).isAbsolute()) {
        return Optional.empty();
      }
    } catch (InvalidPathException notAPath) {
      // falls through
    }
    return Optional.of(STORAGE_KEY + ": not an absolute path");
  }

  /** The storage directory: the configured one, or {@code <project root>/kitty-events}. */
  public static Path storage(String projectRoot, String storageDir) {
    return storageDir == null ? LedgerLayout.defaultStorage(Path.of(projectRoot)) : Path.of(storageDir);
  }
}
