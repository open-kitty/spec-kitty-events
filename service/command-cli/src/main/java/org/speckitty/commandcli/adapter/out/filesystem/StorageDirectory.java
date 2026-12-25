package org.speckitty.commandcli.adapter.out.filesystem;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Locale;

/**
 * The directory the service keeps its ledgers in (spec-kitty-events#418, Operator ruling of 25 December 2026, "Repository folder for now"):
 * {@code --storage-dir}, by default {@code <root>/kitty-events} ({@code LedgerLayout}). Events owns it and its layout; the user's ordinary
 * commits carry it, and the service runs no git. It is created at startup when absent (its parent must exist), with the access the
 * user's other files get, and its entries are made durable by syncing it and its parent at every start; its real path is taken once then: every ledger path is
 * computed under that real path. Where it will be ({@link #locate}) is known before it is created, so a start that is refused (another
 * root on a bound state directory) creates nothing.
 *
 * <p>The storage directory itself must not be a symbolic link ({@link #refuseLink}): a start on one exits 1 before anything is created.
 * Links among its ancestors are followed as the platform's own paths need ({@code /tmp} on macOS, for one).
 *
 * <p>A {@value #GITIGNORE} file is written into it at every start when absent (so a deleted one is written again), so the user's commits
 * carry the ledgers and leave out the lock files ({@code *.lock}) and the torn-tail quarantine files ({@code *.torn}) the services keep
 * beside them. It is written whole and renamed into place; an existing one is left as it is.
 */
public final class StorageDirectory {

  /** The file in the storage directory that keeps lock and quarantine files out of the user's commits. */
  public static final String GITIGNORE = ".gitignore";

  /** Its content when the service writes it. */
  static final String GITIGNORE_CONTENT =
      "# Written by the spec-kitty-events write service: the ledgers are committed, their lock and quarantine files are not.\n"
          + "*.lock\n"
          + "*.torn\n";

  /** The temporary file the ignore file is written to before it is renamed into place. */
  static final String GITIGNORE_TEMPORARY = ".gitignore.tmp";

  /** Makes a directory's new entries durable; the seam lets a test see which directories are synced. */
  @FunctionalInterface
  interface DirectorySync {
    void sync(Path directory) throws IOException;
  }

  private StorageDirectory() {}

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

  /** Refuses a storage directory that is itself a symbolic link (dangling or not); an absent one passes. */
  public static void refuseLink(Path directory) throws StateDirectoryRefused {
    if (Files.isSymbolicLink(directory)) {
      throw new StateDirectoryRefused("the storage directory is a symbolic link; name the directory it points to with --storage-dir");
    }
  }

  /**
   * Creates {@code directory} when absent, writes its {@value #GITIGNORE} when absent, syncs the directory and its parent, and answers its
   * real path; a link, or a path that is no directory, is refused.
   */
  public static Path prepare(Path directory) throws StateDirectoryRefused {
    return prepare(directory, StorageDirectory::syncDirectory);
  }

  /**
   * The syncs are unconditional: two at each start, cheap, and they make durable whatever an earlier start created and could not sync
   * (it failed, or the machine stopped, between the create and the sync).
   */
  static Path prepare(Path directory, DirectorySync sync) throws StateDirectoryRefused {
    refuseLink(directory);
    try {
      try {
        Files.createDirectory(directory);
      } catch (FileAlreadyExistsException exists) {
        // checked next, without following a link
      }
      refuseLink(directory);
      if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
        throw new StateDirectoryRefused("the storage directory exists and is not a directory");
      }
      Path parent = directory.toAbsolutePath().getParent();
      Path real = directory.toRealPath();
      if (!real.equals(parent.toRealPath().resolve(directory.getFileName()))) {
        // its last segment led elsewhere: a link swapped in, or a path whose last segment is no name of its own
        throw new StateDirectoryRefused("the storage directory is not where its path names it; name the directory itself with --storage-dir");
      }
      writeGitignore(real);
      sync.sync(real);
      sync.sync(parent);
      return real;
    } catch (IOException e) {
      throw new StateDirectoryRefused("the storage directory cannot be prepared (" + e.getClass().getSimpleName() + ")");
    }
  }

  /**
   * Writes the ignore file when absent, without following a link. It is written whole to {@value #GITIGNORE_TEMPORARY}, forced, then renamed
   * into place, so a start cut short never leaves a partial ignore file (an existing one is never inspected or repaired); a temporary file
   * left by such a start is overwritten by the next.
   */
  private static void writeGitignore(Path directory) throws IOException {
    Path file = directory.resolve(GITIGNORE);
    if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    Path temporary = directory.resolve(GITIGNORE_TEMPORARY);
    try {
      try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
          StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
        ByteBuffer bytes = ByteBuffer.wrap(GITIGNORE_CONTENT.getBytes(StandardCharsets.UTF_8));
        while (bytes.hasRemaining()) {
          channel.write(bytes);
        }
        channel.force(true);
      }
      Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException failure) {
      try {
        Files.deleteIfExists(temporary);
      } catch (IOException cleanup) {
        failure.addSuppressed(cleanup);
      }
      throw failure;
    }
  }

  /** On Windows a directory channel cannot be opened; NTFS journals the new directory entry, so no separate sync is needed. */
  private static void syncDirectory(Path directory) throws IOException {
    if (System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")) {
      return;
    }
    try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
      channel.force(true);
    }
  }
}
