package org.speckitty.launcher.filesystem;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * A service's own directory, the one the launcher names with {@code --state-dir} (LAUNCHER.md of contracts/mission-write and
 * contracts/mission-status; core's launcher names {@code <gcd>/spec-kitty-write-service/} and {@code <gcd>/spec-kitty-read-service/}). The
 * service gives the path no meaning beyond this: it does not derive it from, or read, any git directory (spec-kitty-events#404). It holds
 * {@code service.lock}, {@code endpoint.json} (the bearer token), the binding to the root and storage directory it serves
 * ({@link StateBinding}) and the launcher's {@code service.log}.
 *
 * <p>It must be a real directory, never a symbolic link, with owner-only access: core's launcher creates it 0700 and its endpoint reader
 * refuses a directory others can reach. The service creates it owner-only when it is absent, and refuses one that exists and others can
 * reach: it never changes the access of a directory it did not create (spec-kitty-events#418). It also refuses a state directory inside
 * the storage directory, whose folder the user's ordinary commits carry, so the token never lands in a commit that way. A state directory
 * elsewhere under the root is accepted: the launcher's own {@code <gcd>/spec-kitty-write-service} is under the root's {@code .git}.
 */
public final class StateDirectory {

  /** How a refusal names the directory: never by its path. */
  private static final String NAME = "the state directory";

  private final Path path;

  private StateDirectory(Path path) {
    this.path = path;
  }

  /** The noun a refusal names the service by when none is given (a test's own state directory). */
  static final String SERVICE = "the service";

  /** Prepares {@code directory} with no storage directory to keep it out of (a test's own state directory). */
  public static StateDirectory prepare(Path directory) throws StateDirectoryRefused {
    return prepare(directory, null);
  }

  /** Prepares {@code directory}, naming the service generically in a refusal. */
  public static StateDirectory prepare(Path directory, Path storage) throws StateDirectoryRefused {
    return prepare(directory, storage, SERVICE);
  }

  /**
   * Prepares {@code directory}: refuses one inside {@code storage} (a real path, or null), creates it owner-only (its parent must exist),
   * refuses a link and refuses an existing directory that others can reach. A refusal names the service as {@code service} ("the write
   * service", "the read service").
   */
  public static StateDirectory prepare(Path directory, Path storage, String service) throws StateDirectoryRefused {
    try {
      if (storage != null && StorageLocation.locate(directory).startsWith(storage)) {
        throw new StateDirectoryRefused(NAME + " is inside the storage directory, which ordinary commits carry; name one outside it");
      }
      boolean created = false;
      try {
        Files.createDirectory(directory, OwnerOnly.directoryAttributes(directory));
        OwnerOnly.restrict(directory, true);
        created = true;
      } catch (FileAlreadyExistsException exists) {
        // checked below without following links
      }
      BasicFileAttributes attributes = Files.readAttributes(directory, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      if (attributes.isSymbolicLink()) {
        throw new StateDirectoryRefused(NAME + " is a symbolic link; " + service + " never follows it");
      }
      if (!attributes.isDirectory()) {
        throw new StateDirectoryRefused(NAME + " exists and is not a directory");
      }
      if (OwnerOnly.exposure(directory).isPresent()) {
        throw new StateDirectoryRefused(
            NAME + (created ? " stays reachable by other users" : " is reachable by other users; " + service + " does not change the access of a directory it did not create"));
      }
    } catch (IOException e) {
      throw new StateDirectoryRefused(NAME + " cannot be prepared (" + e.getClass().getSimpleName() + ")");
    }
    return new StateDirectory(directory);
  }

  public Path path() {
    return path;
  }

  public Path resolve(String name) {
    return path.resolve(name);
  }
}
