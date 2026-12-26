package org.speckitty.launcher.filesystem;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * Where a service's storage directory is, before and whether or not it exists (spec-kitty-events#418, #434): its location is known before
 * anything is created, so a refused start creates nothing and both services' bindings record the same real path for the same
 * {@code --storage-dir}. The write service creates the storage directory ({@code StorageDirectory} in command-cli); the read service never
 * does.
 */
public final class StorageLocation {

  private StorageLocation() {}

  /**
   * Where {@code directory} is once links are followed, whether it exists or not: the real path of its nearest existing ancestor, with the
   * rest of the path appended.
   */
  public static Path locate(Path directory) throws IOException {
    Path absolute = directory.toAbsolutePath().normalize();
    for (Path existing = absolute; existing != null; existing = existing.getParent()) {
      try {
        Path real = existing.toRealPath();
        Path rest = existing.relativize(absolute);
        return rest.toString().isEmpty() ? real : real.resolve(rest);
      } catch (NoSuchFileException absent) {
        // try the parent
      }
    }
    return absolute;
  }

  /** Refuses a storage directory that is itself a symbolic link (dangling or not), as the write service does; an absent one passes. */
  public static void refuseLink(Path directory) throws StateDirectoryRefused {
    if (Files.isSymbolicLink(directory)) {
      throw new StateDirectoryRefused("the storage directory is a symbolic link; name the directory it points to with --storage-dir");
    }
  }

  /** Refuses a storage directory that exists and is not a directory. */
  public static void refuseNonDirectory(Path directory) throws StateDirectoryRefused {
    if (Files.exists(directory) && !Files.isDirectory(directory)) {
      throw new StateDirectoryRefused("the storage directory exists and is not a directory");
    }
  }
}
